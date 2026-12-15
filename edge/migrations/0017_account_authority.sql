-- 账号资料写侧（0017）：`user_login` / `ban_status` 搬到 D1 之后，D1 需要多记的那一格。
--
-- 先回答「0005 的三张身份表够不够」：
--   * 名字：`identity_principal.display_name` 已经存在（CHECK ≤ 64），`user_login` 只改它，
--     user_id 不动 —— 够用；
--   * 封禁：`identity_ban` 按 user_id 一行，`ban_status` 也只按 user_id 查 —— 主键就够，不需要新索引；
--   * 机型 / ROM：**没有列能放**。0005 把 `identity_principal` 定义成「只有可公开展示的字段 +
--     指纹」，往里加 model / codename 得重建那张表（SQLite 没有 ADD COLUMN ... IF NOT EXISTS），
--     而它现在装着全部身份 —— 为两列设备元数据重建，风险不成比例。
--
-- 所以本文件只**加一张表**：既有表一列都不动，也不建重复索引（0005 / 0008 里已经写着
-- 「no other index: nothing else is queried」，那些表本轮没有多出来的查询形态）。
--
-- 全 `IF NOT EXISTS`：`edge/scripts/verify-writes-sqlite.mjs` 会把 migrations 目录整个跑两遍验幂等。

-- 机型档案：`user_login` 的 p_model / p_codename 落这里（客户端的「上报机型」就是这条路）。
--
-- 为什么不塞进 `identity_principal`：那张表的注释承诺「这里只有可公开展示字段和指纹」，
-- 机型属于设备元数据（社区里 `plans` / `comments` 本来就带着它），混进身份主表会让那条断言
-- 需要重新论证；单独一张表也让「机型没有就给空」这件事好写。
--
-- 时间列用 0007 那套 27 位微秒形式（写侧统一是 `canonicalUtc()`），不是 0005 的 24 位 ——
-- 这张表是本轮新建的，跟着写侧走，不与 principal 的时间戳互相校验。
CREATE TABLE IF NOT EXISTS identity_profile (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- 口径照原函数的 `left(p_model, 80)` / `left(p_codename, 80)`。
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;
