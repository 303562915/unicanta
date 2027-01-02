-- ============================================================
-- 出站流量审计（只读，单语句返回一个 JSON 对象，无副作用）
-- 用途：定位 25.99 GB Egress 的来源（Storage / Database / Realtime 的数据库侧证据）
-- ============================================================
select jsonb_pretty(jsonb_build_object(
  'generated_at', now(),

  -- 全库大小：证明 database egress 撑不起 25GB 的事实基础
  'db_total_size', (select pg_size_pretty(pg_database_size(current_database()))),

  -- 表大小 top15
  'table_sizes_top15', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'table', schemaname || '.' || relname,
        'size', pg_size_pretty(pg_total_relation_size(relid))
      ) order by pg_total_relation_size(relid) desc), '[]'::jsonb)
    from (select schemaname, relname, relid
            from pg_stat_user_tables
           order by pg_total_relation_size(relid) desc
           limit 15) t
  ),

  -- Storage 各 bucket 对象数与估算字节（chat-images 是重点）
  'storage_buckets', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'bucket', name,
        'objects', objects,
        'est_bytes', est_bytes,
        'est_size', pg_size_pretty(est_bytes),
        'oldest', oldest,
        'newest', newest
      ) order by est_bytes desc nulls last), '[]'::jsonb)
    from (
      select b.name,
             count(o.id) as objects,
             coalesce(sum(coalesce((o.metadata->>'size')::bigint,
                                   (o.metadata->>'contentLength')::bigint)), 0) as est_bytes,
             min(o.created_at) as oldest,
             max(o.created_at) as newest
        from storage.buckets b
        left join storage.objects o on o.bucket_id = b.id
       group by b.name
    ) s
  ),

  -- chat-images 里还残留多少对象（按月份分桶看尾巴）
  'chat_images_by_month', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'month', to_char(created_at, 'YYYY-MM'),
        'objects', n,
        'est_bytes', est_bytes,
        'est_size', pg_size_pretty(est_bytes)
      ) order by created_at), '[]'::jsonb)
    from (
      select date_trunc('month', o.created_at)::date as created_at,
             count(*) as n,
             coalesce(sum(coalesce((o.metadata->>'size')::bigint,
                                   (o.metadata->>'contentLength')::bigint)), 0) as est_bytes
        from storage.objects o
       where o.bucket_id = 'chat-images'
       group by date_trunc('month', o.created_at)::date
    ) m
  ),

  -- messages 按 kind 计数（图片消息有多少条）
  'messages_by_kind', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'kind', kind, 'n', n, 'oldest', oldest, 'newest', newest
      ) order by n desc), '[]'::jsonb)
    from (
      select kind, count(*) as n, min(created_at) as oldest, max(created_at) as newest
        from public.messages
       group by kind
    ) m
  ),

  -- pg_stat_statements 返回行最多（database egress 大头）
  'top_statements_by_rows', (
    select coalesce(jsonb_agg(jsonb_build_object(
        'calls', calls, 'rows', rows,
        'avg_ms', round((total_exec_time / calls)::numeric, 2),
        'query', left(query, 140)
      ) order by rows desc), '[]'::jsonb)
    from (select * from pg_stat_statements order by rows desc limit 12) q
  )
));
