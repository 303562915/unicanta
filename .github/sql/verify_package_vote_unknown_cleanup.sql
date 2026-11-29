-- 清掉 verify_package_vote_unknown.sql 造的探针行。
delete from public.package_votes where pkg = '__probe_unknown__' returning 'cleaned' as step;
