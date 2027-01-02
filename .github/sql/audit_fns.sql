-- 只读：识别高频 RPC 的真实函数名
select jsonb_pretty(jsonb_build_object(
  'top12', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls,
        'total_ms', round(total_exec_time::numeric, 0),
        'fn', coalesce((regexp_match(query, '"public"\."([a-z_0-9]+)"\(\)'))[1],
                       (regexp_match(query, '"([a-z_0-9]+)"\(\)'))[1]),
        'head', left(regexp_replace(query, '\s+', ' ', 'g'), 90)
      ) order by calls desc), '[]'::jsonb)
    from (select * from pg_stat_statements where calls > 200 order by calls desc limit 12) q
  )
));
