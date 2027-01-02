// Sponsor claims: a user declaration stays private until an admin approves it into sponsor_entries.
import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import { describe, expect, it } from "vitest";

import { adminConsole } from "./admin-console.js";
import { sponsorClaims } from "./sponsor-claims.js";
import { hmacFingerprint } from "./identity.js";
import { splitStatements } from "../scripts/sql-statements.mjs";

const MIGRATIONS_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");
const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const ADMIN_TOKEN = "fixture-admin-token-0123456789";
const ADMIN_SHA = createHash("sha256").update(ADMIN_TOKEN, "utf8").digest("hex");
const USER_ID = "10003";
const STAMP24 = "2026-12-16T00:00:00.000Z";

function applyMigrations(db) {
  const files = readdirSync(MIGRATIONS_DIR)
    .filter((name) => name.endsWith(".sql") && name <= "0076_sponsor_claims.sql")
    .sort();
  for (const name of files) {
    for (const statement of splitStatements(readFileSync(resolve(MIGRATIONS_DIR, name), "utf8"))) {
      db.exec(statement);
    }
  }
}

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    applyMigrations(this.db);
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    const statement = {
      bind(...values) { bound = values; return statement; },
      async first() { return db.prepare(sql).get(...bound) ?? null; },
      async all() { return { results: db.prepare(sql).all(...bound) }; },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
    return statement;
  }

  async batch(statements) {
    const results = [];
    for (const statement of statements) results.push(await statement.run());
    return results;
  }

  run(sql, ...params) { return this.db.prepare(sql).run(...params); }
  get(sql, ...params) { return this.db.prepare(sql).get(...params) ?? null; }
}

async function makeEnv() {
  const db = new SqliteD1();
  db.run(
    "INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
    USER_ID, "Alice", STAMP24, STAMP24,
  );
  const fingerprint = await hmacFingerprint(SECRET, "token", TOKEN);
  db.run(
    `INSERT INTO identity_credential_fingerprint
       (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)`,
    fingerprint, USER_ID, STAMP24, STAMP24,
  );
  return {
    DB: db,
    IDENTITY_HMAC_SECRET: SECRET,
    ADMIN_TOKEN_SHA256: ADMIN_SHA,
  };
}

async function claimRequest(body) {
  return new Request("https://edge.test/api/v1/sponsor-claims", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
    body: JSON.stringify(body),
  });
}

async function adminRequest(action, body) {
  return new Request(`https://edge.test/api/v1/admin/${action}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Admin-Token": ADMIN_TOKEN },
    body: JSON.stringify(body),
  });
}

describe("sponsor claims", () => {
  it("keeps a claim out of sponsor_entries until an admin approves it", async () => {
    const env = await makeEnv();
    const created = await sponsorClaims(await claimRequest({ amount: 8.8, name: "微信名" }), env);
    expect(created.status).toBe(200);
    const createdBody = await created.json();
    expect(createdBody.id).toBeGreaterThan(0);

    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_entries").n).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_claims WHERE status = 'pending'").n).toBe(1);

    const listed = await adminConsole(await adminRequest("sponsor-claims", { status: "pending" }), env, "sponsor-claims");
    expect(listed.status).toBe(200);
    const pending = await listed.json();
    expect(pending).toHaveLength(1);
    expect(pending[0]).toMatchObject({ owner: USER_ID, claimed_amount: 8.8, name: "微信名", status: "pending" });

    const approved = await adminConsole(
      await adminRequest("sponsor-claim-review", {
        id: pending[0].id,
        action: "approve",
        confirmed_amount: 9.9,
        payment_time: "2026-12-18T04:30:00.000Z",
      }),
      env,
      "sponsor-claim-review",
    );
    expect(approved.status).toBe(200);
    expect(await approved.json()).toMatchObject({ ok: true, status: "approved" });

    const entry = env.DB.get("SELECT owner, amount_yuan, kind, source, created_at FROM sponsor_entries");
    expect(entry).toMatchObject({
      owner: USER_ID,
      amount_yuan: 9.9,
      kind: "money",
      source: "admin",
      created_at: "2026-12-18T04:30:00.000000Z",
    });
    expect(env.DB.get("SELECT status, confirmed_amount, payment_time FROM sponsor_claims").status).toBe("approved");
  });

  it("rejects without creating a sponsor entry and refuses a second review", async () => {
    const env = await makeEnv();
    const created = await (await sponsorClaims(await claimRequest({ amount: 1 }), env)).json();
    const rejected = await adminConsole(
      await adminRequest("sponsor-claim-review", { id: created.id, action: "reject" }),
      env,
      "sponsor-claim-review",
    );
    expect(rejected.status).toBe(200);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_entries").n).toBe(0);
    const again = await adminConsole(
      await adminRequest("sponsor-claim-review", { id: created.id, action: "approve", confirmed_amount: 1, payment_time: "2026-12-18T04:30:00.000Z" }),
      env,
      "sponsor-claim-review",
    );
    expect(again.status).toBe(409);
  });
});
