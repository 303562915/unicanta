-- 只读：识别高频 RPC 的真实函数名 + plans_for 单次响应大小
select jsonb_pretty(jsonb_build_object(
  'top8_full_query', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls,
        'total_ms', round(total_exec_time::numeric, 0),
        'fn', (regexp_match(query, '"public"\.\"([a-z_0-9]+)\"\(\)'))[1]
      ) order by calls desc), '[]'::jsonb)
    from (select * from pg_stat_statements order by calls desc limit 8) q
  ),
  -- plans_for 响应大小（取一个真实 owner）
  'plans_for_sample', (
    select jsonb_build_object(
      'owner', o,
      'rows', cnt,
      'json_bytes', len
    ) from (
      select owner as o, count(*) as cnt,
             length(coalesce(jsonb_agg(t), '[]'::jsonb)::text) as len
        from public.plans_for((select owner from public.plans where owner <> '' limit 1)) t
       group by owner
    ) s
  ),
  -- 对比：plans_all 再量一次（确认 ~1MB）
  'plans_all_bytes', length(coalesce((select jsonb_agg(t)::text from public.plans_all() t), ''))
));
