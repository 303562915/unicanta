-- 按凭据指纹记的封禁（0021）。
--
-- 为什么需要它：Supabase 的 `private.canta_bans` 一行封一个目标，`token` / `device_key` / `user_id`
-- 至少一个非空。0005 的 `identity_ban` 只按 user_id 判，所以只填了 token 或 device_key 的那些封禁
-- 搬过来就完全失效：`/api/v1/ban-status` 答 `{banned:false}`；而被封的人换个 token 重装，
-- `identity_bind` 会给他一个全新身份，按 user_id 判就绕过去了。
--
-- 这张表就是那些行的边缘侧落点。**只存指纹**：HMAC-SHA-256(secret, "<kind>\x00<value>") 的 64 位
-- 小写十六进制，算法与长度口径与 `identity_credential_fingerprint` 完全一致（identity.js 的
-- `hmacFingerprint`）。明文 token / device_key 一个字节都不进来，所以这里没有、也不该有对应的列。
--
-- `kind` 是判读依据：`'token'` 对应 `canta_bans.token`，`'device'` 对应 `canta_bans.device_key`
-- （后者是手机上报的 deviceKey，不是 ANDROID_ID）。两种都在 bind / resolve 上判。
--
-- 故意没有 user_id 列：一行封禁完全可以不属于任何已导入的号（销号后封设备），追着它去补 user_id
-- 反而会让「换个 token 就绕过去」重新成立。
--
-- 只按主键等值查（`WHERE fingerprint = ?`），所以不另建索引：两个判读点各查一次，主键就是索引。
--
-- 时间列与 0005 同一口径：24 位 UTC 毫秒（`Date.now()` -> `toISOString()`），不是 comments 那套 27 位。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。
--
-- 运营手工加一行（fingerprint 由 Worker 同一套 HMAC 算出来，SQL 里算不了，所以只能填现成的 64 位十六进制）：
--   INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at)
--   VALUES ('<64 位小写十六进制>', 'device', '社区违规：…', '<24 位 UTC 毫秒>')
--   ON CONFLICT(fingerprint) DO UPDATE SET reason = excluded.reason;

CREATE TABLE IF NOT EXISTS identity_ban_fingerprint (
  fingerprint TEXT PRIMARY KEY NOT NULL CHECK (
    length(fingerprint) = 64 AND fingerprint NOT GLOB '*[^0-9a-f]*'
  ),
  kind TEXT NOT NULL CHECK (kind IN ('token', 'device')),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 200),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 24
    AND substr(created_at, 5, 1) = '-' AND substr(created_at, 8, 1) = '-'
    AND substr(created_at, 11, 1) = 'T'
    AND substr(created_at, 14, 1) = ':' AND substr(created_at, 17, 1) = ':'
    AND substr(created_at, 20, 1) = '.' AND substr(created_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- 不插入任何行：封禁只能由运维写进来，没有路由能往这张表写。
