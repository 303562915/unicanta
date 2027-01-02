-- 0127：方案列表整行回表的票数/评论数计数表。
--
-- D1 insights（2026-12-28）里排名第一的是 `plans_visible` 的整行回表：
--   平均 1,746 行/次（带过滤 4,206 行/次）。
-- 执行计划显示每一行方案都要现算 6 个相关子查询：content_deletions、plans（去重）、
-- content_edits、device_names、identity_principal、plan_votes 求和、comments 计数。
-- 其中 plan_votes 求和按 plan_id 扫该方案的全部票（平均 16 行/方案），一页 100 条就是 1,600+ 行；
-- comments 计数再扫一遍。
--
-- 本迁移把这两项落成计数表，由 plan_votes / comments 的增删改触发器维护，视图改成 JOIN 主键点查：
--   * plan_vote_stats(plan_id, active_n, adjust_sum)
--       active_n   = count(active = 1)                         → 本地方案分支
--       adjust_sum = sum(active - baseline_present)            → 快照分支的增量
--   * plan_comment_stats(plan_id, n)
--       n = count(comments WHERE kind='plan' AND target=plan_id AND deleted_at IS NULL)
-- 视图结果与原公式逐字一致。
--
-- 幂等：表/触发器 IF NOT EXISTS；回填用 UPSERT 覆盖为从原始表重算的真实值，CI 重放会重新校准。

CREATE TABLE IF NOT EXISTS plan_vote_stats (
  plan_id TEXT PRIMARY KEY NOT NULL,
  active_n INTEGER NOT NULL DEFAULT 0,
  adjust_sum INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO plan_vote_stats (plan_id, active_n, adjust_sum)
SELECT plan_id,
       coalesce(sum(CASE WHEN active = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(active - baseline_present), 0)
  FROM plan_votes
 GROUP BY plan_id
ON CONFLICT(plan_id) DO UPDATE SET
  active_n = excluded.active_n,
  adjust_sum = excluded.adjust_sum;

CREATE TRIGGER IF NOT EXISTS plan_votes_stats_ins
AFTER INSERT ON plan_votes
BEGIN
  INSERT INTO plan_vote_stats (plan_id, active_n, adjust_sum)
  VALUES (NEW.plan_id,
          CASE WHEN NEW.active = 1 THEN 1 ELSE 0 END,
          NEW.active - NEW.baseline_present)
  ON CONFLICT(plan_id) DO UPDATE SET
    active_n = active_n + excluded.active_n,
    adjust_sum = adjust_sum + excluded.adjust_sum;
END;

CREATE TRIGGER IF NOT EXISTS plan_votes_stats_del
AFTER DELETE ON plan_votes
BEGIN
  UPDATE plan_vote_stats SET
    active_n = active_n - CASE WHEN OLD.active = 1 THEN 1 ELSE 0 END,
    adjust_sum = adjust_sum - (OLD.active - OLD.baseline_present)
   WHERE plan_id = OLD.plan_id;
END;

CREATE TRIGGER IF NOT EXISTS plan_votes_stats_upd
AFTER UPDATE OF active, baseline_present ON plan_votes
BEGIN
  UPDATE plan_vote_stats SET
    active_n = active_n - CASE WHEN OLD.active = 1 THEN 1 ELSE 0 END
      + CASE WHEN NEW.active = 1 THEN 1 ELSE 0 END,
    adjust_sum = adjust_sum - (OLD.active - OLD.baseline_present)
      + (NEW.active - NEW.baseline_present)
   WHERE plan_id = NEW.plan_id;
END;

CREATE TABLE IF NOT EXISTS plan_comment_stats (
  plan_id TEXT PRIMARY KEY NOT NULL,
  n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO plan_comment_stats (plan_id, n)
SELECT target, count(*)
  FROM comments
 WHERE kind = 'plan' AND deleted_at IS NULL
 GROUP BY target
ON CONFLICT(plan_id) DO UPDATE SET n = excluded.n;

CREATE TRIGGER IF NOT EXISTS plan_comment_stats_ins
AFTER INSERT ON comments
WHEN NEW.kind = 'plan' AND NEW.deleted_at IS NULL
BEGIN
  INSERT INTO plan_comment_stats (plan_id, n) VALUES (NEW.target, 1)
  ON CONFLICT(plan_id) DO UPDATE SET n = n + 1;
END;

CREATE TRIGGER IF NOT EXISTS plan_comment_stats_del
AFTER DELETE ON comments
WHEN OLD.kind = 'plan' AND OLD.deleted_at IS NULL
BEGIN
  UPDATE plan_comment_stats SET n = n - 1 WHERE plan_id = OLD.target;
END;

CREATE TRIGGER IF NOT EXISTS plan_comment_stats_upd
AFTER UPDATE OF kind, target, deleted_at ON comments
BEGIN
  UPDATE plan_comment_stats SET n = n - 1
   WHERE OLD.kind = 'plan' AND OLD.deleted_at IS NULL AND plan_id = OLD.target;
  INSERT INTO plan_comment_stats (plan_id, n)
  SELECT NEW.target, 1
   WHERE NEW.kind = 'plan' AND NEW.deleted_at IS NULL
  ON CONFLICT(plan_id) DO UPDATE SET n = n + 1;
END;

DROP VIEW IF EXISTS plans_visible;

CREATE VIEW plans_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), s.title) AS title,
  coalesce(json_extract(e.payload_json, '$.note'), s.note) AS note,
  coalesce(json_extract(e.payload_json, '$.brand'), s.brand) AS brand,
  coalesce(json_extract(e.payload_json, '$.model'), s.model) AS model,
  coalesce(json_extract(e.payload_json, '$.codename'), s.codename) AS codename,
  coalesce(json_extract(e.payload_json, '$.rom'), s.rom) AS rom,
  coalesce(json_extract(e.payload_json, '$.rom_version'), s.rom_version) AS rom_version,
  coalesce(json_extract(e.payload_json, '$.rom_build'), s.rom_build) AS rom_build,
  coalesce(json_extract(e.payload_json, '$.sdk'), s.sdk) AS sdk,
  coalesce(
    nullif(trim(coalesce(json_extract(e.payload_json, '$.market_name'), s.market_name)), ''),
    (SELECT d.market_name FROM device_names d
      WHERE d.model = lower(trim(coalesce(json_extract(e.payload_json, '$.model'), s.model)))
      LIMIT 1)
  ) AS market_name,
  coalesce(json_extract(e.payload_json, '$.packages_json'), s.packages_json) AS packages_json,
  s.owner AS owner,
  coalesce(
    nullif((SELECT i.display_name FROM identity_principal i WHERE i.user_id = s.owner), ''),
    s.owner_name
  ) AS owner_name,
  s.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.rebooted_at'), s.rebooted_at) AS rebooted_at,
  coalesce(json_extract(e.payload_json, '$.is_test'), s.is_test) AS is_test,
  s.votes + coalesce(vs.adjust_sum, 0) AS votes,
  s.comments + coalesce(cs.n, 0) AS comments,
  s.snapshot_generation AS snapshot_generation
FROM plans_snapshot s
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = s.id
LEFT JOIN plan_vote_stats vs ON vs.plan_id = s.id
LEFT JOIN plan_comment_stats cs ON cs.plan_id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = s.id)
  AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = s.id)
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  p.title AS title,
  coalesce(json_extract(e.payload_json, '$.note'), p.note) AS note,
  p.brand AS brand,
  p.model AS model,
  p.codename AS codename,
  p.rom AS rom,
  p.rom_version AS rom_version,
  p.rom_build AS rom_build,
  p.sdk AS sdk,
  coalesce(
    nullif(trim(p.market_name), ''),
    (SELECT d.market_name FROM device_names d WHERE d.model = lower(trim(p.model)) LIMIT 1)
  ) AS market_name,
  p.packages_json AS packages_json,
  p.owner AS owner,
  coalesce((SELECT i.display_name FROM identity_principal i WHERE i.user_id = p.owner), '') AS owner_name,
  p.created_at AS created_at,
  p.rebooted_at AS rebooted_at,
  p.is_test AS is_test,
  coalesce(vs.active_n, 0) AS votes,
  coalesce(cs.n, 0) AS comments,
  'local' AS snapshot_generation
FROM plans p
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = p.id
LEFT JOIN plan_vote_stats vs ON vs.plan_id = p.id
LEFT JOIN plan_comment_stats cs ON cs.plan_id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id);
