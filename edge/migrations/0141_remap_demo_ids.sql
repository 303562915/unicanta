-- 0141：把样例贡献者从 990001–990007 改为当前正常递增号段 39700–39706；
-- 同时删掉这批样例账号生成的全部评论。先复制到新号再删旧行，迁移重放时保持幂等。

DELETE FROM comments
 WHERE author_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

INSERT OR IGNORE INTO identity_principal (user_id, display_name, created_at, last_seen_at)
SELECT CASE user_id
         WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
         WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
         WHEN '990007' THEN '39706'
       END,
       display_name, created_at, last_seen_at
  FROM identity_principal
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');
DELETE FROM identity_principal
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

INSERT OR IGNORE INTO identity_profile (user_id, model, codename, updated_at)
SELECT CASE user_id
         WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
         WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
         WHEN '990007' THEN '39706'
       END,
       model, codename, updated_at
  FROM identity_profile
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');
DELETE FROM identity_profile
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

INSERT OR IGNORE INTO identity_profile_extra (user_id, bio, has_avatar, avatar_at, updated_at)
SELECT CASE user_id
         WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
         WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
         WHEN '990007' THEN '39706'
       END,
       bio, has_avatar, avatar_at, updated_at
  FROM identity_profile_extra
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');
DELETE FROM identity_profile_extra
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

INSERT OR IGNORE INTO identity_device_meta (user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at)
SELECT CASE user_id
         WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
         WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
         WHEN '990007' THEN '39706'
       END,
       rom, rom_version, rom_build, ip_region, market_name, updated_at
  FROM identity_device_meta
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');
DELETE FROM identity_device_meta
 WHERE user_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

INSERT OR IGNORE INTO title_grant (owner, title, granted_at, expires_at)
SELECT CASE owner
         WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
         WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
         WHEN '990007' THEN '39706'
       END,
       title, granted_at, expires_at
  FROM title_grant
 WHERE owner IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');
DELETE FROM title_grant
 WHERE owner IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

UPDATE description_fixes
   SET author_id = CASE author_id
     WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
     WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
     WHEN '990007' THEN '39706'
   END
 WHERE author_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

UPDATE community_posts
   SET author_id = CASE author_id
     WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
     WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
     WHEN '990007' THEN '39706'
   END
 WHERE author_id IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

UPDATE sponsor_entries
   SET owner = CASE owner
     WHEN '990001' THEN '39700' WHEN '990002' THEN '39701' WHEN '990003' THEN '39702'
     WHEN '990004' THEN '39703' WHEN '990005' THEN '39704' WHEN '990006' THEN '39705'
     WHEN '990007' THEN '39706'
   END
 WHERE owner IN ('990001', '990002', '990003', '990004', '990005', '990006', '990007');

UPDATE identity_id_seq
   SET next_value = CASE WHEN next_value < 39707 THEN 39707 ELSE next_value END
 WHERE singleton = 1;
