/**
 * 管理员凭据哈希导入：Supabase `private.admin_keys`（明文 secret） -> D1 `admin_credential`（只存 SHA-256 摘要）。
 *
 * 铁律：
 *   1. secret / 摘要都只在本进程内存里；日志只输出计数与表名，不输出任何 secret、摘要或行内容；
 *   2. 对 Supabase 只发一条 `select name, secret from private.admin_keys`，不写 Supabase；
 *   3. 默认 dry-run（只读 + 计算 + 打印计数）；加 `--apply` 才写 D1；
 *   4. 写入是幂等 upsert：同一摘要重复跑报告 changes=0，不新增行，已吊销的行会被恢复。
 *
 * 用法：
 *   node edge/scripts/import-admin-credentials.mjs            # dry-run（默认）
 *   node edge/scripts/import-admin-credentials.mjs --apply    # 写入 D1 admin_credential
 *
 * 需要的环境变量（只在运行时读取，不写进仓库）：
 *   SUPABASE_ACCESS_TOKEN      Supabase Management PAT（必需）
 *   CLOUDFLARE_D1_TOKEN        或 CLOUDFLARE_API_TOKEN（--apply 时必需）
 *   SUPABASE_PROJECT_REF       默认 axuhfogeovtsbxokqccf
 *   CLOUDFLARE_ACCOUNT_ID      默认 b26f72da84a182f2702ae1e1b175c467
 *   CLOUDFLARE_D1_DATABASE_ID  默认 3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b
 */

import { createHash } from "node:crypto";

const SUPABASE_ACCESS_TOKEN = process.env.SUPABASE_ACCESS_TOKEN ?? "";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "";
const SUPABASE_PROJECT_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";

const APPLY = process.argv.includes("--apply");
const SUPABASE_QUERY_URL = `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`;
const D1_QUERY_URL =
  `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}` +
  `/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;
const MIN_TOKEN_LENGTH = 8;
const UPSERT_SQL = `
  INSERT INTO admin_credential (token_sha256, label, created_at, revoked_at)
  VALUES (?, ?, ?, NULL)
  ON CONFLICT(token_sha256) DO UPDATE SET
    label = excluded.label,
    revoked_at = NULL
  WHERE admin_credential.label <> excluded.label OR admin_credential.revoked_at IS NOT NULL
`;

class HttpError extends Error {
  constructor(label, status) {
    super(`${label}: HTTP ${status}`);
    this.label = label;
    this.status = status;
  }
}

async function postJson(label, url, headers, body) {
  const response = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(60_000),
  });
  if (!response.ok) throw new HttpError(label, response.status);
  const text = await response.text();
  try {
    return JSON.parse(text);
  } catch {
    throw new Error(`${label}: non-JSON response`);
  }
}

async function supabaseQuery(sql) {
  const payload = await postJson(
    "supabase",
    SUPABASE_QUERY_URL,
    { Authorization: `Bearer ${SUPABASE_ACCESS_TOKEN}` },
    { query: sql },
  );
  if (!Array.isArray(payload)) throw new Error("supabase: unexpected response shape");
  return payload;
}

async function d1Write(sql, params) {
  const payload = await postJson("d1", D1_QUERY_URL, { Authorization: `Bearer ${D1_TOKEN}` }, { sql, params });
  if (!payload?.success) throw new Error("d1: request failed");
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  return Number(first?.meta?.changes ?? 0);
}

function sha256Hex(value) {
  return createHash("sha256").update(String(value), "utf8").digest("hex");
}

async function main() {
  if (!SUPABASE_ACCESS_TOKEN) throw new Error("SUPABASE_ACCESS_TOKEN is not set");
  if (APPLY && !D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN / CLOUDFLARE_API_TOKEN is not set");

  const rows = await supabaseQuery("select name, secret from private.admin_keys order by id");
  const entries = [];
  let skippedShort = 0;
  let skippedInvalid = 0;
  for (const row of rows) {
    const secret = typeof row?.secret === "string" ? row.secret : "";
    if (secret.length < MIN_TOKEN_LENGTH) {
      skippedShort += 1;
      continue;
    }
    const digest = sha256Hex(secret);
    if (!/^[0-9a-f]{64}$/.test(digest)) {
      skippedInvalid += 1;
      continue;
    }
    const label = String(row?.name ?? "admin").trim().slice(0, 64) || "admin";
    entries.push({ digest, label });
  }

  console.log(
    `admin credentials: source_rows=${rows.length} usable=${entries.length} skipped_short=${skippedShort} skipped_invalid=${skippedInvalid} mode=${APPLY ? "apply" : "dry-run"}`,
  );

  if (!APPLY) {
    console.log("dry-run: no D1 write; rerun with --apply to upsert hashes into admin_credential");
    return;
  }

  let changed = 0;
  let unchanged = 0;
  let failed = 0;
  for (const entry of entries) {
    try {
      const changes = await d1Write(UPSERT_SQL, [entry.digest, entry.label, new Date().toISOString()]);
      if (changes > 0) changed += 1;
      else unchanged += 1;
    } catch {
      failed += 1;
    }
  }
  console.log(`admin credentials: applied=${entries.length} changed=${changed} unchanged=${unchanged} failed=${failed}`);
  if (failed > 0) process.exitCode = 1;
}

main().catch((error) => {
  // 只输出错误类别 / 状态码；不输出响应体、参数或任何凭据相关值。
  console.error(`import-admin-credentials failed: ${error?.message ?? error?.name ?? "unknown"}`);
  process.exitCode = 1;
});
