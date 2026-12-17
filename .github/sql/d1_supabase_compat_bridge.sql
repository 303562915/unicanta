-- D1 → Supabase 老客户端兼容桥：状态表 + 评论 outbox 防回环守卫（迁移号 0066 / 20261217）
--
-- 推送方式：按 AGENTS.md §10 手工走 Management API（本文件不进 Supabase 自动迁移）。
-- 推送前先用 pg_get_functiondef('private.capture_community_comment_outbox()'::regprocedure) 备份原函数。
-- 推送后：select private.d1_bridge_domain_state 全部为 enabled=false；由 lead 逐域启用。
--
-- 回滚：
--   1) update private.d1_bridge_domain_state set enabled = false;   -- 立即停写（桥只写启用的域）
--   2) 需要撤回已镜像数据时，按 private.d1_bridge_ledger 的 (domain, entity_key) 定向删除对应基表行；
--      先备份 public.* 相关行，再逐域核对行数。不要 drop 状态表（保留审计与幂等）。
--   3) 评论 outbox 守卫可保留（GUC 未设置时行为与原函数完全一致），或还原备份的函数定义。

create schema if not exists private;

create table if not exists private.d1_bridge_domain_state (
    domain         text primary key,
    enabled        boolean not null default false,
    last_run_at    timestamptz,
    last_success_at timestamptz,
    last_error     text,
    last_summary   jsonb not null default '{}'::jsonb
);

create table if not exists private.d1_bridge_ledger (
    domain           text not null,
    entity_key       text not null,
    source_hash      text not null,
    last_op          text not null check (last_op in ('upsert', 'delete')),
    first_applied_at timestamptz not null default now(),
    last_applied_at  timestamptz not null default now(),
    primary key (domain, entity_key)
);

create table if not exists private.d1_bridge_runs (
    run_id      text primary key,
    started_at  timestamptz not null default now(),
    finished_at timestamptz,
    mode        text not null,
    status      text not null,
    summary     jsonb not null default '{}'::jsonb,
    error       text
);

-- 所有域默认关闭；按 .github/scripts/d1-supabase-bridge.mjs 的 DOMAINS 名称种子。
insert into private.d1_bridge_domain_state (domain) values
    ('comments'), ('comment_likes'), ('plans'), ('plan_votes'),
    ('community_posts'), ('post_comments'), ('post_likes'), ('post_boosts'),
    ('shared_plans'), ('shared_plan_votes'), ('shared_plan_comments'),
    ('recommend_suggestions'), ('recommend_votes'),
    ('description_fixes'), ('description_fix_votes'),
    ('airport_entries'), ('airport_votes'), ('airport_ratings'),
    ('crowd_airports'), ('crowd_airport_pledges'),
    ('level_fixes'), ('level_fix_ballots'), ('level_fix_votes'),
    ('package_additions'), ('package_addition_votes'), ('package_votes'),
    ('sponsor_entries'), ('comment_hidden_overlay'), ('content_deletions')
on conflict (domain) do nothing;

-- 评论 outbox 触发器：桥事务里 set local canta.d1_bridge = 'on' 时跳过 capture，
-- 避免 D1→Supabase 写入被 outbox 再送回 D1，形成重复/回环。GUC 未设置时逐字保持原逻辑。
create or replace function private.capture_community_comment_outbox()
returns trigger
language plpgsql
security definer
set search_path to ''
as $function$
declare
    v_comment_id bigint;
    v_version bigint;
    v_payload jsonb;
begin
    if coalesce(current_setting('canta.d1_bridge', true), '') = 'on' then
        if tg_op = 'DELETE' then
            return old;
        end if;
        return new;
    end if;

    if tg_op = 'INSERT' then
        v_comment_id := new.id;
    else
        v_comment_id := old.id;
    end if;

    insert into private.comment_outbox_clock as c (comment_id, last_version)
    values (v_comment_id, 1)
    on conflict (comment_id) do update
        set last_version = c.last_version + 1
    returning last_version into v_version;

    if tg_op = 'INSERT' then
        v_payload := pg_catalog.jsonb_build_object(
            'kind', new.kind,
            'target', new.target,
            'parentSourceId', new.parent_id::text,
            'author', new.author,
            'deviceModel', new.device_model,
            'systemName', new.system_name,
            'body', new.body,
            'createdAt', pg_catalog.to_char(new.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
        );
        insert into private.comment_sync_outbox (
            event_type, source_id, aggregate_version, payload
        ) values (
            'comment.upsert', new.id::text, v_version, v_payload
        );
        return new;
    end if;

    v_payload := pg_catalog.jsonb_build_object(
        'deletedAt', pg_catalog.clock_timestamp()
    );
    insert into private.comment_sync_outbox (
        event_type, source_id, aggregate_version, payload
    ) values (
        'comment.delete', old.id::text, v_version, v_payload
    );
    return old;
end;
$function$;

-- 仅服务端 postgres（Management API）使用；不给 anon/authenticated 任何权限。
revoke all on table private.d1_bridge_domain_state from public, anon, authenticated;
revoke all on table private.d1_bridge_ledger from public, anon, authenticated;
revoke all on table private.d1_bridge_runs from public, anon, authenticated;
