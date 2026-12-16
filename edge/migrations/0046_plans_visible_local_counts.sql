-- 0046：`plans_visible` 的旧方案分支也要把 CF 本机新写入的票与评论加回基线。
--
-- 现状（0025 的定义）：快照分支只回 `s.votes` / `s.comments`（Supabase 迁过来时的基线），
-- 本机 `plan_votes` / `comments` 只在本机新方案分支里被统计。结果是：对一条旧方案投票/取消、
-- 或新发一条评论之后，写接口回包数对了，但刷新列表 / 详情读 `plans_visible` 还是旧数字，
-- 看起来像「投了没生效 / 评论没多」。
--
-- 快照基线已经包含 Supabase 时代的票与评论，所以这里只加本机增量（二者没有重叠：旧逐人票
-- 没有回灌，本机表只装 CF 时代的行）。列名与列序逐字照 0025，app 的解析不受影响。
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW。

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
  s.votes + (SELECT count(*) FROM plan_votes v WHERE v.plan_id = s.id) AS votes,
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
  (SELECT count(*) FROM plan_votes v WHERE v.plan_id = p.id) AS votes,
  (SELECT count(*) FROM comments c
    WHERE c.kind = 'plan' AND c.target = p.id AND c.deleted_at IS NULL) AS comments,
  'local' AS snapshot_generation
FROM plans p
LEFT JOIN content_edits e ON e.kind = 'plan' AND e.id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id);
