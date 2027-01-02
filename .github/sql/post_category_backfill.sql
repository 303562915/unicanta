-- 把历史上没选话题的帖子补成「其它」。
--
-- 背景：发帖编辑器里那条属性条（选择话题 / 添加标签）之前整行丢了，话题面板没有入口，
-- 于是那段时间发出去的帖子 `category` 全是空串 —— 列表里一片分不出类别。
-- 现在发帖已经强制必选话题（见 PostsSection 的 publish 校验），这份 SQL 只补存量。
--
-- 不删数据：删帖是不可逆的，而这些帖子的正文还有用；补一个「其它」既让列表恢复秩序，
-- 作者之后也能在详情页「更多 → 编辑话题」里改成真话题。
--
-- 用法：gh workflow run apply-sql.yml -f path=.github/sql/post_category_backfill.sql

update public.community_posts
   set category = '其它'
 where coalesce(btrim(category), '') = '';

-- 核对：跑完之后这行必须返回 0。
select count(*) as posts_without_category
  from public.community_posts
 where coalesce(btrim(category), '') = '';
