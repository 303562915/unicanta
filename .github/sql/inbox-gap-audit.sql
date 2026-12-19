-- 互动消息数据缺口审计（只读）：Supabase 侧各类来源的行数。
select 'community_comments' as t, count(*)::int as n from public.community_comments
union all select 'comment_likes', count(*)::int from public.comment_likes
union all select 'plan_votes', count(*)::int from public.plan_votes
union all select 'follows', count(*)::int from public.follows
union all select 'plans', count(*)::int from public.plans
union all select 'community_posts', count(*)::int from public.community_posts
union all select 'post_comments', count(*)::int from public.post_comments
union all select 'post_boosts', count(*)::int from public.post_boosts
order by 1;
