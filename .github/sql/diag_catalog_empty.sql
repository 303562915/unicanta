-- 诊断「选择机型」列表为空：plan_catalog() 到底还能不能返回数据。
-- 只读：不建表、不改函数、不写业务数据。结果由 apply-sql.yml 打印在 run 日志里。

select
  (select count(*) from pg_proc where proname = 'plan_catalog')            as fn_plan_catalog,
  (select count(*) from pg_proc where proname = 'plan_catalog_realtime')   as fn_realtime,
  (select count(*) from public.plans)                                      as plans_total,
  (select count(*) from public.canta_users)                                as users_total,
  (select count(*) from public.community_comments)                         as comments_total;

select count(*) as catalog_rows from plan_catalog();

select brand, model, market_name, rom, rom_version, plans, people
  from plan_catalog()
 order by plans desc
 limit 5;
