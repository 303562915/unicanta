-- 影子评论也能删（0032）。
--
-- 为什么：`comments_visible` 的两支来自两张表 —— 老评论是 `community_comments_shadow`（Supabase
-- 同步来的影子行），新评论是 `comments`（CF 直写）。边缘的 `DELETE /api/v1/comments` 只认后一张，
-- 影子行不在那里，于是答 404；客户端只好回退 Supabase，而 Supabase 数据面现在整体 402 ——
-- 净效果是「自己几天前发的评论，永远删不掉」，而界面只说删除失败，不说为什么。
--
-- 做法照 0031 的赞助墙摘除：投影表一个字节不动（它是整表覆盖的，往里加列下一轮导入就被抹平），
-- 另起一张 overlay 表只记「谁把哪一条按住了」，视图里 `WHERE NOT EXISTS` 叠上去。
--
-- 表里没有正文、没有凭据，只有 `source_system` / `source_id` / `owner_id` / 时间四列。
-- 写侧常量在 `comment-write.js` 的 `COMMENT_HIDE_OVERLAY_SQL`。
--
-- 幂等：`CREATE TABLE IF NOT EXISTS` + `CREATE INDEX IF NOT EXISTS` + `DROP VIEW IF EXISTS` +
-- `CREATE VIEW`，整份重放两遍不炸。不碰 `community_comments_shadow`、不碰 `comments`。

CREATE TABLE IF NOT EXISTS comment_hidden_overlay (
  source_system TEXT NOT NULL CHECK (source_system = 'supabase'),
  -- 与 0001 / 0022 的 `community_comments_shadow.source_id` 同一口径（十进制 TEXT，不补零）。
  source_id TEXT NOT NULL
    CHECK (length(source_id) > 0 AND source_id NOT GLOB '*[^0-9]*' AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  -- 按住这一条的身份；与 `comments.author_id` 同一套十进制 id。
  owner_id TEXT NOT NULL CHECK (length(owner_id) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 一条只留一行：删两次是幂等的（写侧 `INSERT OR IGNORE`）。
  PRIMARY KEY (source_system, source_id)
) STRICT;

CREATE INDEX IF NOT EXISTS comment_hidden_overlay_owner_idx
  ON comment_hidden_overlay (owner_id);

-- ---------------------------------------------------------------- 视图重定义
--
-- 列名与列序**逐字照 0022**（source_system, source_id, source_id_order, parent_source_id, kind,
-- target, author, device_model, system_name, body, created_at, created_at_order, deleted_at）：
-- `comment-read.js` 按位置读这张视图，`CREATE VIEW` 改列序不会报错，只会让评论正文与作者错位。
-- 相对 0022 只多一条谓词：影子那一支加了「overlay 里没有这一条」。本机那一支一个字不动。
DROP VIEW IF EXISTS comments_visible;

CREATE VIEW comments_visible AS
SELECT
  source_system,
  source_id,
  source_id_order,
  parent_source_id,
  kind,
  target,
  author,
  device_model,
  system_name,
  body,
  created_at,
  created_at_order,
  deleted_at
FROM community_comments_shadow
WHERE source_system = 'supabase' AND deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM comment_hidden_overlay o
     WHERE o.source_system = 'supabase'
       AND o.source_id = community_comments_shadow.source_id
  )
UNION ALL
SELECT
  'edge' AS source_system,
  id AS source_id,
  substr(hex(zeroblob(64)), 1, 128 - length(id)) || id AS source_id_order,
  parent_id AS parent_source_id,
  kind AS kind,
  target AS target,
  author AS author,
  device_model AS device_model,
  system_name AS system_name,
  body AS body,
  created_at AS created_at,
  created_at AS created_at_order,
  NULL AS deleted_at
FROM comments
WHERE deleted_at IS NULL
  AND length(created_at) = 27
  AND substr(created_at, 5, 1) = '-'
  AND substr(created_at, 8, 1) = '-'
  AND substr(created_at, 11, 1) = 'T'
  AND substr(created_at, 14, 1) = ':'
  AND substr(created_at, 17, 1) = ':'
  AND substr(created_at, 20, 1) = '.'
  AND substr(created_at, 27, 1) = 'Z';
