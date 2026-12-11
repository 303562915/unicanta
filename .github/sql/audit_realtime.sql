-- 只读：量化 Realtime 用量（messages 日志 + subscription 连接）
select jsonb_pretty(jsonb_build_object(
  'realtime_messages_total', (
    select sum(n) from (
      select count(*) as n from realtime.messages
      union all
      select count(*) from realtime.messages_2026_12_07
      union all
      select count(*) from realtime.messages_2026_12_08
      union all
      select count(*) from realtime.messages_2026_12_09
      union all
      select count(*) from realtime.messages_2026_12_10
      union all
      select count(*) from realtime.messages_2026_12_11
      union all
      select count(*) from realtime.messages_2026_12_12
      union all
      select count(*) from realtime.messages_2026_12_13
    ) x
  ),
  'realtime_messages_bytes', (
    select sum(s) from (
      select pg_total_relation_size('realtime.messages') as s
      union all
      select pg_total_relation_size('realtime.messages_2026_12_07')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_08')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_09')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_10')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_11')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_12')
      union all
      select pg_total_relation_size('realtime.messages_2026_12_13')
    ) y
  ),
  'realtime_subscription_rows', (select count(*) from realtime.subscription),
  'realtime_schema_bytes', (select pg_size_pretty(sum(pg_total_relation_size(c.oid))) from pg_class c join pg_namespace ns on ns.oid = c.relnamespace where ns.nspname = 'realtime'),
  -- 每个消息扩展名（extension payload 大小分布）
  'realtime_messages_sample', (
    select coalesce(jsonb_agg(t order by t->>'extension' desc), '[]'::jsonb)
    from (
      select extension, count(*) as n
      from realtime.messages
      group by extension
      order by count(*) desc
      limit 10
    ) t
  )
));
