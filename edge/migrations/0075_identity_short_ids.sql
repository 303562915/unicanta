-- 身份短号分配器与一次性重编号映射表。
--
-- 背景：CF 时代 Supabase 不可用时，新身份使用 `deriveUserId`（48-bit 指纹派生号），
-- 表现为 11–15 位数字；旧号从 10000 开始。这里把「以后新号」交给顺序分配器，
-- 把「已经存在的影子号」交给 `scripts/rekey-shadow-identities.mjs`，不在迁移里直接改业务行。
--
-- `identity_id_seq.next_value` 初始值取旧短号与已导入 Supabase 真号的最大值 + 1，
-- 避免新号与现有 10000+ 号段或 alias 指向的真号撞车。

CREATE TABLE IF NOT EXISTS identity_id_seq (
  singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
  next_value INTEGER NOT NULL CHECK (next_value >= 10000)
) STRICT;

INSERT OR IGNORE INTO identity_id_seq (singleton, next_value)
VALUES (
  1,
  max(
    coalesce(
      (SELECT MAX(CAST(user_id AS INTEGER))
         FROM identity_principal
        WHERE length(user_id) <= 8 AND user_id NOT GLOB '*[^0-9]*'),
      9999
    ),
    coalesce((SELECT MAX(real_user_id) FROM identity_principal_alias), 9999)
  ) + 1
);

CREATE TABLE IF NOT EXISTS identity_rekey_map (
  old_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(old_id) BETWEEN 1 AND 20 AND old_id NOT GLOB '*[^0-9]*'),
  new_id TEXT NOT NULL UNIQUE
    CHECK (length(new_id) BETWEEN 1 AND 20 AND new_id NOT GLOB '*[^0-9]*'),
  created_at TEXT NOT NULL DEFAULT ''
) STRICT;
