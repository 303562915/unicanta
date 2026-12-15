-- 诊断二：plan_catalog 在 PostgREST 那一层对客户端角色是否还可执行。
-- 只读。若 anon 失去 EXECUTE，App 拿到的是 401/404，界面就退化成「后端没有任何方案」。

select p.proname,
       pg_get_function_identity_arguments(p.oid) as args,
       r.rolname,
       has_function_privilege(r.oid, p.oid, 'execute') as can_execute
  from pg_proc p
  cross join pg_roles r
 where p.proname in ('plan_catalog', 'plan_catalog_realtime')
   and p.pronamespace = 'public'::regnamespace
   and r.rolname in ('anon', 'authenticated', 'service_role')
 order by p.proname, r.rolname;

-- 表级权限：catalog 依赖 plans / canta_users 等，若 RLS 或授权变了也会空。
select c.relname,
       r.rolname,
       has_table_privilege(r.oid, c.oid, 'select') as can_select,
       c.relrowsecurity as rls_enabled
  from pg_class c
  cross join pg_roles r
 where c.relname in ('plans', 'plan_votes', 'canta_users')
   and c.relnamespace = 'public'::regnamespace
   and r.rolname in ('anon', 'authenticated')
 order by c.relname, r.rolname;

-- 纯函数调用耗时：46 KB / 232 行如果慢到接近客户端 30 秒超时，慢网下就会必失败。
select count(*) as rows_now from plan_catalog();
