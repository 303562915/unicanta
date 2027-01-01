-- 0143：删除虚拟样例用户的赞助记录（source='demo'），不影响真实用户赞助。
DELETE FROM sponsor_entries
 WHERE source = 'demo'
   AND owner IN ('39700', '39701', '39702', '39703', '39704', '39705', '39706');
