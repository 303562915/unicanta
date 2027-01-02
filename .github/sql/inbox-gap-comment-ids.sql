-- 互动消息数据缺口审计（只读）：Supabase 评论 id 全集。
select string_agg(id::text, ',' order by id) as comment_ids from public.community_comments;
