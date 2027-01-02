-- 只读：量化 Realtime 用量（messages 日志 + subscription 连接）
select jsonb_pretty(jsonb_build_object(
  'realtime_messages_total', (
    select sum(n) from (
      select count(*)::bigint as n from realtime.messages
      union all select count(*)::bigint from realtime.messages_2026_12_07
      union all select count(*)::bigint from realtime.messages_2026_12_08
      union all select count(*)::bigint from realtime.messages_2026_12_09
      union all select count(*)::bigint from realtime.messages_2026_12_10
      union all select count(*)::bigint from realtime.messages_2026_12_11
      union all select count(*)::bigint from realtime.messages_2026_12_12
      union all select count(*)::bigint from realtime.messages_2026_12_13
    ) x
  ),
  'realtime_messages_bytes', (
    select sum(s) from (
      select pg_total_relation_size('realtime.messages')::bigint as s
      union all select pg_total_relation_size('realtime.messages_2026_12_07')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_08')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_09')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_10')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_11')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_12')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_13')::bigint
    ) y
  ),
  'realtime_messages_size_pretty', (
    select pg_size_pretty(sum(s)) from (
      select pg_total_relation_size('realtime.messages')::bigint as s
      union all select pg_total_relation_size('realtime.messages_2026_12_07')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_08')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_09')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_10')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_11')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_12')::bigint
      union all select pg_total_relation_size('realtime.messages_2026_12_13')::bigint
    ) z
  ),
  'realtime_subscription_rows', (select count(*) from realtime.subscription),
  'realtime_subscription_bytes', (select pg_total_relation_size('realtime.subscription')),
  -- realtime.messages 的列名，便于后续看 payload
  'realtime_messages_columns', (
    select coalesce(jsonb_agg(column_name order by ordinal_position), '[]'::jsonb)
    from information_schema.columns
    where table_schema = 'realtime' and table_name = 'messages'
  )
));
