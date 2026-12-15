-- 恢复码（0026）：`identity_code_set` / `identity_code_recover` 的 D1 落点。
--
-- 原文是 server/supabase/migrations/20261207120000_identity_recovery.sql：`private.identity_codes`
-- 存 `crypt(code)`（bcrypt）+ 那一行的 token。Supabase 数据面整体 402 之后这两条也是 0 写入，
-- 现象就是「换机 / 重装 / 清数据之后身份找不回来」—— 用户自己设过口令也没用。
--
-- 这里不抄 bcrypt，抄的是本侧已经有的那套口径更硬的指纹：0005 的
-- `identity_credential_fingerprint`、0021 的封禁都用
-- HMAC-SHA-256(secret, "<kind>\x00<value>")（`identity.js` 的 `hmacFingerprint`）。恢复码照同一套，
-- kind = 'recovery'（`KIND_LENGTHS` 里那一行本来就是给它的）。所以本表**只存指纹**。
--
-- 逐列说明「为什么没有任何一列是可逆的」：
--   user_id          —— 身份号。它本来就是公开数据（别人的主页显示的就是它），不是凭据；
--                       更不能从它反推出谁的口令是什么。
--   code_fingerprint —— HMAC-SHA-256 输出，64 位小写十六进制。HMAC 是单向的（要反推得先有
--                       IDENTITY_HMAC_SECRET，而它只在 Worker 的 secret store 里），所以拿到
--                       本表的全量导出也推不回任何一个口令。唯一列：认回时只按它等值查。
--   created_at       —— 第一次设的这个口令是什么时候。时间，不含口令的任何信息。
--   updated_at       —— 最近一次设/换这个口令的时刻。同上。
--   last_used_at     —— 最近一次用它认回身份的时刻（原文 `identity_codes.last_used_at`）。
--   use_count        —— 认回成功了几次；只是计数，不参与任何判定。
-- 表里**没有**、也不该有：明文口令、bcrypt 哈希（本侧不存第二种形态）、盐、长度、提示语。
--
-- 「用一次就废」还是「可重复用」：照原文 `identity_code_recover` —— 它只
-- `update private.identity_codes set last_used_at = now()`，既不 delete 也不设有效期，
-- 所以恢复码**可重复用、无过期**。`use_count` 只是记账，不代表消耗。
--
-- 一个身份只有一行（user_id 是主键）：原文以 `code_hash` 为主键，同一个 token 换一个新口令会
-- 多留一行，**旧口令照样能用**。本侧收紧成「一个身份同时只有一个口令」，换口令 = 覆盖，旧口令
-- 当场失效。这是本迁移唯一的行为收紧，刻意为之（留着两个活口令等于把一个身份多配一把钥匙）。
--
-- 错误次数为什么不在这张表上：认不出的口令**匹配不到任何一行** —— 「不知道是谁」正是它的含义，
-- 所以「这个人错了几次」在这张表上没法累加。计数器另起一张表，键是**发起这次认回的那根 token
-- 的指纹前 16 位**（每次认回都带着它，而且它同样不可逆），见下面的 identity_recovery_attempt。
--
-- 时间列与 0007 / 0024 同一口径：27 位微秒定长（写侧 `canonicalUtc()`），文本序即时间序。
-- 全 IF NOT EXISTS / 全 STRICT / 逐列 CHECK：CI 会把 migrations 目录整个重放第二遍验幂等。

CREATE TABLE IF NOT EXISTS identity_recovery_code (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- 口令的 HMAC 指纹：认回时只按这一列等值查，别处没有任何读路径。
  code_fingerprint TEXT NOT NULL UNIQUE CHECK (
    length(code_fingerprint) = 64 AND code_fingerprint NOT GLOB '*[^0-9a-f]*'
  ),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  updated_at TEXT NOT NULL CHECK (
    length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.' AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  -- 还没被用过就是 NULL（原文 `last_used_at timestamptz` 可空）。
  last_used_at TEXT CHECK (last_used_at IS NULL OR (
    length(last_used_at) = 27 AND substr(last_used_at, 20, 1) = '.' AND substr(last_used_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_used_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )),
  use_count INTEGER NOT NULL DEFAULT 0 CHECK (use_count >= 0)
) STRICT;

-- 唯一索引由 `code_fingerprint` 的 UNIQUE 自带，主键是 user_id；不另建索引：没有第三种查询。

-- 恢复码的失败计数与锁定。
--
-- `subject` = 'req:' + 请求里那根 token 的指纹前 16 位（`hmacFingerprint` 输出的截断，不可逆）。
-- 为什么不用 IP 也不用 user_id：
--   * 认错口令的时候我们还不知道「这是谁的码」，user_id 无从取值；
--   * 每次认回都必然带一根 token（新设备也是先 `identity-bind` 拿到一根），而 IP 会被换；
--   * 截断到 16 位只是为了让主键短一点 —— 它仍然由 secret 参与算出，外人推不出来，也不等于 token。
--
-- 语义：failures 每次认错 +1，到 MAX（写侧 5）就写 `locked_until = now + 15 分钟`；
-- 接着再来先看 locked_until，未到期一律 429（不再比对口令，也不改计数）；认对一次就整行删掉。
CREATE TABLE IF NOT EXISTS identity_recovery_attempt (
  subject TEXT PRIMARY KEY NOT NULL CHECK (
    length(subject) = 20 AND substr(subject, 1, 4) = 'req:'
    AND substr(subject, 5) NOT GLOB '*[^0-9a-f]*'
  ),
  failures INTEGER NOT NULL DEFAULT 0 CHECK (failures >= 0),
  first_at TEXT NOT NULL CHECK (
    length(first_at) = 27 AND substr(first_at, 20, 1) = '.' AND substr(first_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(first_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  last_at TEXT NOT NULL CHECK (
    length(last_at) = 27 AND substr(last_at, 20, 1) = '.' AND substr(last_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  locked_until TEXT CHECK (locked_until IS NULL OR (
    length(locked_until) = 27 AND substr(locked_until, 20, 1) = '.' AND substr(locked_until, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(locked_until, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ))
) STRICT;

-- 空表起步：没有人设过恢复码，也没有人认错过 —— 与原文对「新身份」的回答一致。
