-- 楼层 Boost 与主帖分表。旧客户端读 post_boosts_visible 时只会拿到主帖的气泡。
-- 楼层既可能来自 D1，也可能来自历史快照，不能只外键到 post_comments。
CREATE TABLE IF NOT EXISTS post_comment_boosts (
  id INTEGER PRIMARY KEY CHECK (id BETWEEN 1 AND 9007199254740991),
  post_id TEXT NOT NULL
    CHECK (length(post_id) BETWEEN 1 AND 20 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id, 1, 1) <> '0'),
  comment_id TEXT NOT NULL
    CHECK (length(comment_id) BETWEEN 1 AND 20 AND comment_id NOT GLOB '*[^0-9]*' AND substr(comment_id, 1, 1) <> '0'),
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 40),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  UNIQUE (comment_id, author_id)
) STRICT;

CREATE INDEX IF NOT EXISTS post_comment_boosts_page_idx ON post_comment_boosts(post_id, id DESC);

-- 只跟随本地硬删除。后台临时隐藏也写墓碑，读时按可见视图过滤，恢复时保留原气泡。
CREATE TRIGGER IF NOT EXISTS post_comment_boosts_remove_comment
AFTER DELETE ON post_comments
BEGIN
  DELETE FROM post_comment_boosts WHERE comment_id = OLD.id AND post_id = OLD.post_id;
END;

CREATE TRIGGER IF NOT EXISTS post_comment_boosts_remove_post
AFTER DELETE ON community_posts
BEGIN
  DELETE FROM post_comment_boosts WHERE post_id = OLD.id;
END;
