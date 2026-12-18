-- 0075：`plans_visible` 的投影分支支持整套方案字段的 `content_edits` 覆盖。
--
-- 背景：带 `p_id` 更新方案时，`content-write.js` 只会 UPDATE 本机表 `plans`。迁移前留在
-- Supabase / `plans_snapshot` 里的老方案（本机 `plans` 没有这一行）改不动：404 回落 Supabase
-- 402，用户看到「重新上传了但方案没更新」。
--
-- 做法：`submitPlan` 对这类老方案把更新后的字段写进 `content_edits(kind='plan')`，这里把
-- 投影分支的列逐项用 `coalesce(json_extract(...), 投影原值)` 盖上去；本机分支不变。
-- 票数、评论数、身份归属仍按 0073 的口径，不丢基线；同一 id 仍是本地分支优先（0073 去重）。
--
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW；可重复执行。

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
  coalesce(json_extract(e.payload_json, '$.market_name'), s.market_name) AS market_name,
  coalesce(json_extract(e.payload_json, '$.packages_json'), s.packages_json) AS packages_json,
  s.owner AS owner,
  coalesce(
    nullif((SELECT i.display_name FROM identity_principal i WHERE i.user_id = s.owner), ''),
    s.owner_name
  ) AS owner_name,
  s.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.rebooted_at'), s.rebooted_at) AS rebooted_at,
  coalesce(json_extract(e.payload_json, '$.is_test'), s.is_test) AS is_test,
  s.votes + (SELECT coalesce(sum(v.active - v.baseline_present), 0)
               FROM plan_votes v WHERE v.plan_id = s.id) AS votes,
  s.comments + (SELECT count(*) FROM comments c
    WHERE c.kind = 'plan' AND c.target = s.id AND c.deleted_at IS NULL) AS comments,
  s.snapshot_generation AS snapshot_generation
FROM plans_snapshot s
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = s.id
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
