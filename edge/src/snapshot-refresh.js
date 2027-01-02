// 把 Supabase 的 13 个公开投影刷新进 D1，跑在 Worker 自己的 cron 里。
//
// 为什么要搬进来：GitHub Actions 的 `cron: */30 * * * *` 实测会长时间不触发（连续 2.5 小时没有
// 一轮，`X-Snapshot-Age-Seconds` 涨到 6300+ 秒）。客户端超过 12 小时就退回 Supabase 真源，于是
// 投影会慢慢作废。Worker 自己已经有 cron（`index.js` 的 `scheduled()`），并进去就完全不依赖 GitHub。
//
// 语义与 `edge/scripts/refresh-snapshots.mjs` 一致（域规格共用 `snapshot-domains.js`，没有第二份）：
//   1. 源侧只读 Supabase 管理 SQL 通道（PostgREST 数据面 402，不用它），写侧只用 D1 binding；
//      `package_scores` 例外：它从 D1 本地 `telemetry_events` 聚合（见 snapshot-domains.js）；
//   2. 先把 13 个域全部规划完，任一域失败就一个字节都不写；
//   3. 每域分批 upsert + 删幽灵行，语句按 100 参数 / 50 行 / 100 KB 切；
//   4. 回读每张表的 `count(*)`，与源行数不一致就整轮失败；
//     空源保护：源返回 0 行而 D1 该域非空时整轮失败、保留投影（`SNAPSHOT_REFRESH_ALLOW_EMPTY`
//     显式列 domain 才允许合法清空；`SNAPSHOT_REFRESH_FREEZE=1` 整轮跳过）；
//   5. 只有 13 个域全部成功且行数自洽，才写 `snapshot_metadata`（`loaded_at` 是提交标记）。
//   6. 源故障降级 / 本地冻结（策略见 `snapshot-domains.js` 的 `resolveRefreshPolicy`）：
//      默认 `SNAPSHOT_REFRESH_STALE_FALLBACK` 未设置 = 某域 Supabase 请求失败时只用该域 D1 现有快照行
//      作为源（`frozenPlan`，行不变、空源守卫照旧、其他域正常更新）；`=1`/`SNAPSHOT_SOURCE_MODE=local`
//      不请求 Supabase 全部远程域本地冻结；`=0` 关闭降级、源失败整轮严格失败。
//      fallback 域在摘要里带 `fallback: true` / `fallbackReason`，顶层 `fallbackDomains` 列出；
//      `package_scores` / `package_scores_rom` 的 d1 本地源逻辑不变。
//
// 与脚本唯一的差别是失败形态：`scheduled()` 里不能让一个域把整轮 invocation 拖垮，所以这里
// **不抛异常**，所有失败都落进返回的摘要里；`ok: false` 时 `loaded_at` 原地不动，age 继续变老，
// 客户端照常退走真源。fallback 域的 `loaded_at` 仍会推进（客户端继续用冻结快照，避免回退到挂掉的
// Supabase），因此日志/摘要必须明确区分 fallback 与真实源更新。

import {
  DOMAINS,
  buildDelete,
  buildUpsert,
  canonical,
  chunkRows,
  emptySourceGuard,
  frozenPlan,
  isRefreshFrozen,
  keyOf,
  parseAllowEmpty,
  resolveRefreshPolicy,
} from "./snapshot-domains.js";

const DEFAULT_PROJECT_REF = "axuhfogeovtsbxokqccf";
// Worker 里等太久只会白烧 CPU；一轮被掐掉就当整轮失败，`loaded_at` 不动，下个 cron 再来。
const SOURCE_TIMEOUT_MS = 20_000;
const DEFAULT_BUDGET_MS = 20_000;
const MAX_ERROR_CHARS = 400;

const MANIFEST_SQL = `INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
   VALUES (?, ?, ?, ?, ?)
   ON CONFLICT(domain) DO UPDATE SET
     generation = excluded.generation,
     row_count = excluded.row_count,
     source_updated_at = excluded.source_updated_at,
     loaded_at = excluded.loaded_at`;

/** `sync-20261215T142530Z`：与脚本同格式，读日志时两边对得上。 */
export function generationStamp(nowMs) {
  return `sync-${new Date(nowMs).toISOString().replace(/[-:]/g, "").replace(/\.\d{3}Z$/, "Z")}`;
}

/** env 里给的是字符串；读不出数就退回默认，不因为一个坏 var 让整轮跳过。 */
function numberFrom(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n >= 0 ? n : fallback;
}

function messageOf(error) {
  const raw = error instanceof Error ? error.message : String(error);
  return raw.slice(0, MAX_ERROR_CHARS);
}

function sourceUrl(env) {
  const ref = env.SUPABASE_PROJECT_REF || DEFAULT_PROJECT_REF;
  return `https://api.supabase.com/v1/projects/${ref}/database/query`;
}

/**
 * 源侧一条 SQL。用管理通道而不是 PostgREST：数据面现在 402，管理通道能通。
 * token 只在 header 里，永远不进日志、不进摘要、不进错误文本。
 */
async function readSource(env, domain, fetchImpl) {
  // package_scores 的源在 D1 本地（telemetry_events 聚合 + 基线保留），不经过 Supabase。
  if (domain.source === "d1") {
    if (typeof domain.localSql !== "string" || domain.localSql === "") {
      throw new Error(`domain ${domain.domain}: source is d1 but localSql is missing`);
    }
    return selectRows(env, domain.localSql);
  }
  if (typeof domain.sourceSql !== "string" || domain.sourceSql === "") {
    throw new Error(`domain ${domain.domain}: sourceSql is missing`);
  }
  const response = await fetchImpl(sourceUrl(env), {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${env.SUPABASE_ACCESS_TOKEN}`,
    },
    body: JSON.stringify({ query: domain.sourceSql }),
    signal: AbortSignal.timeout(SOURCE_TIMEOUT_MS),
  });
  const raw = await response.text();
  if (!response.ok) throw new Error(`supabase HTTP ${response.status}: ${raw.slice(0, 300)}`);
  let payload;
  try {
    payload = JSON.parse(raw);
  } catch {
    throw new Error("supabase: response was not JSON");
  }
  if (!Array.isArray(payload)) throw new Error("supabase: unexpected response shape");
  return payload;
}

function statementOf(env, sql, params) {
  const statement = env.DB.prepare(sql);
  return params && params.length > 0 ? statement.bind(...params) : statement;
}

async function selectRows(env, sql, params) {
  const result = await statementOf(env, sql, params).all();
  if (!result || !Array.isArray(result.results)) throw new Error("d1: unexpected result shape");
  return result.results;
}

async function writeStatement(env, sql, params) {
  const result = await statementOf(env, sql, params).run();
  // 有的实现把失败放在返回值里而不是抛异常，两种都要当成失败。
  if (result && result.success === false) {
    throw new Error(`d1 write failed: ${JSON.stringify(result.error ?? result).slice(0, 200)}`);
  }
}

async function countRows(env, table) {
  const rows = await selectRows(env, `SELECT count(*) AS n FROM ${table}`);
  return Number(rows[0]?.n ?? 0);
}

/**
 * 规划一个域：读源、读 D1、算出插入/更新/删除。不写任何东西。
 *
 * 源失败降级 / 本地冻结：远程域在 `policy.local` 时完全不请求 Supabase；默认策略下单个域请求失败
 * （HTTP/网络/超时/额度）时也只有该域改用 D1 现有快照行作为源（`frozenPlan`，行不变）。
 * 源成功返回 0 行仍走空源守卫，不会被降级绕过。
 */
async function planDomain(env, domain, fetchImpl, allowEmpty, policy) {
  const remote = domain.source !== "d1";
  let sourceRows = null;
  let fallbackReason = null;
  if (remote && policy.local) {
    fallbackReason = policy.localReason;
  } else if (remote) {
    try {
      sourceRows = await readSource(env, domain, fetchImpl);
    } catch (error) {
      if (policy.staleFallback === "on-failure" && typeof domain.sourceSql === "string" && domain.sourceSql !== "") {
        fallbackReason = messageOf(error);
      } else {
        throw error;
      }
    }
  } else {
    sourceRows = await readSource(env, domain, fetchImpl);
  }

  const live = await selectRows(env, `SELECT ${domain.columns.join(", ")} FROM ${domain.table}`);
  if (sourceRows === null) {
    const plan = frozenPlan(domain, live);
    plan.fallbackReason = fallbackReason;
    return plan;
  }

  if (domain.sourceLimit && sourceRows.length >= domain.sourceLimit) {
    throw new Error(
      `源返回 ${sourceRows.length} 行，达到投影的 ${domain.sourceLimit} 行上限；快照会静默丢行，先抬高投影上限`,
    );
  }

  // 空源 + 非空 D1 更像查询坏了而不是真的被清空，宁可整轮失败也不删投影；显式白名单可放行。
  const blocked = emptySourceGuard(domain.domain, sourceRows.length, live.length, allowEmpty);
  if (blocked) throw new Error(blocked);

  const liveByKey = new Map(live.map((row) => [keyOf(domain, row), row]));
  const inserts = [];
  const updates = [];
  const sourceKeys = new Set();
  let unchanged = 0;
  let sourceUpdatedAt = "";
  for (const sourceRow of sourceRows) {
    const values = domain.map(sourceRow);
    const key = keyOf(domain, values);
    sourceKeys.add(key);
    const existing = liveByKey.get(key);
    // 已在投影里的行保留原分页键：重编号会让同批两条行抢 UNIQUE(source_id_order)，也会把
    // 客户端正在翻的游标抽走。
    if (existing) values.source_id_order = existing.source_id_order;
    const at = values.updated_at || values.created_at || "";
    if (at > sourceUpdatedAt) sourceUpdatedAt = at;
    if (!existing) inserts.push({ key, values });
    else if (canonical(domain, existing) !== canonical(domain, values)) updates.push({ key, values });
    else unchanged += 1;
  }

  const deletions = live
    .filter((row) => !sourceKeys.has(keyOf(domain, row)))
    .map((row) => {
      const keyValues = {};
      for (const column of domain.key) keyValues[column] = row[column];
      return { key: keyOf(domain, row), values: keyValues };
    });

  return {
    domain,
    sourceCount: sourceRows.length,
    d1CountBefore: live.length,
    inserts,
    updates,
    deletions,
    unchanged,
    sourceUpdatedAt,
    fallback: false,
    fallbackReason: null,
  };
}

async function applyPlan(env, plan, generation) {
  const domain = plan.domain;
  let statements = 0;
  for (const batch of chunkRows([...plan.inserts, ...plan.updates], domain.columns.length)) {
    const { sql, params } = buildUpsert(domain, batch.map((row) => row.values), generation);
    await writeStatement(env, sql, params);
    statements += 1;
  }
  for (const batch of chunkRows(plan.deletions, domain.key.length)) {
    const { sql, params } = buildDelete(domain, batch.map((row) => row.values));
    await writeStatement(env, sql, params);
    statements += 1;
  }
  return statements;
}

/** 最短间隔：cron 每 2 分钟一次，不必每轮都去读 13 个域。0 = 不设防（默认，宁可显式配置）。 */
async function tooSoon(env, minIntervalSeconds, nowMs) {
  if (!(minIntervalSeconds > 0) || !env.DB?.prepare) return false;
  try {
    const row = await env.DB.prepare("SELECT max(loaded_at) AS at FROM snapshot_metadata").first();
    const at = typeof row?.at === "string" ? Date.parse(row.at) : Number.NaN;
    return Number.isFinite(at) && nowMs - at < minIntervalSeconds * 1000;
  } catch {
    // 清单读不到就不当"刚刷过"，正常走一轮。
    return false;
  }
}

function finish(summary, started) {
  summary.totalDurationMs = Date.now() - started;
  summary.failed = summary.domains.filter((entry) => !entry.ok).length;
  summary.fallbackDomains = summary.domains
    .filter((entry) => entry.fallback)
    .map((entry) => ({ domain: entry.domain, reason: entry.fallbackReason }));
  if (summary.fallbackDomains.length > 0) {
    console.warn(
      `[snapshot-refresh] fallback domains (D1 snapshot frozen, source not refreshed): ` +
        summary.fallbackDomains.map((item) => `${item.domain}: ${item.reason}`).join("; "),
    );
  }
  return summary;
}

/**
 * 跑一轮刷新。永不抛异常：失败写进摘要（`ok: false` + 每域 `error`），`loaded_at` 不动。
 *
 * options:
 *   fetchImpl           注入用（测试 / 本地）
 *   budgetMs            整轮墙钟预算，0 = 不限；超预算的域记 `budget_exhausted` 并算失败
 *   minIntervalSeconds  距上次 `loaded_at` 不到这么多秒就整轮跳过
 */
export async function refreshSnapshots(env = {}, options = {}) {
  const started = Date.now();
  const fetchImpl = options.fetchImpl ?? fetch;
  const budgetMs = options.budgetMs ?? numberFrom(env.SNAPSHOT_REFRESH_BUDGET_MS, DEFAULT_BUDGET_MS);
  const minIntervalSeconds = options.minIntervalSeconds ?? numberFrom(env.SNAPSHOT_REFRESH_MIN_INTERVAL_SECONDS, 0);
  const allowEmpty = parseAllowEmpty(options.allowEmpty ?? env.SNAPSHOT_REFRESH_ALLOW_EMPTY);
  const policy = resolveRefreshPolicy(env, options);
  const summary = {
    ok: false,
    generation: generationStamp(started),
    loadedAt: null,
    failed: 0,
    domains: [],
    fallbackDomains: [],
    sourceMode: policy.sourceMode,
    staleFallback: policy.staleFallback,
    totalDurationMs: 0,
    error: null,
  };

  // 冻结开关：整轮跳过，不读源、不写 D1、不动 loaded_at。
  if (isRefreshFrozen(env, options)) {
    return { ...summary, skipped: true, reason: "frozen" };
  }

  // 没 D1 binding 不能跑；source 模式还需要 Supabase token（local 模式不请求 Supabase，token 可省）。
  if (
    !env.DB?.prepare ||
    (policy.sourceMode !== "local" &&
      (typeof env.SUPABASE_ACCESS_TOKEN !== "string" || env.SUPABASE_ACCESS_TOKEN === ""))
  ) {
    return { ...summary, skipped: true, reason: "not_configured" };
  }

  const deadline = started + budgetMs;
  const expired = () => budgetMs > 0 && Date.now() > deadline;

  try {
    if (await tooSoon(env, minIntervalSeconds, started)) {
      return { ...summary, skipped: true, reason: "interval_guard" };
    }

    // 1. 全轮规划，顺序恒为 DOMAINS 顺序。任一域失败就一个字节都不写。
    const entries = [];
    const plans = [];
    for (const domain of DOMAINS) {
      const entry = {
        domain: domain.domain,
        ok: false,
        durationMs: 0,
        error: null,
        fallback: false,
        fallbackReason: null,
        source: domain.source === "d1" ? "d1" : "supabase",
      };
      entries.push(entry);
      if (expired()) {
        entry.error = "budget_exhausted";
        continue;
      }
      const at = Date.now();
      try {
        const plan = await planDomain(env, domain, fetchImpl, allowEmpty, policy);
        plans.push(plan);
        Object.assign(entry, {
          ok: true,
          sourceCount: plan.sourceCount,
          inserted: plan.inserts.length,
          updated: plan.updates.length,
          unchanged: plan.unchanged,
          deleted: plan.deletions.length,
          sourceUpdatedAt: plan.sourceUpdatedAt,
          fallback: Boolean(plan.fallback),
          fallbackReason: plan.fallback ? plan.fallbackReason : null,
          source: plan.fallback ? "d1-frozen" : domain.source === "d1" ? "d1" : "supabase",
        });
      } catch (error) {
        entry.error = messageOf(error);
      }
      entry.durationMs = Date.now() - at;
    }
    summary.domains = entries;
    if (entries.some((entry) => !entry.ok)) return finish(summary, started);

    // 2. 逐个域应用。中途失败就停下：已写进 D1 的行留给下一轮修正，`loaded_at` 仍不推进。
    for (const plan of plans) {
      const entry = entries.find((candidate) => candidate.domain === plan.domain.domain);
      const at = Date.now();
      try {
        const statements = await applyPlan(env, plan, summary.generation);
        const finalCount = await countRows(env, plan.domain.table);
        Object.assign(entry, { finalCount, statements });
      } catch (error) {
        entry.ok = false;
        entry.error = messageOf(error);
      }
      entry.durationMs += Date.now() - at;
      if (!entry.ok) return finish(summary, started);
    }

    // 3. 行数自洽才算这一代数得清。任何一条对不上都不写清单。
    for (const entry of entries) {
      if (entry.finalCount !== entry.sourceCount) {
        entry.ok = false;
        entry.error = `D1 有 ${entry.finalCount} 行而源有 ${entry.sourceCount} 行，投影不自洽`;
      }
    }
    if (entries.some((entry) => !entry.ok)) return finish(summary, started);

    // 4. 提交标记：13 行清单一起写，`loaded_at` 只有到这一步才动。
    const loadedAt = new Date().toISOString();
    for (const entry of entries) {
      await writeStatement(env, MANIFEST_SQL, [
        entry.domain,
        summary.generation,
        entry.finalCount,
        entry.sourceUpdatedAt || loadedAt,
        loadedAt,
      ]);
    }

    summary.ok = true;
    summary.loadedAt = loadedAt;
    return finish(summary, started);
  } catch (error) {
    // 兜底：任何未预料的异常都退回摘要，绝不从 `scheduled()` 里抛出去。
    summary.error = messageOf(error);
    summary.failed = Math.max(summary.domains.filter((entry) => !entry.ok).length, 1);
    summary.totalDurationMs = Date.now() - started;
    return summary;
  }
}
