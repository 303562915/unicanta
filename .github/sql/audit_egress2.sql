-- 只读：补充出站证据（realtime 用量 / stats_reset / 高频函数定性）
select jsonb_pretty(jsonb_build_object(
  'pg_stat_statements_reset', (select stats_reset from pg_stat_statements_info limit 1),

  -- realtime 是否留了用量痕迹
  'realtime_tables', (
    select coalesce(jsonb_agg(table_name order by table_name), '[]'::jsonb)
    from information_schema.tables
    where table_schema = 'realtime'
  ),
  'realtime_messages', (
    select to_regclass('realtime.messages') is not null as has_table
  ),

  -- 高频函数（按调用次数排序，定性出是哪些 RPC 在跑）
  'top_functions_by_calls', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls,
        'rows', rows,
        'avg_ms', round((total_exec_time / calls)::numeric, 2),
        'total_ms', round(total_exec_time::numeric, 0),
        'query_head', left(regexp_replace(query, '\s+', ' ', 'g'), 160)
      ) order by calls desc), '[]'::jsonb)
    from (select * from pg_stat_statements where calls > 100 order by calls desc limit 20) q
  ),

  -- 各 RPC 函数累计耗时 top（看谁在消耗数据库算力）
  'top_by_total_time', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls,
        'total_ms', round(total_exec_time::numeric, 0),
        'query_head', left(regexp_replace(query, '\s+', ' ', 'g'), 160)
      ) order by total_exec_time desc), '[]'::jsonb)
    from (select * from pg_stat_statements order by total_exec_time desc limit 10) q
  )
));
