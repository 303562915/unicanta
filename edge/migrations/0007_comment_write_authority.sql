-- 评论写侧权威表（0007）。
--
-- 从这一版起 D1 是评论的权威写入点：`comments` 存正文，`comment_local_writes` 记「这一行是本地写的」，
-- `comment-sync.js` 见到它就跳过 Supabase 的回灌。`write_throttle` 是限速计数，口径照 Supabase 的
-- `private.write_rate` + `private.throttle_write`。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。
--
-- 注意：`comments` 在线上还不存在，所以这里没有 `ALTER TABLE`。如果哪次手工建过一张不完整的同名表，
-- 本文件对它是**空操作**，缺的列必须手工 `ALTER TABLE ... ADD COLUMN`（SQLite 没有 ADD COLUMN IF NOT EXISTS）。

-- 评论正文。列与 Supabase 的 public.community_comments 对齐（kind/target/parent/author/device/system/body），
-- 只多了 `origin` 用来区分本地写与将来的回填导入。id 用 TEXT 存十进制：bigint 过 JS 会丢精度。
CREATE TABLE IF NOT EXISTS comments (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  kind TEXT NOT NULL DEFAULT 'plan' CHECK (kind IN ('plan', 'app', 'recommend', 'airport')),
  -- 与 comment-read.js 的 MAX_TARGET_LENGTH、Supabase 的 left(p_target, 200) 同一个口径。
  target TEXT NOT NULL CHECK (length(target) BETWEEN 1 AND 200),
  parent_id TEXT
    CHECK (parent_id IS NULL OR (length(parent_id) BETWEEN 1 AND 20 AND parent_id NOT GLOB '*[^0-9]*')),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) BETWEEN 1 AND 60),
  device_model TEXT NOT NULL DEFAULT '' CHECK (length(device_model) <= 80),
  system_name TEXT NOT NULL DEFAULT '' CHECK (length(system_name) <= 60),
  -- 边缘的第一道正文上限，与 comment-write.js 的 MAX_BODY_LENGTH 必须同时改。
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  deleted_at TEXT CHECK (deleted_at IS NULL OR (length(deleted_at) = 27 AND substr(deleted_at, 20, 1) = '.'
    AND substr(deleted_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(deleted_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  origin TEXT NOT NULL DEFAULT 'supabase' CHECK (origin IN ('supabase', 'local'))
) STRICT;

-- 线程页：按 (kind, target) 取一页，倒序 + 墓碑过滤；ORDER BY 与索引列顺序一致，D1 才不用排序。
CREATE INDEX IF NOT EXISTS comments_thread_idx
  ON comments(kind, target, created_at DESC, id DESC) WHERE deleted_at IS NULL;
-- 「我的评论」与删除鉴权都按作者查。
CREATE INDEX IF NOT EXISTS comments_author_idx
  ON comments(author_id, created_at DESC);
CREATE INDEX IF NOT EXISTS comments_parent_idx
  ON comments(parent_id) WHERE parent_id IS NOT NULL;

-- 点赞：主键就是幂等点，第二次点赞 changes=0，计数不会翻倍。
CREATE TABLE IF NOT EXISTS comment_likes (
  comment_id TEXT NOT NULL,
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (comment_id, voter)
) STRICT;

-- 限速计数：固定窗口，一个 (bucket, key) 只留一行，跨窗口由 UPSERT 把 count 重置成 1。
-- window_start 是 60 秒对齐的 epoch 秒，retryAfter 由它算出来。
CREATE TABLE IF NOT EXISTS write_throttle (
  bucket TEXT NOT NULL,
  key TEXT NOT NULL,
  window_start INTEGER NOT NULL,
  count INTEGER NOT NULL DEFAULT 0 CHECK (count >= 0),
  PRIMARY KEY (bucket, key)
) STRICT;

-- 本地权威登记：comment-sync.js 见到这里的 id 就不再用 Supabase 的值覆盖 D1。
-- 只记 insert / delete —— 点赞改的是 comment_likes，不该让整条评论被同步跳过。
-- 一个 id 只留一行：主键是 id，删除时 UPSERT 把 op 改成 'delete'，不追加第二行。
CREATE TABLE IF NOT EXISTS comment_local_writes (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  app TEXT NOT NULL DEFAULT '',
  op TEXT NOT NULL CHECK (op IN ('insert', 'delete')),
  principal TEXT NOT NULL DEFAULT '',
  at INTEGER NOT NULL
) STRICT;

-- 这张表会被 comment-sync.js 的每个 cron（每 2 分钟）按 id 批量查一次。
CREATE INDEX IF NOT EXISTS comment_local_writes_at_idx ON comment_local_writes(at);
