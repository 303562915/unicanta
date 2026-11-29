-- 核对「不知道」在 `package_votes` 上真的通了（配合 package_vote_unknown.sql）。
--
-- 造一个探针包 `__probe_unknown__`，跑完由 package_vote_unknown_cleanup.sql 删掉。
-- Management API 只回最后一个结果集，所以过程写进临时表，最后一条 select 一次性报出来。

create temp table _probe_result (key text primary key, value text);

-- 1) 投「不知道」：函数接受，行里 can_remove 是 null
insert into _probe_result
select 'unknown_accepted',
       (public.package_vote_choice(
           '__probe_unknown__', '__probe_unknown__', 'unknown',
           '', '__probe_unknown__', '', '', 0, 0, ''
       ) is not null)::text;

insert into _probe_result
select 'row_can_remove',
       coalesce((select can_remove::text from public.package_votes where pkg = '__probe_unknown__'), '<null>');

-- 2) 计数：unknown = 1，yes / no 都是 0（「不知道」不落进任何一边）
insert into _probe_result
select 'counts', public.package_vote_counts('__probe_unknown__', '', '', '', 0)::text;

-- 3) my_vote 能分出「不知道」
insert into _probe_result
select 'my_vote',
       coalesce(public.package_my_vote_choice('__probe_unknown__', '__probe_unknown__'), '<null>');

-- 4) 改成「可以删」：unknown 清零、yes 变 1（改票就是改那一行）
insert into _probe_result
select 'switch_to_yes',
       (public.package_vote_choice(
           '__probe_unknown__', '__probe_unknown__', 'yes',
           '', '__probe_unknown__', '', '', 0, 0, ''
       ) is not null)::text;

insert into _probe_result
select 'counts_after_yes', public.package_vote_counts('__probe_unknown__', '', '', '', 0)::text;

-- 5) 非法值被拒（抛异常），不让白名单被写松
do $$
begin
    begin
        perform public.package_vote_choice(
            '__probe_unknown__', '__probe_unknown__', 'bogus',
            '', '__probe_unknown__', '', '', 0, 0, ''
        );
        insert into _probe_result values ('bogus_rejected', 'false');
    exception when others then
        insert into _probe_result values ('bogus_rejected', 'true: ' || sqlerrm);
    end;
end $$;

select jsonb_object_agg(key, value) as report from _probe_result;
