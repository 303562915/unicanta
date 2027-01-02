-- 分享方案（0029）：`shared_plans` / `shared_plan_add` / `shared_plan_vote` 的边缘权威表。
--
-- 原文是 `server/supabase/migrations/20261215160000_shared_plans.sql`（Postgres 的 jsonb + 两个函数）。
-- Supabase 数据面整体 402 之后那三个函数一行也写不进去，推荐页第三格「分享方案」整块是死的，
-- 所以这里把那张表和那份契约搬到 D1：表结构调整成 SQLite 的形状，语义逐条对齐原文。
--
-- 为什么**没有并集视图**：分享方案从来没有被导出成投影。`0002` 那句 `public_snapshots` 里没有它，
-- `edge/migrations/` 也没有任何 `shared_plans_snapshot`，所以「基表 + 投影 + 视图」那一套在这里
-- 没有第二半。写基表、读基表：发布完那一行立刻就在同一张表里，列表当然读得到（原文也是同一张表）。
-- 将来若真从 Supabase 回灌历史清单，按 0015 的做法补一张投影 + 视图即可，写侧与读侧都不用改形状 ——
-- `origin` 列就是为那一步留的（`local` = 边缘写的，`supabase` = 回灌的）。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等（`0004` 是唯一一次豁免）。
-- 时间列一律 0007 那套 27 位定长 UTC（`…sss.microsZ`），与 comments / posts / votes 同一口径。
--
-- 注意：本文件**不给任何已有表加列**。SQLite 没有 `ADD COLUMN IF NOT EXISTS`，加列会让第二遍重放
-- 直接报错，而 `0004` 已经把那次一次性豁免用掉了。

-- 一份分享出去的应用清单。原文 `public.shared_plans`：标题、一句话、清单（jsonb 数组，每项
-- `{package, name, icon}`）、分享者、机型与 ROM。
--
-- id 用 TEXT 存十进制（原 bigserial）：bigint 过 JS 会丢精度，与 0007/0011/0025 一致。边缘生成的是
-- 「毫秒 ×1000 + 三位随机数」的 16 位数，远高于 Supabase bigserial 当前量级，将来回灌不会撞号。
CREATE TABLE IF NOT EXISTS shared_plans (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  -- 原文 `left(btrim(p_title), 60)`，且空标题直接拒绝：这里把「不许空」做成约束，长度上限同口径。
  title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 60),
  summary TEXT NOT NULL DEFAULT '' CHECK (length(summary) <= 300),
  -- 清单本身照原文存一个 JSON **数组**：`[{"package":"com.x","name":"X","icon":"icon64:64:…"}]`。
  -- 三道 CHECK 缺一不可：`json_valid` 挡住写坏的字串（读侧要 `JSON.parse` 它），`json_type = 'array'`
  -- 挡住 `{}` / `"str"` / `1`，`json_array_length` 挡住空数组（原文「清单空了就拒绝」）。
  apps_json TEXT NOT NULL DEFAULT '[]'
    CHECK (json_valid(apps_json))
    CHECK (json_type(apps_json) = 'array')
    CHECK (json_array_length(apps_json) BETWEEN 1 AND 300),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  -- 分享者的身份号：原文 `coalesce(identity_of(p_token), p_author_id)`，边缘这条只认请求头 token，
  -- 所以这一列必然有值（认不出身份的请求在入口就 401 了）。
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 60),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 这一行是谁写的。边缘只写 local；回灌历史清单时才写 supabase（见表头）。
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('local', 'supabase'))
) STRICT;

-- 列表口径是 `recommends desc, created_at desc`：推荐数要现算，时间这一半能靠索引。
CREATE INDEX IF NOT EXISTS shared_plans_created_idx ON shared_plans (created_at DESC);
CREATE INDEX IF NOT EXISTS shared_plans_author_idx ON shared_plans (author_id);

-- 一台机器对一份清单只算一票（原文主键 `(plan_id, voter)`）：重复点就是同一行，票数不会翻倍。
-- 原文有 `references … on delete cascade`，这里不写外键：边缘没有删单份清单的入口（原文也没有），
-- 而 D1 的外键要每条连接上开着才算数，写成约束反而会造出一个只在部分运行时成立的规则。
CREATE TABLE IF NOT EXISTS shared_plan_votes (
  plan_id TEXT NOT NULL
    CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (plan_id, voter)
) STRICT;

-- 「这一份现在几票」「我投过没有」都是按 plan_id 等值查（主键的前缀用不上：那要先定 voter）。
CREATE INDEX IF NOT EXISTS shared_plan_votes_plan_idx ON shared_plan_votes (plan_id);
