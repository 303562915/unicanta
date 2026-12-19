-- 互动消息数据缺口审计（只读）：评论 id 集合 + 关注关系。
select string_agg(id::text, ',' order by id) as comment_ids from public.community_comments;
select coalesce(json_agg(json_build_object('follower', follower, 'followee', followee, 'created_at', to_char(created_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')) order by follower, followee), '[]') as follows from public.follows;
