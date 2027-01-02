#!/usr/bin/env node
/**
 * D1 → Supabase 老客户端兼容桥（单向镜像，只镜像 D1 本机新写/变更的公开内容）。
 *
 * 设计：
 *  - 只读 D1（Cloudflare D1 HTTP API），按域读取「本机增量」行；基线/导入行不镜像。
 *  - 目标是 Supabase Management API 的 SQL（单次请求内 BEGIN…COMMIT，整域/整块原子）。
 *  - 幂等：每个域维护 private.d1_bridge_ledger(domain, entity_key) 的上次 source_hash；
 *    内容未变的行不发 SQL；D1 行消失或进入墓碑时按 ledger 删除 Supabase 行。
 *  - 游标/水位：D1 行自带 baseline_* 标记；每域用「本机标记 OR 相对基线变化 OR 时间戳晚于基线最大值」
 *    读取增量，ledger 记录已镜像状态。删除/隐藏由 D1 墓碑列与 ledger 差集双路发现。
 *  - 安全：只选择白名单列；绝不读取/写入 token、device_key、android_id、submit_ip 等。
 *    日志只输出计数、实体 key 与短哈希，不输出正文。
 *  - 回环保护：Supabase community_comments 上存在评论 outbox 触发器；同事务设置
 *    `set local canta.d1_bridge = 'on'`，由 .github/sql/d1_supabase_compat_bridge.sql 替换后的
 *    触发器函数跳过桥写入，避免 D1→Supabase→outbox→D1 循环。
 *
 * 用法：
 *   node .github/scripts/d1-supabase-bridge.mjs --mode=dry-run [--domains=a,b] [--emit-sql=path]
 *   node .github/scripts/d1-supabase-bridge.mjs --mode=apply [--domains=a,b] [--include-disabled]
 * 环境变量：
 *   CLOUDFLARE_D1_TOKEN, SUPABASE_ACCESS_TOKEN（绝不打印）
 *   CLOUDFLARE_ACCOUNT_ID / CLOUDFLARE_D1_DATABASE_ID / SUPABASE_PROJECT_REF 可覆盖默认值
 */

import { createHash, randomUUID } from "node:crypto";
import { writeFileSync, appendFileSync } from "node:fs";

const D1_ACCOUNT = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const D1_DB = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const SUPABASE_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || "";
const SUPA_TOKEN = process.env.SUPABASE_ACCESS_TOKEN || "";
const D1_URL = `https://api.cloudflare.com/client/v4/accounts/${D1_ACCOUNT}/d1/database/${D1_DB}/query`;
const SUPA_URL = `https://api.supabase.com/v1/projects/${SUPABASE_REF}/database/query`;

const args = new Map();
for (const a of process.argv.slice(2)) {
  if (!a.startsWith("--")) continue;
  const i = a.indexOf("=");
  args.set(i === -1 ? a.slice(2) : a.slice(2, i), i === -1 ? "1" : a.slice(i + 1));
}
const MODE = (args.get("mode") || "dry-run").replace(/_/g, "-");
if (!["dry-run", "apply"].includes(MODE)) { console.error("bad --mode"); process.exit(2); }
const ONLY = (args.get("domains") || "").split(",").map((s) => s.trim()).filter(Boolean);
const INCLUDE_DISABLED = args.has("include-disabled");
const EMIT_SQL = args.get("emit-sql") || "";
const RUN_ID = args.get("run-id") || `${process.env.GITHUB_RUN_ID || "local"}-${process.env.GITHUB_RUN_ATTEMPT || "0"}-${Date.now()}`;

if (!D1_TOKEN) { console.error("missing CLOUDFLARE_D1_TOKEN"); process.exit(2); }
if (!SUPA_TOKEN) { console.error("missing SUPABASE_ACCESS_TOKEN"); process.exit(2); }

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sha = (s) => createHash("sha256").update(s).digest("hex");
const sanitize = (s) => String(s ?? "").replace(/sbp_[0-9a-f]+/g, "<redacted>").replace(/Bearer\s+[A-Za-z0-9._-]+/g, "Bearer <redacted>").slice(0, 500);

function canonical(v) {
  if (v === null || typeof v !== "object") return JSON.stringify(v);
  if (Array.isArray(v)) return "[" + v.map(canonical).join(",") + "]";
  return "{" + Object.keys(v).sort().map((k) => JSON.stringify(k) + ":" + canonical(v[k])).join(",") + "}";
}
const sqlLit = (v) => {
  if (v === null || v === undefined) return "null";
  if (typeof v === "number") { if (!Number.isFinite(v)) throw new Error("non-finite number"); return String(v); }
  if (typeof v === "boolean") return v ? "true" : "false";
  const s = String(v);
  if (s.includes("\u0000")) throw new Error("nul_char");
  return "'" + s.replace(/'/g, "''") + "'";
};
const asBool = (v) => v === true || v === 1 || v === "1" || v === "true";
const reqId = (v, name = "id") => {
  const s = String(v ?? "");
  if (!/^[1-9][0-9]{0,19}$/.test(s)) throw new Error(`bad_id:${name}`);
  return s;
};
const ts = (v) => {
  if (!v) throw new Error("missing_ts");
  const s = String(v);
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/.test(s)) throw new Error("bad_ts");
  return s;
};

async function httpRetry(url, opts, label, { retries = 4, timeoutMs = 30000 } = {}) {
  let lastErr;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      const res = await fetch(url, { ...opts, signal: AbortSignal.timeout(timeoutMs) });
      const text = await res.text();
      if (res.status === 429 || res.status >= 500) {
        if (attempt === retries) throw new Error(`${label} HTTP ${res.status}: ${sanitize(text)}`);
        await sleep(Math.min(15000, 500 * 2 ** attempt + Math.floor(Math.random() * 400)));
        continue;
      }
      return { res, text };
    } catch (e) {
      lastErr = e;
      if (attempt === retries) break;
      await sleep(Math.min(15000, 500 * 2 ** attempt + Math.floor(Math.random() * 400)));
    }
  }
  throw new Error(`${label} failed: ${sanitize(lastErr?.message || lastErr)}`);
}

async function d1Query(sql) {
  const { res, text } = await httpRetry(D1_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${D1_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ sql }),
  }, "d1");
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`d1 bad json HTTP ${res.status}`); }
  if (!res.ok || body.success === false) throw new Error(`d1 HTTP ${res.status}: ${sanitize(JSON.stringify(body.errors ?? body))}`);
  return (body.result?.[0]?.results) ?? [];
}

async function supaQuery(sql) {
  const { res, text } = await httpRetry(SUPA_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${SUPA_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ query: sql }),
  }, "supabase", { timeoutMs: 45000 });
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`supabase bad json HTTP ${res.status}`); }
  if (!res.ok || !Array.isArray(body)) throw new Error(`supabase HTTP ${res.status}: ${sanitize(text)}`);
  return body;
}

async function supaRead(sql) {
  const rows = await supaQuery(sql);
  await sleep(120);
  return rows;
}

// ---------------------------------------------------------------- domain model

const DOMAINS = [];
function def(d) { d.d1Table = d.d1Table || d.name; DOMAINS.push(d); }

const TS_WHERE = (table, col, flagCol) =>
  `(${flagCol} is null or ${col} > coalesce((select max(${col}) from ${table} where ${flagCol} is not null), '1970-01-01T00:00:00Z'))`;

function keyOfRow(d, row) { return d.keyCols.map((c) => encodeURIComponent(String(row[c] ?? ""))).join("/"); }
function keyOfValues(vals) { return vals.map((v) => encodeURIComponent(String(v ?? ""))).join("/"); }

function upsertAction(d, row, map) {
  const key = keyOfRow(d, row);
  return {
    op: "upsert", domain: d.name, target: d.target, table: d.table || d.target, key,
    cols: map.cols, data: map.data, conflict: map.conflict, updateCols: map.updateCols,
    parent: map.parent || null, settleIds: map.settleIds || null,
  };
}
function deleteAction(d, row, map) {
  const key = keyOfRow(d, row);
  return {
    op: "delete", domain: d.name, target: d.table || d.target, table: d.table || d.target, key,
    pk: map.pk || Object.fromEntries(d.keyCols.map((c) => [c, row[c]])),
    extraSql: map.extraSql || [], settleIds: map.settleIds || null,
  };
}

// 1. comments
def({
  name: "comments", target: "community_comments", table: "community_comments",
  keyCols: ["id"],
  selectCols: "id, kind, target, parent_id, author, author_id, device_model, system_name, body, created_at, deleted_at",
  map(r) {
    const id = reqId(r.id);
    if (r.deleted_at) return deleteAction(this, r, { pk: { id } });
    const data = {
      id, kind: String(r.kind || "plan"), target: String(r.target), parent_id: r.parent_id ? reqId(r.parent_id, "parent_id") : null,
      author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), device_model: String(r.device_model ?? ""),
      system_name: String(r.system_name ?? ""), body: String(r.body ?? ""), created_at: ts(r.created_at),
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["kind", "text"], ["target", "text"], ["parent_id", "bigint?"], ["author", "text"], ["author_id", "text"], ["device_model", "text"], ["system_name", "text"], ["body", "text"], ["created_at", "ts"]],
      data, conflict: ["id"],
      updateCols: ["kind", "target", "parent_id", "author", "author_id", "device_model", "system_name", "body", "created_at"],
    });
  },
  sortActions(a) { return a.sort((x, y) => (x.op === y.op ? String(x.data?.created_at || "").localeCompare(String(y.data?.created_at || "")) || x.key.localeCompare(y.key) : x.op === "upsert" ? -1 : 1)); },
  existingCheck: true,
});

// 2. comment_likes
def({
  name: "comment_likes", target: "comment_likes", table: "comment_likes",
  keyCols: ["comment_id", "voter"],
  where: "comment_id in (select id from comments)",
  selectCols: "comment_id, voter, created_at",
  map(r) {
    const comment_id = reqId(r.comment_id), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["comment_id", "bigint"], ["voter", "text"], ["created_at", "ts"]],
      data: { comment_id, voter, created_at: ts(r.created_at) }, conflict: ["comment_id", "voter"], updateCols: ["created_at"],
      parent: { table: "community_comments", value: comment_id },
    });
  },
});

// 3. plans
def({
  name: "plans", target: "plans", table: "plans",
  keyCols: ["id"],
  selectCols: "id, brand, model, market_name, codename, rom, rom_version, rom_build, sdk, title, note, packages_json, reboot_verified, rebooted_at, reporter, owner, is_test, proof_level, created_at",
  map(r) {
    const id = reqId(r.id);
    let pkgs;
    try { pkgs = JSON.parse(String(r.packages_json || "[]")); } catch { throw new Error("bad_packages_json"); }
    if (!Array.isArray(pkgs)) throw new Error("bad_packages_json");
    const data = {
      id, created_at: ts(r.created_at), brand: String(r.brand ?? ""), model: String(r.model ?? ""),
      codename: String(r.codename ?? ""), rom: String(r.rom ?? ""), rom_version: Number(r.rom_version ?? 0),
      sdk: Number(r.sdk ?? 0), title: String(r.title ?? ""), note: String(r.note ?? ""), packages: pkgs.map(String),
      reboot_verified: asBool(r.reboot_verified), rebooted_at: r.rebooted_at ? ts(r.rebooted_at) : null,
      reporter: String(r.reporter ?? ""), owner: String(r.owner ?? ""), is_test: asBool(r.is_test),
      market_name: String(r.market_name ?? ""), rom_build: String(r.rom_build ?? ""), proof_level: String(r.proof_level || "self-reported"),
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["created_at", "ts"], ["brand", "text"], ["model", "text"], ["codename", "text"], ["rom", "text"], ["rom_version", "int"], ["sdk", "int"], ["title", "text"], ["note", "text"], ["packages", "text[]"], ["reboot_verified", "bool"], ["rebooted_at", "ts?"], ["reporter", "text"], ["owner", "text"], ["is_test", "bool"], ["market_name", "text"], ["rom_build", "text"], ["proof_level", "text"]],
      data, conflict: ["id"],
      updateCols: ["created_at", "brand", "model", "codename", "rom", "rom_version", "sdk", "title", "note", "packages", "reboot_verified", "rebooted_at", "reporter", "owner", "is_test", "market_name", "rom_build", "proof_level"],
    });
  },
  existingCheck: true,
});

// 4. plan_votes
def({
  name: "plan_votes", target: "plan_votes", table: "plan_votes",
  keyCols: ["plan_id", "voter"],
  where: "(coalesce(baseline_present,0) = 0 or coalesce(active,0) <> coalesce(baseline_present,0) or created_at > coalesce((select max(created_at) from plan_votes where baseline_present = 1), '1970-01-01T00:00:00Z'))",
  selectCols: "plan_id, voter, created_at, active, baseline_present",
  map(r) {
    const plan_id = reqId(r.plan_id, "plan_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    if (!asBool(r.active)) return deleteAction(this, r, { pk: { plan_id, voter } });
    return upsertAction(this, r, {
      cols: [["plan_id", "bigint"], ["voter", "text"], ["created_at", "ts"]],
      data: { plan_id, voter, created_at: ts(r.created_at) }, conflict: ["plan_id", "voter"], updateCols: ["created_at"],
      parent: { table: "plans", value: plan_id },
    });
  },
});

// 5. community_posts
def({
  name: "community_posts", target: "community_posts", table: "community_posts",
  keyCols: ["id"],
  selectCols: "id, title, body, author, author_id, category, tags_json, pinned, locked, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    let tags; try { tags = JSON.parse(String(r.tags_json || "[]")); } catch { throw new Error("bad_tags_json"); }
    if (!Array.isArray(tags)) tags = [];
    const data = {
      id, title: String(r.title ?? ""), body: String(r.body ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""),
      pinned: asBool(r.pinned), locked: asBool(r.locked), category: String(r.category ?? ""), tags: tags.map(String).slice(0, 5),
      created_at: ts(r.created_at), updated_at: ts(r.updated_at),
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["title", "text"], ["body", "text"], ["author", "text"], ["author_id", "text"], ["pinned", "bool"], ["locked", "bool"], ["category", "text"], ["tags", "text[]"], ["created_at", "ts"], ["updated_at", "ts"]],
      data, conflict: ["id"], updateCols: ["title", "body", "author", "author_id", "pinned", "locked", "category", "tags", "created_at", "updated_at"],
    });
  },
  existingCheck: true,
});

// 6. post_comments
def({
  name: "post_comments", target: "post_comments", table: "post_comments",
  keyCols: ["id"],
  selectCols: "id, post_id, body, author, author_id, reply_to_id, reply_to_author, created_at",
  map(r) {
    const id = reqId(r.id), post_id = reqId(r.post_id, "post_id");
    const data = {
      id, post_id, body: String(r.body ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""),
      reply_to_id: r.reply_to_id ? reqId(r.reply_to_id, "reply_to_id") : null, reply_to_author: String(r.reply_to_author ?? ""),
      created_at: ts(r.created_at),
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["post_id", "bigint"], ["body", "text"], ["author", "text"], ["author_id", "text"], ["reply_to_id", "bigint?"], ["reply_to_author", "text"], ["created_at", "ts"]],
      data, conflict: ["id"], updateCols: ["post_id", "body", "author", "author_id", "reply_to_id", "reply_to_author", "created_at"],
      parent: { table: "community_posts", value: post_id },
    });
  },
  sortActions(a) { return a.sort((x, y) => String(x.data?.created_at || "").localeCompare(String(y.data?.created_at || "")) || x.key.localeCompare(y.key)); },
  existingCheck: true,
});

// 7. post_likes
def({
  name: "post_likes", target: "post_likes", table: "post_likes",
  keyCols: ["post_id", "actor"],
  where: "(origin = 'local' or coalesce(active,0) <> coalesce(baseline_present,0) or created_at > coalesce((select max(created_at) from post_likes where baseline_present = 1), '1970-01-01T00:00:00Z'))",
  selectCols: "post_id, actor, origin, created_at, baseline_present, active",
  map(r) {
    const post_id = reqId(r.post_id, "post_id"), actor = String(r.actor ?? "");
    if (!actor) return null;
    if (!asBool(r.active)) return deleteAction(this, r, { pk: { post_id, actor } });
    return upsertAction(this, r, {
      cols: [["post_id", "bigint"], ["actor", "text"], ["created_at", "ts"]],
      data: { post_id, actor, created_at: ts(r.created_at) }, conflict: ["post_id", "actor"], updateCols: ["created_at"],
      parent: { table: "community_posts", value: post_id },
    });
  },
});

// 8. post_boosts
def({
  name: "post_boosts", target: "post_boosts", table: "post_boosts",
  keyCols: ["id"],
  selectCols: "id, post_id, author, author_id, body, created_at",
  map(r) {
    const id = reqId(r.id), post_id = reqId(r.post_id, "post_id");
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["post_id", "bigint"], ["author", "text"], ["author_id", "text"], ["body", "text"], ["created_at", "ts"]],
      data: { id, post_id, author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), body: String(r.body ?? ""), created_at: ts(r.created_at) },
      conflict: ["id"], updateCols: ["post_id", "author", "author_id", "body", "created_at"],
      parent: { table: "community_posts", value: post_id },
    });
  },
  existingCheck: true,
});

// 9. shared_plans
def({
  name: "shared_plans", target: "shared_plans", table: "shared_plans",
  keyCols: ["id"],
  selectCols: "s.id, s.title, s.summary, s.apps_json, s.author, s.author_id, s.model, s.rom, s.created_at, s.updated_at, coalesce(st.visibility,'public') as visibility",
  from: "shared_plans s left join shared_plan_settings st on st.plan_id = s.id",
  map(r) {
    const id = reqId(r.id);
    if (String(r.visibility || "public") === "private") return deleteAction(this, r, { pk: { id } });
    let apps; try { apps = JSON.parse(String(r.apps_json || "[]")); } catch { throw new Error("bad_apps_json"); }
    const data = {
      id, title: String(r.title ?? ""), summary: String(r.summary ?? ""), apps,
      author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), model: String(r.model ?? ""), rom: String(r.rom ?? ""),
      created_at: ts(r.created_at), updated_at: ts(r.updated_at),
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["title", "text"], ["summary", "text"], ["apps", "jsonb"], ["author", "text"], ["author_id", "text"], ["model", "text"], ["rom", "text"], ["created_at", "ts"], ["updated_at", "ts"]],
      data, conflict: ["id"], updateCols: ["title", "summary", "apps", "author", "author_id", "model", "rom", "created_at", "updated_at"],
    });
  },
  existingCheck: true,
});

// 10. shared_plan_votes
def({
  name: "shared_plan_votes", target: "shared_plan_votes", table: "shared_plan_votes",
  keyCols: ["plan_id", "voter"],
  selectCols: "plan_id, voter, created_at",
  map(r) {
    const plan_id = reqId(r.plan_id, "plan_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["plan_id", "bigint"], ["voter", "text"], ["created_at", "ts"]],
      data: { plan_id, voter, created_at: ts(r.created_at) }, conflict: ["plan_id", "voter"], updateCols: ["created_at"],
      parent: { table: "shared_plans", value: plan_id },
    });
  },
});

// 11. shared_plan_comments
def({
  name: "shared_plan_comments", target: "shared_plan_comments", table: "shared_plan_comments",
  keyCols: ["id"],
  selectCols: "id, plan_id, author_id, author, body, model, created_at, hidden",
  map(r) {
    const id = reqId(r.id), plan_id = reqId(r.plan_id, "plan_id");
    if (asBool(r.hidden)) return deleteAction(this, r, { pk: { id } });
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["plan_id", "bigint"], ["author_id", "text"], ["author", "text"], ["body", "text"], ["model", "text"], ["created_at", "ts"], ["hidden", "bool"]],
      data: { id, plan_id, author_id: String(r.author_id ?? ""), author: String(r.author ?? ""), body: String(r.body ?? ""), model: String(r.model ?? ""), created_at: ts(r.created_at), hidden: false },
      conflict: ["id"], updateCols: ["plan_id", "author_id", "author", "body", "model", "created_at", "hidden"],
      parent: { table: "shared_plans", value: plan_id },
    });
  },
  sortActions(a) { return a.sort((x, y) => (x.op === y.op ? String(x.data?.created_at || "").localeCompare(String(y.data?.created_at || "")) || x.key.localeCompare(y.key) : x.op === "upsert" ? -1 : 1)); },
  existingCheck: true,
});

// 12. recommend_suggestions
def({
  name: "recommend_suggestions", target: "recommend_suggestions", table: "recommend_suggestions",
  keyCols: ["id"],
  selectCols: "id, name, url, category, summary, license, author, author_id, applied, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    const data = {
      id, name: String(r.name ?? ""), url: String(r.url ?? ""), category: String(r.category || "tools"), summary: String(r.summary ?? ""),
      license: String(r.license ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), applied: asBool(r.applied),
      created_at: ts(r.created_at), updated_at: ts(r.updated_at), icon: "",
    };
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["name", "text"], ["url", "text"], ["category", "text"], ["summary", "text"], ["license", "text"], ["author", "text"], ["author_id", "text"], ["applied", "bool"], ["created_at", "ts"], ["updated_at", "ts"], ["icon", "text"]],
      data, conflict: ["id"], updateCols: ["name", "url", "category", "summary", "license", "author", "author_id", "created_at", "updated_at"],
      settleIds: { kind: "recommend_row", id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.recommend_settle(url) from public.recommend_suggestions where id in (${ids.join(",")});`] : [];
  },
  existingCheck: true,
});

// 13. recommend_votes
def({
  name: "recommend_votes", target: "recommend_suggestion_votes", table: "recommend_suggestion_votes",
  keyCols: ["suggestion_id", "voter"],
  where: "(baseline_agree is null or agree <> baseline_agree or " + TS_WHERE("recommend_votes", "created_at", "baseline_agree") + ")",
  selectCols: "suggestion_id, voter, agree, created_at, baseline_agree",
  map(r) {
    const suggestion_id = reqId(r.suggestion_id, "suggestion_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["suggestion_id", "bigint"], ["voter", "text"], ["agree", "bool"], ["created_at", "ts"]],
      data: { suggestion_id, voter, agree: asBool(r.agree), created_at: ts(r.created_at) },
      conflict: ["suggestion_id", "voter"], updateCols: ["agree", "created_at"],
      parent: { table: "recommend_suggestions", value: suggestion_id }, settleIds: { kind: "recommend_vote", id: suggestion_id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.recommend_settle(url) from (select distinct url from public.recommend_suggestions where id in (${ids.join(",")})) s;`] : [];
  },
});

// 14. description_fixes
def({
  name: "description_fixes", target: "description_fixes", table: "description_fixes",
  keyCols: ["id"],
  selectCols: "id, pkg, body, note, author, author_id, applied, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["pkg", "text"], ["body", "text"], ["note", "text"], ["author", "text"], ["author_id", "text"], ["applied", "bool"], ["created_at", "ts"], ["updated_at", "ts"]],
      data: { id, pkg: String(r.pkg ?? ""), body: String(r.body ?? ""), note: String(r.note ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), applied: asBool(r.applied), created_at: ts(r.created_at), updated_at: ts(r.updated_at) },
      conflict: ["id"], updateCols: ["pkg", "body", "note", "author", "author_id", "applied", "created_at", "updated_at"],
      settleIds: { kind: "fix_row", id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.description_fix_settle(pkg) from (select distinct pkg from public.description_fixes where id in (${ids.join(",")})) s;`] : [];
  },
  existingCheck: true,
});

// 15. description_fix_votes
def({
  name: "description_fix_votes", target: "description_fix_votes", table: "description_fix_votes",
  keyCols: ["fix_id", "voter"],
  where: "(baseline_agree is null or agree <> baseline_agree or " + TS_WHERE("description_fix_votes", "created_at", "baseline_agree") + ")",
  selectCols: "fix_id, voter, agree, created_at, baseline_agree",
  map(r) {
    const fix_id = reqId(r.fix_id, "fix_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["fix_id", "bigint"], ["voter", "text"], ["agree", "bool"], ["created_at", "ts"]],
      data: { fix_id, voter, agree: asBool(r.agree), created_at: ts(r.created_at) },
      conflict: ["fix_id", "voter"], updateCols: ["agree", "created_at"],
      parent: { table: "description_fixes", value: fix_id }, settleIds: { kind: "fix_vote", id: fix_id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.description_fix_settle(pkg) from (select distinct pkg from public.description_fixes where id in (${ids.join(",")})) s;`] : [];
  },
});

// 16. airport_entries
def({
  name: "airport_entries", target: "airport_entries", table: "airport_entries",
  keyCols: ["id"],
  selectCols: "id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    let detail = {}; try { detail = JSON.parse(String(r.detail_json || "{}")) || {}; } catch { detail = {}; }
    const d = (k) => String(detail[k] ?? "");
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["name", "text"], ["kind", "text"], ["url", "text"], ["subscribe_url", "text"], ["summary", "text"], ["author", "text"], ["author_id", "text"], ["created_at", "ts"], ["updated_at", "ts"], ["approved", "bool"], ["detail_price", "text"], ["detail_traffic", "text"], ["detail_speed", "text"], ["detail_devices", "text"], ["detail_protocols", "text"], ["detail_note", "text"]],
      data: { id, name: String(r.name ?? ""), kind: String(r.kind || "airport"), url: String(r.url ?? ""), subscribe_url: String(r.subscribe_url ?? ""), summary: String(r.summary ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), created_at: ts(r.created_at), updated_at: ts(r.updated_at), approved: asBool(r.approved), detail_price: d("price"), detail_traffic: d("traffic"), detail_speed: d("speed"), detail_devices: d("devices"), detail_protocols: d("protocols"), detail_note: d("note") },
      conflict: ["id"], updateCols: ["name", "kind", "url", "subscribe_url", "summary", "author", "author_id", "created_at", "updated_at", "approved", "detail_price", "detail_traffic", "detail_speed", "detail_devices", "detail_protocols", "detail_note"],
      settleIds: { kind: "airport_row", id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.airport_settle(id) from public.airport_entries where id in (${ids.join(",")});`] : [];
  },
  existingCheck: true,
});

// 17. airport_votes
def({
  name: "airport_votes", target: "airport_votes", table: "airport_votes",
  keyCols: ["entry_id", "voter"],
  where: "(baseline_agree is null or agree <> baseline_agree or " + TS_WHERE("airport_votes", "created_at", "baseline_agree") + ")",
  selectCols: "entry_id, voter, agree, created_at, baseline_agree",
  map(r) {
    const entry_id = reqId(r.entry_id, "entry_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["entry_id", "bigint"], ["voter", "text"], ["agree", "bool"], ["created_at", "ts"]],
      data: { entry_id, voter, agree: asBool(r.agree), created_at: ts(r.created_at) },
      conflict: ["entry_id", "voter"], updateCols: ["agree", "created_at"],
      parent: { table: "airport_entries", value: entry_id }, settleIds: { kind: "airport_vote", id: entry_id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.airport_settle(id) from public.airport_entries where id in (${ids.join(",")});`] : [];
  },
});

// 18. airport_ratings
def({
  name: "airport_ratings", target: "airport_ratings", table: "airport_ratings",
  keyCols: ["entry_id", "voter"],
  where: "(baseline_stars is null or stars <> baseline_stars or " + TS_WHERE("airport_ratings", "created_at", "baseline_stars") + ")",
  selectCols: "entry_id, voter, stars, created_at, baseline_stars",
  map(r) {
    const entry_id = reqId(r.entry_id, "entry_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["entry_id", "bigint"], ["voter", "text"], ["stars", "int"], ["created_at", "ts"]],
      data: { entry_id, voter, stars: Number(r.stars), created_at: ts(r.created_at) },
      conflict: ["entry_id", "voter"], updateCols: ["stars", "created_at"],
      parent: { table: "airport_entries", value: entry_id },
    });
  },
});

// 19. crowd_airports
def({
  name: "crowd_airports", target: "crowd_airports", table: "crowd_airports",
  keyCols: ["id"],
  selectCols: "id, name, url, share, summary, author, author_id, target, status, period, total_price, details, group_id, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["name", "text"], ["url", "text"], ["share", "text"], ["summary", "text"], ["author", "text"], ["author_id", "text"], ["target", "int"], ["status", "text"], ["period", "text"], ["total_price", "numeric?"], ["details", "text"], ["group_id", "bigint?"], ["created_at", "ts"], ["updated_at", "ts"]],
      data: { id, name: String(r.name ?? ""), url: String(r.url ?? ""), share: String(r.share ?? ""), summary: String(r.summary ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), target: Number(r.target ?? 10), status: String(r.status || "open"), period: String(r.period ?? ""), total_price: r.total_price === null || r.total_price === undefined || r.total_price === "" ? null : Number(r.total_price), details: String(r.details ?? ""), group_id: r.group_id ? reqId(r.group_id, "group_id") : null, created_at: ts(r.created_at), updated_at: ts(r.updated_at) },
      conflict: ["id"], updateCols: ["name", "url", "share", "summary", "author", "author_id", "target", "status", "period", "total_price", "details", "group_id", "created_at", "updated_at"],
    });
  },
  existingCheck: true,
});

// 20. crowd_airport_pledges
def({
  name: "crowd_airport_pledges", target: "crowd_airport_pledges", table: "crowd_airport_pledges",
  keyCols: ["crowd_id", "owner"],
  selectCols: "crowd_id, owner, created_at",
  map(r) {
    const crowd_id = reqId(r.crowd_id, "crowd_id"), owner = String(r.owner ?? "");
    if (!owner) return null;
    return upsertAction(this, r, {
      cols: [["crowd_id", "bigint"], ["owner", "text"], ["created_at", "ts"]],
      data: { crowd_id, owner, created_at: ts(r.created_at) }, conflict: ["crowd_id", "owner"], updateCols: ["created_at"],
      parent: { table: "crowd_airports", value: crowd_id },
    });
  },
});

// 21. level_fixes
def({
  name: "level_fixes", target: "level_fixes", table: "level_fixes",
  keyCols: ["id"],
  selectCols: "id, pkg, removal, impact, system_app, note, author, author_id, applied, applied_at, superseded_at, created_at, updated_at",
  map(r) {
    const id = reqId(r.id), note = String(r.note ?? "");
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["pkg", "text"], ["removal", "text"], ["notes", "jsonb"], ["author", "text"], ["author_id", "text"], ["applied", "bool"], ["applied_at", "ts?"], ["superseded_at", "ts?"], ["created_at", "ts"], ["updated_at", "ts"], ["impact", "text?"], ["system_app", "bool?"]],
      data: { id, pkg: String(r.pkg ?? ""), removal: String(r.removal ?? ""), notes: { zh: note, en: note }, author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), applied: asBool(r.applied), applied_at: r.applied_at ? ts(r.applied_at) : null, superseded_at: r.superseded_at ? ts(r.superseded_at) : null, created_at: ts(r.created_at), updated_at: ts(r.updated_at), impact: r.impact ?? null, system_app: r.system_app === null || r.system_app === undefined ? null : asBool(r.system_app) },
      conflict: ["id"], updateCols: ["pkg", "removal", "notes", "author", "author_id", "applied", "applied_at", "superseded_at", "created_at", "updated_at", "impact", "system_app"],
      settleIds: { kind: "level_fix", pkg: String(r.pkg ?? "") },
    });
  },
  settle(actions) {
    const pkgs = [...new Set(actions.map((a) => a.settleIds?.pkg).filter(Boolean))];
    const out = [];
    for (const pkg of pkgs) { out.push(`select private.level_fix_settle(${sqlLit(pkg)});`); out.push(`select private.level_fix_ballot_settle(${sqlLit(pkg)});`); }
    return out;
  },
  existingCheck: true,
});

// 22. level_fix_ballots
def({
  name: "level_fix_ballots", target: "level_fix_ballots", table: "level_fix_ballots",
  keyCols: ["pkg", "dimension", "voter"],
  where: "(baseline_choice is null or choice <> baseline_choice or updated_at > coalesce((select max(updated_at) from level_fix_ballots where baseline_choice is not null), '1970-01-01T00:00:00Z'))",
  selectCols: "pkg, dimension, choice, voter, voter_name, note, created_at, updated_at, baseline_choice",
  map(r) {
    const pkg = String(r.pkg ?? ""), dimension = String(r.dimension ?? ""), voter = String(r.voter ?? "");
    if (!pkg || !dimension || !voter) return null;
    return upsertAction(this, r, {
      cols: [["pkg", "text"], ["dimension", "text"], ["choice", "text"], ["voter", "text"], ["voter_name", "text"], ["note", "text"], ["created_at", "ts"], ["updated_at", "ts"]],
      data: { pkg, dimension, choice: String(r.choice ?? ""), voter, voter_name: String(r.voter_name ?? ""), note: String(r.note ?? ""), created_at: ts(r.created_at), updated_at: ts(r.updated_at) },
      conflict: ["pkg", "dimension", "voter"], updateCols: ["choice", "voter_name", "note", "created_at", "updated_at"],
      settleIds: { kind: "ballot", pkg },
    });
  },
  settle(actions) {
    const pkgs = [...new Set(actions.map((a) => a.settleIds?.pkg).filter(Boolean))];
    return pkgs.map((pkg) => `select private.level_fix_ballot_settle(${sqlLit(pkg)});`);
  },
});

// 23. level_fix_votes
def({
  name: "level_fix_votes", target: "level_fix_votes", table: "level_fix_votes",
  keyCols: ["fix_id", "voter"],
  where: "(baseline_agree is null or agree <> baseline_agree or " + TS_WHERE("level_fix_votes", "created_at", "baseline_agree") + ")",
  selectCols: "fix_id, voter, agree, created_at, baseline_agree",
  map(r) {
    const fix_id = reqId(r.fix_id, "fix_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["fix_id", "bigint"], ["voter", "text"], ["agree", "bool"], ["created_at", "ts"]],
      data: { fix_id, voter, agree: asBool(r.agree), created_at: ts(r.created_at) },
      conflict: ["fix_id", "voter"], updateCols: ["agree", "created_at"],
      parent: { table: "level_fixes", value: fix_id },
    });
  },
});

// 24. package_additions
def({
  name: "package_additions", target: "package_additions", table: "package_additions",
  keyCols: ["id"],
  identityAlways: true,
  selectCols: "id, pkg, name, removal, notes, device, author, author_id, applied, applied_at, published, published_at, created_at, updated_at",
  map(r) {
    const id = reqId(r.id);
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["pkg", "text"], ["name", "text"], ["removal", "text"], ["notes", "text"], ["author", "text"], ["author_id", "text"], ["device", "text"], ["applied", "bool"], ["applied_at", "ts?"], ["published", "bool"], ["published_at", "ts?"], ["created_at", "ts"], ["updated_at", "ts"]],
      data: { id, pkg: String(r.pkg ?? ""), name: String(r.name ?? ""), removal: String(r.removal ?? ""), notes: String(r.notes ?? ""), author: String(r.author ?? ""), author_id: String(r.author_id ?? ""), device: String(r.device ?? ""), applied: asBool(r.applied), applied_at: r.applied_at ? ts(r.applied_at) : null, published: asBool(r.published), published_at: r.published_at ? ts(r.published_at) : null, created_at: ts(r.created_at), updated_at: ts(r.updated_at) },
      conflict: ["id"], updateCols: ["pkg", "name", "removal", "notes", "author", "author_id", "device", "applied", "applied_at", "published", "published_at", "created_at", "updated_at"],
      settleIds: { kind: "addition", pkg: String(r.pkg ?? "") },
    });
  },
  settle(actions) {
    const pkgs = [...new Set(actions.map((a) => a.settleIds?.pkg).filter(Boolean))];
    return pkgs.map((pkg) => `select private.package_addition_settle(${sqlLit(pkg)});`);
  },
  existingCheck: true, pkgUnique: true,
});

// 25. package_addition_votes
def({
  name: "package_addition_votes", target: "package_addition_votes", table: "package_addition_votes",
  keyCols: ["addition_id", "voter"],
  where: "(baseline_agree is null or agree <> baseline_agree or " + TS_WHERE("package_addition_votes", "created_at", "baseline_agree") + ")",
  selectCols: "addition_id, voter, agree, created_at, baseline_agree",
  map(r) {
    const addition_id = reqId(r.addition_id, "addition_id"), voter = String(r.voter ?? "");
    if (!voter) return null;
    return upsertAction(this, r, {
      cols: [["addition_id", "bigint"], ["voter", "text"], ["agree", "bool"], ["created_at", "ts"]],
      data: { addition_id, voter, agree: asBool(r.agree), created_at: ts(r.created_at) },
      conflict: ["addition_id", "voter"], updateCols: ["agree", "created_at"],
      parent: { table: "package_additions", value: addition_id },
      settleIds: { kind: "addition_vote", id: addition_id },
    });
  },
  settle(actions) {
    const ids = [...new Set(actions.map((a) => a.settleIds?.id).filter(Boolean))];
    return ids.length ? [`select private.package_addition_settle(pkg) from (select distinct pkg from public.package_additions where id in (${ids.join(",")})) s;`] : [];
  },
});

// 26. package_votes
def({
  name: "package_votes", target: "package_votes", table: "package_votes",
  keyCols: ["pkg", "voter"],
  where: "(coalesce(baseline_present,0) = 0 or can_remove is distinct from baseline_can_remove or updated_at > coalesce((select max(updated_at) from package_votes where baseline_present = 1), '1970-01-01T00:00:00Z'))",
  selectCols: "pkg, voter, can_remove, brand, model, codename, rom, rom_version, sdk, created_at, updated_at, baseline_present, baseline_can_remove",
  map(r) {
    const pkg = String(r.pkg ?? ""), voter = String(r.voter ?? "");
    if (!pkg || !voter) return null;
    return upsertAction(this, r, {
      cols: [["pkg", "text"], ["voter", "text"], ["can_remove", "bool?"], ["brand", "text"], ["model", "text"], ["codename", "text"], ["rom", "text"], ["rom_version", "int"], ["sdk", "int"], ["created_at", "ts"], ["updated_at", "ts"]],
      data: { pkg, voter, can_remove: r.can_remove === null || r.can_remove === undefined ? null : asBool(r.can_remove), brand: String(r.brand ?? ""), model: String(r.model ?? ""), codename: String(r.codename ?? ""), rom: String(r.rom ?? ""), rom_version: Number(r.rom_version ?? 0), sdk: Number(r.sdk ?? 0), created_at: ts(r.created_at), updated_at: ts(r.updated_at) },
      conflict: ["pkg", "voter"], updateCols: ["can_remove", "brand", "model", "codename", "rom", "rom_version", "sdk", "created_at", "updated_at"],
    });
  },
});

// 27. sponsor_entries
def({
  name: "sponsor_entries", target: "sponsor_entries", table: "sponsor_entries",
  keyCols: ["id"],
  selectCols: "id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at",
  map(r) {
    const id = reqId(r.id);
    return upsertAction(this, r, {
      cols: [["id", "bigint"], ["owner", "text"], ["name", "text"], ["amount_yuan", "numeric?"], ["token_count", "int"], ["kind", "text"], ["note", "text"], ["anonymous", "bool"], ["hidden", "bool"], ["source", "text"], ["created_at", "ts"]],
      data: { id, owner: String(r.owner ?? ""), name: String(r.name ?? ""), amount_yuan: r.amount_yuan === null || r.amount_yuan === undefined ? null : Number(r.amount_yuan), token_count: Number(r.token_count ?? 0), kind: String(r.kind ?? ""), note: String(r.note ?? ""), anonymous: asBool(r.anonymous), hidden: asBool(r.hidden), source: String(r.source ?? ""), created_at: ts(r.created_at) },
      conflict: ["id"], updateCols: ["owner", "name", "amount_yuan", "token_count", "kind", "note", "anonymous", "hidden", "source", "created_at"],
    });
  },
  existingCheck: true,
});

// 28. comment_hidden_overlay（删掉 Supabase 时代评论的墓碑）
def({
  name: "comment_hidden_overlay", target: "community_comments", table: "community_comments",
  keyCols: ["source_id"],
  where: "source_system = 'supabase'",
  selectCols: "source_system, source_id, owner_id, created_at",
  map(r) {
    if (String(r.source_system) !== "supabase") return null;
    const id = reqId(r.source_id, "source_id");
    return deleteAction(this, r, { pk: { id } });
  },
});

// 29. content_deletions（D1 改/删旧内容的墓碑）
def({
  name: "content_deletions", target: "multiple", table: "multiple",
  keyCols: ["kind", "id"],
  selectCols: "kind, id, author_id, created_at",
  map(r) {
    const kind = String(r.kind ?? "");
    if (!["plan", "post", "post_comment"].includes(kind)) return null;
    const id = reqId(r.id);
    if (kind === "plan") {
      return deleteAction(this, r, { pk: { id }, extraSql: [`delete from public.community_comments where kind = 'plan' and target = ${sqlLit(String(id))};`] });
    }
    return deleteAction(this, r, { pk: { id } });
  },
  actionTable(a, r) {
    const kind = String(r.kind ?? "");
    return kind === "plan" ? "plans" : kind === "post" ? "community_posts" : "post_comments";
  },
});

// For content_deletions the target table depends on the row; patch delete action target.
const contentDel = DOMAINS.find((d) => d.name === "content_deletions");
const rawContentDelMap = contentDel.map;
contentDel.map = function (r) {
  const kind = String(r.kind ?? "");
  if (!["plan", "post", "post_comment"].includes(kind)) return null;
  const id = reqId(r.id);
  const table = kind === "plan" ? "plans" : kind === "post" ? "community_posts" : "post_comments";
  const extra = kind === "plan" ? [`delete from public.community_comments where kind = 'plan' and target = ${sqlLit(String(id))};`] : [];
  return { op: "delete", domain: this.name, target: table, table, key: keyOfRow(this, r), pk: { id }, extraSql: extra };
};

// ---------------------------------------------------------------- SQL builders

function fmtValue(type, value) {
  const nullable = type.endsWith("?");
  const base = nullable ? type.slice(0, -1) : type;
  if (value === null || value === undefined) {
    if (nullable) return "null";
    throw new Error(`null_for_${type}`);
  }
  switch (base) {
    case "text": return sqlLit(String(value));
    case "int": { const n = Number(value); if (!Number.isInteger(n)) throw new Error("bad_int"); return String(n); }
    case "bigint": { const s = String(value); if (!/^[1-9][0-9]{0,18}$/.test(s)) throw new Error("bad_bigint"); return s; }
    case "numeric": { const n = Number(value); if (!Number.isFinite(n)) throw new Error("bad_numeric"); return String(n); }
    case "bool": return asBool(value) ? "true" : "false";
    case "ts": return `${sqlLit(ts(String(value)))}::timestamptz`;
    case "jsonb": return `${sqlLit(typeof value === "string" ? value : JSON.stringify(value))}::jsonb`;
    case "text[]": {
      const arr = Array.isArray(value) ? value : JSON.parse(String(value));
      if (!Array.isArray(arr)) throw new Error("bad_text_array");
      return `array[${arr.map((x) => sqlLit(String(x))).join(",")}]::text[]`;
    }
    default: throw new Error(`unknown_type_${type}`);
  }
}

const NUMERIC_PK = new Set(["id", "plan_id", "comment_id", "post_id", "entry_id", "fix_id", "suggestion_id", "addition_id", "crowd_id"]);
function pkValue(col, v) {
  if (NUMERIC_PK.has(col)) {
    const s = String(v);
    if (!/^[0-9]+$/.test(s)) throw new Error(`bad_numeric_pk_${col}`);
    return s;
  }
  return sqlLit(String(v));
}
function pkCondition(pk) {
  return Object.entries(pk).map(([c, v]) => `${c} = ${pkValue(c, v)}`).join(" and ");
}

function buildActionSql(a, d) {
  const out = [];
  if (a.op === "upsert") {
    const vals = a.cols.map(([c, t]) => fmtValue(t, a.data[c]));
    const cols = a.cols.map(([c]) => c).join(", ");
    const conflict = a.conflict.join(", ");
    const upd = a.updateCols.length ? `do update set ${a.updateCols.map((c) => `${c} = excluded.${c}`).join(", ")}` : "do nothing";
    const override = d.identityAlways ? " overriding system value" : "";
    let head;
    if (a.parent) {
      const pv = /^[0-9]+$/.test(String(a.parent.value)) ? String(a.parent.value) : sqlLit(String(a.parent.value));
      head = `insert into public.${a.table} (${cols})${override} select ${vals.join(", ")} where exists (select 1 from public.${a.parent.table} p where p.id = ${pv})`;
    } else if (a.table === "community_comments" && a.data.parent_id) {
      // 回复的父评论可能已在 D1 软删并从 Supabase 删掉（FK 是 ON DELETE CASCADE）。D1 读侧仍展示
      // 未删的回复，所以父行不在时按根评论落库（parent_id = null），不撞 community_comments_parent_id_fkey。
      const pv = reqId(a.data.parent_id, "parent_id");
      const pi = a.cols.findIndex(([c]) => c === "parent_id");
      if (pi < 0) throw new Error("missing_parent_id_col");
      vals[pi] = `case when exists (select 1 from public.community_comments p where p.id = ${pv}) then ${pv} else null end`;
      head = `insert into public.${a.table} (${cols})${override} values (${vals.join(", ")})`;
    } else {
      head = `insert into public.${a.table} (${cols})${override} values (${vals.join(", ")})`;
    }
    out.push(`${head} on conflict (${conflict}) ${upd};`);
  } else if (a.op === "delete") {
    if (a.table === "community_comments" && a.pk?.id && a.domain !== "content_deletions") {
      // 删父评论前先把回复提成根评论：Supabase 的 parent_id 外键是 ON DELETE CASCADE，
      // 直接删会把 D1 里还在的回复一起带走（老客户端看不到），ledger 却仍记着它们已 upsert。
      out.push(`update public.community_comments set parent_id = null where parent_id = ${pkValue("id", a.pk.id)};`);
    }
    out.push(`delete from public.${a.table} where ${pkCondition(a.pk)};`);
    for (const s of a.extraSql || []) out.push(s);
  } else {
    throw new Error("bad_op");
  }
  return out;
}

function ledgerStatement(d, a) {
  const dom = sqlLit(a.domain), key = sqlLit(a.key), hash = sqlLit(a.hash);
  let where = "";
  if (a.op === "upsert") {
    // only claim ownership if the target row actually exists (skipped orphan/guard keeps ledger clean)
    const existsCond = a.conflict.map((c) => `t.${c} = ${pkValue(c, a.data[c])}`).join(" and ");
    where = ` where exists (select 1 from public.${a.table} t where ${existsCond})`;
  }
  return `insert into private.d1_bridge_ledger (domain, entity_key, source_hash, last_op) select ${dom}, ${key}, ${hash}, ${sqlLit(a.op)}${where} on conflict (domain, entity_key) do update set source_hash = excluded.source_hash, last_op = excluded.last_op, last_applied_at = now();`;
}

function buildChunkSql(domain, actions) {
  const stmts = ["begin;", "set local canta.d1_bridge = 'on';"];
  for (const a of actions) {
    for (const s of buildActionSql(a, domain)) stmts.push(s);
  }
  if (domain.settle) for (const s of domain.settle(actions)) stmts.push(s);
  for (const a of actions) stmts.push(ledgerStatement(domain, a));
  stmts.push("commit;");
  return stmts.join("\n");
}

function actionHash(a) {
  const body = a.op === "upsert"
    ? canonical({ op: "upsert", table: a.table, conflict: a.conflict, data: a.data })
    : canonical({ op: "delete", table: a.table, key: a.key });
  return sha(body);
}

// ---------------------------------------------------------------- planning / execution

async function loadDomainState() {
  try {
    return await supaRead("select domain, enabled from private.d1_bridge_domain_state order by domain");
  } catch (e) {
    if (/does not exist|42P01|relation .* does not exist/i.test(String(e.message))) return null;
    throw e;
  }
}

async function loadLedger(domain) {
  const rows = await supaRead(`select entity_key, source_hash, last_op from private.d1_bridge_ledger where domain = ${sqlLit(domain)}`);
  return new Map(rows.map((r) => [String(r.entity_key), { source_hash: String(r.source_hash), last_op: String(r.last_op) }]));
}

async function fetchRows(domain, ledgerKeys) {
  const base = `select ${domain.selectCols} from ${domain.from || domain.d1Table}` + (domain.where ? ` where ${domain.where}` : "");
  const rows = await d1Query(base);
  const byKey = new Map();
  for (const r of rows) byKey.set(keyOfRow(domain, r), r);
  const missing = ledgerKeys.filter((k) => !byKey.has(k));
  for (let i = 0; i < missing.length; i += 40) {
    const chunk = missing.slice(i, i + 40);
    const conds = chunk.map((k) => {
      const parts = k.split("/").map(decodeURIComponent);
      return "(" + domain.keyCols.map((c, j) => `${c} = ${sqlLit(parts[j] ?? "")}`).join(" and ") + ")";
    }).join(" or ");
    const extra = await d1Query(`select ${domain.selectCols} from ${domain.from || domain.d1Table} where ${conds}`);
    for (const r of extra) byKey.set(keyOfRow(domain, r), r);
  }
  return [...byKey.values()];
}

async function existingKeys(domain, actions) {
  // read-only conflict preflight: content rows should never overwrite a pre-existing Supabase row
  // unless this bridge already owns it (ledger). Vote domains are not checked (updates are intended).
  if (!domain.existingCheck) return { ids: new Set(), pkgs: new Set() };
  const pkCols = actions[0]?.conflict || null;
  if (!pkCols) return { ids: new Set(), pkgs: new Set() };
  const ids = new Set();
  for (let i = 0; i < actions.length; i += 40) {
    const chunk = actions.slice(i, i + 40);
    const conds = chunk.map((a) => "(" + pkCols.map((c) => `${c} = ${pkValue(c, a.data[c])}`).join(" and ") + ")").join(" or ");
    const rows = await supaRead(`select ${pkCols.join(",")} from public.${domain.target} where ${conds}`);
    for (const r of rows) ids.add(pkCols.map((c) => encodeURIComponent(String(r[c]))).join("/"));
  }
  const pkgs = new Set();
  if (domain.pkgUnique) {
    const list = actions.map((a) => a.data.pkg).filter(Boolean);
    for (let i = 0; i < list.length; i += 100) {
      const chunk = list.slice(i, i + 100).map(sqlLit).join(",");
      const rows = await supaRead(`select pkg from public.${domain.target} where pkg in (${chunk})`);
      for (const r of rows) pkgs.add(String(r.pkg));
    }
  }
  return { ids, pkgs };
}

async function prepareDomain(domain, ledger, options) {
  const rows = await fetchRows(domain, [...ledger.keys()]);
  const actions = [];
  const skipped = { map_null: 0, bad_row: 0, conflict: 0 };
  const errors = [];
  for (const r of rows) {
    let a;
    try { a = domain.map(r); } catch (e) { skipped.bad_row++; errors.push({ key: keyOfRow(domain, r), error: sanitize(e.message) }); continue; }
    if (!a) { skipped.map_null++; continue; }
    if (!a.hash) a.hash = actionHash(a);
    actions.push(a);
  }
  const seen = new Set(actions.map((a) => a.key));
  for (const [key, l] of ledger) {
    if (seen.has(key)) continue;
    if (l.last_op === "delete") continue;
    const table = domain.name === "content_deletions" ? "multiple" : domain.target;
    // content_deletions absent rows cannot be deleted without knowing the target kind; skip them.
    if (domain.name === "content_deletions") continue;
    actions.push({ op: "delete", domain: domain.name, target: table, table, key, pk: null, absent: true, extraSql: [] });
  }
  // Resolve absent deletes for composite keys? Ledger key encodes pk; only single-column pk domains can reconstruct.
  for (const a of actions) {
    if (a.op === "delete" && !a.pk) {
      if (domain.name === "content_deletions") { a.skipReason = "absent_content_deletion"; continue; }
      const parts = a.key.split("/").map(decodeURIComponent);
      a.pk = Object.fromEntries(domain.keyCols.map((c, i) => [c, parts[i] ?? ""]));
    }
  }

  // conflict preflight (read-only)
  const upsertsWithoutLedger = actions.filter((a) => a.op === "upsert" && !ledger.has(a.key));
  if (domain.existingCheck && upsertsWithoutLedger.length) {
    const ex = await existingKeys(domain, upsertsWithoutLedger);
    for (const a of upsertsWithoutLedger) {
      if (ex.ids.has(a.key)) { a.skipReason = "existing_target_without_ledger"; skipped.conflict++; }
      else if (domain.pkgUnique && a.data.pkg && ex.pkgs.has(a.data.pkg)) { a.skipReason = "pkg_conflict"; skipped.conflict++; }
    }
  }

  const planned = [];
  let unchanged = 0;
  for (const a of actions) {
    if (a.skipReason) continue;
    if (a.op === "delete") {
      if (!a.pk) { skipped.bad_row++; continue; }
      if (!a.hash) a.hash = actionHash(a);
    }
    const l = ledger.get(a.key);
    if (l && l.source_hash === a.hash && l.last_op === a.op) { unchanged++; continue; }
    planned.push(a);
  }
  if (domain.sortActions) domain.sortActions(planned);
  // stable order: upserts before deletes within a chunk, but keep parent-before-child order for upserts
  if (["comments", "post_comments", "shared_plan_comments"].includes(domain.name)) {
    planned.sort((x, y) => (x.op === y.op ? String(x.data?.created_at || "").localeCompare(String(y.data?.created_at || "")) || x.key.localeCompare(y.key) : x.op === "upsert" ? -1 : 1));
  } else {
    planned.sort((x, y) => (x.op === y.op ? 0 : x.op === "upsert" ? -1 : 1));
  }
  return { rows: rows.length, actions: actions.length, planned, unchanged, skipped, errors };
}

function chunkBySql(domain, actions, maxChars = 1_500_000, maxActions = 120) {
  const chunks = [];
  let cur = [], curLen = 0;
  for (const a of actions) {
    const stmts = buildActionSql(a, domain).join("\n") + "\n" + ledgerStatement(domain, a);
    const len = stmts.length;
    if (cur.length && (cur.length >= maxActions || curLen + len > maxChars)) { chunks.push(cur); cur = []; curLen = 0; }
    cur.push(a); curLen += len;
  }
  if (cur.length) chunks.push(cur);
  return chunks;
}

async function applyDomain(domain, prepared) {
  const chunks = chunkBySql(domain, prepared.planned);
  let applied = 0;
  for (const chunk of chunks) {
    const sql = buildChunkSql(domain, chunk);
    await supaQuery(sql);
    applied += chunk.length;
    await sleep(150);
  }
  const summary = {
    rows: prepared.rows, planned: prepared.planned.length, applied, unchanged: prepared.unchanged,
    skipped: prepared.skipped, kinds: countKinds(prepared.planned),
  };
  await supaQuery(`update private.d1_bridge_domain_state set last_run_at = now(), last_success_at = now(), last_error = null, last_summary = ${sqlLit(JSON.stringify(summary))}::jsonb where domain = ${sqlLit(domain.name)};`);
  await sleep(120);
  return summary;
}

function countKinds(actions) {
  const c = { upsert: 0, delete: 0 };
  for (const a of actions) c[a.op] = (c[a.op] || 0) + 1;
  return c;
}

async function writeRun(summary, status, errors) {
  if (MODE !== "apply") return;
  try {
    const s = JSON.stringify(summary);
    const e = errors.length ? errors.join("\n").slice(0, 2000) : null;
    await supaQuery(`insert into private.d1_bridge_runs (run_id, finished_at, mode, status, summary, error) values (${sqlLit(RUN_ID)}, now(), ${sqlLit(MODE)}, ${sqlLit(status)}, ${sqlLit(s)}::jsonb, ${e === null ? "null" : sqlLit(e)}) on conflict (run_id) do update set finished_at = now(), status = excluded.status, summary = excluded.summary, error = excluded.error;`);
  } catch (e) {
    console.error("run log failed:", sanitize(e.message));
  }
}

async function main() {
  const started = new Date();
  const summary = { run_id: RUN_ID, mode: MODE, started_at: started.toISOString(), migration_present: null, domains: {}, totals: { planned_upsert: 0, planned_delete: 0, applied: 0, unchanged: 0, skipped: 0, failed_domains: 0 }, errors: [] };
  const stateRows = await loadDomainState();
  summary.migration_present = stateRows !== null;
  const state = new Map((stateRows || []).map((r) => [r.domain, r.enabled]));
  const selected = DOMAINS.filter((d) => (ONLY.length ? ONLY.includes(d.name) : true));
  const unknown = ONLY.filter((n) => !DOMAINS.some((d) => d.name === n));
  if (unknown.length) throw new Error(`unknown domains: ${unknown.join(",")}`);
  if (MODE === "apply" && stateRows === null) throw new Error("state tables missing: apply .github/sql/d1_supabase_compat_bridge.sql first");

  if (MODE === "apply") {
    await supaQuery(`insert into private.d1_bridge_runs (run_id, mode, status, summary) values (${sqlLit(RUN_ID)}, 'apply', 'running', '{}'::jsonb) on conflict (run_id) do nothing;`);
  }

  const emittedSql = [];
  for (const d of selected) {
    const enabled = state.get(d.name) === true;
    if (MODE === "apply" && !enabled && !INCLUDE_DISABLED) {
      summary.domains[d.name] = { skipped_disabled: true };
      continue;
    }
    if (MODE === "dry-run" && stateRows !== null && !enabled && ONLY.length === 0) {
      // dry-run still previews all domains so the lead can review before enabling
    }
    try {
      const ledger = stateRows === null ? new Map() : await loadLedger(d.name);
      const prepared = await prepareDomain(d, ledger, {});
      const kinds = countKinds(prepared.planned);
      const entry = {
        enabled, rows: prepared.rows, planned_upsert: kinds.upsert, planned_delete: kinds.delete,
        unchanged: prepared.unchanged, skipped: prepared.skipped, errors_sample: prepared.errors.slice(0, 3),
      };
      if (MODE === "dry-run") {
        if (EMIT_SQL) {
          if (prepared.planned.length === 0) emittedSql.push(`-- domain ${d.name}: no changes`);
          for (const chunk of chunkBySql(d, prepared.planned)) emittedSql.push(`-- domain ${d.name}\n${buildChunkSql(d, chunk)}`);
        }
        summary.domains[d.name] = entry;
        summary.totals.planned_upsert += kinds.upsert;
        summary.totals.planned_delete += kinds.delete;
        summary.totals.unchanged += prepared.unchanged;
      } else {
        if (!enabled && !INCLUDE_DISABLED) { summary.domains[d.name] = { skipped_disabled: true }; continue; }
        const applied = await applyDomain(d, prepared);
        summary.domains[d.name] = { ...entry, applied: applied.applied };
        summary.totals.planned_upsert += kinds.upsert;
        summary.totals.planned_delete += kinds.delete;
        summary.totals.applied += applied.applied;
        summary.totals.unchanged += prepared.unchanged;
      }
      summary.totals.skipped += (prepared.skipped?.map_null || 0) + (prepared.skipped?.bad_row || 0) + (prepared.skipped?.conflict || 0);
      if (prepared.errors.length) summary.errors.push(...prepared.errors.slice(0, 5).map((e) => `${d.name}:${e.key}:${e.error}`));
    } catch (e) {
      const msg = sanitize(e.message);
      summary.domains[d.name] = { failed: msg };
      summary.errors.push(`${d.name}: ${msg}`);
      summary.totals.failed_domains++;
      if (MODE === "apply") {
        try { await supaQuery(`update private.d1_bridge_domain_state set last_run_at = now(), last_error = ${sqlLit(msg)} where domain = ${sqlLit(d.name)};`); } catch { /* best effort */ }
      }
      console.error(`domain ${d.name} failed: ${msg}`);
    }
  }
  if (EMIT_SQL) { writeFileSync(EMIT_SQL, emittedSql.join("\n\n") + "\n", "utf8"); }
  const status = summary.totals.failed_domains ? "failed" : "ok";
  summary.finished_at = new Date().toISOString();
  summary.status = status;
  if (MODE === "apply") await writeRun(summary.domains, status, summary.errors);
  const out = JSON.stringify(summary, null, 1);
  if (process.env.BRIDGE_SUMMARY_PATH) writeFileSync(process.env.BRIDGE_SUMMARY_PATH, out, "utf8");
  if (process.env.GITHUB_STEP_SUMMARY) {
    const md = [
      `### D1→Supabase 兼容桥（${MODE}）`,
      `run_id: \`${RUN_ID}\`，状态：**${status}**，迁移已就绪：**${summary.migration_present}**`,
      ``,
      `| 域 | 行 | upsert | delete | 未变 | 已应用 | 跳过 | 失败 |`,
      `|---|---:|---:|---:|---:|---:|---:|---|`,
      ...selected.map((d) => { const x = summary.domains[d.name] || {}; return `| ${d.name} | ${x.rows ?? "—"} | ${x.planned_upsert ?? "—"} | ${x.planned_delete ?? "—"} | ${x.unchanged ?? "—"} | ${x.applied ?? "—"} | ${x.skipped ? (x.skipped.map_null + x.skipped.bad_row + x.skipped.conflict) : "—"} | ${x.failed ? "❌ " + x.failed : "—"} |`; }),
      ``,
      `合计：upsert ${summary.totals.planned_upsert}，delete ${summary.totals.planned_delete}，unchanged ${summary.totals.unchanged}，applied ${summary.totals.applied}，failed_domains ${summary.totals.failed_domains}`,
      ...(summary.errors.length ? ["", "错误：", ...summary.errors.slice(0, 10).map((e) => `- ${e}`)] : []),
    ].join("\n");
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, md + "\n");
  }
  console.log(out);
  if (summary.totals.failed_domains) process.exitCode = 1;
}

main().catch((e) => {
  console.error(sanitize(e.message));
  process.exitCode = 1;
});
