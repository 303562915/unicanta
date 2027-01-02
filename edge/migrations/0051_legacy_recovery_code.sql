-- 旧恢复码兼容（0051）：Supabase `private.identity_codes` 的历史 bcrypt 记录落点。
--
-- 背景：Supabase 数据面 402 之前，恢复码存在 `private.identity_codes`，每行
-- `(code_hash = crypt(code) bcrypt $2a$06$ 60 位, token, created_at, last_used_at)`，
-- 一个 token 可以有多把口令（旧 `identity_code_set` 按 code_hash 去重，不按身份去重）。
-- 边缘 0026 之后的新码只存 `HMAC-SHA-256(secret, "recovery\0<code>")` 指纹，两套格式互相认不出，
-- 老用户换机/重装后拿旧恢复码会 404。这里把旧记录原样导入 D1 专用表，边缘在「新指纹查不到」时
-- 再走 bcrypt 校验，成功后**原子地**把旧行消费掉并升级成 0026 的新指纹行。
--
-- 隐私口径：
--   * 本表只存 bcrypt 哈希（验证器），不存明文口令，也不存 legacy token；user_id 是导入时用
--     HMAC(token) 在 D1 指纹表里换出来的，token 本身不进 D1；
--   * 本表只在 Worker / Pages 的恢复码写路径里读，不暴露给任何读接口、日志或回包；
--   * 任何响应 / 日志都不含 code_hash、明文码、token。
--
-- 消费语义：
--   * 旧码校验成功 → 同一个 D1 batch 里 `DELETE ... WHERE user_id = ?`（一个身份的所有旧 bcrypt 行）
--     并 upsert 0026 `identity_recovery_code` 的新 HMAC 指纹行；batch 是事务性的，不会出现
--     「删了旧行却没写新行」的半成品；
--   * 旧行删除后同一条 bcrypt 记录不可能再被消费一次（重放只能走新指纹行，语义与 0026 一致：
--     可重复用、use_count 记账）；
--   * 一个身份同时只有一个活码：旧行多条时，任一旧码成功会清掉该身份的全部旧行（与 0026 的
--     「换口令 = 覆盖」同口径）。
--
-- 幂等：全 IF NOT EXISTS，可重放；导入脚本对 code_hash 做 upsert，重复跑不增行。
-- 并发：主键是 code_hash，同一身份允许多条旧码（保留旧数据语义，供导入时逐条验证）。

CREATE TABLE IF NOT EXISTS identity_recovery_code_legacy (
  -- bcrypt 完整哈希：$2a$ / $2b$ / $2y$ + 两位 cost + '$' + 53 位 bcrypt base64。
  code_hash TEXT PRIMARY KEY NOT NULL CHECK (
    length(code_hash) = 60
    AND substr(code_hash, 1, 4) IN ('$2a$', '$2b$', '$2y$')
    AND substr(code_hash, 5, 2) GLOB '[0-9][0-9]'
    AND substr(code_hash, 7, 1) = '$'
    AND substr(code_hash, 8) NOT GLOB '*[^./A-Za-z0-9]*'
  ),
  user_id TEXT NOT NULL CHECK (
    length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'
  ),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  last_used_at TEXT CHECK (last_used_at IS NULL OR (
    length(last_used_at) = 27 AND substr(last_used_at, 20, 1) = '.' AND substr(last_used_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_used_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ))
) STRICT;

-- 恢复成功时按 user_id 删光一个身份的旧行；也用于导入后按人核对。
CREATE INDEX IF NOT EXISTS identity_recovery_code_legacy_user_idx
  ON identity_recovery_code_legacy (user_id);
