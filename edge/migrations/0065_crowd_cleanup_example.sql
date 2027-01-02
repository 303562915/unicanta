-- 清空所有众筹（含测试探针与历史数据），保留一条「飞喵云」示例众筹。
DELETE FROM crowd_airport_pledges;
DELETE FROM crowd_airports;
DELETE FROM crowd_airports_snapshot;
UPDATE snapshot_metadata SET row_count = 0 WHERE domain = 'crowd_airports';

INSERT OR REPLACE INTO crowd_airports (
  id, name, url, share, summary, author, author_id, target, status,
  period, total_price, details, group_id, created_at, updated_at
) VALUES (
  '1797480000000001',
  '飞喵云',
  'https://feimiaoyun.xyz/#/register?code=d6BwB4fz',
  '¥9.9 / 人 / 月',
  '示例众筹：飞喵云月付合买，凑够 10 人一起开团。',
  '示例',
  '10003',
  10,
  'open',
  'month',
  99,
  '示例：凑够 10 人一起买月付，人均约 9.9 元；加入后等凑够人数开团。',
  NULL,
  '2026-12-17T14:00:00.000000Z',
  '2026-12-17T14:00:00.000000Z'
);

INSERT OR REPLACE INTO crowd_airport_pledges (crowd_id, owner, created_at)
VALUES ('1797480000000001', 'demo_pledger', '2026-12-17T14:00:00.000000Z');
