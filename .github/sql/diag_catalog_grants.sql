select p.proname as fn,
       pg_get_function_identity_arguments(p.oid) as args,
       r.rolname as role,
       has_function_privilege(r.oid, p.oid, 'execute') as can_execute
  from pg_proc p
  cross join pg_roles r
 where p.proname in ('plan_catalog', 'plan_catalog_realtime')
   and p.pronamespace = 'public'::regnamespace
   and r.rolname in ('anon', 'authenticated', 'service_role')
 order by p.proname, r.rolname;
