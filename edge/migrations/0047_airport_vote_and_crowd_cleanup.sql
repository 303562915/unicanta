-- 把 Supabase 上刚改的机场赞数同步进 D1 快照（83 良心云、90 Flybit 都到 13），并删除测试众筹。
UPDATE airport_entries_snapshot SET agrees = 13 WHERE id IN ('83', '90');
DELETE FROM crowd_airport_pledges WHERE crowd_id = '5';
DELETE FROM crowd_airports WHERE id = '5';
DELETE FROM crowd_airports_snapshot WHERE id = '5';
UPDATE snapshot_metadata SET row_count = 0 WHERE domain = 'crowd_airports';
