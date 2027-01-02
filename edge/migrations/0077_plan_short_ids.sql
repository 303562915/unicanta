-- 0077：方案短号序列 + 重编号映射表。
--
-- 背景：CF 新建方案的 id 走 `newLocalId`（毫秒×1000+随机三位），是 16 位长号；旧的 Supabase
-- 方案是 1–4 位短号。`rekey-plan-ids.mjs` 把已有的长号批量改成短号（映射记在 `plan_rekey_map`），
-- 这里给「以后新建的方案」准备顺序分配器 `plan_id_seq`，`content-write.js` 提交方案时从它取号。
--
-- 幂等：CREATE TABLE IF NOT EXISTS + INSERT OR IGNORE（已存在则不动 next_value）。

CREATE TABLE IF NOT EXISTS plan_rekey_map (
  old_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(old_id) BETWEEN 1 AND 20 AND old_id NOT GLOB '*[^0-9]*'),
  new_id TEXT NOT NULL UNIQUE
    CHECK (length(new_id) BETWEEN 1 AND 20 AND new_id NOT GLOB '*[^0-9]*'),
  created_at TEXT NOT NULL DEFAULT ''
) STRICT;

CREATE TABLE IF NOT EXISTS plan_id_seq (
  singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
  next_value INTEGER NOT NULL CHECK (next_value >= 1000)
) STRICT;

INSERT OR IGNORE INTO plan_id_seq (singleton, next_value)
VALUES (
  1,
  (
    SELECT max(
      coalesce((SELECT max(CAST(id AS INTEGER)) FROM plans
                 WHERE length(id) <= 8 AND id NOT GLOB '*[^0-9]*'), 999),
      coalesce((SELECT max(CAST(id AS INTEGER)) FROM plans_snapshot
                 WHERE length(id) <= 8 AND id NOT GLOB '*[^0-9]*'), 999),
      coalesce((SELECT max(CAST(old_id AS INTEGER)) FROM plan_rekey_map
                 WHERE length(old_id) <= 8 AND old_id NOT GLOB '*[^0-9]*'), 999),
      coalesce((SELECT max(CAST(new_id AS INTEGER)) FROM plan_rekey_map
                 WHERE new_id NOT GLOB '*[^0-9]*'), 999)
    )
  ) + 1
);
