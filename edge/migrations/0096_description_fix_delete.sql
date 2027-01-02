-- 描述修正的撤回 / 删除（0096）：作者本人可以删掉自己提交的修正。
--
-- `description_fixes_snapshot` 是 Supabase 投影，D1 这边删不掉；本机表 `description_fixes`
-- 也不能保证将来回灌后不再出现同 id。所以删除统一写一行墓碑，读侧视图两支都按它过滤：
--   * 本机行还会被 `submit-write.js` 直接 DELETE（连同它在 `description_fix_votes` 里的票）；
--   * 投影行只留下墓碑，下一次快照导入哪怕把它带回来，也读不到。
--
-- 不复用 0025 的 `content_deletions`：那张表的 kind CHECK 白名单只有 post / post_comment / plan，
-- 加一档得整表重建；单开一张小表与 0031 / 0034 的 overlay 做法一致，幂等也更简单。

CREATE TABLE IF NOT EXISTS description_fix_deletions (
  fix_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(fix_id) BETWEEN 1 AND 20 AND fix_id NOT GLOB '*[^0-9]*' AND substr(fix_id, 1, 1) <> '0'),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) <= 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 与 0093 同一组列、列序不变（读侧 `snapshot-read.js` 按名字取），只多两道墓碑过滤。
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
  AND NOT EXISTS (
  SELECT 1 FROM description_fix_deletions d WHERE d.fix_id = s.id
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
FROM description_fixes l
WHERE NOT EXISTS (
  SELECT 1 FROM description_fix_deletions d WHERE d.fix_id = l.id
);
