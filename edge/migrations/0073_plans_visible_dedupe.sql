-- 0073：`plans_visible` 两支按 id 互斥，修「我的方案」重复 key 闪退。
--
-- 背景：本机经边缘新写的方案落在 D1 `plans`；D1→Supabase 兼容桥把它镜像进 Supabase 后，
-- 下一次 `plans_snapshot` 刷新又会把同一个 id 灌回来。0058 的视图两支是 UNION ALL，
-- 同一个 id 会从两支各出一行；`GET /api/v1/plans?owner=<id>` 把两行一起交给客户端，
-- Compose 的 `key = { "plan-${plan.id}" }` 撞 key，抛
-- IllegalArgumentException: Key "plan-<id>" was already used.
--
-- 口径：同一个 id 两边都在时只保留**本地分支**（本地行是这份方案的权威写入口，票数按
-- `plan_votes.active = 1` 现数、评论数按本地 `comments` 现数；快照分支的基线增量口径会把
-- 桥接过去的票再算一遍）。快照分支只输出 `plans` 里没有的行。其余列序、列名、票数、
-- 评论数、owner_name 口径逐字照 0058。
--
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW；可重复执行。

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
  coalesce(
    nullif((SELECT i.display_name FROM identity_principal i WHERE i.user_id = s.owner), ''),
    s.owner_name
  ) AS owner_name,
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
