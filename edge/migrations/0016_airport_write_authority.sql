-- 机场域的写侧权威表（0016）。
--
-- 背景与 0007 / 0010 / 0011 / 0013 / 0014 完全一样：Supabase 数据面整体 402（`exceed_egress_quota`），
-- `airport_add` / `airport_vote` / `airport_rate` / `airport_subscription` / `crowd_airport_add` /
-- `crowd_airport_pledge` / `airport_comment_add` 都写不进去，客户端点了没反应。做法照那五份：
-- D1 变成权威写入点，`airport-write.js` 先写这里，读侧照旧吃已有投影（见文件末尾两个并集视图）。
--
-- 五张表各管一件事（都对应 Supabase 的同名表，列也照它）：
--   airport_entries          —— 本机分享的机场（对应 public.airport_entries；投影在 0002 的
--                               `airport_entries_snapshot`）
--   airport_votes            —— 认同 / 不认同票：主键 (机场, 身份)，同边重复不重复计、反向原地切换
--   airport_ratings          —— 1–5 星：主键同上，重复打分就是改分
--   crowd_airports           —— 本机发起的众筹（对应 public.crowd_airports）
--   crowd_airport_pledges    —— 认筹：主键 (团, 身份)，重复点是一次
--
-- 机场评论**不建新表**：评论统一落在 0007 的 `comments`（它的 kind 白名单本来就含 'airport'），
-- 于是 `comments_visible` / `comments_for` 那条读链路不用改一个字就能看到机场评论。
--
-- 为什么档案本体要落本地：`airport_entries_snapshot` / `crowd_airports_snapshot` 是公开投影，
-- `snapshot-refresh` 会整表覆盖，写进去的值下一轮就没了；而且投影里没有 `subscribe_url`
-- （0004 明确它不进 D1 的公开面），只有写侧自己记账才留得住。
--
-- 全部 IF NOT EXISTS / DROP VIEW IF EXISTS + CREATE VIEW：CI 会把 migrations 目录 apply 两遍验幂等。
-- **不碰 `write_throttle`**（0007 已建，各条限速桶共用那张表），也**不改任何 `*_snapshot`**。
--
-- 时间列的 CHECK 与 0007/0010/0013/0014 同一口径：UTC 六位微秒定长字符串
-- （`2026-12-16T00:00:00.000000Z`），这样 `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 机场条目
-- 列照 public.airport_entries，只有三处刻意的不同：
--   * `id` 是 TEXT（bigint 过 JS 会丢精度，与 plans/community_posts 一致）；
--   * `detail_*` 六列合成一列 `detail_json`：本地写路径（分享表单）不填详情，而读侧要的是一格 JSON，
--     存 JSON 就不必在这里用 json_object() 现拼；
--   * `approved` 由本机的 `airport_settle` 口径（45 票 + 80%）在写侧置位。
CREATE TABLE IF NOT EXISTS airport_entries (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  -- 与 Supabase 的 left(btrim(p_name), 60) 同口径。
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
  -- 20261211120000 之后的白名单：VPN 那一档已取消。
  kind TEXT NOT NULL DEFAULT 'airport' CHECK (kind IN ('airport', 'self', 'residential')),
  url TEXT NOT NULL DEFAULT '' CHECK (length(url) <= 400),
  -- 订阅 / 节点链接。**不进投影**，只由 `airport_subscription` 按身份现发。
  subscribe_url TEXT NOT NULL DEFAULT '' CHECK (length(subscribe_url) <= 600),
  summary TEXT NOT NULL DEFAULT '' CHECK (length(summary) <= 400),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  approved INTEGER NOT NULL DEFAULT 0 CHECK (approved IN (0, 1)),
  -- 读侧 `detail_json` 那一格；本地分享表单没有这些栏位，所以默认空对象，卡片照样画得出来。
  detail_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(detail_json)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 同一个身份、同一个名字再提交一次是「改」：`airport_add` 就是按 (author_id, lower(name)) 先查后写。
CREATE INDEX IF NOT EXISTS airport_entries_author_name_idx
  ON airport_entries(author_id, name);

-- ---------------------------------------------------------------- 票与星
-- 主键就是幂等的全部（与 Supabase 的 primary key (entry_id, voter) 一致）：同边重复 changes=0，
-- 反向则原地改这一行，票数不会翻倍。
CREATE TABLE IF NOT EXISTS airport_votes (
  entry_id TEXT NOT NULL CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (entry_id, voter)
) STRICT;

-- 星只在 1–5 之间；原函数把界外的值夹到边上，所以在写侧就夹完再落库。
CREATE TABLE IF NOT EXISTS airport_ratings (
  entry_id TEXT NOT NULL CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  stars INTEGER NOT NULL CHECK (stars BETWEEN 1 AND 5),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (entry_id, voter)
) STRICT;

-- ---------------------------------------------------------------- 众筹
-- 列照 public.crowd_airports + 20261130140000 的四列（period / total_price / details / group_id）。
-- `group_id` 恒为 NULL：合买群是 `conversations` / `conversation_members`，那一域还没搬到 D1。
-- 留这一列是为了将来接上时列形状不用改。
CREATE TABLE IF NOT EXISTS crowd_airports (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 80),
  url TEXT NOT NULL DEFAULT '' CHECK (length(url) <= 400),
  share TEXT NOT NULL DEFAULT '' CHECK (length(share) <= 80),
  summary TEXT NOT NULL DEFAULT '' CHECK (length(summary) <= 600),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  target INTEGER NOT NULL DEFAULT 10 CHECK (target BETWEEN 1 AND 999),
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'funded', 'closed')),
  period TEXT NOT NULL DEFAULT '' CHECK (period IN ('', 'month', 'quarter', 'half', 'year', 'once')),
  -- 整单总价：可空 —— 有人只贴人均（`share`）。
  total_price REAL CHECK (total_price IS NULL OR total_price >= 0),
  details TEXT NOT NULL DEFAULT '' CHECK (length(details) <= 2000),
  group_id TEXT,
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 同一发起人 + 同一名字是「改那一团」（`crowd_airport_add` 的先查后写）。
CREATE INDEX IF NOT EXISTS crowd_airports_author_name_idx
  ON crowd_airports(author_id, name);

CREATE TABLE IF NOT EXISTS crowd_airport_pledges (
  crowd_id TEXT NOT NULL CHECK (length(crowd_id) BETWEEN 1 AND 20 AND crowd_id NOT GLOB '*[^0-9]*'),
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (crowd_id, owner)
) STRICT;

-- 「我认过哪些团」按身份查（客户端靠 `pledged` 决定还给不给认筹按钮）。
CREATE INDEX IF NOT EXISTS crowd_airport_pledges_owner_idx
  ON crowd_airport_pledges(owner, created_at DESC);

-- ---------------------------------------------------------------- 读回并集
-- 形状照 0015：投影行 + 本机直写的行，同一组列、同一个 `source_id_order` 键，读侧的 SELECT /
-- WHERE / ORDER BY 一个字不用改（`snapshot-read.js` 只要给这两条路由补上 `view:` 字段）。
--
-- 三处口径必须与投影一致，否则同一条机场两边看到两个数：
--   * 票数 / 星数：投影那份是上游算好的基线，本机新写的票在 `airport_votes` / `airport_ratings`。
--     两段都加（不只是本机行）—— 否则给 72 条老条目投的票在列表里永远不显示。**这依赖「本机
--     写的票不会回流 Supabase」这个现状**：`airport_vote` 在那边还是 402，上游永远看不到这些行。
--     将来真做回灌时，这里要改成「基线已含本地票就不要再加」。
--   * 平均分是加权合并，不是相加：`(基线均分 × 基线人数 + 本机星数和) / 总人数`，乘 1.0 是为了
--     不落进 SQLite 的整数除法。
--   * 同一身份既在上游打过星、又在本机打过星时会被算两个人。上游没有投票人列，D1 这一层分不出来；
--     Supabase 恢复后由回灌消掉。
--
-- 去重：本机行可能「认领」一条投影行的 id（同名同作者再提交 = 改那一条），此时两段都出会看到两条。
-- 所以投影那一段滤掉「本机已有同 id 行」的那些，字段以本机那行为准，基线仍取投影（见 LEFT JOIN）。
DROP VIEW IF EXISTS airport_entries_visible;

CREATE VIEW airport_entries_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.kind AS kind,
  s.author AS author,
  s.author_id AS author_id,
  s.created_at AS created_at,
  s.approved AS approved,
  s.agrees + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 0) AS disagrees,
  CASE WHEN s.rating_count + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id) = 0 THEN 0
       ELSE round((s.stars * s.rating_count
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = s.id), 0))
                  * 1.0 / (s.rating_count + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)), 2)
  END AS stars,
  s.rating_count + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id) AS rating_count,
  s.detail_json AS detail_json,
  s.snapshot_generation AS snapshot_generation,
  s.has_subscription AS has_subscription
FROM airport_entries_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = s.id)
UNION ALL
SELECT
  e.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(e.id)) || e.id AS source_id_order,
  e.name AS name,
  e.url AS url,
  e.summary AS summary,
  e.kind AS kind,
  e.author AS author,
  e.author_id AS author_id,
  e.created_at AS created_at,
  coalesce(s.approved, e.approved) AS approved,
  coalesce(s.agrees, 0) + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 1) AS agrees,
  coalesce(s.disagrees, 0) + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 0) AS disagrees,
  CASE WHEN coalesce(s.rating_count, 0) + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id) = 0 THEN 0
       ELSE round((coalesce(s.stars, 0) * coalesce(s.rating_count, 0)
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = e.id), 0))
                  * 1.0 / (coalesce(s.rating_count, 0) + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)), 2)
  END AS stars,
  coalesce(s.rating_count, 0) + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id) AS rating_count,
  e.detail_json AS detail_json,
  'local' AS snapshot_generation,
  CASE WHEN trim(e.subscribe_url) <> '' THEN 1 ELSE 0 END AS has_subscription
FROM airport_entries e
LEFT JOIN airport_entries_snapshot s ON s.id = e.id;

-- 列序照 0002 的 `crowd_airports_snapshot`：id, source_id_order, name, url, summary, share, author,
-- author_id, target, status, created_at, updated_at, period, total_price, details, group_id, joined,
-- snapshot_generation。
-- `joined` 同样是「投影基线 + 本机认筹」；状态在投影那边是快照值，本机认筹把它推过线时现算成
-- `funded`（本机写不动投影表，只能在这一层表达）。
DROP VIEW IF EXISTS crowd_airports_visible;

CREATE VIEW crowd_airports_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.share AS share,
  s.author AS author,
  s.author_id AS author_id,
  s.target AS target,
  CASE WHEN s.status = 'open'
        AND s."joined" + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id) >= s.target
       THEN 'funded' ELSE s.status END AS status,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.period AS period,
  s.total_price AS total_price,
  s.details AS details,
  s.group_id AS group_id,
  s."joined" + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = s.id) AS joined,
  s.snapshot_generation AS snapshot_generation
FROM crowd_airports_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM crowd_airports c WHERE c.id = s.id)
UNION ALL
SELECT
  c.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
  c.name AS name,
  c.url AS url,
  c.summary AS summary,
  c.share AS share,
  c.author AS author,
  c.author_id AS author_id,
  c.target AS target,
  -- 本机已经判定过的状态（funded / closed）优先；还是 open 时才看投影，并把本地认筹数算进门槛。
  CASE WHEN c.status <> 'open' THEN c.status
       WHEN coalesce(s.status, 'open') <> 'open' THEN s.status
       WHEN coalesce(s."joined", 0) + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id) >= c.target
       THEN 'funded'
       ELSE 'open' END AS status,
  c.created_at AS created_at,
  c.updated_at AS updated_at,
  -- 留空的栏位（period / details / total_price）沿用投影那一条：改一句话不该把价目擦掉。
  CASE WHEN c.period <> '' THEN c.period ELSE coalesce(s.period, '') END AS period,
  coalesce(c.total_price, s.total_price) AS total_price,
  CASE WHEN c.details <> '' THEN c.details ELSE coalesce(s.details, '') END AS details,
  coalesce(c.group_id, s.group_id) AS group_id,
  coalesce(s."joined", 0) + (SELECT count(*) FROM crowd_airport_pledges p WHERE p.crowd_id = c.id) AS joined,
  'local' AS snapshot_generation
FROM crowd_airports c
LEFT JOIN crowd_airports_snapshot s ON s.id = c.id;
