-- 0070 旧恢复码表冻结上限（与 src/legacy-recovery-import.js 的 LEGACY_RECOVERY_MAX_ROWS、
-- 导入脚本、identity-code.js 扫描上限同一个数字 96）。
--
-- 背景（2026-12-17 只读核对）：D1 `identity_recovery_code_legacy` 86 行 / 81 个身份，
-- Supabase `private.identity_codes` 源表 90 行（全部 `$2a$06$`，源表写路径已随数据面 402 停摆）。
-- 源表 90 行是终值，96 留 6 行余量；运行时一次请求最多做 96 次 bcrypt。
--
-- 这个触发器只拦「新增一个不存在的 code_hash」：
--   * 已有行的 UPDATE（导入脚本幂等 upsert 的 ON CONFLICT DO UPDATE）不受影响；
--   * 消费后的 DELETE 不受影响；删一行后可以补回一行，但总数永远到不了 96 以上；
--   * 导入脚本本身也在写之前硬性拒绝「表非空 / 源行超过 96」，防止把已消费的旧行重新灌回来。

DROP TRIGGER IF EXISTS identity_recovery_code_legacy_cap;

CREATE TRIGGER identity_recovery_code_legacy_cap
BEFORE INSERT ON identity_recovery_code_legacy
FOR EACH ROW
WHEN (
  (SELECT count(*) FROM identity_recovery_code_legacy) >= 96
  AND NOT EXISTS (
    SELECT 1 FROM identity_recovery_code_legacy WHERE code_hash = NEW.code_hash
  )
)
BEGIN
  SELECT RAISE(ABORT, 'legacy recovery code table frozen (cap 96)');
END;
