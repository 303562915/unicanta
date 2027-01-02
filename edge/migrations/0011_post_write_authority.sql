-- 帖子域写侧权威表（0011）。
--
-- 背景：Supabase 的数据面整体 402（`exceed_egress_quota`），`post_add` / `post_comment_add` /
-- `post_boost_add` / `sponsor_add` 一起写不进去 —— 论坛帖子、回帖、顶帖、赞助墙留言全部落不下来。
-- 做法与评论（0007）、投票（0010）完全一样：D1 变成权威写入点，`post-write.js` 先写这里，读侧照旧
-- 吃 0002/0006 的快照投影。
--
-- 表名与 Supabase 的 `public.community_posts` / `post_comments` / `post_boosts` / `sponsor_entries`
-- 逐字对齐（投影那三张带 `_snapshot` 后缀，不冲突），这样将来回灌时一眼能对上。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。不碰 `write_throttle`
-- （0007 已经建了，四个限速桶共用那张表）。
--
-- 时间列的 CHECK 与 0007/0010 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`），
-- `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 帖子
-- 列与 `public.community_posts` 对齐：标题、正文、署名、身份码、分类、标签、置顶、锁定。
-- 标签存 JSON 文本而不是另开一张表：读侧投影（`posts_snapshot.tags_json`）本来就是这么存的，
-- 一条帖子的标签最多 5 个，拆表只会多一次 join。
CREATE TABLE IF NOT EXISTS community_posts (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 120),
  -- 与 post-write.js 的 MAX_POST_BODY_LENGTH、Supabase 的 left(p_body, 8000) 同一个口径。
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 8000),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  category TEXT NOT NULL DEFAULT '' CHECK (length(category) <= 20),
  tags_json TEXT NOT NULL DEFAULT '[]' CHECK (json_valid(tags_json)),
  -- 置顶 / 锁定只有运维直接改库才会动，RPC 没有入口；本地行照旧存着，读侧才能照原样过滤。
  pinned INTEGER NOT NULL DEFAULT 0 CHECK (pinned IN (0, 1)),
  locked INTEGER NOT NULL DEFAULT 0 CHECK (locked IN (0, 1)),
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('supabase', 'local')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 列表顺序与 `community_posts_order_idx` 同一个：置顶在前，其余按时间倒序。
CREATE INDEX IF NOT EXISTS community_posts_order_idx
  ON community_posts(pinned DESC, created_at DESC, id DESC);
-- `post_add` 那条「同一身份 60 秒内只收一帖」的闸按作者查最近一条。
CREATE INDEX IF NOT EXISTS community_posts_author_idx
  ON community_posts(author_id, created_at DESC);

-- ---------------------------------------------------------------- 回帖
-- `reply_to_id` 可空：顶楼回答的是帖子本身，不是另一层楼。不加外键，理由同 Supabase 那边
-- （20261127200000_post_reply_to.sql）：引用关系不能拦住删帖。
CREATE TABLE IF NOT EXISTS post_comments (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  post_id TEXT NOT NULL
    CHECK (length(post_id) BETWEEN 1 AND 20 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id, 1, 1) <> '0'),
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  reply_to_id TEXT
    CHECK (reply_to_id IS NULL OR (length(reply_to_id) BETWEEN 1 AND 20 AND reply_to_id NOT GLOB '*[^0-9]*')),
  -- 被引用那一楼的署名，发出时抄一份：读的时候不必再 join，被引用楼层被删了也还在。
  reply_to_author TEXT NOT NULL DEFAULT '' CHECK (length(reply_to_author) <= 60),
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('supabase', 'local')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 一条帖子的回帖按时间正序读（`post_get` 是 `order by created_at asc, id asc limit 200`）。
CREATE INDEX IF NOT EXISTS post_comments_post_idx
  ON post_comments(post_id, created_at, id);
CREATE INDEX IF NOT EXISTS post_comments_reply_idx
  ON post_comments(reply_to_id) WHERE reply_to_id IS NOT NULL;

-- ---------------------------------------------------------------- 顶一下
-- 一条 (帖子, 身份) 一行：唯一索引就是幂等的全部，第二次发 changes=0（`post-write.js` 回 `already`）。
-- 正文 40 字上限与 0006 的 `post_boosts_snapshot.body` 同一口径。
CREATE TABLE IF NOT EXISTS post_boosts (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  post_id TEXT NOT NULL
    CHECK (length(post_id) BETWEEN 1 AND 20 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id, 1, 1) <> '0'),
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 40),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('supabase', 'local')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- `ON CONFLICT(post_id, author_id) DO NOTHING` 靠的就是这条唯一索引。
CREATE UNIQUE INDEX IF NOT EXISTS post_boosts_owner_idx
  ON post_boosts(post_id, author_id);
CREATE INDEX IF NOT EXISTS post_boosts_post_idx
  ON post_boosts(post_id, created_at DESC);

-- ---------------------------------------------------------------- 赞助墙留言
-- 列与 `public.sponsor_entries` 的公开面 + 写入口对齐：金额是小数（numeric(10,2) → REAL），
-- `token_count` 只在 `kind = 'ai'` 时有意义，`hidden` 是「自己撤掉」，撤回的行不进任何榜。
-- `source` 记这一行是怎么来的（Supabase 那边用它标补录/导入），本地写的一律 'edge'。
CREATE TABLE IF NOT EXISTS sponsor_entries (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  owner TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 60),
  name TEXT NOT NULL DEFAULT '' CHECK (length(name) <= 40),
  amount_yuan REAL NOT NULL DEFAULT 0 CHECK (amount_yuan >= 0),
  token_count INTEGER NOT NULL DEFAULT 0 CHECK (token_count >= 0),
  kind TEXT NOT NULL DEFAULT 'money' CHECK (kind IN ('money', 'ai', 'other')),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 200),
  anonymous INTEGER NOT NULL DEFAULT 0 CHECK (anonymous IN (0, 1)),
  hidden INTEGER NOT NULL DEFAULT 0 CHECK (hidden IN (0, 1)),
  source TEXT NOT NULL DEFAULT '' CHECK (length(source) <= 20),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 24 小时重复判定与「我的赞助」都按 (owner, created_at) 收窄。
CREATE INDEX IF NOT EXISTS sponsor_entries_owner_idx
  ON sponsor_entries(owner, created_at DESC);
