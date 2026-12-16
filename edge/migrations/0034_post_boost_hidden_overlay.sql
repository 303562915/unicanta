-- 历史的「顶一下」也能撤（0034）。
--
-- 为什么：`post_boost_delete` 在边缘只删得掉本机行（`post_boosts`），Supabase 时代顶的那一条落在
-- `post_boosts_snapshot` 里 —— 投影表是整表覆盖的，删不掉也改不了。想借 0025 的墓碑也不行：
-- `content_deletions.kind` 的 CHECK 白名单只有 post / post_comment / plan，没有 post_boost 一档，
-- 而 SQLite 改不了既有表的 CHECK。于是那条历史 boost 以前只能回 `not_found`，界面上就是
-- 「这条 boost 是历史投影，撤不了」。
--
-- 做法照 0031 的赞助墙摘除 / 0032 的影子评论删除：投影表一个字节不动，另起一张 overlay 表只记
-- 「谁把哪一条按住了」，视图里 `WHERE NOT EXISTS` 叠上去。`content_deletions` 的 CHECK 一个字不动。
--
-- 表里没有正文、没有署名、没有凭据，只有 `source_system` / `source_id` / `owner_id` / 时间四列。
-- `source_system` 与 0031 / 0032 同一套取值：今天只有 'supabase' 这一支（本机行是硬删，不需要
-- overlay）。写侧常量在 `post-write.js` 的 `BOOST_OVERLAY_INSERT_SQL`。
--
-- 幂等：`CREATE TABLE IF NOT EXISTS` + `CREATE INDEX IF NOT EXISTS` + `DROP VIEW IF EXISTS` +
-- `CREATE VIEW`，整份重放两遍不炸。不碰 `post_boosts_snapshot`、不碰 `post_boosts`、不改 0011 / 0015。

CREATE TABLE IF NOT EXISTS post_boost_hidden_overlay (
  source_system TEXT NOT NULL CHECK (source_system IN ('supabase')),
  -- 与 0006 的 `post_boosts_snapshot.id` 同一口径（十进制 TEXT，不补零、首字符不为 0）。
  source_id TEXT NOT NULL
    CHECK (length(source_id) BETWEEN 1 AND 20 AND source_id NOT GLOB '*[^0-9]*'
      AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  -- 按住这一条的身份（0005/0008 的 `identity_principal.user_id` 那一套十进制 id）。
  owner_id TEXT NOT NULL CHECK (length(owner_id) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 一条只留一行：撤两次是幂等的（写侧 `ON CONFLICT … DO NOTHING`）。
  PRIMARY KEY (source_system, source_id)
) STRICT;

CREATE INDEX IF NOT EXISTS post_boost_hidden_overlay_owner_idx
  ON post_boost_hidden_overlay (owner_id);

-- ---------------------------------------------------------------- 视图重定义
--
-- 列名与列序**逐字照 0015**（id, source_id_order, post_id, body, author, author_id, created_at,
-- snapshot_generation）：`snapshot-read.js` 的 `postBoosts` 路由按位置读这张视图，客户端
-- `decodePostBoostSnapshotPage` 再按名字取。`CREATE VIEW` 改列序不会报错，只会让 boost 的正文与
-- 作者错位 —— 那是最难在测试里看出来的一类事故。
-- 相对 0015 只多一条谓词：投影那一支加了「overlay 里没有这一条」。本机那一支一个字不动
-- （本机行是硬删，不需要 overlay）。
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
WHERE NOT EXISTS (
  SELECT 1 FROM post_boost_hidden_overlay o
   WHERE o.source_system = 'supabase' AND o.source_id = post_boosts_snapshot.id
)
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
