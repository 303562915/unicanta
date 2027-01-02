-- 只读：拿高频语句的完整文本，识别函数名（前面被截断了）
select jsonb_pretty(jsonb_build_object(
  'top6_by_total_time', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls,
        'total_ms', round(total_exec_time::numeric, 0),
        'full', regexp_replace(query, '\s+', ' ', 'g')
      ) order by total_exec_time desc), '[]'::jsonb)
    from (select * from pg_stat_statements where total_exec_time > 50000 order by total_exec_time desc limit 6) q
  )
));
