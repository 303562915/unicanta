-- 个人资料与关注（0024）：`profile_get` / `user_profile` / `profile_mark_avatar` / `profile_set_bio`
-- / `follow_set` / `followers_of` / `following_of` 的 D1 落点。
--
-- 为什么不给 `identity_principal` / `identity_profile` 加列：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，
-- 而 0004 已经用掉了那份「建表 / 加列」的一次性豁免，`edge/scripts/verify-writes-sqlite.mjs` 又会把
-- migrations 目录整个重放一遍 —— 加列会让重放炸。所以签名与头像标志另起一张表，关注另起一张表。
--
-- 头像不是地址：原文 `profile_mark_avatar` 只把 `canta_users.has_avatar` 置 true，图片本身在图床的
-- **固定对象名** `unicanta/头像/<身份号>.jpg`（`ImageBed.avatarId`，覆盖式写）。地址是「身份号 + 常量」
-- 算出来的，不是数据。所以这里只存一个布尔 + 最近一次标记时间，**没有列能放 URL、token 或指纹**。
--
-- 全 `IF NOT EXISTS` / 全 STRICT / 逐列 CHECK：CI 会把每份迁移重放第二遍验幂等。
-- 时间列统一用 0007 那套 27 位微秒定长形式（写侧 `canonicalUtc()`），文本序即时间序。

-- ---------------------------------------------------------------- 签名 + 头像标志

CREATE TABLE IF NOT EXISTS identity_profile_extra (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- 口径照原文 `profile_set_bio` 的 `left(btrim(coalesce(p_bio,'')), 200)`：上限 200 字，空串 = 清除。
  bio TEXT NOT NULL DEFAULT '' CHECK (length(bio) <= 200),
  -- 原文是 `canta_users.has_avatar boolean not null default false`；SQLite 没有布尔，用 0/1 + CHECK。
  has_avatar INTEGER NOT NULL DEFAULT 0 CHECK (has_avatar IN (0, 1)),
  -- 第一次/最近一次置 `has_avatar` 的时刻。原文只存布尔，这一列是本侧多记的「什么时候设的」，
  -- 给本人档案用；读侧缺它照旧能答，不参与任何判定。
  avatar_at TEXT CHECK (avatar_at IS NULL OR (
    length(avatar_at) = 27 AND substr(avatar_at, 20, 1) = '.' AND substr(avatar_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(avatar_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- ---------------------------------------------------------------- 关注（单向）

-- 原文 `public.follows(follower, followee, created_at)`，`unique (follower, followee)`。
-- **单向**：A 关注 B 不产生 B 关注 A 的行；「互相关注」是两行，`followers_of` / `following_of`
-- 靠 `exists(...)` 现算回关（`i_follow` / `follows_me`），原文就是这么算的。
--
-- 不许自己关注自己：原文是在 `follow_set` 里挡的（`actor = target` 直接回 following = false），
-- **表上没有 CHECK**。这里把同一件事再加一道表级 CHECK —— 函数那条分支照样先挡，CHECK 只保证
-- 就算以后有人在 SQL 里手写插入，也不会出现自关注的行把粉丝数算成 1。
CREATE TABLE IF NOT EXISTS identity_follow (
  follower TEXT NOT NULL
    CHECK (length(follower) BETWEEN 1 AND 20 AND follower NOT GLOB '*[^0-9]*'),
  followee TEXT NOT NULL
    CHECK (length(followee) BETWEEN 1 AND 20 AND followee NOT GLOB '*[^0-9]*'),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  PRIMARY KEY (follower, followee),
  CHECK (follower <> followee)
) STRICT;

-- 原文两条索引：`(followee, created_at desc)` 给粉丝页，`(follower, created_at desc)` 给关注页。
-- 主键 (follower, followee) 已经能回答「A 有没有关注 B」，但排序仍要回表，所以这两条照原文建。
CREATE INDEX IF NOT EXISTS identity_follow_followee_idx
  ON identity_follow(followee, created_at DESC);

CREATE INDEX IF NOT EXISTS identity_follow_follower_idx
  ON identity_follow(follower, created_at DESC);

-- 空表起步：没有关注关系，也没有人设过签名 —— 与原文对「新身份」的回答一致。
