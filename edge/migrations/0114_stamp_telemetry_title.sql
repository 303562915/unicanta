-- 0114: 印章「木马」改为「遥测」，门槛 10 票；给遥测方案 #428 的 24 个包补 10 票并锁定主章。
--
-- 锁定：package_stamps.manual = 1 时，后续普通投票不再覆盖已盖的主章；
-- 这样既保留各包原有社区票，也能让「遥测」作为管理侧标注稳定显示。

DROP TABLE IF EXISTS package_stamp_votes_new;
CREATE TABLE package_stamp_votes_new (
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  title TEXT NOT NULL CHECK (title IN ('毒瘤', '病毒', '远控', '遥测', '广告', '弹窗')),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  voter_name TEXT NOT NULL DEFAULT '' CHECK (length(voter_name) <= 40),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (pkg, voter)
) STRICT;

INSERT OR IGNORE INTO package_stamp_votes_new (pkg, title, voter, voter_name, created_at, updated_at)
SELECT pkg,
       CASE WHEN title = '木马' THEN '遥测' ELSE title END,
       voter,
       voter_name,
       created_at,
       updated_at
  FROM package_stamp_votes;

DROP TABLE package_stamp_votes;
ALTER TABLE package_stamp_votes_new RENAME TO package_stamp_votes;
CREATE INDEX IF NOT EXISTS package_stamp_votes_pkg_idx
  ON package_stamp_votes(pkg, title);

DROP TABLE IF EXISTS package_stamps_new;
CREATE TABLE package_stamps_new (
  pkg TEXT NOT NULL PRIMARY KEY CHECK (length(pkg) BETWEEN 1 AND 200),
  title TEXT NOT NULL CHECK (title IN ('毒瘤', '病毒', '远控', '遥测', '广告', '弹窗')),
  votes INTEGER NOT NULL CHECK (votes >= 0),
  applied_at TEXT NOT NULL CHECK (length(applied_at) = 27 AND substr(applied_at, 20, 1) = '.'
    AND substr(applied_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(applied_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  manual INTEGER NOT NULL DEFAULT 0 CHECK (manual IN (0, 1))
) STRICT;

INSERT OR IGNORE INTO package_stamps_new (pkg, title, votes, applied_at, manual)
SELECT pkg,
       CASE WHEN title = '木马' THEN '遥测' ELSE title END,
       votes,
       applied_at,
       0
  FROM package_stamps;

DROP TABLE package_stamps;
ALTER TABLE package_stamps_new RENAME TO package_stamps;

-- 遥测方案 #428 的 24 个包：每个包补 10 票「遥测」（系统标注身份，不冒用真实用户）。
WITH RECURSIVE seq(x) AS (
  SELECT 1
  UNION ALL
  SELECT x + 1 FROM seq WHERE x < 10
),
pkgs(pkg) AS (
  VALUES
    ('com.mobiletools.systemhelper'),
    ('com.oppo.ctautoregist'),
    ('com.coloros.regservice'),
    ('com.oplus.olc'),
    ('com.xiaomi.registration'),
    ('com.miui.dmregservice'),
    ('com.xiaomi.security.onetrack'),
    ('com.miui.misightservice'),
    ('com.miui.analytics'),
    ('com.vivo.devicereg'),
    ('com.huawei.android.UEInfoCheck'),
    ('com.huawei.android.AutoRegSms'),
    ('com.huawei.regservice'),
    ('com.hihonor.android.UEInfoCheck'),
    ('com.hihonor.android.AutoRegSms'),
    ('com.hihonor.regservice'),
    ('com.meizu.regservice'),
    ('cn.nubia.register'),
    ('cn.richinfo.dm'),
    ('com.bbk.iqoo.logsystem'),
    ('com.vivo.networkimprove'),
    ('com.vivo.nps'),
    ('com.vivo.epm'),
    ('com.vivo.magazine')
)
INSERT OR IGNORE INTO package_stamp_votes (pkg, title, voter, voter_name, created_at, updated_at)
SELECT p.pkg,
       '遥测',
       'telemetry-label-' || printf('%02d', seq.x),
       '遥测标注',
       strftime('%Y-%m-%dT%H:%M:%f000Z', 'now'),
       strftime('%Y-%m-%dT%H:%M:%f000Z', 'now')
  FROM pkgs p
 CROSS JOIN seq;

INSERT INTO package_stamps (pkg, title, votes, applied_at, manual)
SELECT v.pkg,
       '遥测',
       COUNT(*),
       strftime('%Y-%m-%dT%H:%M:%f000Z', 'now'),
       1
  FROM package_stamp_votes v
 WHERE v.title = '遥测'
   AND v.pkg IN (
     'com.mobiletools.systemhelper',
     'com.oppo.ctautoregist',
     'com.coloros.regservice',
     'com.oplus.olc',
     'com.xiaomi.registration',
     'com.miui.dmregservice',
     'com.xiaomi.security.onetrack',
     'com.miui.misightservice',
     'com.miui.analytics',
     'com.vivo.devicereg',
     'com.huawei.android.UEInfoCheck',
     'com.huawei.android.AutoRegSms',
     'com.huawei.regservice',
     'com.hihonor.android.UEInfoCheck',
     'com.hihonor.android.AutoRegSms',
     'com.hihonor.regservice',
     'com.meizu.regservice',
     'cn.nubia.register',
     'cn.richinfo.dm',
     'com.bbk.iqoo.logsystem',
     'com.vivo.networkimprove',
     'com.vivo.nps',
     'com.vivo.epm',
     'com.vivo.magazine'
   )
 GROUP BY v.pkg
HAVING true
ON CONFLICT(pkg) DO UPDATE SET
  title = excluded.title,
  votes = excluded.votes,
  applied_at = excluded.applied_at,
  manual = 1;
