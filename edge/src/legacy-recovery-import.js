// 0051 旧恢复码导入用的 SQL（单独成文件，方便测试直接在真实 SQLite 上验证 WHERE 守卫）。
// 运行时与导入脚本共用同一份语句，避免脚本里的一份和测试里的一份漂移。

/**
 * 旧码表冻结上限（迁移 0070 的触发器、导入脚本、运行时扫描上限同一个数字）。
 * 2026-12-17 只读核对：Supabase 源表 90 行、D1 86 行 / 81 个身份，全部 `$2a$06$`。
 * 源表写路径已停摆，90 行就是终值；96 留 6 行余量。
 */
export const LEGACY_RECOVERY_MAX_ROWS = 96;
/** 旧码只接受导入时的合法 bcrypt cost；超范围的行运行时不做校验，导入时也跳过。 */
export const LEGACY_BCRYPT_MIN_COST = 4;
export const LEGACY_BCRYPT_MAX_COST = 8;

// 幂等 upsert：只有当 user_id / created_at / last_used_at 真的变了才更新，第二次导入 changes=0。
export const LEGACY_IMPORT_UPSERT_SQL = `
  INSERT INTO identity_recovery_code_legacy (code_hash, user_id, created_at, last_used_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(code_hash) DO UPDATE SET
    user_id = excluded.user_id,
    created_at = excluded.created_at,
    last_used_at = excluded.last_used_at
  WHERE identity_recovery_code_legacy.user_id <> excluded.user_id
     OR identity_recovery_code_legacy.created_at <> excluded.created_at
     OR coalesce(identity_recovery_code_legacy.last_used_at, '') <> coalesce(excluded.last_used_at, '')
`;
