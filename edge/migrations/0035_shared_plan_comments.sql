-- 分享方案的评论（0035）：详情页「应用 / 评论 / 点赞」三个 tab 里「评论」那一半的存放点。
--
-- 为什么：`0029` 只给了清单本身（`shared_plans`）与「推荐」票（`shared_plan_votes`），方案卡上没有
-- 正文可读的入口。详情页要能看评论、能发评论，就得有一张落评论的表。Supabase 那边一份这样的表都
-- 没有（原文 `20261215160000_shared_plans.sql` 只有 `shared_plans` + `shared_plan_add` + `shared_plan_vote`），
-- 所以这张表是新加的，不是从别处搬来的：字段口径照 `0029` 与 `comment-write.js` 的 `comments`
-- （作者、正文、机型、27 位定长时间），一个都不多。
--
-- 为什么按 `(plan_id, created_at)` 建索引：唯一的读法是「给我这一份清单的评论，按时间从旧到新」，
-- 写侧只是往末尾追加。等值列在前、排序列在后，这一条复合索引能把「筛选 + 排序」一次走完；单建
-- `plan_id` 还得再排一次（SQLite 会用临时 B-tree）。没有按作者或按时间的查询，所以不为它们建索引。
--
-- `hidden` 是留给封禁 / 折叠的：1 = 这条对外不出现（读侧过滤掉，评论计数也不数它），但数据本身不删。
-- 思路与 `0032` 的 `comment_hidden_overlay` 一致（「按住」而不是「删掉」，撤封禁时不用回滚数据），
-- 但这里**不接 overlay**：这张表本来就是边缘自己写的，没有「整表覆盖的投影」会被下一轮导入抹平，
-- 所以直接在行上加一列，不需要另起一张表。写侧默认写 0，目前也没有把它置 1 的端点 —— 要先封谁，
-- 照 `0032` 的规矩手工 `update`。
--
-- 全部 IF NOT EXISTS：`edge/scripts/apply-d1-migrations.mjs` 会把 migrations 目录重放两遍验幂等，
-- 而这个脚本是去掉整行 `--` 注释后按顶层分号逐条发的，所以下面不带任何行尾注释、也不带 `$$` 块。
--
-- 注意：本文件**只新建表与索引，不给任何已有表加列**（SQLite 没有 `ADD COLUMN IF NOT EXISTS`）。

-- 一条评论。`id` 与 `shared_plans.id` 同一个生成器（毫秒 ×1000 + 三位随机数，十进制 TEXT），
-- 长度上限 20 与 `0029` 同一口径；这里不额外要求「纯数字」，是因为约束越少、回灌历史数据越省事，
-- 而客户端读到的 `id` 一律按数字解析，所以实际写进来的都是 16 位十进制数。
CREATE TABLE IF NOT EXISTS shared_plan_comments (
  id         TEXT PRIMARY KEY NOT NULL CHECK (length(id) BETWEEN 1 AND 20),
  plan_id    TEXT NOT NULL CHECK (length(plan_id) BETWEEN 1 AND 20),
  -- 发评论的人：边缘只认请求头 token，认不出身份的请求在入口就 401 了，所以这一列必然有值。
  author_id  TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  -- 显示名。边缘的 `identity` 只有 userId、没有名字，写侧一律留空串，由客户端回落成「匿名」；
  -- 留一列是为了将来能从 profile 填上，不用再改表。
  author     TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  -- 正文：`left(btrim(p_body), 200)`，空正文在写侧就回了 null，所以「至少 1 个字符」做成约束。
  body       TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 200),
  -- 发评论那台机器的机型，与 `shared_plans.model` 同口径。
  model      TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 60),
  -- 27 位定长 UTC（`…sss.microsZ`），校验照 0029 逐字抄：只判长度不够，还得挡住 `2026-13-99T…` 这种。
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 1 = 对外按住（读侧不返回、不计入 comments 数），0 = 正常。见表头。
  hidden     INTEGER NOT NULL DEFAULT 0 CHECK (hidden IN (0, 1))
) STRICT;

-- 读法固定为 `where plan_id = ? and hidden = 0 order by created_at asc, id asc`：见文件头。
CREATE INDEX IF NOT EXISTS shared_plan_comments_plan_idx
  ON shared_plan_comments (plan_id, created_at);
