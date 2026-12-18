-- 再次清掉 edge live writes 留下的 `__probe crowd`（清理清单已补上众筹）。
DELETE FROM crowd_airport_pledges WHERE crowd_id IN (SELECT id FROM crowd_airports WHERE name LIKE '__probe%');
DELETE FROM crowd_airports WHERE name LIKE '__probe%';
DELETE FROM crowd_airports_snapshot WHERE name LIKE '__probe%';
