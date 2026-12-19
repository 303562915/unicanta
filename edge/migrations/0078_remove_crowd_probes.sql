-- 清理 edge live smoke 留下的 __probe crowd 测试众筹及其认筹记录。
DELETE FROM crowd_airport_pledges WHERE crowd_id IN (SELECT id FROM crowd_airports WHERE name LIKE '__probe%');
DELETE FROM crowd_airports WHERE name LIKE '__probe%';
DELETE FROM crowd_airports_snapshot WHERE name LIKE '__probe%';
