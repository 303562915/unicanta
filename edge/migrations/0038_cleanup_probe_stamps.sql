-- 0038_cleanup_probe_stamps.sql
-- 修复印章验收探针的污染：verify-edge-live.mjs 以前每次跑都拿 tokenB 给真实包
-- `com.aistra.hail` 投「广告」。D1 里此前只有 12 条探针身份投的票，攒满门槛后把
-- 「广告」章真盖到了 Hail 上；这些不是用户票，要清掉。
-- 只删 2026-12-16 这 12 个探针身份投在 Hail 上的行（这些 voter 是随机 14/15 位数字，
-- 没有 voter_name，创建时间全部在 00:07–06:26 UTC），不碰其它任何包/其它任何票。
DELETE FROM package_stamp_votes
WHERE pkg = 'com.aistra.hail'
  AND title = '广告'
  AND voter IN (
    '114334669089491','135062951778662','15063562236757','197469068979759',
    '211579693810807','229687664501378','238530195717930','29136620686514',
    '46415671213432','50360722471008','58260017246864','79441263779194'
  )
  AND voter_name = '';
DELETE FROM package_stamps
WHERE pkg = 'com.aistra.hail'
  AND title = '广告'
  AND votes = 12
  AND applied_at = '2026-12-16T06:26:55.734000Z';
