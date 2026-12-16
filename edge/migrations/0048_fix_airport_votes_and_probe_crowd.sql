-- 修正良心云在并集视图下的显示赞数：Supabase 侧共 12 个赞，CF D1 本地还有 1 个赞，加起来显示 13。
UPDATE airport_entries_snapshot SET agrees = 12 WHERE id = '83';

-- 清掉线上 D1 的测试众筹探针（__probe crowd），连同它们的认筹记录。
DELETE FROM crowd_airport_pledges WHERE crowd_id IN (SELECT id FROM crowd_airports WHERE name LIKE '__probe%');
DELETE FROM crowd_airports WHERE name LIKE '__probe%';
DELETE FROM crowd_airports_snapshot WHERE name LIKE '__probe%';
UPDATE snapshot_metadata SET row_count = (SELECT count(*) FROM crowd_airports_snapshot) WHERE domain = 'crowd_airports';
