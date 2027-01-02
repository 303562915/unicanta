-- 「可以删 / 不可以删」这个投票加第三种表态：「不知道」（`can_remove is null`）。
--
-- 为什么加：这个投票直接显示成「X 人可以删 · 60%」，读的人拿它决定要不要动一个系统包。
-- 一个没见过、也没试过的包，本来就只有两个按钮可选——硬选一边就是往这个比例里塞一票噪声，
-- 而且这一票还会跟着机型数据一直留着。所以要有第三句话：我看过，但我说不准。
--
-- 三条规则（与级别修正的「不知道」一致）：
--   1. 「不知道」是一个合法表态，一人一包仍然只有一票，改主意就是改那一票；
--   2. 它**不进任何比例**：yes/no 只数 `can_remove` 的真假，`null` 天然被现有 filter 排除；
--      `unknown` / `all_unknown` 只是"有多少人说了不知道"，页面单独写一句，不参与分母；
--   3. 旧 APK 完全不受影响：`package_vote(…, boolean, …)` 原样保留，它只会写 true/false。
--
-- 客户端那一半：`PackageVerdict`（`data/community/PlanRepository.kt`）与
-- `AppDetailScreen` 的 `VoteBlock`（三个按钮）。
--
-- Run after 20261120120000_package_vote_model_scope.sql and 20261123170000_identity_token_batch2.sql.

-- ---------------------------------------------------------------- 表

-- 「不知道」就是 `can_remove` 为空：有这一行 = 表过态，空 = 说不准。
-- 之所以不新加一列，是因为现有所有统计都按 `can_remove` 的真假数票，
-- null 在这些 filter 里本来就不计（`count(*) filter (where can_remove)` / `where not can_remove`）。
alter table public.package_votes alter column can_remove drop not null;

-- ---------------------------------------------------------------- 读数

/**
 * 两个作用域（本机 / 全部机型）各自的 yes、no、unknown，外加按系统版本的明细。
 *
 * 与 20261120120000 那一版的差别只有三处：多 `unknown` / `all_unknown`，以及 `systems` 里
 * 每个版本多一个 `unknown`。yes/no 的算法一字没动——`null` 不满足 `where can_remove` 也不满足
 * `where not can_remove`，所以「不知道」自然不落在任何一边。
 */
create or replace function public.package_vote_counts(
    p_pkg text, p_model text default '', p_codename text default '',
    p_rom text default '', p_rom_version integer default 0
) returns jsonb language sql stable security definer set search_path = public as $$
    with scoped as (
        select v.can_remove, v.model, v.codename, v.rom, v.rom_version
        from package_votes v
        where v.pkg = p_pkg
    ), this_model as (
        -- 空 [p_model] = 调用方还报不出机型：那时不缩窄，整张表就是它的作用域，
        -- 而不是缩成一个读起来像"没人投票"的 0。
        select * from scoped
        where coalesce(p_model, '') = ''
           or (
               lower(model) = lower(coalesce(p_model, ''))
               and (coalesce(p_codename, '') = '' or lower(codename) = lower(p_codename))
           )
    ), device as (
        -- "这台手机" 仍然是 model + ROM + ROM 版本：同一机型另一个版本是参考，不是对它那一版的判决。
        select can_remove from this_model
        where coalesce(p_model, '') = ''
           or (rom = coalesce(p_rom, '') and rom_version = coalesce(p_rom_version, 0))
    ), systems as (
        select case rom
                   when 'hyperos' then 'HyperOS'
                   when 'miui' then 'MIUI'
                   when 'oneui' then 'One UI'
                   when 'coloros' then 'ColorOS'
                   when 'realmeui' then 'realme UI'
                   when 'originos' then 'OriginOS'
                   when 'funtouch' then 'Funtouch OS'
                   when 'magicos' then 'MagicOS'
                   when 'emui' then 'EMUI'
                   when 'oxygenos' then 'OxygenOS'
                   when 'nothingos' then 'Nothing OS'
                   else 'Android'
               end || case when rom_version > 0 and rom not in ('', 'android')
                           then ' ' || rom_version else '' end as label,
               count(*) filter (where can_remove) as yes,
               count(*) filter (where not can_remove) as no,
               count(*) filter (where can_remove is null) as unknown
        from this_model
        group by 1
    )
    select jsonb_build_object(
        'yes', (select count(*) from device where can_remove),
        'no', (select count(*) from device where not can_remove),
        'all_yes', (select count(*) from scoped where can_remove),
        'all_no', (select count(*) from scoped where not can_remove),
        'unknown', (select count(*) from device where can_remove is null),
        'all_unknown', (select count(*) from scoped where can_remove is null),
        'systems', coalesce((
            select jsonb_object_agg(
                label,
                jsonb_build_object('yes', yes, 'no', no, 'unknown', unknown)
            )
            from systems
        ), '{}'::jsonb)
    )
$$;

-- ---------------------------------------------------------------- 写入

/**
 * 投票（三态版）：[p_choice] 是 `yes` / `no` / `unknown`。
 *
 * 与 `package_vote(…, p_can_remove boolean, …)` 并存，不动旧签名——旧 APK 还在调它，多一个
 * 重载会让 PostgREST 报 "Could not choose the best candidate function"。
 * 身份取值、限速桶、设备字段的收口与旧版完全一致。
 */
create or replace function public.package_vote_choice(
    p_pkg text, p_voter text, p_choice text,
    p_brand text default '', p_model text default '', p_codename text default '',
    p_rom text default '', p_rom_version integer default 0, p_sdk integer default 0,
    p_token text default ''
) returns jsonb
language plpgsql security definer set search_path = public, private as $function$
declare
    choice_text text := lower(btrim(coalesce(p_choice, '')));
    -- 三态到布尔：unknown 存 null（表里 can_remove 已允许为空）。
    verdict boolean := case choice_text
                           when 'yes' then true
                           when 'no' then false
                           when 'unknown' then null
                       end;
    me text := coalesce(
        private.identity_of(p_token),
        nullif(left(btrim(coalesce(p_voter, '')), 120), '')
    );
begin
    perform private.throttle_write('package_vote', 30, 60);
    if length(coalesce(p_pkg, '')) = 0 then
        raise exception 'missing package' using errcode = '22023';
    end if;
    if me is null then
        raise exception 'missing voter' using errcode = '22023';
    end if;
    if choice_text not in ('yes', 'no', 'unknown') then
        raise exception 'bad choice' using errcode = '22023';
    end if;

    insert into package_votes (pkg, voter, can_remove, brand, model, codename, rom, rom_version, sdk)
    values (left(p_pkg, 200), me, verdict,
            left(coalesce(p_brand, ''), 60), left(coalesce(p_model, ''), 80),
            left(coalesce(p_codename, ''), 80), left(coalesce(p_rom, ''), 60),
            coalesce(p_rom_version, 0), coalesce(p_sdk, 0))
    on conflict (pkg, voter) do update
        set can_remove = excluded.can_remove,
            brand = excluded.brand,
            model = excluded.model,
            codename = excluded.codename,
            rom = excluded.rom,
            rom_version = excluded.rom_version,
            sdk = excluded.sdk,
            updated_at = now();

    return public.package_vote_counts(p_pkg, p_model, p_codename, p_rom, p_rom_version);
end;
$function$;

/**
 * 本机对 [p_pkg] 的表态：`yes` / `no` / `unknown`，没投过是 null。
 *
 * 旧入口 `package_my_vote` 返回 boolean，装不下「不知道」（null 分不清"没投"和"说不准"），
 * 所以另开一个 text 版；旧函数原样留着。
 */
create or replace function public.package_my_vote_choice(
    p_pkg text, p_voter text default '', p_token text default ''
) returns text
language sql stable security definer set search_path = public, private as $$
    select case
               when v.can_remove is null then 'unknown'
               when v.can_remove then 'yes'
               else 'no'
           end
      from package_votes v
     where v.pkg = p_pkg
       and v.voter = coalesce(
               nullif(btrim(private.identity_of(coalesce(p_token, ''))), ''),
               btrim(coalesce(p_voter, ''))
           )
     limit 1
$$;

-- ---------------------------------------------------------------- 权限

revoke all on function public.package_vote_choice(text, text, text, text, text, text, text, integer, integer, text) from public;
revoke all on function public.package_my_vote_choice(text, text, text) from public;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        grant execute on function public.package_vote_choice(text, text, text, text, text, text, text, integer, integer, text) to anon;
        grant execute on function public.package_my_vote_choice(text, text, text) to anon;
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        grant execute on function public.package_vote_choice(text, text, text, text, text, text, text, integer, integer, text) to authenticated;
        grant execute on function public.package_my_vote_choice(text, text, text) to authenticated;
    end if;
end $$;
