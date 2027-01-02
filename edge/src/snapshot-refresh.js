// D1 公开快照维护：保留现有内容行，只刷新来自 telemetry_events 的两类评分聚合。
// Worker 与 GitHub Actions 的 Node 入口共用这里的规划、写入与清单校验逻辑。
// 所有域先完成规划，再应用评分变更；任一域规划或行数校验失败，都不推进 loaded_at。

import {
  DOMAINS,
  buildDelete,
  buildUpsert,
  canonical,
  chunkRows,
  emptySourceGuard,
  isRefreshFrozen,
  keyOf,
  parseAllowEmpty,
  preservedPlan,
} from "./snapshot-domains.js";

const DEFAULT_BUDGET_MS = 20_000;
const MAX_ERROR_CHARS = 400;

const MANIFEST_SQL = `INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
   VALUES (?, ?, ?, ?, ?)
   ON CONFLICT(domain) DO UPDATE SET
     generation = excluded.generation,
     row_count = excluded.row_count,
     source_updated_at = excluded.source_updated_at,
     loaded_at = excluded.loaded_at`;

/** `sync-20261215T142530Z`：与既有清单的生成号格式一致。 */
export function generationStamp(nowMs) {
  return `sync-${new Date(nowMs).toISOString().replace(/[-:]/g, "").replace(/\.\d{3}Z$/, "Z")}`;
}

function numberFrom(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n >= 0 ? n : fallback;
}

function messageOf(error) {
  const raw = error instanceof Error ? error.message : String(error);
  return raw.slice(0, MAX_ERROR_CHARS);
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
  if (result && result.success === false) {
    throw new Error(`d1 write failed: ${JSON.stringify(result.error ?? result).slice(0, 200)}`);
  }
}

async function countRows(env, table) {
  const rows = await selectRows(env, `SELECT count(*) AS n FROM ${table}`);
  return Number(rows[0]?.n ?? 0);
}

/** 非聚合域的 D1 行已经是权威内容；维护清单时不改行、不重写分页键或生成号。 */
async function planDomain(env, domain, allowEmpty) {
  const live = await selectRows(env, `SELECT ${domain.columns.join(", ")} FROM ${domain.table}`);
  if (domain.source !== "d1") return preservedPlan(domain, live);
  if (typeof domain.localSql !== "string" || domain.localSql === "") {
    throw new Error(`domain ${domain.domain}: D1 aggregation SQL is missing`);
  }
  const sourceRows = await selectRows(env, domain.localSql);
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
    // 已有行保留原分页键，避免 UNIQUE 冲突或使客户端正在使用的游标失效。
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
    preserved: false,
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

async function tooSoon(env, minIntervalSeconds, nowMs) {
  if (!(minIntervalSeconds > 0)) return false;
  try {
    const row = await env.DB.prepare("SELECT max(loaded_at) AS at FROM snapshot_metadata").first();
    const at = typeof row?.at === "string" ? Date.parse(row.at) : Number.NaN;
    return Number.isFinite(at) && nowMs - at < minIntervalSeconds * 1000;
  } catch {
    return false;
  }
}

function finish(summary, started) {
  summary.totalDurationMs = Date.now() - started;
  summary.failed = summary.domains.filter((entry) => !entry.ok).length;
  summary.preservedDomains = summary.domains.filter((entry) => entry.preserved).map((entry) => entry.domain);
  return summary;
}

/**
 * 永不抛异常：失败写进摘要，清单只在所有域完成且行数自洽后更新。
 * options.budgetMs=0 不设整轮预算；dryRun 只规划，不写内容或清单。
 */
export async function refreshSnapshots(env = {}, options = {}) {
  const started = Date.now();
  const budgetMs = options.budgetMs ?? numberFrom(env.SNAPSHOT_REFRESH_BUDGET_MS, DEFAULT_BUDGET_MS);
  const minIntervalSeconds = options.minIntervalSeconds ?? numberFrom(env.SNAPSHOT_REFRESH_MIN_INTERVAL_SECONDS, 0);
  const allowEmpty = parseAllowEmpty(options.allowEmpty ?? env.SNAPSHOT_REFRESH_ALLOW_EMPTY);
  const dryRun = options.dryRun === true;
  const summary = {
    ok: false,
    generation: generationStamp(started),
    loadedAt: null,
    failed: 0,
    domains: [],
    preservedDomains: [],
    source: "d1",
    dryRun,
    totalDurationMs: 0,
    error: null,
  };

  if (isRefreshFrozen(env, options)) return { ...summary, skipped: true, reason: "frozen" };
  if (!env.DB?.prepare) return { ...summary, skipped: true, reason: "not_configured" };

  const deadline = started + budgetMs;
  const expired = () => budgetMs > 0 && Date.now() > deadline;

  try {
    if (await tooSoon(env, minIntervalSeconds, started)) {
      return { ...summary, skipped: true, reason: "interval_guard" };
    }

    // 全轮规划。任一域失败，就不会开始写入其他域。
    const entries = [];
    const plans = [];
    for (const domain of DOMAINS) {
      const entry = {
        domain: domain.domain,
        ok: false,
        durationMs: 0,
        error: null,
        preserved: domain.source !== "d1",
        source: domain.source === "d1" ? "d1-aggregate" : "d1-preserved",
      };
      entries.push(entry);
      if (expired()) {
        entry.error = "budget_exhausted";
        continue;
      }
      const at = Date.now();
      try {
        const plan = await planDomain(env, domain, allowEmpty);
        plans.push(plan);
        Object.assign(entry, {
          ok: true,
          sourceCount: plan.sourceCount,
          inserted: plan.inserts.length,
          updated: plan.updates.length,
          unchanged: plan.unchanged,
          deleted: plan.deletions.length,
          sourceUpdatedAt: plan.sourceUpdatedAt,
        });
      } catch (error) {
        entry.error = messageOf(error);
      }
      entry.durationMs = Date.now() - at;
    }
    summary.domains = entries;
    if (entries.some((entry) => !entry.ok)) return finish(summary, started);

    // 应用评分变更并回读计数；中途失败时，下一轮可继续修正，清单不推进。
    for (const plan of plans) {
      const entry = entries.find((candidate) => candidate.domain === plan.domain.domain);
      const at = Date.now();
      try {
        const statements = dryRun ? 0 : await applyPlan(env, plan, summary.generation);
        const finalCount = dryRun
          ? plan.d1CountBefore - plan.deletions.length + plan.inserts.length
          : await countRows(env, plan.domain.table);
        Object.assign(entry, { finalCount, statements });
      } catch (error) {
        entry.ok = false;
        entry.error = messageOf(error);
      }
      entry.durationMs += Date.now() - at;
      if (!entry.ok) return finish(summary, started);
    }

    for (const entry of entries) {
      if (entry.finalCount !== entry.sourceCount) {
        entry.ok = false;
        entry.error = `D1 有 ${entry.finalCount} 行而规划有 ${entry.sourceCount} 行，快照不自洽`;
      }
    }
    if (entries.some((entry) => !entry.ok)) return finish(summary, started);

    if (!dryRun) {
      const loadedAt = new Date().toISOString();
      for (const entry of entries) {
        await writeStatement(env, MANIFEST_SQL, [
          entry.domain, summary.generation, entry.finalCount, entry.sourceUpdatedAt || loadedAt, loadedAt,
        ]);
      }
      summary.loadedAt = loadedAt;
    }
    summary.ok = true;
    return finish(summary, started);
  } catch (error) {
    summary.error = messageOf(error);
    summary.failed = Math.max(summary.domains.filter((entry) => !entry.ok).length, 1);
    summary.totalDurationMs = Date.now() - started;
    return summary;
  }
}
