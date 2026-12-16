-- 0050：旧逐人票回灌后的并集视图口径 —— 快照 + 本地增量 − 基线。
--
-- 与 0044（机场）/ 0046（方案列表）同一个式子，只是本地表里现在既有 Supabase 历史行（带
-- baseline_* 标记）又有 CF 时代的新行（标记为空 / 0）：
--   * 方案票：s.votes + sum(active - baseline_present)
--   * 帖子赞：s.likes + sum(active - baseline_present)
--   * 包投票（三态）：s.yes_votes + 当前 yes − 基线 yes（基线方向保存在 baseline_can_remove，
--     baseline_present 用来区分「基线的不知道」与「非基线行」）；no / unknown 同理
--   * 描述修正 / 推荐 / 级别修正 / 包新增：s.agrees + 当前 agree=1 − 基线 agree=1，disagrees 同理
--   * 三维选票：每个 (包, 维度, 选项) 的快照票数 + 当前选中该项的行数 − 基线选中该项的行数
-- 本机专属行（投影里没有的 id / pkg / 选项）没有快照基线：按当前有效行直接计数。
-- 列名与列序逐字照 0015 / 0023 / 0025 / 0033 / 0042 / 0046 的现定义，app 的解析不受影响。
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW；可重复执行。

-- ---------------------------------------------------------------- 方案列表
DROP VIEW IF EXISTS plans_visible;

CREATE VIEW plans_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.title AS title,
  coalesce(json_extract(e.payload_json, '$.note'), s.note) AS note,
  s.brand AS brand,
  s.model AS model,
  s.codename AS codename,
  s.rom AS rom,
  s.rom_version AS rom_version,
  s.rom_build AS rom_build,
  s.sdk AS sdk,
  s.market_name AS market_name,
  s.packages_json AS packages_json,
  s.owner AS owner,
  s.owner_name AS owner_name,
  s.created_at AS created_at,
  s.rebooted_at AS rebooted_at,
  s.is_test AS is_test,
  s.votes + (SELECT coalesce(sum(v.active - v.baseline_present), 0)
               FROM plan_votes v WHERE v.plan_id = s.id) AS votes,
  s.comments + (SELECT count(*) FROM comments c
    WHERE c.kind = 'plan' AND c.target = s.id AND c.deleted_at IS NULL) AS comments,
  s.snapshot_generation AS snapshot_generation
FROM plans_snapshot s
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = s.id)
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
  p.market_name AS market_name,
  p.packages_json AS packages_json,
  p.owner AS owner,
  coalesce((SELECT i.display_name FROM identity_principal i WHERE i.user_id = p.owner), '') AS owner_name,
  p.created_at AS created_at,
  p.rebooted_at AS rebooted_at,
  p.is_test AS is_test,
  (SELECT count(*) FROM plan_votes v WHERE v.plan_id = p.id AND v.active = 1) AS votes,
  (SELECT count(*) FROM comments c
    WHERE c.kind = 'plan' AND c.target = p.id AND c.deleted_at IS NULL) AS comments,
  'local' AS snapshot_generation
FROM plans p
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id);

-- ---------------------------------------------------------------- 包投票（三态）
DROP VIEW IF EXISTS package_votes_visible;

CREATE VIEW package_votes_visible AS
SELECT
  s.pkg AS pkg,
  s.source_id_order AS source_id_order,
  s.yes_votes
    + (SELECT coalesce(sum(CASE WHEN v.can_remove = 1 THEN 1 ELSE 0 END), 0)
         - coalesce(sum(CASE WHEN v.baseline_present = 1 AND v.baseline_can_remove = 1 THEN 1 ELSE 0 END), 0)
         FROM package_votes v WHERE v.pkg = s.pkg) AS yes_votes,
  s.no_votes
    + (SELECT coalesce(sum(CASE WHEN v.can_remove = 0 THEN 1 ELSE 0 END), 0)
         - coalesce(sum(CASE WHEN v.baseline_present = 1 AND v.baseline_can_remove = 0 THEN 1 ELSE 0 END), 0)
         FROM package_votes v WHERE v.pkg = s.pkg) AS no_votes,
  s.unknown_votes
    + (SELECT coalesce(sum(CASE WHEN v.can_remove IS NULL THEN 1 ELSE 0 END), 0)
         - coalesce(sum(CASE WHEN v.baseline_present = 1 AND v.baseline_can_remove IS NULL THEN 1 ELSE 0 END), 0)
         FROM package_votes v WHERE v.pkg = s.pkg) AS unknown_votes,
  s.yes_votes + s.no_votes + s.unknown_votes
    + (SELECT count(*) - coalesce(sum(v.baseline_present), 0)
         FROM package_votes v WHERE v.pkg = s.pkg) AS total_votes,
  s.snapshot_generation AS snapshot_generation
FROM package_votes_snapshot s
UNION ALL
SELECT
  v.pkg AS pkg,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(v.rowid) AS TEXT))) || CAST(min(v.rowid) AS TEXT) AS source_id_order,
  sum(CASE WHEN v.can_remove = 1 THEN 1 ELSE 0 END) AS yes_votes,
  sum(CASE WHEN v.can_remove = 0 THEN 1 ELSE 0 END) AS no_votes,
  sum(CASE WHEN v.can_remove IS NULL THEN 1 ELSE 0 END) AS unknown_votes,
  count(*) AS total_votes,
  'local' AS snapshot_generation
FROM package_votes v
WHERE NOT EXISTS (SELECT 1 FROM package_votes_snapshot s WHERE s.pkg = v.pkg)
GROUP BY v.pkg;

-- ---------------------------------------------------------------- 描述修正列表
DROP VIEW IF EXISTS description_fixes_visible;

CREATE VIEW description_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.body AS body,
  s.note AS note,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.agrees
    + (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = s.id AND v.baseline_agree = 0) AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM description_fixes_snapshot s
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.pkg AS pkg,
  l.body AS body,
  l.note AS note,
  l.author AS author,
  l.author_id AS author_id,
  l.applied AS applied,
  (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = l.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM description_fix_votes v WHERE v.fix_id = l.id AND v.agree = 0) AS disagrees,
  l.created_at AS created_at,
  l.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM description_fixes l;

-- ---------------------------------------------------------------- 推荐条目列表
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
    + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.baseline_agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM recommendations_snapshot s
LEFT JOIN recommendation_icon_overlay o ON o.id = s.id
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
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM recommend_suggestions l
LEFT JOIN recommendation_icon_overlay o ON o.id = l.id;

-- ---------------------------------------------------------------- 级别修正列表
DROP VIEW IF EXISTS level_fixes_visible;

CREATE VIEW level_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.removal AS removal,
  s.impact AS impact,
  s.system_app AS system_app,
  s.notes_json AS notes_json,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL AND s.superseded_at IS NULL THEN o.published_at ELSE s.superseded_at END AS superseded_at,
  s.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL AND s.superseded_at IS NULL THEN o.published_at ELSE s.updated_at END AS updated_at,
  s.agrees
    + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.baseline_agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM level_fixes_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = s.id
UNION ALL
SELECT
  w.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(w.id)) || w.id AS source_id_order,
  w.pkg AS pkg,
  w.removal AS removal,
  w.impact AS impact,
  w.system_app AS system_app,
  CASE WHEN w.note = '' THEN '{}' ELSE json_object('zh', w.note, 'en', w.note) END AS notes_json,
  w.author AS author,
  w.author_id AS author_id,
  w.applied AS applied,
  w.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL AND w.superseded_at IS NULL THEN o.published_at ELSE w.superseded_at END AS superseded_at,
  w.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL AND w.superseded_at IS NULL THEN o.published_at ELSE w.updated_at END AS updated_at,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM level_fixes w
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = w.id
WHERE NOT EXISTS (SELECT 1 FROM level_fixes_snapshot s WHERE s.id = w.id);

-- ---------------------------------------------------------------- 三维度选票
DROP VIEW IF EXISTS level_fix_ballots_visible;

CREATE VIEW level_fix_ballots_visible AS
SELECT
  s.pkg AS pkg,
  s.dimension AS dimension,
  s.choice AS choice,
  s.votes
    + (SELECT count(*) FROM level_fix_ballots b
        WHERE b.pkg = s.pkg AND b.dimension = s.dimension AND b.choice = s.choice)
    - (SELECT count(*) FROM level_fix_ballots b
        WHERE b.pkg = s.pkg AND b.dimension = s.dimension AND b.baseline_choice = s.choice) AS votes,
  s.source_id_order AS source_id_order,
  s.snapshot_generation AS snapshot_generation
FROM level_fix_ballots_snapshot s
UNION ALL
SELECT
  b.pkg AS pkg,
  b.dimension AS dimension,
  b.choice AS choice,
  count(*) - coalesce(sum(CASE WHEN b.baseline_choice = b.choice THEN 1 ELSE 0 END), 0) AS votes,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(b.rowid) AS TEXT))) || CAST(min(b.rowid) AS TEXT) AS source_id_order,
  'local' AS snapshot_generation
FROM level_fix_ballots b
WHERE NOT EXISTS (
  SELECT 1 FROM level_fix_ballots_snapshot s
   WHERE s.pkg = b.pkg AND s.dimension = b.dimension AND s.choice = b.choice
)
GROUP BY b.pkg, b.dimension, b.choice;

-- ---------------------------------------------------------------- 包新增上报列表
DROP VIEW IF EXISTS package_additions_visible;

CREATE VIEW package_additions_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.name AS name,
  s.removal AS removal,
  s.notes AS notes,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  CASE WHEN o.id IS NOT NULL THEN 1 ELSE s.published END AS published,
  s.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL THEN o.published_at ELSE s.published_at END AS published_at,
  s.agrees
    + (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = s.id AND v.baseline_agree = 0) AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM package_additions_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = s.id
UNION ALL
SELECT
  a.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(a.id)) || a.id AS source_id_order,
  a.pkg AS pkg,
  a.name AS name,
  a.removal AS removal,
  a.notes AS notes,
  a.author AS author,
  a.author_id AS author_id,
  a.applied AS applied,
  CASE WHEN o.id IS NOT NULL THEN 1 ELSE a.published END AS published,
  a.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL THEN o.published_at ELSE a.published_at END AS published_at,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 0) AS disagrees,
  a.created_at AS created_at,
  a.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM package_additions a
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = a.id
WHERE NOT EXISTS (SELECT 1 FROM package_additions_snapshot s WHERE s.pkg = a.pkg);

-- ---------------------------------------------------------------- 帖子列表
DROP VIEW IF EXISTS posts_visible;

CREATE VIEW posts_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), s.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), s.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), s.author) AS author,
  s.author_id AS author_id,
  s.pinned AS pinned,
  s.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), s.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), s.tags_json) AS tags_json,
  s.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), s.updated_at) AS updated_at,
  s.comments AS comments,
  s.likes + (SELECT coalesce(sum(l.active - l.baseline_present), 0)
               FROM post_likes l WHERE l.post_id = s.id) AS likes,
  s.snapshot_generation AS snapshot_generation
FROM posts_snapshot s
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = s.id)
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), p.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), p.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), p.author) AS author,
  p.author_id AS author_id,
  p.pinned AS pinned,
  p.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), p.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), p.tags_json) AS tags_json,
  p.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), p.updated_at) AS updated_at,
  (SELECT count(*) FROM post_comments c WHERE c.post_id = p.id AND NOT EXISTS (
     SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = c.id)) AS comments,
  (SELECT count(*) FROM post_likes l WHERE l.post_id = p.id AND l.active = 1) AS likes,
  'local' AS snapshot_generation
FROM community_posts p
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id);
