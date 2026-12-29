-- 0132：推荐条目的 applied 必须以当前票数即时为准。
--
-- 旧视图直接透传 recommendations_snapshot.applied / recommend_suggestions.applied。
-- 投票达到 10 个认同且认同率 >= 80% 时，本地行会被结算更新，但快照行（历史上游行）
-- 不会更新，于是票数已经达标、页面仍显示「已达成条件，等待结算」。
--
-- 这里把两个分支都包进子查询，在云端读路径统一计算：
--   * 原本 applied = 1 的行保持 1（历史人工通过/旧门槛通过不降级）；
--   * 其余行按当前 agrees / disagrees 立即结算，和写入侧的 settled() 同一口径；
--   * 投票后缓存失效再读，云端结果覆盖本地缓存，无需等定时刷新。
--
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW。只改视图，不碰底层表或票数。

DROP VIEW IF EXISTS recommendations_visible;

CREATE VIEW recommendations_visible AS
SELECT
  r.id AS id,
  r.source_id_order AS source_id_order,
  r.name AS name,
  r.url AS url,
  r.category AS category,
  r.summary AS summary,
  r.license AS license,
  r.author AS author,
  r.author_id AS author_id,
  r.icon AS icon,
  CASE
    WHEN r.applied = 1 THEN 1
    WHEN r.agrees >= 10 AND r.agrees * 5 >= (r.agrees + r.disagrees) * 4 THEN 1
    ELSE 0
  END AS applied,
  r.created_at AS created_at,
  r.updated_at AS updated_at,
  r.agrees AS agrees,
  r.disagrees AS disagrees,
  r.snapshot_generation AS snapshot_generation
FROM (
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
  LEFT JOIN recommend_vote_counts c ON c.suggestion_id = l.id
) r;
