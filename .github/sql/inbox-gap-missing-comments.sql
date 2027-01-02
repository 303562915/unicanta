-- 互动消息数据缺口审计（只读）：补齐 D1 shadow 缺的 2 条评论。
select coalesce(json_agg(json_build_object(
  'id', id::text,
  'kind', kind,
  'target', target,
  'parent_id', coalesce(parent_id::text, ''),
  'author', coalesce(author, ''),
  'author_id', coalesce(author_id, ''),
  'device_model', coalesce(device_model, ''),
  'system_name', coalesce(system_name, ''),
  'body', coalesce(body, ''),
  'created_at', to_char(created_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
) order by id), '[]') as rows
from public.community_comments where id in (1834, 1835);
