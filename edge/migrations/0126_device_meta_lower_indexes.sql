-- 0126：机型营销名查找的表达式索引。
--
-- `identity-device-meta.js` 的 MARKET_BY_MODEL_SQL / MARKET_BY_CODENAME_SQL 用
-- `WHERE lower(model) = lower(?)` / `WHERE lower(codename) = lower(?)` 到 plans 与 plans_snapshot
-- 两张表里找名字；两边都没有 lower(model)/lower(codename) 索引，每次调用整表扫 ~916 行
-- （D1 insights 里平均 918 行/次）。建表达式索引后走索引点查。
--
-- 幂等：全部 IF NOT EXISTS。

CREATE INDEX IF NOT EXISTS plans_lower_model_idx ON plans (lower(model));
CREATE INDEX IF NOT EXISTS plans_snapshot_lower_model_idx ON plans_snapshot (lower(model));
CREATE INDEX IF NOT EXISTS plans_lower_codename_idx ON plans (lower(codename));
CREATE INDEX IF NOT EXISTS plans_snapshot_lower_codename_idx ON plans_snapshot (lower(codename));
