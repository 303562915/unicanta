-- 描述修正列表：本机行与投影行同 id 时只出本机那一行（本机是权威副本）。
-- 之前两段直接 UNION ALL，同一条修正会在 description_fixes_visible 里出现两次，
-- 客户端的 LazyColumn key = fix.id 直接抛重复 key 崩溃。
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
WHERE NOT EXISTS (
  SELECT 1 FROM description_fixes l WHERE l.id = s.id
)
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
