-- 0045：用户主页的设备 / 属地元数据（Supabase `canta_users` 的只读投影）。
--
-- 为什么不加到 `identity_profile`：那张表是 STRICT + 既有 CHECK，SQLite 没有
-- `ADD COLUMN IF NOT EXISTS`，给移动端读的 profile 主表加列会让迁移重放和线上既有表都变复杂；
-- 设备 / 属地是会随上报变化的元数据，另起一张表最省事（与 0017 / 0024 同一个取舍）。
--
-- 字段口径来自最新一版 `public.user_profile`（20261209140000_profile_identity_flags.sql）：
--   * `rom` / `rom_version` / `rom_build` / `ip_region` 来自 `canta_users` 同名列；
--   * `market_name` 在原 RPC 里不是 `canta_users` 的列，而是
--     `private.social_market_name(model)` 现算的（plan_catalog_cache → device_names → plans）；
--     这里存回填时算好的快照，空串就保持空串。
--
-- 隐私：这张表只放公开可展示的设备信息（与旧 `user_profile` 公开字段同口径），
-- **不放** `android_id` / `device_key` / token / 指纹 —— 那些仍由身份表管，读侧永不下发。
--
-- 全 `IF NOT EXISTS`：CI 会把 migrations 目录整个跑两遍验幂等。
-- 时间列统一用 0007 那套 27 位微秒 UTC 形式（写侧 `canonicalUtc()`）。

CREATE TABLE IF NOT EXISTS identity_device_meta (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 80),
  rom_version INTEGER NOT NULL DEFAULT 0 CHECK (rom_version >= 0),
  rom_build TEXT NOT NULL DEFAULT '' CHECK (length(rom_build) <= 60),
  ip_region TEXT NOT NULL DEFAULT '' CHECK (length(ip_region) <= 60),
  market_name TEXT NOT NULL DEFAULT '' CHECK (length(market_name) <= 80),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;
