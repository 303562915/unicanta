-- 0138：把榜单示例贡献者落成 D1 里真实存在的身份与资料。
-- 所有插入均可重复执行；贡献行使用独立的高位数字 ID，不碰真实用户的数据。
-- 头像文件在 site/avatars/demo-*.png，客户端按身份号映射到这些静态头像。

INSERT OR IGNORE INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES
  ('990001', '林深', '2026-01-15T08:30:00.000Z', '2026-12-30T08:00:00.000Z'),
  ('990002', '晚风', '2026-02-03T10:20:00.000Z', '2026-12-29T21:40:00.000Z'),
  ('990003', 'Mori', '2026-02-18T14:10:00.000Z', '2026-12-29T13:10:00.000Z'),
  ('990004', '白昼', '2026-03-07T09:05:00.000Z', '2026-12-28T18:30:00.000Z'),
  ('990005', '予安', '2026-04-11T16:45:00.000Z', '2026-12-27T11:15:00.000Z'),
  ('990006', '七弦', '2026-05-09T07:30:00.000Z', '2026-12-26T20:20:00.000Z'),
  ('990007', '尘与星', '2026-06-20T12:00:00.000Z', '2026-12-25T17:05:00.000Z');

INSERT OR IGNORE INTO identity_profile (user_id, model, codename, updated_at) VALUES
  ('990001', 'Xiaomi 15', 'dada', '2026-12-30T08:00:00.000000Z'),
  ('990002', 'Xiaomi 14', 'houji', '2026-12-29T21:40:00.000000Z'),
  ('990003', 'Pixel 8 Pro', 'husky', '2026-12-29T13:10:00.000000Z'),
  ('990004', 'OnePlus 11', 'salami', '2026-12-28T18:30:00.000000Z'),
  ('990005', 'Galaxy S23', 'dm1q', '2026-12-27T11:15:00.000000Z'),
  ('990006', 'vivo X100', 'PD2309', '2026-12-26T20:20:00.000000Z'),
  ('990007', 'Xiaomi 13', 'fuxi', '2026-12-25T17:05:00.000000Z');

INSERT OR IGNORE INTO identity_device_meta
  (user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at) VALUES
  ('990001', 'HyperOS', 2, 'OS2.0.101.0.VOCCNXM', 'CN', '小米 15', '2026-12-30T08:00:00.000000Z'),
  ('990002', 'HyperOS', 1, 'OS1.0.45.0.UNCCNXM', 'CN', '小米 14', '2026-12-29T21:40:00.000000Z'),
  ('990003', 'Android', 15, 'AP4A.250105.002', 'CN', 'Pixel 8 Pro', '2026-12-29T13:10:00.000000Z'),
  ('990004', 'ColorOS', 14, 'CPH2449_14.0.0.600', 'CN', '一加 11', '2026-12-28T18:30:00.000000Z'),
  ('990005', 'One UI', 6, 'S918BXXU3BWJM', 'CN', 'Galaxy S23', '2026-12-27T11:15:00.000000Z'),
  ('990006', 'OriginOS', 4, 'PD2309_A_14.0.18.3.W10', 'CN', 'vivo X100', '2026-12-26T20:20:00.000000Z'),
  ('990007', 'HyperOS', 1, 'OS1.0.14.0.UMCCNXM', 'CN', '小米 13', '2026-12-25T17:05:00.000000Z');

INSERT OR IGNORE INTO identity_profile_extra
  (user_id, bio, has_avatar, avatar_at, updated_at) VALUES
  ('990001', '把折腾过的系统应用踩坑都整理成方案。', 1, '2026-12-30T08:00:00.000000Z', '2026-12-30T08:00:00.000000Z'),
  ('990002', '喜欢试用新系统，也爱帮别人补全描述。', 1, '2026-12-29T21:40:00.000000Z', '2026-12-29T21:40:00.000000Z'),
  ('990003', '专注流畅度与后台控制，持续修正社区信息。', 1, '2026-12-29T13:10:00.000000Z', '2026-12-29T13:10:00.000000Z'),
  ('990004', '希望每个刷机新手都能少走一点弯路。', 1, '2026-12-28T18:30:00.000000Z', '2026-12-28T18:30:00.000000Z'),
  ('990005', '偶尔写方案，偶尔做评论区的耐心解答者。', 1, '2026-12-27T11:15:00.000000Z', '2026-12-27T11:15:00.000000Z'),
  ('990006', '喜欢研究系统组件，分享实测结果。', 1, '2026-12-26T20:20:00.000000Z', '2026-12-26T20:20:00.000000Z'),
  ('990007', '从一条修正开始，让社区变得更好用。', 1, '2026-12-25T17:05:00.000000Z', '2026-12-25T17:05:00.000000Z');

INSERT OR IGNORE INTO title_grant (owner, title, granted_at, expires_at) VALUES
  ('990001', 'founder', '2026-12-05T08:00:00.000000Z', NULL),
  ('990001', 'staff', '2026-12-06T08:00:00.000000Z', NULL),
  ('990002', 'founder', '2026-12-05T09:00:00.000000Z', NULL),
  ('990003', 'founder', '2026-12-05T10:00:00.000000Z', NULL),
  ('990004', 'staff', '2026-12-06T09:00:00.000000Z', NULL);

WITH RECURSIVE
  demo(idx, uid, name, model, codename, rom, rom_ver, rom_build, plans_n, comments_n, fixes_n, posts_n, sponsors_n, pages_n) AS (
    VALUES
      (1, '990001', '林深', 'Xiaomi 15', 'dada', 'HyperOS', 2, 'OS2.0.101.0.VOCCNXM', 18, 216, 34, 9, 3, 40),
      (2, '990002', '晚风', 'Xiaomi 14', 'houji', 'HyperOS', 1, 'OS1.0.45.0.UNCCNXM', 14, 188, 27, 11, 2, 15),
      (3, '990003', 'Mori', 'Pixel 8 Pro', 'husky', 'Android', 15, 'AP4A.250105.002', 12, 143, 31, 8, 1, 15),
      (4, '990004', '白昼', 'OnePlus 11', 'salami', 'ColorOS', 14, 'CPH2449_14.0.0.600', 10, 126, 18, 14, 4, 15),
      (5, '990005', '予安', 'Galaxy S23', 'dm1q', 'One UI', 6, 'S918BXXU3BWJM', 8, 97, 22, 6, 2, 8),
      (6, '990006', '七弦', 'vivo X100', 'PD2309', 'OriginOS', 4, 'PD2309_A_14.0.18.3.W10', 7, 82, 19, 12, 1, 7),
      (7, '990007', '尘与星', 'Xiaomi 13', 'fuxi', 'HyperOS', 1, 'OS1.0.14.0.UMCCNXM', 6, 74, 13, 5, 1, 6)
  ),
  nums(x) AS (
    SELECT 1
    UNION ALL
    SELECT x + 1 FROM nums WHERE x < 216
  ),
  demo_posts(idx, uid, name, model, codename, rom, rom_ver, rom_build, plans_n, comments_n, fixes_n, posts_n, sponsors_n, pages_n) AS (
    SELECT * FROM demo
  )
INSERT OR IGNORE INTO plans
  (id, brand, model, market_name, codename, rom, rom_version, rom_build, sdk, title, note,
   packages_json, reboot_verified, rebooted_at, reporter, owner, is_test, proof_level, submit_ip, created_at, updated_at)
SELECT
  '889900' || printf('%02d', d.idx) || printf('%04d', n.x),
  'Xiaomi', d.model, d.model, d.codename, d.rom, d.rom_ver, d.rom_build, 35,
  d.name || '的精简方案 ' || n.x,
  '经过实际使用整理，保留了日常需要的功能。',
  '["com.android.chrome","com.google.android.youtube","com.example.unused"]',
  1,
  printf('2026-12-%02dT10:00:00.000000Z', 1 + (n.x % 28)),
  d.name, d.uid, 0, 'self-reported', '',
  printf('2026-12-%02dT10:00:00.000000Z', 1 + (n.x % 28)),
  printf('2026-12-%02dT10:00:00.000000Z', 1 + (n.x % 28))
FROM demo d JOIN nums n ON n.x <= d.plans_n;

WITH RECURSIVE
  demo(idx, uid, name, model, rom, comments_n, pages_n) AS (
    VALUES
      (1, '990001', '林深', 'Xiaomi 15', 'HyperOS', 216, 40),
      (2, '990002', '晚风', 'Xiaomi 14', 'HyperOS', 188, 15),
      (3, '990003', 'Mori', 'Pixel 8 Pro', 'Android', 143, 15),
      (4, '990004', '白昼', 'OnePlus 11', 'ColorOS', 126, 15),
      (5, '990005', '予安', 'Galaxy S23', 'One UI', 97, 8),
      (6, '990006', '七弦', 'vivo X100', 'OriginOS', 82, 7),
      (7, '990007', '尘与星', 'Xiaomi 13', 'HyperOS', 74, 6)
  ),
  nums(x) AS (
    SELECT 1
    UNION ALL
    SELECT x + 1 FROM nums WHERE x < 216
  )
INSERT OR IGNORE INTO comments
  (id, kind, target, parent_id, author, author_id, device_model, system_name, body, created_at, deleted_at, origin)
SELECT
  '889930' || printf('%02d', d.idx) || printf('%05d', n.x),
  'plan',
  '889940' || printf('%02d', d.idx) || printf('%04d', 1 + ((n.x - 1) % d.pages_n)),
  NULL, d.name, d.uid, d.model, d.rom,
  '这个页面整理得很细，按步骤处理后后台应用安静了不少。',
  printf('2026-11-%02dT12:00:00.000000Z', 1 + (n.x % 28)),
  NULL, 'local'
FROM demo d JOIN nums n ON n.x <= d.comments_n;

WITH RECURSIVE
  demo(idx, uid, name, fixes_n) AS (
    VALUES
      (1, '990001', '林深', 34), (2, '990002', '晚风', 27), (3, '990003', 'Mori', 31),
      (4, '990004', '白昼', 18), (5, '990005', '予安', 22), (6, '990006', '七弦', 19),
      (7, '990007', '尘与星', 13)
  ),
  nums(x) AS (
    SELECT 1 UNION ALL SELECT x + 1 FROM nums WHERE x < 34
  )
INSERT OR IGNORE INTO description_fixes
  (id, pkg, body, note, author, author_id, applied, created_at, updated_at)
SELECT
  '889950' || printf('%02d', d.idx) || printf('%04d', n.x),
  'com.demo.' || d.idx || '.pkg' || n.x,
  '补充说明：当前版本的描述与实际行为有出入，建议按实测结果更新。',
  '', d.name, d.uid, 0,
  printf('2026-11-%02dT09:00:00.000000Z', 1 + (n.x % 28)),
  printf('2026-11-%02dT09:00:00.000000Z', 1 + (n.x % 28))
FROM demo d JOIN nums n ON n.x <= d.fixes_n;

WITH RECURSIVE
  demo(idx, uid, name, posts_n) AS (
    VALUES
      (1, '990001', '林深', 9), (2, '990002', '晚风', 11), (3, '990003', 'Mori', 8),
      (4, '990004', '白昼', 14), (5, '990005', '予安', 6), (6, '990006', '七弦', 12),
      (7, '990007', '尘与星', 5)
  ),
  nums(x) AS (
    SELECT 1 UNION ALL SELECT x + 1 FROM nums WHERE x < 14
  )
INSERT OR IGNORE INTO community_posts
  (id, title, body, author, author_id, category, tags_json, pinned, locked, origin, created_at, updated_at)
SELECT
  '889960' || printf('%02d', d.idx) || printf('%04d', n.x),
  d.name || '的搞机记录 ' || n.x,
  '最近在这台设备上又整理了一轮系统应用，把不常用但占后台的服务关掉之后，切换应用和待机续航都稳定了不少，记录一下方便以后复查。',
  d.name, d.uid, 'system', '["精简","日常"]', 0, 0, 'local',
  printf('2026-11-%02dT10:00:00.000000Z', 1 + (n.x % 28)),
  printf('2026-11-%02dT10:00:00.000000Z', 1 + (n.x % 28))
FROM demo d JOIN nums n ON n.x <= d.posts_n;

WITH RECURSIVE
  demo(idx, uid, name, sponsors_n) AS (
    VALUES
      (1, '990001', '林深', 3), (2, '990002', '晚风', 2), (3, '990003', 'Mori', 1),
      (4, '990004', '白昼', 4), (5, '990005', '予安', 2), (6, '990006', '七弦', 1),
      (7, '990007', '尘与星', 1)
  ),
  nums(x) AS (
    SELECT 1 UNION ALL SELECT x + 1 FROM nums WHERE x < 4
  )
INSERT OR IGNORE INTO sponsor_entries
  (id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at)
SELECT
  '889970' || printf('%02d', d.idx) || printf('%04d', n.x),
  d.uid, d.name, 10 + n.x, 0, 'money', '支持社区持续维护。', 0, 0, 'demo',
  printf('2026-11-%02dT08:00:00.000000Z', 1 + (n.x % 28))
FROM demo d JOIN nums n ON n.x <= d.sponsors_n;
