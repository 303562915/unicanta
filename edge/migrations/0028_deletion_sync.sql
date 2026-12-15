-- 卸载记录同步（0028）：`deletion_sync` / `deletion_get` 的 D1 落点。
--
-- 原文在 server/supabase/migrations/20261202130000_deletion_record_device.sql。原表
-- `public.deletion_records` 的建表语句不在本地迁移里（只有 alter table 加设备列 + 函数里的
-- insert 列表），所以这里的列是照着那两条函数逐列推出来的，一列不多：
--   owner（冲突键）、uninstall、frozen、is_public、updated_at、brand、rom、rom_version、model、codename。
--
-- 口径（照原文，不是照我的偏好）：
--   * **一人一行**：原文 `on conflict (owner) do update`，每次上报整份名单全量覆盖；
--   * `uninstall` / `frozen` 原文是 `text[]`。SQLite 没有数组类型，存 JSON 数组文本，
--     列名带 `_json` 后缀是为了让读代码一眼知道要 `JSON.parse`，而不是误当成分隔符串；
--   * 「同一个包被多人卸过」这种聚合原文里**不存在**：`deletion_get` 就是 `where owner = …
--     limit 1`，每人的名单各存各的，不合并、不计数。这里也不造一张聚合表；
--   * 可见性不在表上：`is_public or owner = identity_of(token)` 是读侧的 WHERE，不是 RLS。
--     本侧只有这一条读语句（deletion-sync.js 的 READ_SQL），口径与原文一致。
--
-- 隐私：这张表里**没有任何列能放凭据**。身份只以 `owner`（= `identity_principal.user_id`，
-- 纯数字）出现；明文 token / device_key 从头到尾不进 D1（那个方向只有 0005 的 HMAC 指纹表）。
-- 设备信息是 brand/rom/rom_version/model/codename —— 与客户端 `DeviceProfile` 同形，本来就是
-- 公开主页要显示给别人的东西（原文就为此加了这五列）。
--
-- 全 `IF NOT EXISTS` / 全 STRICT / 逐列 CHECK：CI 会把每份迁移重放到第二遍验幂等。
-- 时间列统一用 0007 那套 27 位微秒定长（写侧 `canonicalUtc()`），文本序即时间序。

CREATE TABLE IF NOT EXISTS deletion_records (
  -- 原文冲突键 `owner`。本侧 owner 是身份号（0005 的 user_id：1–20 位纯数字）。
  owner TEXT PRIMARY KEY NOT NULL
    CHECK (length(owner) BETWEEN 1 AND 20 AND owner NOT GLOB '*[^0-9]*'),

  -- 原文 `uninstall text[]` / `frozen text[]`。上限 200 条照 0014 的方案域口径，
  -- 单条 200 字符照 0014 的包名口径；`json_valid` 在前，坏文本进不来。
  uninstall_json TEXT NOT NULL DEFAULT '[]' CHECK (
    json_valid(uninstall_json) AND json_type(uninstall_json) = 'array'
    AND json_array_length(uninstall_json) <= 200
  ),
  frozen_json TEXT NOT NULL DEFAULT '[]' CHECK (
    json_valid(frozen_json) AND json_type(frozen_json) = 'array'
    AND json_array_length(frozen_json) <= 200
  ),

  -- 原文 `is_public boolean not null default false`；SQLite 用 0/1 + CHECK。
  is_public INTEGER NOT NULL DEFAULT 0 CHECK (is_public IN (0, 1)),

  -- 原文 `updated_at now()`：每次上报都刷新（全量覆盖，没有「最后一条」的概念）。
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),

  -- 设备信息（原文 20261202130000 加的五列）。长度照 0014 的同一组常量：
  -- brand 60 / rom 60 / model 80 / codename 80。原文是 `not null default ''`，照抄。
  brand TEXT NOT NULL DEFAULT '' CHECK (length(brand) <= 60),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 60),
  -- 原文 `rom_version int`（可空）：旧记录没这一列，null = 「不知道是哪台机的哪个版本」。
  rom_version INTEGER CHECK (
    rom_version IS NULL OR (rom_version >= 0 AND rom_version <= 100000)
  ),
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

-- 主键已经覆盖唯一一条热点读（按 owner 取一行，原文 `limit 1`）。
-- 下面这条给的是**公开清单**那个方向：读侧的可见性规则允许 `is_public = 1` 的行被任何人读，
-- 而那条路没有 owner 可用，只能按时间排。当前适配器还只按 owner 读，这条是给那个形状留的位。
CREATE INDEX IF NOT EXISTS deletion_records_public_idx
  ON deletion_records(is_public, updated_at DESC);

-- 空表起步：线上那份 `public.deletion_records` 的存量回灌是 identity-mirror 那一类的一次性动作，
-- 不在迁移里做（迁移只负责形状，不搬数据）。
