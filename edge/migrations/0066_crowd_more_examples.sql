-- 再加两条示例众筹，认筹一条后列表里还能看到别的；图标按名字匹配目录图标。
INSERT OR IGNORE INTO crowd_airports (
  id, name, url, share, summary, author, author_id, target, status,
  period, total_price, details, group_id, created_at, updated_at
) VALUES
(
  '1797480000000002',
  '良心云',
  'https://xn--9kqz23b19z.com/#/register?code=cf3kbbma',
  '¥2 / 人 / 月',
  '示例众筹：良心云月付合买，凑够 10 人一起开团。',
  '示例',
  '10003',
  10,
  'open',
  'month',
  20,
  '示例：凑够 10 人一起买月付，人均约 2 元。',
  NULL,
  '2026-12-17T14:00:00.000000Z',
  '2026-12-17T14:00:00.000000Z'
),
(
  '1797480000000003',
  '吹雪云',
  'https://xn--9kqs1lo79d.com/#/register?code=CwChUeoB',
  '¥2 / 人 / 月',
  '示例众筹：吹雪云月付合买，凑够 5 人一起开团。',
  '示例',
  '10003',
  5,
  'open',
  'month',
  10,
  '示例：凑够 5 人一起买月付，人均约 2 元。',
  NULL,
  '2026-12-17T14:00:00.000000Z',
  '2026-12-17T14:00:00.000000Z'
);

INSERT OR IGNORE INTO crowd_airport_pledges (crowd_id, owner, created_at) VALUES
  ('1797480000000002', 'demo_pledger', '2026-12-17T14:00:00.000000Z'),
  ('1797480000000003', 'demo_pledger', '2026-12-17T14:00:00.000000Z');
