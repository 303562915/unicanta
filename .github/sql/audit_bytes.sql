-- 只读：量几个大返回 RPC 的实际 JSON 字节数（database egress 的直接估算）
select jsonb_pretty(jsonb_build_object(
  'package_scores', (
    select jsonb_build_object(
      'rows', count(*),
      'json_bytes', length(coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text)
    ) from public.package_scores() t
  ),
  'plan_catalog', (
    select jsonb_build_object(
      'rows', count(*),
      'json_bytes', length(coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text)
    ) from public.plan_catalog() t
  ),
  'plans_all', (
    select jsonb_build_object(
      'rows', count(*),
      'json_bytes', length(coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text)
    ) from public.plans_all() t
  ),
  'recommend_suggestions', (
    select jsonb_build_object(
      'rows', count(*),
      'json_bytes', length(coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb)::text)
    ) from public.recommend_suggestions() t
  ),
  -- messages / conversations 需要入参，这里只给表级行数做参照
  'messages_rows', (select count(*) from public.messages),
  'conversations_rows', (select count(*) from public.conversations),
  'conversation_members_rows', (select count(*) from public.conversation_members),
  'canta_users_rows', (select count(*) from public.canta_users),
  'plans_rows', (select count(*) from public.plans),
  'package_votes_rows', (select count(*) from public.package_votes)
));
