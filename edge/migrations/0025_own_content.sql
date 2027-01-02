-- 用户对自己内容的操作（0025）。
--
-- 背景：Supabase 数据面整体 402。`post_like`（点赞点了没反应）、`post_update` / `post_delete` /
-- `post_comment_delete`（改/删自己的帖子与回帖）、`plan_set_note` / `plan_delete`（改/删自己方案的
-- 说明与方案本身）六条 RPC 全在那边，一条都没搬到 D1。这一份补齐它们需要的表，并把 0015 的三个
-- 并集视图重定义一遍，好让「删掉的东西立刻读不回来」「改掉的正文立刻读得到」。
--
-- **不给任何已有表加列**：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，而这个目录会被整份重放验幂等
-- （`edge/scripts/verify-writes-sqlite.mjs` 的第二轮），`0004` 已经占掉了唯一的一次性豁免。
-- 所以「软删」不落成 `community_posts.deleted_at`，而是三张新表 + 视图过滤：
--
--   post_likes        一人一帖一个赞。主键 (post_id, actor) 就是幂等的全部：再点一次 changes=0，
--                     取消就是删这一行（原表 primary key 也是这一对，见 20261124160000）。
--   content_deletions 墓碑：`kind` 是 post / post_comment / plan。删自己的东西先删本机权威行
--                     （本机行删掉，视图的本地那一支自然没有它），再写一行墓碑 ——
--                     墓碑专门挡**投影那一支**：`*_snapshot` 是 `snapshot-refresh` 整表覆盖的，
--                     删不掉也改不了，只能在读出来的时候滤掉，否则删完下一轮导入又回来了。
--   content_edits     改内容的覆盖值（只有「投影里的行」需要用：本机行直接 UPDATE 就行）。
--                     `payload_json` 里按域放要覆盖的列，视图用 json_extract 盖在投影值上面。
--
-- 三张表都 `IF NOT EXISTS`、视图都 `DROP VIEW IF EXISTS` + `CREATE VIEW`：重放等于最新定义。
-- 不碰 `*_snapshot`、不碰 `write_throttle`、不改 0007–0024。

-- ---------------------------------------------------------------- 点赞
-- 列与 Supabase 的 `public.post_likes` 对齐：`(post_id, actor)` 是主键，没有单独的 id。
-- `actor` 存解析出来的 principal（数字 id），不存客户端自报的署名。
CREATE TABLE IF NOT EXISTS post_likes (
  post_id TEXT NOT NULL
    CHECK (length(post_id) BETWEEN 1 AND 20 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id, 1, 1) <> '0'),
  actor TEXT NOT NULL CHECK (length(actor) BETWEEN 1 AND 60),
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('supabase', 'local')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (post_id, actor)
) STRICT;

-- ---------------------------------------------------------------- 删除墓碑
-- 一行 = 「这个 id 已经被作者删了」。`author_id` 只作审计（谁删的），鉴权在写侧做完了。
-- 投影那一支与本地那一支都按它过滤：本地行删掉 + 墓碑，投影行只有墓碑。
CREATE TABLE IF NOT EXISTS content_deletions (
  kind TEXT NOT NULL CHECK (kind IN ('post', 'post_comment', 'plan')),
  id TEXT NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) <= 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (kind, id)
) STRICT;

-- ---------------------------------------------------------------- 编辑覆盖
-- 只装「投影里那一行被作者改过什么」。本机行不用它（直接 UPDATE 权威表即可）。
-- `kind = 'post'` 时 payload 是 {title, body, author, category, tags_json, updated_at}，
-- `kind = 'plan'` 时是 {note}。键缺一格就不覆盖（视图里用 coalesce）。
CREATE TABLE IF NOT EXISTS content_edits (
  kind TEXT NOT NULL CHECK (kind IN ('post', 'plan')),
  id TEXT NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  payload_json TEXT NOT NULL CHECK (json_valid(payload_json)),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) <= 60),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (kind, id)
) STRICT;

-- ---------------------------------------------------------------- 帖子（重定义 posts_visible）
-- 与 0015 同一组列、列序不变（读侧 `snapshot-read.js` 按名字取）。三处变化：
--   * 墓碑：两支都滤掉 `content_deletions(kind = 'post')` 里的 id —— 这是「删完读不回」的实现；
--   * 覆盖：`content_edits(kind = 'post')` 的 payload 盖在投影值上面，缺键就沿用原值；
--   * 赞数：0015 写的「本地没有 post_likes，likes 恒 0」。现在有了，口径是**投影基线 + 本机新行**
--     （与 votes / comments 同一套：历史赞拆不回逐个人，投影里那一格是基线）。
DROP VIEW IF EXISTS posts_visible;

CREATE VIEW posts_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), s.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), s.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), s.author) AS author,
  s.author_id AS author_id,
  s.pinned AS pinned,
  s.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), s.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), s.tags_json) AS tags_json,
  s.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), s.updated_at) AS updated_at,
  s.comments AS comments,
  s.likes + (SELECT count(*) FROM post_likes l WHERE l.post_id = s.id) AS likes,
  s.snapshot_generation AS snapshot_generation
FROM posts_snapshot s
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = s.id)
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), p.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), p.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), p.author) AS author,
  p.author_id AS author_id,
  p.pinned AS pinned,
  p.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), p.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), p.tags_json) AS tags_json,
  p.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), p.updated_at) AS updated_at,
  (SELECT count(*) FROM post_comments c WHERE c.post_id = p.id AND NOT EXISTS (
     SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = c.id)) AS comments,
  (SELECT count(*) FROM post_likes l WHERE l.post_id = p.id) AS likes,
  'local' AS snapshot_generation
FROM community_posts p
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id);

-- ---------------------------------------------------------------- 回帖（重定义 post_comments_visible）
-- 列序照 0006 的 `post_comments_snapshot`，只多墓碑过滤：删掉的一楼不能再出现在任何一页里。
-- 本机行是硬删（`post-write.js` 直接 DELETE），墓碑挡的是投影那一支。
DROP VIEW IF EXISTS post_comments_visible;

CREATE VIEW post_comments_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  post_id AS post_id,
  body AS body,
  author AS author,
  author_id AS author_id,
  reply_to_id AS reply_to_id,
  reply_to_author AS reply_to_author,
  created_at AS created_at,
  snapshot_generation AS snapshot_generation
FROM post_comments_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = s.id)
UNION ALL
SELECT
  c.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
  c.post_id AS post_id,
  c.body AS body,
  c.author AS author,
  c.author_id AS author_id,
  c.reply_to_id AS reply_to_id,
  c.reply_to_author AS reply_to_author,
  c.created_at AS created_at,
  'local' AS snapshot_generation
FROM post_comments c
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = c.id);

-- ---------------------------------------------------------------- 方案（重定义 plans_visible）
-- 列序照 0002 的 `plans_snapshot`，两处变化：
--   * 墓碑：删掉的方案从两支都消失（`plan_delete` 删本机行 + 写墓碑）；
--   * 说明：`plan_set_note` 改的是投影里那一行时，覆盖值放在 `content_edits`，这里盖上去。
-- 其余口径与 0015 完全相同（票数/评论数/owner_name）。
DROP VIEW IF EXISTS plans_visible;

CREATE VIEW plans_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.title AS title,
  coalesce(json_extract(e.payload_json, '$.note'), s.note) AS note,
  s.brand AS brand,
  s.model AS model,
  s.codename AS codename,
  s.rom AS rom,
  s.rom_version AS rom_version,
  s.rom_build AS rom_build,
  s.sdk AS sdk,
  s.market_name AS market_name,
  s.packages_json AS packages_json,
  s.owner AS owner,
  s.owner_name AS owner_name,
  s.created_at AS created_at,
  s.rebooted_at AS rebooted_at,
  s.is_test AS is_test,
  s.votes AS votes,
  s.comments AS comments,
  s.snapshot_generation AS snapshot_generation
FROM plans_snapshot s
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = s.id)
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  p.title AS title,
  coalesce(json_extract(e.payload_json, '$.note'), p.note) AS note,
  p.brand AS brand,
  p.model AS model,
  p.codename AS codename,
  p.rom AS rom,
  p.rom_version AS rom_version,
  p.rom_build AS rom_build,
  p.sdk AS sdk,
  p.market_name AS market_name,
  p.packages_json AS packages_json,
  p.owner AS owner,
  coalesce((SELECT i.display_name FROM identity_principal i WHERE i.user_id = p.owner), '') AS owner_name,
  p.created_at AS created_at,
  p.rebooted_at AS rebooted_at,
  p.is_test AS is_test,
  (SELECT count(*) FROM plan_votes v WHERE v.plan_id = p.id) AS votes,
  (SELECT count(*) FROM comments c
    WHERE c.kind = 'plan' AND c.target = p.id AND c.deleted_at IS NULL) AS comments,
  'local' AS snapshot_generation
FROM plans p
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id);
