-- 卸载记录名单上限 200 → 2000（0030）。
--
-- 为什么：0028 给 `uninstall_json` / `frozen_json` 加了 `json_array_length(...) <= 200`，
-- 而 Supabase 原文那两列是 `text[]`、**没有条数上限**。一台手机装过 200 个以上应用很常见，
-- 这些用户点「同步」会被这条 CHECK 打成 400（界面上就是「同步失败」）—— 是回归，不是理论边界。
--
-- 手法照 0022 / 0025：SQLite 没有 `ALTER TABLE … DROP CONSTRAINT`，也没有
-- `ADD COLUMN IF NOT EXISTS`，只能「建新表 → 复制 → 丢旧表 → 改名 → 重建索引」。
-- 三处必须照做，否则整份重放（CI 会重放每一份迁移）会红：
--   1. 复制**只按旧表已有的列名取值**：首跑时旧表就是 0028 那个形状，重放时旧表是本表改名来的
--      那个形状，两种形状列名完全相同 —— 所以这里列全部列名，别写表达式或新列；
--   2. 复制用 `INSERT OR IGNORE`：万一上一轮停在「复制到一半」，重跑这份文件能把剩下的补齐，
--      而不是因主键冲突整份炸掉（0022 也是这么写的）；
--   3. 0028 的 `deletion_records_public_idx` 挂在被丢掉的旧表上，改名之后必须按原名重建。
--
-- 空窗：`DROP TABLE` 与 `RENAME` 之间 `deletion_records` 不存在。D1 没有跨语句事务，
-- 那一瞬间的读/写会各自 503（read_failed / write_failed），但不会有错数据 —— 这张表只有
-- 「按 owner 取一行」的读和「整份覆盖」的写，没有跨行不变量。
-- 恢复步骤写在 session-tasks/edge-deletion-limit.md。

CREATE TABLE IF NOT EXISTS deletion_records_v2 (
  owner TEXT PRIMARY KEY NOT NULL
    CHECK (length(owner) BETWEEN 1 AND 20 AND owner NOT GLOB '*[^0-9]*'),

  -- 唯一的变化：200 → 2000。`json_valid` 在前，坏文本进不来；单条包名长度仍由写侧管。
  uninstall_json TEXT NOT NULL DEFAULT '[]' CHECK (
    json_valid(uninstall_json) AND json_type(uninstall_json) = 'array'
    AND json_array_length(uninstall_json) <= 2000
  ),
  frozen_json TEXT NOT NULL DEFAULT '[]' CHECK (
    json_valid(frozen_json) AND json_type(frozen_json) = 'array'
    AND json_array_length(frozen_json) <= 2000
  ),

  is_public INTEGER NOT NULL DEFAULT 0 CHECK (is_public IN (0, 1)),

  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),

  brand TEXT NOT NULL DEFAULT '' CHECK (length(brand) <= 60),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 60),
  rom_version INTEGER CHECK (
    rom_version IS NULL OR (rom_version >= 0 AND rom_version <= 100000)
  ),
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

-- 复制：只在丢表之前，只取旧表已有的列名。`INSERT OR IGNORE` 让「上一轮复制到一半」能续跑。
INSERT OR IGNORE INTO deletion_records_v2 (
  owner, uninstall_json, frozen_json, is_public, updated_at,
  brand, rom, rom_version, model, codename
) SELECT
  owner, uninstall_json, frozen_json, is_public, updated_at,
  brand, rom, rom_version, model, codename
FROM deletion_records;

DROP TABLE IF EXISTS deletion_records;

ALTER TABLE deletion_records_v2 RENAME TO deletion_records;

-- 逐字照 0028：公开清单那条读路径（is_public + 时间倒序）挂在被丢掉的旧表上，改名后重建。
CREATE INDEX IF NOT EXISTS deletion_records_public_idx
  ON deletion_records(is_public, updated_at DESC);
