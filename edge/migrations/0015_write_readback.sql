-- 读回并集（0015）：把「Supabase 投影」与「D1 直写」拼成同一条时间线。
--
-- 为什么加：0007/0010/0011/0013/0014 之后，评论、投票、方案、包新增、帖子/回帖/顶帖/赞助墙的权威写入点
-- 都在 D1，`snapshot-read.js` 却只读 `*_snapshot` 投影（那是从 Supabase 灌进来的）。于是用户发完帖、
-- 提交完方案、上报完缺包，刷新一下就没了 —— 写成功、读不回来，等于没做成。做法照 0009 的
-- `comments_visible`：写侧一个字不改，读侧多认一张视图，两边在同一组列上 union。
--
-- 六个视图（本站六个「D1 是权威写入点」的公开域）：
--   plans_visible            ← plans_snapshot            ∪ plans                 （0014）
--   package_additions_visible← package_additions_snapshot ∪ package_additions     （0014）
--   posts_visible            ← posts_snapshot            ∪ community_posts        （0011）
--   post_comments_visible    ← post_comments_snapshot    ∪ post_comments          （0011）
--   post_boosts_visible      ← post_boosts_snapshot      ∪ post_boosts            （0011）
--   sponsor_entries_visible  ← sponsor_entries_snapshot  ∪ sponsor_entries         （0011）
--
-- 形状差异全在这里抹平，读侧的 SELECT 一个字不用改（列名与顺序逐字照投影表，见各段头）：
--   * source_id_order：投影那边的值是「上游 id 左补零到 128 位」。本地行的 id 同样是十进制 TEXT
--     （各表 CHECK 保证 [1-9] 开头、纯数字、≤20 位），所以用同一个式子合成：
--       substr(hex(zeroblob(64)), 1, 128 - length(id)) || id      -- hex(zeroblob(64)) 就是 128 个 '0'
--     不用 `printf('%0128d', id)`：%d 走 int64，20 位 id 会被截到 9223372036854775807，补出来的键和
--     `id` 对不上，游标翻页会跳页（0009 里已经踩过，这里不重复）。字符串拼接没有这个上限。
--   * 排序语义：读侧只按 `source_id_order DESC` 排（没有 `created_at_order`，那是评论视图专有的列），
--     所以本地行插进来的位置 = 它 id 的数值位置。`post-write.js` / `content-write.js` 的本地 id 是
--     「毫秒 ×1000 + 三位随机数」（16 位十进制），永远大于上游 bigserial 的量级、且随时间递增 ——
--     于是本地行排在最前（最新），同一毫秒内由后三位随机数定序，整体仍是「时间倒序 + id 倒序」。
--   * snapshot_generation：投影专用列，本地行给固定值 'local'。读侧不拿它做校验（它只出现在
--     `snapshot_metadata.generation` 那条清单查询里，不在数据查询里），所以不会因此 fail-closed。
--   * 计数列（votes / comments / likes / agrees / disagrees）：投影里是上游算好的聚合，本地行的基线是
--     0（上游根本没有这一行），所以从本地表现算：方案票在 `plan_votes`、方案评论在 `comments`、
--     楼内回帖在 `post_comments`、包新增票在 `package_addition_votes`。`likes` 恒 0：本地没有
--     `post_likes` 的对应表（点赞还没搬过来），不是漏算。
--
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW。「重复 apply 等于最新定义」，改视图不用人工 drop。
-- 不碰任何 `*_snapshot`、不碰 `write_throttle`、不改 0007–0014。

-- ---------------------------------------------------------------- 方案（plans_visible）
-- 列序照 0002 的 `plans_snapshot`：id, source_id_order, title, note, brand, model, codename, rom,
-- rom_version, rom_build, sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at,
-- is_test, votes, comments, snapshot_generation。
-- 本地表没有 `owner_name`（上游是从 `private.social_name(owner)` 取的显示名）；`reporter` 不能顶上：
-- 那是提交时的一段说明文字，不是人名。这里读 `identity_principal.display_name`（0005 明确只放
-- 「可公开的字段」），等价于上游那次 social_name。
DROP VIEW IF EXISTS plans_visible;

CREATE VIEW plans_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  title AS title,
  note AS note,
  brand AS brand,
  model AS model,
  codename AS codename,
  rom AS rom,
  rom_version AS rom_version,
  rom_build AS rom_build,
  sdk AS sdk,
  market_name AS market_name,
  packages_json AS packages_json,
  owner AS owner,
  owner_name AS owner_name,
  created_at AS created_at,
  rebooted_at AS rebooted_at,
  is_test AS is_test,
  votes AS votes,
  comments AS comments,
  snapshot_generation AS snapshot_generation
FROM plans_snapshot
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  p.title AS title,
  p.note AS note,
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
FROM plans p;

-- ---------------------------------------------------------------- 包新增（package_additions_visible）
-- 列序照 0006 的 `package_additions_snapshot`：id, source_id_order, pkg, name, removal, notes, author,
-- author_id, applied, published, applied_at, published_at, agrees, disagrees, created_at, updated_at,
-- snapshot_generation。
-- `device` 不投影（0006 明写它不进 D1 的公开面）；`agrees` / `disagrees` 从 `package_addition_votes`
-- 现算，与 `content-write.js` 回给客户端的那两个数同一口径。
-- 去重：`pkg` 两边都唯一，同一条上报可能「先本地提交、后来上游也收录了」，那样 union 会出两张卡。
-- 上游那行是权威（本地行只是记账），所以上游有同 pkg 时本地行不再出。
DROP VIEW IF EXISTS package_additions_visible;

CREATE VIEW package_additions_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  pkg AS pkg,
  name AS name,
  removal AS removal,
  notes AS notes,
  author AS author,
  author_id AS author_id,
  applied AS applied,
  published AS published,
  applied_at AS applied_at,
  published_at AS published_at,
  agrees AS agrees,
  disagrees AS disagrees,
  created_at AS created_at,
  updated_at AS updated_at,
  snapshot_generation AS snapshot_generation
FROM package_additions_snapshot
UNION ALL
SELECT
  a.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(a.id)) || a.id AS source_id_order,
  a.pkg AS pkg,
  a.name AS name,
  a.removal AS removal,
  a.notes AS notes,
  a.author AS author,
  a.author_id AS author_id,
  a.applied AS applied,
  a.published AS published,
  a.applied_at AS applied_at,
  a.published_at AS published_at,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 0) AS disagrees,
  a.created_at AS created_at,
  a.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM package_additions a
WHERE NOT EXISTS (SELECT 1 FROM package_additions_snapshot s WHERE s.pkg = a.pkg);

-- ---------------------------------------------------------------- 帖子（posts_visible）
-- 列序照 0006 的 `posts_snapshot`：id, source_id_order, title, body, author, author_id, pinned, locked,
-- category, tags_json, created_at, updated_at, comments, likes, snapshot_generation。
-- `excerpt` 不在这里：它由读侧的 `substr(body,1,200) AS excerpt` 现算，视图只管给出 `body`。
-- `comments` 是本机回帖数（本地帖子在上游不存在，基线为 0）；`likes` 恒 0（本地没有 post_likes 表）。
DROP VIEW IF EXISTS posts_visible;

CREATE VIEW posts_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  title AS title,
  body AS body,
  author AS author,
  author_id AS author_id,
  pinned AS pinned,
  locked AS locked,
  category AS category,
  tags_json AS tags_json,
  created_at AS created_at,
  updated_at AS updated_at,
  comments AS comments,
  likes AS likes,
  snapshot_generation AS snapshot_generation
FROM posts_snapshot
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  p.title AS title,
  p.body AS body,
  p.author AS author,
  p.author_id AS author_id,
  p.pinned AS pinned,
  p.locked AS locked,
  p.category AS category,
  p.tags_json AS tags_json,
  p.created_at AS created_at,
  p.updated_at AS updated_at,
  (SELECT count(*) FROM post_comments c WHERE c.post_id = p.id) AS comments,
  0 AS likes,
  'local' AS snapshot_generation
FROM community_posts p;

-- ---------------------------------------------------------------- 回帖（post_comments_visible）
-- 列序照 0006 的 `post_comments_snapshot`：id, source_id_order, post_id, body, author, author_id,
-- reply_to_id, reply_to_author, created_at, snapshot_generation。
-- `reply_to_id` 顶楼仍是 NULL（不是 0）：读侧按 null 才认「答的是帖子本身」。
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
FROM post_comments_snapshot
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
FROM post_comments c;

-- ---------------------------------------------------------------- 顶一下（post_boosts_visible）
-- 列序照 0006 的 `post_boosts_snapshot`：id, source_id_order, post_id, body, author, author_id,
-- created_at, snapshot_generation。
DROP VIEW IF EXISTS post_boosts_visible;

CREATE VIEW post_boosts_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  post_id AS post_id,
  body AS body,
  author AS author,
  author_id AS author_id,
  created_at AS created_at,
  snapshot_generation AS snapshot_generation
FROM post_boosts_snapshot
UNION ALL
SELECT
  b.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(b.id)) || b.id AS source_id_order,
  b.post_id AS post_id,
  b.body AS body,
  b.author AS author,
  b.author_id AS author_id,
  b.created_at AS created_at,
  'local' AS snapshot_generation
FROM post_boosts b;

-- ---------------------------------------------------------------- 赞助墙（sponsor_entries_visible）
-- 列序照 0006 的 `sponsor_entries_snapshot`：id, source_id_order, owner, name, amount_yuan,
-- amount_exact, token_count, kind, anonymous, created_at, snapshot_generation。
-- 三处口径必须与投影一致，否则同一个人两边看到两个名字 / 两个金额：
--   * 匿名行的 `name` 在投影里已经是空串（上游 RPC 抹掉的），本地存的是原文，这里同样抹成 ''；
--   * `amount_yuan` 是向下取整的整数、`amount_exact` 是小数（本地列本身就是两位小数，两处取同一列，
--     一个 CAST 成整数）；
--   * `hidden = 1`（自己撤掉）的行不出现在投影里，本地行同样滤掉。`note` / `source` 不投影。
DROP VIEW IF EXISTS sponsor_entries_visible;

CREATE VIEW sponsor_entries_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  owner AS owner,
  name AS name,
  amount_yuan AS amount_yuan,
  amount_exact AS amount_exact,
  token_count AS token_count,
  kind AS kind,
  anonymous AS anonymous,
  created_at AS created_at,
  snapshot_generation AS snapshot_generation
FROM sponsor_entries_snapshot
UNION ALL
SELECT
  w.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(w.id)) || w.id AS source_id_order,
  w.owner AS owner,
  CASE WHEN w.anonymous = 1 THEN '' ELSE w.name END AS name,
  CAST(w.amount_yuan AS INTEGER) AS amount_yuan,
  w.amount_yuan AS amount_exact,
  w.token_count AS token_count,
  w.kind AS kind,
  w.anonymous AS anonymous,
  w.created_at AS created_at,
  'local' AS snapshot_generation
FROM sponsor_entries w
WHERE w.hidden = 0;
