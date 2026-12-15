#!/usr/bin/env node
// 把 `edge/migrations/` 里还没应用过的迁移打到线上 D1。
//
// 为什么需要它：这台机器上不允许跑 wrangler（仓库铁律），而迁移只有「手工走 API」这一条路。
// 手工做就有两个后果：① 每次上线都要人守着；② D1 撞额度的时候（2026-12-15 发生过一次，
// 每日读取行数 5,000,000 被烧穿，UTC 零点才恢复）人得在零点之后再补一次。这个脚本交给
// GitHub Actions 定时跑，零点恢复后自己补上。
//
// 为什么不复用 `wrangler d1 migrations apply --remote`：那需要本机装 wrangler + 登录态；
// 而且它会自己维护 `d1_migrations`，我们在 API 上逐条打，必须自己记一笔，否则将来 wrangler
// 会把这些文件当成没跑过再放一遍（`0004` 的 ALTER 会报 duplicate column）。
//
// 逐条发的原因：D1 的 `/batch` 端点在这台库上返回 404，多语句请求又不接受 `params`。
// 因此每份迁移都必须写成幂等的（`IF NOT EXISTS` / `DROP … IF EXISTS` 再建）。
//
// 用法：node edge/scripts/apply-d1-migrations.mjs [--dry-run]
// 环境：CLOUDFLARE_D1_TOKEN（或 CLOUDFLARE_API_TOKEN），可选 CLOUDFLARE_ACCOUNT_ID /
//       CLOUDFLARE_D1_DATABASE_ID。

import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";

const ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const TOKEN = (process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "").trim();
const DRY_RUN = process.argv.includes("--dry-run");
// 按**脚本自身位置**锚定，而不是 cwd：CI 从仓库根跑（`node edge/scripts/...`），本地也可能 `cd edge` 后跑。
// 写成 `resolve("edge/migrations")` 在 `edge/` 里会变成 `edge/edge/migrations` —— 和 `verify-writes-sqlite.mjs`
// 踩过的是同一个坑（那次是 CI 红的）。
const MIGRATIONS_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");

// 免费额度耗尽时 D1 会对**所有**查询回这句话。这不是迁移写错了，等到 UTC 零点自然能跑，
// 所以这一种要按「今天先放过」处理，别把 CI 天天弄红。
const QUOTA_MARKER = "free tier daily row read limit";

function isQuota(error) {
  return String(error?.message ?? error).includes(QUOTA_MARKER);
}

async function d1(sql) {
  const url = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT_ID}/d1/database/${DATABASE_ID}/query`;
  const response = await fetch(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ sql }),
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok || body.success === false) {
    const message = body?.errors?.map((e) => e.message).join("; ") || `HTTP ${response.status}`;
    throw new Error(message);
  }
  return body.result;
}

/** 去掉整行注释再按顶层分号切。SQLite 迁移里没有 `$$` 块，简单切就够。 */
function statements(sql) {
  return sql
    .split(/\r?\n/)
    .filter((line) => !/^\s*--/.test(line))
    .join("\n")
    .split(";")
    .map((s) => s.trim())
    .filter((s) => s.length > 0);
}

async function applied() {
  const rows = await d1("select name from d1_migrations");
  const names = rows?.[0]?.results ?? [];
  return new Set(names.map((row) => String(row.name)));
}

async function main() {
  if (!TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");

  const files = readdirSync(MIGRATIONS_DIR)
    .filter((name) => name.endsWith(".sql"))
    .sort();
  const done = await applied();
  const pending = files.filter((name) => !done.has(name));

  if (pending.length === 0) {
    console.log(`nothing to apply (${files.length} migrations already recorded)`);
    return;
  }

  console.log(`pending: ${pending.join(", ")}`);
  for (const name of pending) {
    const list = statements(readFileSync(resolve(MIGRATIONS_DIR, name), "utf8"));
    console.log(`  ${name}: ${list.length} statement(s)`);
    if (DRY_RUN) continue;
    for (let i = 0; i < list.length; i += 1) {
      try {
        await d1(list[i]);
      } catch (error) {
        console.error(`  ${name} [${i + 1}] FAILED: ${error.message}`);
        throw error;
      }
    }
    const escaped = name.replace(/'/g, "''");
    await d1(
      `INSERT INTO d1_migrations (name, applied_at) SELECT '${escaped}', datetime('now') ` +
        `WHERE NOT EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${escaped}')`,
    );
    console.log(`  ${name}: applied and recorded`);
  }
}

main().catch((error) => {
  if (isQuota(error)) {
    console.log(`::warning::D1 free-tier daily read limit is exhausted; will retry on the next run (resets at 00:00 UTC).`);
    console.log(`detail: ${error.message}`);
    // **不能 exit 0。** 2026-12-15 实测：额度耗尽时这条分支让 run 显示 success，
    // 而 `d1_migrations` 一份都没多 —— 「绿的、什么都没做」比红更坏，人扫一眼 run 列表会以为迁移到位了。
    // 75 = EX_TEMPFAIL（sysexits.h）：调用方据此区分「暂时做不了」与「真失败」。
    process.exitCode = 75;
    return;
  }
  console.error(`FAILED: ${error.message}`);
  process.exitCode = 1;
});
