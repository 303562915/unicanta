-- 赔钱机场换用新的邀请注册链接（快照行与本机直写行都更新）。
UPDATE airport_entries_snapshot
   SET url = 'https://xn--mes358aby2apfg.com/register?code=JEq76N5S&cover=sfw'
 WHERE id = '8' OR name = '赔钱机场';

UPDATE airport_entries
   SET url = 'https://xn--mes358aby2apfg.com/register?code=JEq76N5S&cover=sfw'
 WHERE id = '8' OR name = '赔钱机场';
