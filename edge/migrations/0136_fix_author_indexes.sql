-- 0136：用户列表按“是否提交过修正”筛选，补齐各修正表的 author_id 索引。
CREATE INDEX IF NOT EXISTS description_fixes_author_id_idx
  ON description_fixes(author_id);
CREATE INDEX IF NOT EXISTS description_fixes_snapshot_author_id_idx
  ON description_fixes_snapshot(author_id);
CREATE INDEX IF NOT EXISTS level_fixes_author_id_idx
  ON level_fixes(author_id);
CREATE INDEX IF NOT EXISTS level_fixes_snapshot_author_id_idx
  ON level_fixes_snapshot(author_id);
CREATE INDEX IF NOT EXISTS package_additions_author_id_idx
  ON package_additions(author_id);
CREATE INDEX IF NOT EXISTS package_additions_snapshot_author_id_idx
  ON package_additions_snapshot(author_id);
