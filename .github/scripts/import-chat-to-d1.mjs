#!/usr/bin/env node
/**
 * Supabase → D1 chat import.
 *
 * 聊天域还留在 Supabase（Realtime 广播、34 个 RPC），这一支只做**一次性对拷**：
 * 把六张表搬进 `edge/migrations/0089_chat.sql` 建的那套 D1 表，让边缘读口有真数据可读。
 * 对拷之后两边并行一段时间（影子读），切流由客户端开关决定，跟这个脚本无关。
 *
 * 表格与列的对应关系是一一照抄的，没有改名：
 *   public.conversations         → conversations
 *   public.conversation_members  → conversation_members
 *   public.messages              → messages
 *   private.message_hidden       → message_hidden
 *   public.group_rename_log      → group_rename_log
 *   public.group_avatar_log      → group_avatar_log
 *
 * 时间戳在**源端**就格式化成 27 位 UTC（`to_char(… 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')`），
 * 与 0007/0029 那套定长口径一致，也和 Supabase RPC 返回给客户端的字符串逐字节相同 ——
 * 影子读阶段这一点很关键：客户端拿到的 `created_at` 必须两边一模一样，否则每个消息气泡都算"变了"。
 *
 * 写入用 `INSERT OR REPLACE`：重跑同一份数据得到同一份结果，不会长出新行。**但**这同时意味着
 * 「切流之后再跑一次」会用 Supabase 的旧值覆盖边缘上的新消息。所以这个脚本只该在切流**之前**
 * 反复跑；切流之后它不是同步工具（真正的同步是 outbox + 双写，另一件事）。
 *
 * Usage:
 *   node .github/scripts/import-chat-to-d1.mjs --mode=dry-run
 *   node .github/scripts/import-chat-to-d1.mjs --mode=apply
 *   node .github/scripts/import-chat-to-d1.mjs --mode=apply --only=messages,conversations
 *
 * Env: CLOUDFLARE_D1_TOKEN, SUPABASE_ACCESS_TOKEN
 * Optional: CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_D1_DATABASE_ID, SUPABASE_PROJECT_REF,
 *           SUPABASE_MGMT_TRANSPORT=curl (local Windows transport), GITHUB_STEP_SUMMARY
 */

import { execFileSync } from "node:child_process";
import { appendFileSync } from "node:fs";

const D1_ACCOUNT = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const D1_DB = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const SUPABASE_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || "";
const SUPA_TOKEN = process.env.SUPABASE_ACCESS_TOKEN || "";
const D1_URL = `https://api.cloudflare.com/client/v4/accounts/${D1_ACCOUNT}/d1/database/${D1_DB}/query`;
const SUPA_URL = `https://api.supabase.com/v1/projects/${SUPABASE_REF}/database/query`;
const TRANSPORT = process.env.SUPABASE_MGMT_TRANSPORT || "fetch";

const args = new Map(process.argv.slice(2).map((a) => {
  if (!a.startsWith("--")) return [a, "1"];
  const i = a.indexOf("=");
  return i === -1 ? [a.slice(2), "1"] : [a.slice(2, i), a.slice(i + 1)];
}));
const MODE = (args.get("mode") || "dry-run").replace(/_/g, "-");
if (!["dry-run", "apply"].includes(MODE)) { console.error("bad --mode"); process.exit(2); }
if (!D1_TOKEN || !SUPA_TOKEN) { console.error("missing D1/Supabase token"); process.exit(2); }

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sanitize = (s) => String(s ?? "")
  .replace(/sbp_[0-9a-f]+/g, "<redacted>")
  .replace(/Bearer\s+\S+/g, "Bearer <redacted>")
  .slice(0, 500);

async function httpRetry(url, opts, label, { retries = 4, timeoutMs = 60000 } = {}) {
  let last;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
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
      last = e;
      if (attempt === retries) break;
      await sleep(Math.min(15000, 500 * 2 ** attempt + Math.floor(Math.random() * 400)));
    }
  }
  throw new Error(`${label} failed: ${sanitize(last?.message || last)}`);
}

// One request may carry several statements; D1 answers with one result per statement.
async function d1(sql) {
  const { res, text } = await httpRetry(D1_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${D1_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ sql }),
  }, "d1");
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`d1 bad json HTTP ${res.status}`); }
  if (!res.ok || body.success === false) {
    throw new Error(`d1 HTTP ${res.status}: ${sanitize(JSON.stringify(body.errors ?? body))}`);
  }
  return body.result ?? [];
}

function supaViaCurl(sql) {
  const out = execFileSync("curl.exe", [
    "--noproxy", "*", "-sS", "--fail-with-body", "-X", "POST", SUPA_URL,
    "-H", `Authorization: Bearer ${SUPA_TOKEN}`,
    "-H", "Content-Type: application/json",
    "--data-binary", "@-",
  ], { input: JSON.stringify({ query: sql }), encoding: "utf8", maxBuffer: 512 * 1024 * 1024 });
  return JSON.parse(out);
}

async function supa(sql) {
  if (TRANSPORT === "curl") return supaViaCurl(sql);
  const { res, text } = await httpRetry(SUPA_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${SUPA_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ query: sql }),
  }, "supabase", { timeoutMs: 120000 });
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`supabase bad json HTTP ${res.status}`); }
  if (!res.ok || !Array.isArray(body)) throw new Error(`supabase HTTP ${res.status}: ${sanitize(text)}`);
  return body;
}

const sqlLit = (v) => {
  if (v === null || v === undefined) return "null";
  if (typeof v === "number") { if (!Number.isFinite(v)) throw new Error("non-finite number"); return String(Math.trunc(v)); }
  if (typeof v === "boolean") return v ? "1" : "0";
  const s = String(v);
  if (s.includes("\u0000")) throw new Error("nul_char");
  return "'" + s.replace(/'/g, "''") + "'";
};
const asBoolInt = (v) => (v === true || v === 1 || v === "1" || v === "true" ? 1 : 0);
// bigint 从 Management API 回来可能是数字也可能是字符串，统一成安全整数
// （当前最大 5,242，离 2^53 有十个数量级，安全整数这个闸不会误伤）。
const num = (v) => {
  const n = Number(v);
  if (!Number.isSafeInteger(n)) throw new Error(`non-integer id: ${String(v).slice(0, 24)}`);
  return n;
};

// ---------------------------------------------------------------- 源端读取

const US = `'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'`;
// 列名一律加双引号：`at` 这类列名在 `at time zone` 前面不加引号会被 Postgres 读成语法的一部分。
// 带表别名的（`h.created_at`）只给末段加引号，整串加引号会变成"叫这个名字的列"而不是表里的列。
const quoteCol = (col) => {
  const s = String(col);
  const dot = s.lastIndexOf(".");
  return dot === -1 ? `"${s}"` : `${s.slice(0, dot + 1)}"${s.slice(dot + 1)}"`;
};
const ts = (col) => `to_char(${quoteCol(col)} at time zone 'utc', ${US})`;
const tsN = (col) => `case when ${quoteCol(col)} is null then null else ${ts(col)} end`;

const SOURCES = {
  conversations: {
    d1: "conversations",
    cols: ["id", "kind", "title", "created_by", "created_at", "last_message_at",
      "announcement", "invite_code", "intro", "allow_image", "avatar"],
    key: "id",
    page: 5000,
    select: (last, limit) => `
      SELECT id AS id, kind, coalesce(title,'') AS title, coalesce(created_by,'') AS created_by,
             ${ts("created_at")} AS created_at, ${ts("last_message_at")} AS last_message_at,
             coalesce(announcement,'') AS announcement, invite_code,
             coalesce(intro,'') AS intro, coalesce(allow_image,false) AS allow_image,
             coalesce(avatar,'') AS avatar
        FROM public.conversations
       WHERE id > ${Number(last)}
       ORDER BY id ASC LIMIT ${Number(limit)}`,
    coerce: (r) => ({
      ...r,
      id: num(r.id),
      allow_image: asBoolInt(r.allow_image),
      invite_code: r.invite_code === null || r.invite_code === undefined ? null : String(r.invite_code),
    }),
  },

  conversation_members: {
    d1: "conversation_members",
    cols: ["conversation_id", "member", "member_name", "joined_at", "last_read_at",
      "pinned_at", "muted", "nickname", "folded", "typing_at"],
    key: "__ord",
    page: 4000,
    // 复合主键，没有自增 id 可用来翻页；按 (conversation_id, member) 稳定排序后 OFFET 翻页。
    // 这张表在一次导入里不会变（导入期间没有新成员进群），所以 OFFSET 是安全的。
    select: (offset, limit) => `
      SELECT __rn::text AS __ord, conversation_id AS conversation_id, member,
             coalesce(member_name,'') AS member_name,
             ${ts("joined_at")} AS joined_at, ${ts("last_read_at")} AS last_read_at,
             ${tsN("pinned_at")} AS pinned_at, coalesce(muted,false) AS muted,
             coalesce(nickname,'') AS nickname, coalesce(folded,false) AS folded,
             ${tsN("typing_at")} AS typing_at
        FROM (
          SELECT row_number() over (order by conversation_id asc, member asc) AS __rn, *
            FROM public.conversation_members
        ) s
       WHERE __rn > ${Number(offset)}
       ORDER BY __rn ASC LIMIT ${Number(limit)}`,
    offsetPage: true,
    coerce: (r) => ({ ...r, conversation_id: num(r.conversation_id), muted: asBoolInt(r.muted), folded: asBoolInt(r.folded) }),
  },

  messages: {
    d1: "messages",
    cols: ["id", "conversation_id", "sender", "sender_name", "body", "created_at",
      "removed", "kind", "mentions_json", "reply_to", "pinned_at", "pinned_by"],
    key: "id",
    page: 1000,
    select: (last, limit) => `
      SELECT id AS id, conversation_id AS conversation_id, sender,
             coalesce(sender_name,'') AS sender_name, body, ${ts("created_at")} AS created_at,
             coalesce(removed,false) AS removed, coalesce(kind,'text') AS kind,
             coalesce(to_json(mentions)::text, '[]') AS mentions_json,
             reply_to AS reply_to,
             ${tsN("pinned_at")} AS pinned_at, coalesce(pinned_by,'') AS pinned_by
        FROM public.messages
       WHERE id > ${Number(last)}
       ORDER BY id ASC LIMIT ${Number(limit)}`,
    coerce: (r) => ({
      ...r,
      id: num(r.id),
      conversation_id: num(r.conversation_id),
      reply_to: r.reply_to === null || r.reply_to === undefined ? null : num(r.reply_to),
      removed: asBoolInt(r.removed),
    }),
  },

  message_hidden: {
    d1: "message_hidden",
    cols: ["message_id", "owner", "created_at"],
    key: "src_id",
    page: 20000,
    // 只搬**还够得着**的行：owner 必须仍然是那条消息所属会话的成员。
    //
    // 原表 164,059 行里有 144,298 行的 owner 已经不在那个会话里了（退群/被踢），那些行在 D1 里
    // 永远读不到 —— 每个读口进来第一件事就是判成员资格，不是成员直接返回空。搬它们只会白烧写入
    // 额度（D1 免费档每天 10 万行写），而语义没有任何损失。
    //
    // 唯一的损失是「退了又回来」：原来的隐藏掩码不会跟着回来。那一档在 Supabase 那边也只是
    // 历史残留，读口从来不会按它过滤非成员的请求，所以不改变可见行为。
    select: (last, limit) => `
      SELECT h.id::text AS src_id, h.message_id AS message_id, h.owner,
             ${ts("h.created_at")} AS created_at
        FROM private.message_hidden h
        JOIN public.messages m ON m.id = h.message_id
        JOIN public.conversation_members k
          ON k.conversation_id = m.conversation_id AND k.member = h.owner
       WHERE h.id > ${Number(last)}
       ORDER BY h.id ASC LIMIT ${Number(limit)}`,
    coerce: (r) => ({ ...r, message_id: num(r.message_id) }),
  },

  group_rename_log: {
    d1: "group_rename_log",
    cols: ["id", "conversation_id", "member", "old_title", "new_title", "at", "ip"],
    key: "id",
    page: 5000,
    select: (last, limit) => `
      SELECT id AS id, conversation_id AS conversation_id, member,
             coalesce(old_title,'') AS old_title, coalesce(new_title,'') AS new_title,
             ${ts("at")} AS at, coalesce(ip,'') AS ip
        FROM public.group_rename_log
       WHERE id > ${Number(last)}
       ORDER BY id ASC LIMIT ${Number(limit)}`,
    coerce: (r) => ({ ...r, id: num(r.id), conversation_id: num(r.conversation_id) }),
  },

  group_avatar_log: {
    d1: "group_avatar_log",
    cols: ["id", "conversation_id", "member", "old_url", "new_url", "at", "ip"],
    key: "id",
    page: 5000,
    select: (last, limit) => `
      SELECT id AS id, conversation_id AS conversation_id, member,
             coalesce(old_url,'') AS old_url, coalesce(new_url,'') AS new_url,
             ${ts("at")} AS at, coalesce(ip,'') AS ip
        FROM public.group_avatar_log
       WHERE id > ${Number(last)}
       ORDER BY id ASC LIMIT ${Number(limit)}`,
    coerce: (r) => ({ ...r, id: num(r.id), conversation_id: num(r.conversation_id) }),
  },
};

async function readAll(name, spec) {
  const rows = [];
  if (spec.offsetPage) {
    for (let offset = 0; ; offset += spec.page) {
      const page = await supa(spec.select(offset, spec.page));
      rows.push(...page);
      if (page.length < spec.page) break;
      await sleep(60);
    }
  } else {
    let last = "0";
    for (;;) {
      const page = await supa(spec.select(last, spec.page));
      rows.push(...page);
      if (page.length < spec.page) break;
      last = String(page[page.length - 1][spec.key]);
      if (!/^[0-9]+$/.test(last)) throw new Error(`pagination key invalid for ${name}: ${last}`);
      await sleep(60);
    }
  }
  return spec.coerce ? rows.map(spec.coerce) : rows;
}

// ---------------------------------------------------------------- 写入 D1

const MAX_STMT_BYTES = 90 * 1024;
const MAX_REQ_BYTES = 380 * 1024;

function insertGroup(table, cols, rows) {
  const colList = cols.join(",");
  const values = rows.map((r) => `(${cols.map((c) => sqlLit(r[c])).join(",")})`).join(",");
  return `INSERT OR REPLACE INTO ${table} (${colList}) VALUES ${values}`;
}

/** 把一批行切成 ≤MAX_STMT_BYTES 的语句，再把语句打包成 ≤MAX_REQ_BYTES 的请求。 */
async function flush(spec, rows, stats) {
  if (rows.length === 0) return;
  const statements = [];
  let current = [];
  let bytes = 0;
  for (const row of rows) {
    const size = spec.cols.reduce((n, c) => n + String(row[c] ?? "").length + 12, 0) + 8;
    if (current.length > 0 && bytes + size > MAX_STMT_BYTES) {
      statements.push(insertGroup(spec.d1, spec.cols, current));
      current = [];
      bytes = 0;
    }
    current.push(row);
    bytes += size;
  }
  if (current.length > 0) statements.push(insertGroup(spec.d1, spec.cols, current));

  let batch = [];
  let batchBytes = 0;
  const send = async () => {
    if (batch.length === 0) return;
    if (MODE === "apply") {
      const results = await d1(batch.join(";\n"));
      const changed = results.reduce((n, r) => n + (r?.meta?.changes ?? 0), 0);
      stats.statements += results.length;
      stats.changed += changed;
    }
    batch = [];
    batchBytes = 0;
  };
  for (const stmt of statements) {
    if (batch.length > 0 && batchBytes + stmt.length > MAX_REQ_BYTES) await send();
    batch.push(stmt);
    batchBytes += stmt.length;
  }
  await send();
}

// ---------------------------------------------------------------- main

const wanted = (args.get("only") || "").split(",").map((s) => s.trim()).filter(Boolean);
const names = wanted.length > 0 ? wanted : Object.keys(SOURCES);
for (const n of names) if (!SOURCES[n]) { console.error(`unknown table: ${n}`); process.exit(2); }

if (MODE === "apply") {
  const [probe] = await d1("SELECT count(*) AS n FROM conversations");
  if (probe?.results?.[0]?.n === undefined) throw new Error("conversations table missing in D1 — apply 0089 first");
}

const summary = [];
const startedAt = Date.now();

for (const name of names) {
  const spec = SOURCES[name];
  const t0 = Date.now();
  const rows = await readAll(name, spec);
  const stats = { statements: 0, changed: 0 };
  for (let i = 0; i < rows.length; i += 2000) {
    await flush(spec, rows.slice(i, i + 2000), stats);
  }
  const [countRes] = await d1(`SELECT count(*) AS n FROM ${spec.d1}`);
  const d1Count = countRes?.results?.[0]?.n ?? null;
  const line = {
    table: name,
    source: rows.length,
    d1: d1Count,
    statements: stats.statements,
    changed: stats.changed,
    match: d1Count === rows.length,
    seconds: Math.round((Date.now() - t0) / 100) / 10,
  };
  summary.push(line);
  console.log(JSON.stringify(line));
}

// ---------------------------------------------------------------- 计数器

let seq = null;
if (MODE === "apply") {
  const [res] = await d1(`
    UPDATE chat_id_seq
       SET next_conversation = max(next_conversation, coalesce((SELECT max(CAST(id AS INTEGER)) FROM conversations), 0) + 1),
           next_message      = max(next_message,      coalesce((SELECT max(CAST(id AS INTEGER)) FROM messages), 0) + 1),
           next_rename_log   = max(next_rename_log,   coalesce((SELECT max(CAST(id AS INTEGER)) FROM group_rename_log), 0) + 1),
           next_avatar_log   = max(next_avatar_log,   coalesce((SELECT max(CAST(id AS INTEGER)) FROM group_avatar_log), 0) + 1)
     WHERE singleton = 1
     RETURNING next_conversation, next_message, next_rename_log, next_avatar_log`);
  seq = res?.results?.[0] ?? null;
}

const mismatched = summary.filter((s) => MODE === "apply" && !s.match);
console.log(JSON.stringify({
  mode: MODE,
  seconds: Math.round((Date.now() - startedAt) / 100) / 10,
  sequence: seq,
  mismatched: mismatched.map((s) => s.table),
}));

if (process.env.GITHUB_STEP_SUMMARY) {
  const lines = [
    `### 聊天数据导入 D1（${MODE}）`,
    "",
    "| 表 | 源行数 | D1 行数 | 一致 | 语句 | 变更行 | 耗时 |",
    "|---|---|---|---|---|---|---|",
    ...summary.map((s) => `| ${s.table} | ${s.source} | ${s.d1} | ${s.match ? "✅" : "❌"} | ${s.statements} | ${s.changed} | ${s.seconds}s |`),
  ];
  if (seq) lines.push("", `计数器：conversation=${seq.next_conversation} message=${seq.next_message} rename_log=${seq.next_rename_log} avatar_log=${seq.next_avatar_log}`);
  appendFileSync(process.env.GITHUB_STEP_SUMMARY, lines.join("\n") + "\n");
}

if (mismatched.length > 0) process.exit(1);

