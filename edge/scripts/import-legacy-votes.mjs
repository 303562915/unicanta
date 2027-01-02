#!/usr/bin/env node
// 把 Supabase 的旧逐人投票 / 点赞明细导入 D1，并给每一行打上「已计入快照基线」的标记。
//
// 前提：0049 的 baseline_* 列与 0050 的并集视图已经应用。导入的行不是「新增一票」：
//   * 0050 的计数口径是「快照 + sum(当前有效 − 基线)」，所以导入后聚合计数与导入前一致；
//   * 本地票表里从此有逐人记录，「我投过什么」（my_choice / my_vote / mine / liked / mine_like）
//     与逐人历史（level_fix_ballot_history）都能答出来；
//   * 取消旧票时 active 置 0 让计数 −1（不删行，基线标记不丢）；重复投 / 改票按主键幂等。
//
// 用法（在仓库根执行）：
//   node edge/scripts/import-legacy-votes.mjs --backup   # 只备份受影响的 D1 表到 session-tasks/backups/
//   node edge/scripts/import-legacy-votes.mjs --dry-run  # 只读盘点 / 身份映射统计，不写
//   node edge/scripts/import-legacy-votes.mjs --apply    # 先备份，再导入（幂等）
//   node edge/scripts/import-legacy-votes.mjs --verify   # 只读核对：行数、基线代数、读取口径
//
// 凭据（绝不打印）：CLOUDFLARE_D1_TOKEN 或 session-tasks/.cf-d1-token.local；
// SUPABASE_ACCESS_TOKEN 或 SUPABASE.local.md 里的 PAT；IDENTITY_HMAC_SECRET 或
// session-tasks/.identity-hmac.local（只用于把旧 token 形态的 voter 映射到 D1 principal）。
//
// 说明：Supabase 的 voter / actor 可能是 token 形态（旧客户端自报），也可能是数字 user id。
// 脚本先按 D1 身份表把 token 做 HMAC 指纹映射到 user_id（与 Worker 的 resolveIdentity 同一把
// 密钥）；映射后同一身份在本地写出的新票会命中同一主键，重复投票不会多算一票。映射不到或映射
// 会造成同一目标撞主键的行保持原字符串，保证行数不丢、聚合代数不变。评论点赞 / 印章票已经在
// 之前整表导入（读侧直接 count 本表），机场三表已由 0044 处理，本脚本只核对行数。

import { mkdirSync, readFileSync, writeFileSync, existsSync } from "node:fs";
import { resolve } from "node:path";
import { hmacFingerprint } from "../src/identity.js";

const ROOT = resolve(import.meta.dirname, "../..");
const CF_ACCOUNT = "b26f72da84a182f2702ae1e1b175c467";
const CF_DB = "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const D1_URL = `https://api.cloudflare.com/client/v4/accounts/${CF_ACCOUNT}/d1/database/${CF_DB}/query`;
const BACKUP_DIR = resolve(ROOT, "session-tasks/backups");

function d1Token() {
  const env = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN;
  if (env) return env.trim();
  return readFileSync(resolve(ROOT, "session-tasks/.cf-d1-token.local"), "utf8").trim();
}
function supabaseCreds() {
  const envPat = process.env.SUPABASE_ACCESS_TOKEN;
  const txt = readFileSync(resolve(ROOT, "SUPABASE.local.md"), "utf8");
  const pat = envPat || txt.match(/sbp_[0-9a-f]+/)?.[0];
  const ref = txt.match(/Project Ref\s*\|\s*`([a-z0-9]+)`/)?.[1];
  if (!pat || !ref) throw new Error("SUPABASE.local.md 缺少 PAT 或 Project Ref");
  return { pat, ref };
}
function identitySecret() {
  if (process.env.IDENTITY_HMAC_SECRET) return process.env.IDENTITY_HMAC_SECRET;
  return readFileSync(resolve(ROOT, "session-tasks/.identity-hmac.local"), "utf8").trim();
}

async function d1(sql, params) {
  const res = await fetch(D1_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${d1Token()}`, "Content-Type": "application/json" },
    body: JSON.stringify(params ? { sql, params } : { sql }),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok || body.success === false) {
    const msg = body?.errors?.map((e) => e.message).join("; ") || `HTTP ${res.status}`;
    throw new Error(`d1: ${msg}`);
  }
  return body.result?.[0];
}
async function d1All(sql, params) {
  const r = await d1(sql, params);
  return r?.results ?? [];
}
async function sb(sql) {
  const { pat, ref } = supabaseCreds();
  const res = await fetch(`https://api.supabase.com/v1/projects/${ref}/database/query`, {
    method: "POST",
    headers: { Authorization: `Bearer ${pat}`, "Content-Type": "application/json" },
    body: JSON.stringify({ query: sql }),
  });
  const body = await res.json().catch(() => null);
  if (!res.ok) throw new Error(`supabase HTTP ${res.status}: ${JSON.stringify(body).slice(0, 300)}`);
  if (Array.isArray(body)) return body;
  if (body && Array.isArray(body.result)) return body.result;
  if (body && Array.isArray(body.rows)) return body.rows;
  throw new Error("supabase 返回形状未知");
}

const UTC = (col) => `to_char(${col} at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')`;
const UTC_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/;
const framing = (v) => (v === null || v === undefined ? null : Number(v) === 1 ? 1 : 0);

// 每张表：Supabase 查询、D1 列、冲突时的更新（只写基线与派生标记，不覆盖本地当前值）。
const SPECS = [
  {
    table: "plan_votes",
    legacySql: `select plan_id::text as plan_id, voter::text as voter, ${UTC("created_at")} as created_at from public.plan_votes order by plan_id, voter`,
    columns: ["plan_id", "voter", "created_at"],
    extra: () => [1, 1], // baseline_present, active
    allColumns: ["plan_id", "voter", "created_at", "baseline_present", "active"],
    conflict: "DO UPDATE SET baseline_present = 1",
    baselineExpr: "baseline_present = 1",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.plan_id)) && String(r.voter).length >= 1 && String(r.voter).length <= 60 && UTC_RE.test(String(r.created_at)),
  },
  {
    table: "package_votes",
    legacySql: `select pkg::text as pkg, voter::text as voter, can_remove, coalesce(brand,'')::text as brand,
      coalesce(model,'')::text as model, coalesce(codename,'')::text as codename, coalesce(rom,'')::text as rom,
      coalesce(rom_version,0)::int as rom_version, coalesce(sdk,0)::int as sdk,
      ${UTC("created_at")} as created_at, ${UTC("coalesce(updated_at, created_at)")} as updated_at
      from public.package_votes order by pkg, voter`,
    columns: ["pkg", "voter", "can_remove", "brand", "model", "codename", "rom", "rom_version", "sdk", "created_at", "updated_at"],
    // can_remove 是 Postgres boolean / null → SQLite 1 / 0 / null
    map: (r) => ({ ...r, can_remove: r.can_remove === null ? null : r.can_remove ? 1 : 0 }),
    extra: (r) => [1, r.can_remove === null ? null : r.can_remove ? 1 : 0], // baseline_present, baseline_can_remove
    allColumns: ["pkg", "voter", "can_remove", "brand", "model", "codename", "rom", "rom_version", "sdk", "created_at", "updated_at", "baseline_present", "baseline_can_remove"],
    conflict: "DO UPDATE SET baseline_present = 1, baseline_can_remove = excluded.baseline_can_remove",
    baselineExpr: "baseline_present = 1",
    validate: (r) => String(r.pkg).length >= 1 && String(r.pkg).length <= 200 && String(r.voter).length >= 1 && String(r.voter).length <= 60
      && (r.can_remove === null || r.can_remove === 0 || r.can_remove === 1)
      && String(r.brand).length <= 60 && String(r.model).length <= 80 && String(r.codename).length <= 80 && String(r.rom).length <= 60
      && Number.isInteger(r.rom_version) && r.rom_version >= 0 && Number.isInteger(r.sdk) && r.sdk >= 0
      && UTC_RE.test(String(r.created_at)) && UTC_RE.test(String(r.updated_at)),
  },
  {
    table: "description_fix_votes",
    legacySql: `select fix_id::text as fix_id, voter::text as voter, agree::int as agree, ${UTC("created_at")} as created_at from public.description_fix_votes order by fix_id, voter`,
    columns: ["fix_id", "voter", "agree", "created_at"],
    map: (r) => ({ ...r, agree: framing(r.agree) }),
    extra: (r) => [framing(r.agree)], // baseline_agree
    allColumns: ["fix_id", "voter", "agree", "created_at", "baseline_agree"],
    conflict: "DO UPDATE SET baseline_agree = excluded.baseline_agree",
    baselineExpr: "baseline_agree IS NOT NULL",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.fix_id)) && String(r.voter).length >= 1 && String(r.voter).length <= 60 && (r.agree === 0 || r.agree === 1) && UTC_RE.test(String(r.created_at)),
  },
  {
    table: "recommend_votes",
    legacySql: `select suggestion_id::text as suggestion_id, voter::text as voter, agree::int as agree, ${UTC("created_at")} as created_at from public.recommend_suggestion_votes order by suggestion_id, voter`,
    columns: ["suggestion_id", "voter", "agree", "created_at"],
    map: (r) => ({ ...r, agree: framing(r.agree) }),
    extra: (r) => [framing(r.agree)],
    allColumns: ["suggestion_id", "voter", "agree", "created_at", "baseline_agree"],
    conflict: "DO UPDATE SET baseline_agree = excluded.baseline_agree",
    baselineExpr: "baseline_agree IS NOT NULL",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.suggestion_id)) && String(r.voter).length >= 1 && String(r.voter).length <= 60 && (r.agree === 0 || r.agree === 1) && UTC_RE.test(String(r.created_at)),
  },
  {
    table: "post_likes",
    legacySql: `select post_id::text as post_id, actor::text as actor, ${UTC("created_at")} as created_at from public.post_likes order by post_id, actor`,
    columns: ["post_id", "actor", "origin", "created_at"],
    map: (r) => ({ ...r, origin: "supabase" }),
    extra: () => [1, 1], // baseline_present, active
    allColumns: ["post_id", "actor", "origin", "created_at", "baseline_present", "active"],
    conflict: "DO UPDATE SET baseline_present = 1",
    baselineExpr: "baseline_present = 1",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.post_id)) && String(r.actor).length >= 1 && String(r.actor).length <= 60 && UTC_RE.test(String(r.created_at)),
  },
  {
    table: "level_fix_votes",
    legacySql: `select fix_id::text as fix_id, voter::text as voter, agree::int as agree, ${UTC("created_at")} as created_at from public.level_fix_votes order by fix_id, voter`,
    columns: ["fix_id", "voter", "agree", "created_at"],
    map: (r) => ({ ...r, agree: framing(r.agree) }),
    extra: (r) => [framing(r.agree)],
    allColumns: ["fix_id", "voter", "agree", "created_at", "baseline_agree"],
    conflict: "DO UPDATE SET baseline_agree = excluded.baseline_agree",
    baselineExpr: "baseline_agree IS NOT NULL",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.fix_id)) && String(r.voter).length >= 1 && String(r.voter).length <= 60 && (r.agree === 0 || r.agree === 1) && UTC_RE.test(String(r.created_at)),
  },
  {
    table: "level_fix_ballots",
    legacySql: `select pkg::text as pkg, dimension::text as dimension, choice::text as choice, voter::text as voter,
      coalesce(voter_name,'')::text as voter_name, coalesce(note,'')::text as note,
      ${UTC("created_at")} as created_at, ${UTC("coalesce(updated_at, created_at)")} as updated_at
      from public.level_fix_ballots order by pkg, dimension, voter`,
    columns: ["pkg", "dimension", "choice", "voter", "voter_name", "note", "created_at", "updated_at"],
    extra: (r) => [String(r.choice)],
    allColumns: ["pkg", "dimension", "choice", "voter", "voter_name", "note", "created_at", "updated_at", "baseline_choice"],
    conflict: "DO UPDATE SET baseline_choice = excluded.baseline_choice",
    baselineExpr: "baseline_choice IS NOT NULL",
    validate: (r) => String(r.pkg).length >= 1 && String(r.pkg).length <= 200 && ["level", "impact", "system"].includes(r.dimension)
      && String(r.choice).length >= 1 && String(r.choice).length <= 40 && String(r.voter).length >= 1 && String(r.voter).length <= 60
      && String(r.voter_name).length <= 40 && String(r.note).length <= 300 && UTC_RE.test(String(r.created_at)) && UTC_RE.test(String(r.updated_at)),
  },
  {
    table: "package_addition_votes",
    legacySql: `select addition_id::text as addition_id, voter::text as voter, agree::int as agree, ${UTC("created_at")} as created_at from public.package_addition_votes order by addition_id, voter`,
    columns: ["addition_id", "voter", "agree", "created_at"],
    map: (r) => ({ ...r, agree: framing(r.agree) }),
    extra: (r) => [framing(r.agree)],
    allColumns: ["addition_id", "voter", "agree", "created_at", "baseline_agree"],
    conflict: "DO UPDATE SET baseline_agree = excluded.baseline_agree",
    baselineExpr: "baseline_agree IS NOT NULL",
    validate: (r) => /^[1-9][0-9]{0,19}$/.test(String(r.addition_id)) && String(r.voter).length >= 1 && String(r.voter).length <= 60 && (r.agree === 0 || r.agree === 1) && UTC_RE.test(String(r.created_at)),
  },
];

const WHO = { plan_votes: "voter", package_votes: "voter", description_fix_votes: "voter", recommend_votes: "voter", post_likes: "actor", level_fix_votes: "voter", level_fix_ballots: "voter", package_addition_votes: "voter" };
// 目标键（撞主键检查用）
const TARGET = {
  plan_votes: ["plan_id"], package_votes: ["pkg", "voter"], description_fix_votes: ["fix_id"], recommend_votes: ["suggestion_id"],
  post_likes: ["post_id"], level_fix_votes: ["fix_id"], level_fix_ballots: ["pkg", "dimension"], package_addition_votes: ["addition_id"],
};

async function loadIdentityMapper() {
  const secret = identitySecret();
  const principals = new Set((await d1All("SELECT user_id FROM identity_principal")).map((r) => String(r.user_id)));
  const fpMap = new Map();
  for (const r of await d1All("SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint")) {
    fpMap.set(`${r.kind}\u0000${r.fingerprint}`, String(r.user_id));
  }
  const cache = new Map();
  return async (raw) => {
    if (principals.has(raw)) return raw;
    if (cache.has(raw)) return cache.get(raw);
    let mapped = raw;
    if (raw.length >= 8) {
      for (const kind of ["token", "device_key"]) {
        const fp = await hmacFingerprint(secret, kind, raw);
        const hit = fpMap.get(`${kind}\u0000${fp}`);
        if (hit && principals.has(hit)) { mapped = hit; break; }
      }
    }
    cache.set(raw, mapped);
    return mapped;
  };
}

async function fetchLegacy(spec) {
  const raw = await sb(spec.legacySql);
  const rows = raw.map((r) => (spec.map ? spec.map(r) : r));
  for (const r of rows) if (!spec.validate(r)) throw new Error(`legacy row failed validation in ${spec.table}`);
  return rows;
}

function keyOf(spec, r) {
  // 主键是「目标键 + 身份」，用来数导入前的重叠行。
  return `${TARGET[spec.table].map((c) => String(r[c])).join("\u0000")}\u0000${String(r[WHO[spec.table]])}`;
}

async function prepare() {
  const mapWho = await loadIdentityMapper();
  const out = [];
  for (const spec of SPECS) {
    const rows = await fetchLegacy(spec);
    const whoCol = WHO[spec.table];
    for (const r of rows) r[whoCol] = await mapWho(String(r[whoCol]));
    // 同一 (目标键, 映射后的身份) 若有多条历史行（同一人多个旧凭据），保持原字符串避免撞主键丢行。
    const seen = new Map();
    for (const r of rows) {
      const k = `${TARGET[spec.table].map((c) => String(r[c])).join("\u0000")}\u0000${r[whoCol]}`;
      seen.set(k, (seen.get(k) ?? 0) + 1);
    }
    for (const r of rows) {
      const k = `${TARGET[spec.table].map((c) => String(r[c])).join("\u0000")}\u0000${r[whoCol]}`;
      if (seen.get(k) > 1) {
        // 退回原始字符串。原始值已经不再保存，这里只在未映射时无影响；映射过的重读一次源值。
        r.__dup = true;
      }
    }
    if (rows.some((r) => r.__dup)) {
      const raw = await sb(spec.legacySql);
      const rawWho = raw.map((x) => String(x[whoCol]));
      let i = 0;
      for (const r of rows) {
        if (r.__dup) r[whoCol] = rawWho[i];
        i += 1;
        delete r.__dup;
      }
    }
    out.push({ spec, rows });
  }
  return out;
}

async function tableCounts() {
  const counts = {};
  for (const spec of SPECS) {
    const r = await d1(`SELECT count(*) AS n, coalesce(sum(CASE WHEN ${spec.baselineExpr} THEN 1 ELSE 0 END), 0) AS b FROM ${spec.table}`);
    counts[spec.table] = { n: Number(r?.results?.[0]?.n ?? 0), baseline: Number(r?.results?.[0]?.b ?? 0) };
  }
  for (const t of ["comment_likes", "package_stamp_votes", "airport_votes", "shared_plan_votes"]) {
    const r = await d1(`SELECT count(*) AS n FROM ${t}`);
    counts[t] = { n: Number(r?.results?.[0]?.n ?? 0) };
  }
  return counts;
}

async function applySpec(spec, rows) {
  const cols = spec.allColumns;
  const perRow = cols.length;
  const chunkSize = Math.max(1, Math.floor(90 / perRow));
  for (let i = 0; i < rows.length; i += chunkSize) {
    const chunk = rows.slice(i, i + chunkSize);
    const params = [];
    for (const r of chunk) {
      for (const c of spec.columns) params.push(r[c] ?? null);
      params.push(...spec.extra(r));
    }
    const placeholders = chunk.map(() => `(${cols.map(() => "?").join(", ")})`).join(", ");
    const sql = `INSERT INTO ${spec.table} (${cols.join(", ")}) VALUES ${placeholders}`;
    // 用具体的冲突子句（主键按表而定）；冲突时只打基线标记，不覆盖本地当前票。
    const conflictTargets = {
      plan_votes: "plan_id, voter", package_votes: "pkg, voter", description_fix_votes: "fix_id, voter",
      recommend_votes: "suggestion_id, voter", post_likes: "post_id, actor", level_fix_votes: "fix_id, voter",
      level_fix_ballots: "pkg, dimension, voter", package_addition_votes: "addition_id, voter",
    };
    await d1(`${sql} ON CONFLICT(${conflictTargets[spec.table]}) ${spec.conflict}`, params);
  }
}

async function backup() {
  mkdirSync(BACKUP_DIR, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, "-");
  const file = resolve(BACKUP_DIR, `legacy-votes-${stamp}.json`);
  const payload = { takenAt: new Date().toISOString(), tables: {} };
  for (const spec of SPECS) {
    payload.tables[spec.table] = await d1All(`SELECT * FROM ${spec.table}`);
  }
  writeFileSync(file, JSON.stringify(payload));
  console.log(`backup written: ${file} (${Object.entries(payload.tables).map(([t, r]) => `${t}=${r.length}`).join(" ")})`);
  return file;
}

async function verify(prepared) {
  const counts = await tableCounts();
  console.log("D1 counts:", JSON.stringify(counts));
  // 代数核对：视图口径 = 快照基线 + 当前票 − 基线票，读出来必须等于快照/本地当前状态。
  const checks = [];
  const q = async (label, sql) => {
    const row = (await d1All(sql))[0] ?? {};
    checks.push([label, row]);
    console.log(label, JSON.stringify(row));
  };
  await q("plans mismatch", `SELECT count(*) AS n FROM plans_visible v JOIN plans_snapshot s ON s.id=v.id WHERE v.votes <> s.votes + (SELECT coalesce(sum(x.active - x.baseline_present),0) FROM plan_votes x WHERE x.plan_id=s.id)`);
  await q("package_votes mismatch", `SELECT count(*) AS n FROM package_votes_visible v JOIN package_votes_snapshot s ON s.pkg=v.pkg WHERE v.total_votes <> s.total_votes + (SELECT count(*) - coalesce(sum(x.baseline_present),0) FROM package_votes x WHERE x.pkg=s.pkg)`);
  await q("description_fixes mismatch", `SELECT count(*) AS n FROM description_fixes_visible v JOIN description_fixes_snapshot s ON s.id=v.id WHERE v.agrees <> s.agrees + (SELECT count(*) FROM description_fix_votes x WHERE x.fix_id=s.id AND x.agree=1) - (SELECT count(*) FROM description_fix_votes x WHERE x.fix_id=s.id AND x.baseline_agree=1)`);
  await q("recommendations mismatch", `SELECT count(*) AS n FROM recommendations_visible v JOIN recommendations_snapshot s ON s.id=v.id WHERE v.agrees <> s.agrees + (SELECT count(*) FROM recommend_votes x WHERE x.suggestion_id=s.id AND x.agree=1) - (SELECT count(*) FROM recommend_votes x WHERE x.suggestion_id=s.id AND x.baseline_agree=1)`);
  await q("posts mismatch", `SELECT count(*) AS n FROM posts_visible v JOIN posts_snapshot s ON s.id=v.id WHERE v.likes <> s.likes + (SELECT coalesce(sum(x.active - x.baseline_present),0) FROM post_likes x WHERE x.post_id=s.id)`);
  await q("level_fix_ballots mismatch", `SELECT count(*) AS n FROM level_fix_ballots_visible v JOIN level_fix_ballots_snapshot s ON s.pkg=v.pkg AND s.dimension=v.dimension AND s.choice=v.choice WHERE v.votes <> s.votes + (SELECT count(*) FROM level_fix_ballots x WHERE x.pkg=s.pkg AND x.dimension=s.dimension AND x.choice=s.choice) - (SELECT count(*) FROM level_fix_ballots x WHERE x.pkg=s.pkg AND x.dimension=s.dimension AND x.baseline_choice=s.choice)`);
  // 基线行必须有快照来源：检查每个基线行的目标在快照里存在（防止误导入本地专属目标）
  await q("plan baseline without snapshot", `SELECT count(*) AS n FROM plan_votes x WHERE x.baseline_present=1 AND NOT EXISTS (SELECT 1 FROM plans_snapshot s WHERE s.id=x.plan_id)`);
  await q("package baseline without snapshot", `SELECT count(*) AS n FROM package_votes x WHERE x.baseline_present=1 AND NOT EXISTS (SELECT 1 FROM package_votes_snapshot s WHERE s.pkg=x.pkg)`);
  // 负票检查
  await q("plan negative", `SELECT count(*) AS n FROM plans_visible WHERE votes < 0`);
  await q("package negative", `SELECT count(*) AS n FROM package_votes_visible WHERE yes_votes < 0 OR no_votes < 0 OR unknown_votes < 0`);
  const bad = checks.filter(([, row]) => Number(Object.values(row)[0] ?? 0) > 0);
  console.log(bad.length === 0 ? "VERIFY OK" : `VERIFY FAILED: ${bad.map(([l]) => l).join("; ")}`);
  return bad.length === 0;
}

async function main() {
  const mode = process.argv[2] || "--dry-run";
  const prepared = mode === "--backup" || mode === "--verify" ? null : await prepare();
  if (mode === "--backup") { await backup(); return; }
  if (mode === "--dry-run") {
    for (const { spec, rows } of prepared) {
      const existing = await d1All(`SELECT * FROM ${spec.table}`);
      const exKeys = new Set(existing.map((r) => keyOf(spec, r)));
      const dup = rows.filter((r) => exKeys.has(keyOf(spec, r))).length;
      console.log(`${spec.table}: legacy=${rows.length} d1Before=${existing.length} overlapKeys=${dup}`);
    }
    return;
  }
  if (mode === "--apply") {
    await backup();
    const before = await tableCounts();
    for (const { spec, rows } of prepared) {
      await applySpec(spec, rows);
      console.log(`${spec.table}: imported ${rows.length} legacy rows`);
    }
    const after = await tableCounts();
    console.log("before:", JSON.stringify(before));
    console.log("after:", JSON.stringify(after));
    await verify(prepared);
    return;
  }
  if (mode === "--verify") { await verify(null); return; }
  console.error("用法: --backup | --dry-run | --apply | --verify");
  process.exit(2);
}

main().catch((e) => { console.error(e.message); process.exit(1); });
