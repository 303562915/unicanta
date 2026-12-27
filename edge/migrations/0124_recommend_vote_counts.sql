-- 0124：推荐票数计数表。
--
-- 2026-12-28 部署后的 D1 insights：排名第一的仍是推荐列表的第二段回表
-- （`SELECT id,name,url,… FROM recommendations_visible WHERE id IN (…)`），平均每次 8,283 行。
-- 原因是 `recommendations_visible` 视图里每个条目要跑 4 条 `SELECT count(*) FROM recommend_votes …`
-- （agree=1 / baseline_agree=1 / agree=0 / baseline_agree=0），一页 100 条就要扫一遍这些票。
--
-- 本迁移把四个计数落成 `recommend_vote_counts` 一行，由 recommend_votes 的增删改触发器维护，
-- 视图改为 JOIN 计数表（主键点查）。写入路径不变，读侧结果与原来逐字一致（含 baseline 减法）。
--
-- 幂等：表/触发器 IF NOT EXISTS；回填用 UPSERT 覆盖为从 recommend_votes 重算的真实值，
-- 所以 CI 重放整份迁移会把计数重新校准到正确值。

CREATE TABLE IF NOT EXISTS recommend_vote_counts (
  suggestion_id TEXT PRIMARY KEY NOT NULL,
  agree_n INTEGER NOT NULL DEFAULT 0,
  disagree_n INTEGER NOT NULL DEFAULT 0,
  baseline_agree_n INTEGER NOT NULL DEFAULT 0,
  baseline_disagree_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO recommend_vote_counts (suggestion_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
SELECT suggestion_id,
       coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0)
  FROM recommend_votes
 GROUP BY suggestion_id
ON CONFLICT(suggestion_id) DO UPDATE SET
  agree_n = excluded.agree_n,
  disagree_n = excluded.disagree_n,
  baseline_agree_n = excluded.baseline_agree_n,
  baseline_disagree_n = excluded.baseline_disagree_n;

CREATE TRIGGER IF NOT EXISTS recommend_votes_count_ins
AFTER INSERT ON recommend_votes
BEGIN
  INSERT INTO recommend_vote_counts (suggestion_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
  VALUES (NEW.suggestion_id,
          CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
  ON CONFLICT(suggestion_id) DO UPDATE SET
    agree_n = agree_n + excluded.agree_n,
    disagree_n = disagree_n + excluded.disagree_n,
    baseline_agree_n = baseline_agree_n + excluded.baseline_agree_n,
    baseline_disagree_n = baseline_disagree_n + excluded.baseline_disagree_n;
END;

CREATE TRIGGER IF NOT EXISTS recommend_votes_count_del
AFTER DELETE ON recommend_votes
BEGIN
  UPDATE recommend_vote_counts SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE suggestion_id = OLD.suggestion_id;
END;

-- 写入路径只会改 agree / created_at（UPSERT 不改 suggestion_id 与 baseline_agree）。
CREATE TRIGGER IF NOT EXISTS recommend_votes_count_upd
AFTER UPDATE OF agree, baseline_agree ON recommend_votes
BEGIN
  UPDATE recommend_vote_counts SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE suggestion_id = NEW.suggestion_id;
END;

DROP VIEW IF EXISTS recommendations_visible;

CREATE VIEW recommendations_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.category AS category,
  s.summary AS summary,
  s.license AS license,
  s.author AS author,
  s.author_id AS author_id,
  CASE WHEN o.id IS NOT NULL THEN o.icon ELSE s.icon END AS icon,
  s.applied AS applied,
  s.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL THEN o.updated_at ELSE s.updated_at END AS updated_at,
  s.agrees
    + coalesce(c.agree_n, 0)
    - coalesce(c.baseline_agree_n, 0) AS agrees,
  s.disagrees
    + coalesce(c.disagree_n, 0)
    - coalesce(c.baseline_disagree_n, 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM recommendations_snapshot s
LEFT JOIN recommendation_icon_overlay o ON o.id = s.id
LEFT JOIN recommend_vote_counts c ON c.suggestion_id = s.id
WHERE NOT EXISTS (
  SELECT 1 FROM recommend_suggestions l WHERE lower(l.url) = lower(s.url)
)
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.name AS name,
  l.url AS url,
  l.category AS category,
  l.summary AS summary,
  l.license AS license,
  l.author AS author,
  l.author_id AS author_id,
  CASE WHEN o.id IS NOT NULL THEN o.icon ELSE '' END AS icon,
  l.applied AS applied,
  l.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL THEN o.updated_at ELSE l.updated_at END AS updated_at,
  coalesce(c.agree_n, 0) AS agrees,
  coalesce(c.disagree_n, 0) AS disagrees,
  'local' AS snapshot_generation
FROM recommend_suggestions l
LEFT JOIN recommendation_icon_overlay o ON o.id = l.id
LEFT JOIN recommend_vote_counts c ON c.suggestion_id = l.id;
