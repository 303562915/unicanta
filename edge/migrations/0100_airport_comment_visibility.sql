-- 机场评论审核：管理员可以把一条机场评论设为「仅作者可见」。
--
-- 做法与 comment_hidden_overlay 同路：投影表一个字节不动，另起 overlay，读侧在查询时叠过滤。
-- 只影响机场评论（kind = 'airport'）；评论作者凭请求头里的身份仍能看到自己的那一条，
-- 其他用户、匿名访问和列表计数都看不到。
--
-- 幂等：CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS，整份重放不炸。

CREATE TABLE IF NOT EXISTS airport_comment_hidden_overlay (
  source_system TEXT NOT NULL CHECK (source_system IN ('supabase', 'edge')),
  source_id TEXT NOT NULL
    CHECK (length(source_id) > 0 AND source_id NOT GLOB '*[^0-9]*' AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  owner_id TEXT NOT NULL CHECK (length(owner_id) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (source_system, source_id)
) STRICT;

CREATE INDEX IF NOT EXISTS airport_comment_hidden_overlay_owner_idx
  ON airport_comment_hidden_overlay (owner_id);
