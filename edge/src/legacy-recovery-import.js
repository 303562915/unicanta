// 0051 旧恢复码导入用的 SQL（单独成文件，方便测试直接在真实 SQLite 上验证 WHERE 守卫）。
// 运行时与导入脚本共用同一份语句，避免脚本里的一份和测试里的一份漂移。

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
