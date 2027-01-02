-- 0058：`plans_visible` 快照分支的 `owner_name` 优先跟随 D1 的 `identity_principal.display_name`。
--
-- 背景：快照分支原来直接取 `s.owner_name`（Supabase 迁过来时固化的名字）。D1 的用户改名
-- （profile_name）只写 `identity_principal.display_name`，不回落 Supabase，所以旧方案（快照来源）
-- 一直显示旧名字，而本机新方案（本地分支）已经按 `identity_principal.display_name` 显示新名字。
--
-- 口径：
--   * 快照分支：按 `i.user_id = s.owner` 查 `identity_principal`，`display_name` 非空时覆盖，
--     没有行 / 空串时回落快照里的 `s.owner_name`；
--   * 本地分支：保持 0050 的 `coalesce((SELECT display_name ...), '')` 不动；
--   * 其余列名、列序、票数（快照基线 + `active - baseline_present` 增量）、评论数（0046 口径）
--     逐字照 0050 的现定义，读接口（snapshot-read 的 plans 路由等）不受影响。
-- 幂等：DROP VIEW IF EXISTS + CREATE VIEW；可重复执行。0058 在 0050 之后跑，依赖 0049 的
-- `plan_votes.active / baseline_present` 列。语句之间没有事务，DROP 与 CREATE 之间读接口会走
-- snapshot-read 现有的「视图不存在 → 退回投影表」降级路径，窗口极短。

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
