-- 0059：个人主页的 ANDROID_ID / 设备键前 16 位。
--
-- 旧 `public.user_profile` 公开返回 `android_id`（`private.identity_android`）与
-- `device_key`（`public.canta_device_keys.device_key` 前 16 位）。边缘迁移时把这两个键
-- 一起省略了，客户端 `UserProfileScreen` 于是只能画“未知”。产品重新确认主页要显示这两格，
-- 这里单独建一张公开投影表，只存旧接口本来就公开给所有人的那两段值：
--   * `android_id`：登录上报的 ANDROID_ID，最长 64（旧 identity_bind 同口径）；
--   * `device_key_short`：设备键哈希的前 16 位，用于老客户端没有 ANDROID_ID 时兜底；
--     完整 device_key 仍不落 D1，只留 0005 的 HMAC 指纹。
-- 不在 `identity_device_meta` 上 ALTER：SQLite 没有 ADD COLUMN IF NOT EXISTS，CI 会重放
-- 整个迁移目录，ALTER 第二次就失败；另起表可保持幂等（与 0017 / 0024 / 0045 同一取舍）。
-- 读侧只在 `/api/v1/user-profile` 里读取；其它接口不回这两列。

CREATE TABLE IF NOT EXISTS identity_public_device (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  android_id TEXT NOT NULL DEFAULT '' CHECK (length(android_id) <= 64),
  device_key_short TEXT NOT NULL DEFAULT '' CHECK (length(device_key_short) <= 16),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;
