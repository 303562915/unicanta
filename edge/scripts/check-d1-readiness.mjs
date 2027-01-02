#!/usr/bin/env node
// Read-only deployment gate. A migration run and a Pages push may start together;
// never publish handlers until the required migrations and their schema are usable.
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

export const REQUIRED_MIGRATION = "0147_crowd_airport_admin_archive.sql";
export const REQUIRED_RESEARCH_MIGRATION = "0148_research_applications.sql";
export const REQUIRED_PROMOTION_MIGRATION = "0148_promotion_ambassadors.sql";
export const REQUIRED_REFERRAL_MIGRATION = "0149_research_referrals.sql";
export const REQUIRED_NOTIFICATION_MIGRATION = "0150_research_notifications.sql";
export const READINESS_SQL = `SELECT
  EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${REQUIRED_MIGRATION}') AS migration_applied,
  EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${REQUIRED_RESEARCH_MIGRATION}') AS research_migration_applied,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'crowd_airport_admin_overrides') AS overrides_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'crowd_airport_admin_archive') AS archive_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'view' AND name = 'crowd_airports_admin_visible') AS admin_view_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'view' AND name = 'crowd_airports_visible') AS public_view_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'research_applications') AS research_table_ready,
  EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${REQUIRED_PROMOTION_MIGRATION}') AS promotion_migration_applied,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'promotion_ambassador_claims') AS promotion_claims_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'promotion_ambassador_claims' AND name = 'promotion_ambassador_claims_pending_post_idx') AS promotion_pending_index_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'promotion_ambassador_claims' AND name = 'promotion_ambassador_claims_owner_idx') AS promotion_owner_index_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'promotion_ambassador_claims' AND name = 'promotion_ambassador_claims_status_idx') AS promotion_status_index_ready,
  EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${REQUIRED_REFERRAL_MIGRATION}') AS research_referral_migration_applied,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'research_invite_codes') AS research_invite_codes_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'research_referrals') AS research_referrals_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'research_referrals' AND name = 'research_referrals_inviter_idx') AS research_referral_index_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'points_ledger' AND name = 'points_ledger_research_invite_ref_idx') AS research_reward_index_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'trigger' AND tbl_name = 'research_referrals' AND name = 'research_referral_grants') AS research_reward_trigger_ready,
  EXISTS (SELECT 1 FROM d1_migrations WHERE name = '${REQUIRED_NOTIFICATION_MIGRATION}') AS research_notification_migration_applied,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'research_notification_outbox') AS research_outbox_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'research_notification_outbox' AND name = 'research_notification_pending_idx') AS research_outbox_index_ready,
  EXISTS (SELECT 1 FROM sqlite_master WHERE type = 'trigger' AND tbl_name = 'research_applications' AND name = 'research_review_notification') AS research_notification_trigger_ready`;

// LIMIT 0 resolves every required column/view dependency without reading or
// returning business rows or applicant inventory. Ledger/schema names alone cannot
// catch missing columns or a partially applied migration that left a broken view.
export const READINESS_PROBES = Object.freeze([
  {
    name: "crowd_airport_admin_overrides",
    sql: "SELECT crowd_id, name, url, share, summary, target, status, period, total_price, details, updated_at FROM crowd_airport_admin_overrides LIMIT 0",
  },
  {
    name: "crowd_airport_admin_archive",
    sql: "SELECT crowd_id, archived, reason, actor, updated_at FROM crowd_airport_admin_archive LIMIT 0",
  },
  {
    name: "crowd_airports_admin_visible",
    sql: "SELECT id, source_id_order, name, url, summary, share, author, author_id, target, status, created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation, archived, archive_reason, archived_at FROM crowd_airports_admin_visible LIMIT 0",
  },
  {
    name: "crowd_airports_visible",
    sql: "SELECT id, source_id_order, name, url, summary, share, author, author_id, target, status, created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation FROM crowd_airports_visible LIMIT 0",
  },
  {
    name: "promotion_ambassador_claims",
    sql: "SELECT id, owner, platform, post_url, evidence_url, views, favorites, likes, note, status, requested_level, reviewed_level, review_note, created_at, reviewed_at, reviewer FROM promotion_ambassador_claims LIMIT 0",
  },
  {
    name: "research_applications",
    sql: "SELECT id, owner, status, apps_json, created_at, reviewed_at FROM research_applications LIMIT 0",
  },
  {
    name: "research_invite_codes",
    sql: "SELECT owner, code, created_at FROM research_invite_codes LIMIT 0",
  },
  {
    name: "research_referrals",
    sql: "SELECT invitee, inviter, code, redeemed_at FROM research_referrals LIMIT 0",
  },
  {
    name: "research_notification_outbox",
    sql: "SELECT application_id, owner, status, created_at, sent_at, attempts, next_attempt_at, lease_until, cancelled FROM research_notification_outbox LIMIT 0",
  },
]);

const READINESS_FLAGS = [
  "migration_applied", "overrides_ready", "archive_ready", "admin_view_ready", "public_view_ready",
  "research_migration_applied", "research_table_ready",
  "promotion_migration_applied", "promotion_claims_ready", "promotion_pending_index_ready",
  "promotion_owner_index_ready", "promotion_status_index_ready",
  "research_referral_migration_applied", "research_invite_codes_ready", "research_referrals_ready",
  "research_referral_index_ready", "research_reward_index_ready", "research_reward_trigger_ready",
  "research_notification_migration_applied", "research_outbox_ready", "research_outbox_index_ready",
  "research_notification_trigger_ready",
];

function apiFailure(response, body, result, label) {
  // Log only error categories/codes, never API payloads, credentials or rows.
  const errors = [...(Array.isArray(body?.errors) ? body.errors : []),
    ...(Array.isArray(result?.errors) ? result.errors : [])];
  const messages = [...errors.map((error) => error?.message || ""), result?.error || ""].join(" ");
  const category = /free tier|quota|daily.*limit/i.test(messages) ? "quota error"
    : [401, 403].includes(response.status) ? "authentication/permission error" : "API error";
  const codes = errors.map((error) => error?.code).filter((code) => Number.isInteger(code));
  return new Error(`D1 readiness ${label}: ${category} (HTTP ${response.status}${codes.length ? `; codes ${codes.join(",")}` : ""}); deployment blocked`);
}

/** Wait only for absent migration/schema objects; request or SQL errors fail immediately. */
export async function waitForD1Readiness({
  dryRun = false,
  env = process.env,
  fetchImpl = globalThis.fetch,
  now = Date.now,
  wait = (milliseconds) => new Promise((resolveWait) => setTimeout(resolveWait, milliseconds)),
  log = console.log,
  maxWaitMs = 6 * 60 * 1000,
  pollIntervalMs = 15 * 1000,
  requestTimeoutMs = 15 * 1000,
} = {}) {
  // Return before accessing credentials, even when invoked directly in a dry run.
  if (dryRun) {
    log("dry_run=true: skip D1 credentials and production readiness queries.");
    return { skipped: true };
  }
  const token = (env.CLOUDFLARE_D1_TOKEN || env.CLOUDFLARE_API_TOKEN || "").trim();
  if (!token) throw new Error("D1 readiness requires CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN); deployment blocked");
  for (const value of [maxWaitMs, pollIntervalMs, requestTimeoutMs]) {
    if (!Number.isFinite(value) || value <= 0) throw new Error("D1 readiness time limits must be positive; deployment blocked");
  }
  const account = env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
  const database = env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
  const url = `https://api.cloudflare.com/client/v4/accounts/${encodeURIComponent(account)}/d1/database/${encodeURIComponent(database)}/query`;
  const deadline = now() + maxWaitMs;
  let attempts = 0;
  const requiredMigrations = [REQUIRED_MIGRATION, REQUIRED_RESEARCH_MIGRATION, REQUIRED_PROMOTION_MIGRATION,
    REQUIRED_REFERRAL_MIGRATION, REQUIRED_NOTIFICATION_MIGRATION];
  let pending = [...requiredMigrations];
  const timedOut = () => new Error(`D1 readiness timed out after ${maxWaitMs}ms (pending: ${pending.join(", ")}); deployment blocked`);

  async function query(sql, label) {
    const remaining = deadline - now();
    if (remaining <= 0) throw timedOut();
    let response;
    let body;
    try {
      response = await fetchImpl(url, {
        method: "POST",
        headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
        body: JSON.stringify({ sql }),
        signal: AbortSignal.timeout(Math.max(1, Math.floor(Math.min(requestTimeoutMs, remaining)))),
      });
      body = await response.json();
    } catch {
      throw new Error(`D1 readiness ${label}: request failed, timed out or returned invalid JSON; deployment blocked`);
    }
    if (now() >= deadline) throw timedOut();
    const result = body?.result?.[0];
    if (!response.ok || body?.success !== true || result?.success === false) {
      throw apiFailure(response, body, result, label);
    }
    if (!Array.isArray(body.result) || body.result.length !== 1
      || result?.success !== true || !Array.isArray(result.results)) {
      throw new Error(`D1 readiness ${label}: malformed API result; deployment blocked`);
    }
    return result.results;
  }

  while (true) {
    attempts += 1;
    const rows = await query(READINESS_SQL, "migration/schema check");
    if (rows.length !== 1 || READINESS_FLAGS.some((flag) => ![0, 1].includes(rows[0]?.[flag]))) {
      throw new Error("D1 readiness migration/schema check: malformed readiness flags; deployment blocked");
    }
    pending = READINESS_FLAGS.filter((flag) => rows[0][flag] === 0);
    if (pending.length === 0) {
      for (const probe of READINESS_PROBES) {
        if ((await query(probe.sql, probe.name)).length !== 0) {
          throw new Error(`D1 readiness ${probe.name}: unexpected rows from LIMIT 0; deployment blocked`);
        }
      }
      log(`D1 readiness passed: ${requiredMigrations.join(", ")} recorded; required schema present and tables/views queryable (${attempts} check(s)).`);
      return { ready: true, attempts };
    }
    const remaining = deadline - now();
    if (remaining <= 0) throw timedOut();
    log(`D1 readiness pending: ${pending.join(", ")}; waiting for migration completion.`);
    await wait(Math.min(pollIntervalMs, remaining));
  }
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
  waitForD1Readiness({ dryRun: process.argv.includes("--dry-run") }).catch((error) => {
    console.error(`FAILED: ${error.message}`);
    process.exitCode = 1;
  });
}
