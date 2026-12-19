-- 0085：赞助榜补录 #12209 / #20520 / #12734 各 3000 token（kind='ai'），写进 App 当前读取的 D1 本机权威表。
-- 与 Supabase public.sponsor_entries 同步补录（20261219125500），source='manual'。
-- 本机 id 用当前毫秒时间戳 *1000 派生（16 位十进制），与 edge 写侧 newLocalId 同一口径，不与投影的小整数 id 撞号。
-- 幂等：按主键 ON CONFLICT DO NOTHING，重复应用不会插第二条。

INSERT INTO sponsor_entries (
  id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
) VALUES
  ('1797655880802001', '12209', 'admin', 0, 3000, 'ai', '3000 token', 0, 0, 'manual', '2026-12-19T04:51:20.000000Z'),
  ('1797655880802002', '20520', '',      0, 3000, 'ai', '3000 token', 0, 0, 'manual', '2026-12-19T04:51:20.000000Z'),
  ('1797655880802003', '12734', '',      0, 3000, 'ai', '3000 token', 0, 0, 'manual', '2026-12-19T04:51:20.000000Z')
ON CONFLICT(id) DO NOTHING;
