-- 帖子 Boost：撤掉自己发的那一条（删除）。
--
-- 为什么加它：`post_boost_add` 只负责发，唯一索引 `post_boosts_once_idx` 让同一个人对同一条
-- 帖子只能留一条 —— 发错字、改主意时就没有退路了。这里补一个删除口子，规则与 `post_delete`
-- 一致：**只认身份码，不认署名**（`author` 是自报的显示名，谁都能填别人的）。
--
-- 身份口径照 `post_boost_add`：`private.identity_of(p_token)` 认不出来就拒绝，不退回自报值
-- —— 删除是不可逆动作，宁可让老客户端删不掉，也不能让它按自报的 `author_id` 删别人的。
--
-- 用法：gh workflow run apply-sql.yml -f path=.github/sql/post_boost_delete.sql

-- ---------------------------------------------------------------- 写：删一条 boost

create or replace function public.post_boost_delete(
    p_boost_id bigint,
    p_token text default ''
) returns jsonb
language plpgsql
security definer
set search_path = public, private
as $$
declare
    -- 只认 token：删除不接收任何自报身份，认不出来就是 no_identity。
    who      text := coalesce(private.identity_of(p_token), '');
    owner_id text;
begin
    perform private.throttle_write('post_boost_delete', 20, 60);

    if who = '' then
        return jsonb_build_object('ok', false, 'reason', 'no_identity');
    end if;
    if p_boost_id is null then
        return jsonb_build_object('ok', false, 'reason', 'not_found');
    end if;

    select author_id into owner_id from public.post_boosts where id = p_boost_id;
    if not found then
        return jsonb_build_object('ok', false, 'reason', 'not_found');
    end if;
    -- 老数据里 `author_id` 可能是空串（匿名/迁移前的行）：空串永远不等于 who，落到 forbidden。
    if coalesce(owner_id, '') <> who then
        return jsonb_build_object('ok', false, 'reason', 'forbidden');
    end if;

    delete from public.post_boosts where id = p_boost_id;

    return jsonb_build_object('ok', true, 'id', p_boost_id);
end;
$$;

-- ---------------------------------------------------------------- grants

grant execute on function public.post_boost_delete(bigint, text) to anon, authenticated;

notify pgrst, 'reload schema';
