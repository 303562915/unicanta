import { readFileSync, readdirSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { hmacFingerprint } from "./identity.js";
import { planUsage } from "./plan-usage.js";
import { splitStatements } from "../scripts/sql-statements.mjs";

const SECRET = "fixture-plan-usage-secret-with-more-than-32-characters";
const MIGRATIONS = resolve(fileURLToPath(new URL("../migrations", import.meta.url)));
const OWNER_ID = "10001";
const ADOPTER_ID = "10002";
const OTHER_ID = "10003";
const OWNER_TOKEN = "owner-token-0123456789";
const ADOPTER_TOKEN = "adopter-token-0123456789";
const OTHER_TOKEN = "other-token-0123456789";
const TS24 = "2026-12-16T00:00:00.000Z";
const TS27 = "2026-12-16T00:00:00.000000Z";

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    for (const name of readdirSync(MIGRATIONS).filter((name) => name.endsWith(".sql")).sort()) {
      for (const sql of splitStatements(readFileSync(resolve(MIGRATIONS, name), "utf8"))) this.db.exec(sql);
    }
  }
  prepare(sql) {
    const db = this.db;
    let args = [];
    const statement = {
      bind(...values) { args = values; return statement; },
      async first() { return db.prepare(sql).get(...args) ?? null; },
      async all() { return { results: db.prepare(sql).all(...args) }; },
      async run() { db.prepare(sql).run(...args); return { success: true }; },
    };
    return statement;
  }
  async batch(statements) {
    for (const statement of statements) await statement.run();
    return statements.map(() => ({ success: true }));
  }
}

async function identity(db, id, name, token) {
  db.db.prepare(
    "INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
  ).run(id, name, TS24, TS24);
  const fingerprint = await hmacFingerprint(SECRET, "token", token);
  db.db.prepare(
    "INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)",
  ).run(fingerprint, id, TS24, TS24);
}

function addPlan(db, id, owner, isTest = 0) {
  db.db.prepare(
    `INSERT INTO plans (
       id, brand, model, rom, title, packages_json, owner, is_test, rebooted_at, created_at, updated_at
     ) VALUES (?, 'Xiaomi', 'M', 'hyperos', ?, '["pkg.a"]', ?, ?, ?, ?, ?)`,
  ).run(id, `方案 ${id}`, owner, isTest, TS27, TS27, TS27);
}

function request(token, body) {
  return new Request("https://edge.test/api/v1/plan-usage", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(body),
  });
}

async function call(db, token, body) {
  const response = await planUsage(request(token, body), { DB: db, IDENTITY_HMAC_SECRET: SECRET });
  return { status: response.status, body: await response.json() };
}

async function seeded() {
  const db = new SqliteD1();
  await identity(db, OWNER_ID, "作者", OWNER_TOKEN);
  await identity(db, ADOPTER_ID, "小明", ADOPTER_TOKEN);
  await identity(db, OTHER_ID, "小红", OTHER_TOKEN);
  db.db.prepare(
    "INSERT INTO identity_profile (user_id, model, codename, updated_at) VALUES (?, 'Mi 15', 'dada', ?)",
  ).run(ADOPTER_ID, TS27);
  db.db.prepare(
    "INSERT INTO identity_device_meta (user_id, market_name, updated_at) VALUES (?, '小米 15', ?)",
  ).run(ADOPTER_ID, TS27);
  addPlan(db, "101", OWNER_ID);
  addPlan(db, "102", OWNER_ID, 1);
  addPlan(db, "103", OTHER_ID);
  return db;
}

describe("plan usage", () => {
  it("counts unique adopters, repeat uses, excludes the author and exposes details only to the owner", async () => {
    const db = await seeded();
    expect((await call(db, null, { action: "record", planId: 101 })).status).toBe(401);
    expect(await call(db, ADOPTER_TOKEN, { action: "record", planId: 101 })).toMatchObject({ status: 200, body: { ok: true, recorded: true } });
    expect(await call(db, ADOPTER_TOKEN, { action: "record", planId: 101 })).toMatchObject({ status: 200, body: { ok: true, recorded: true } });
    expect(await call(db, OTHER_TOKEN, { action: "record", planId: 101 })).toMatchObject({ status: 200, body: { ok: true, recorded: true } });
    expect(await call(db, OWNER_TOKEN, { action: "record", planId: 101 })).toMatchObject({ status: 200, body: { ok: true, recorded: false, reason: "own_plan" } });
    expect((await call(db, ADOPTER_TOKEN, { action: "record", planId: 102 })).status).toBe(404);

    expect((await call(db, OWNER_TOKEN, { action: "summary" })).body).toEqual({
      items: [{ planId: "101", people: 2 }],
    });
    expect((await call(db, OTHER_TOKEN, { action: "summary" })).body).toEqual({ items: [] });

    const details = await call(db, OWNER_TOKEN, { action: "detail", planId: 101 });
    expect(details.status).toBe(200);
    expect(details.body.total).toBe(2);
    expect(details.body.hasMore).toBe(false);
    expect(details.body.items.find((row) => row.name === "小明")).toMatchObject({
      device: "小米 15",
      useCount: 2,
    });
    expect(JSON.stringify(details.body)).not.toContain(ADOPTER_TOKEN);
    expect(JSON.stringify(details.body)).not.toContain("10002");
    expect((await call(db, ADOPTER_TOKEN, { action: "detail", planId: 101 })).status).toBe(404);
    expect((await call(db, OWNER_TOKEN, { action: "detail", planId: 101, offset: -1 })).status).toBe(400);
  });

  it("paginates through every adopter without duplicates", async () => {
    const db = await seeded();
    const insert = db.db.prepare(
      "INSERT INTO plan_usage (plan_id, user_id, first_used_at, last_used_at, use_count) VALUES ('101', ?, ?, ?, 1)",
    );
    for (let i = 0; i < 52; i++) {
      const stamp = `2026-12-16T00:00:00.${String(i).padStart(6, "0")}Z`;
      insert.run(String(20001 + i), stamp, stamp);
    }
    const first = await call(db, OWNER_TOKEN, { action: "detail", planId: 101 });
    expect(first.body).toMatchObject({ total: 52, offset: 0, hasMore: true });
    expect(first.body.items).toHaveLength(50);
    const second = await call(db, OWNER_TOKEN, { action: "detail", planId: 101, offset: 50 });
    expect(second.body).toMatchObject({ total: 52, offset: 50, hasMore: false });
    expect(second.body.items).toHaveLength(2);
    expect(new Set([...first.body.items, ...second.body.items].map((row) => row.lastUsedAt)).size).toBe(52);
  });

  it("uses an anonymous label instead of exposing the internal user id", async () => {
    const db = await seeded();
    const token = "anonymous-token-0123456789";
    await identity(db, "10004", "", token);
    expect((await call(db, token, { action: "record", planId: 101 })).status).toBe(200);
    const details = await call(db, OWNER_TOKEN, { action: "detail", planId: 101 });
    expect(details.body.items).toEqual([
      expect.objectContaining({ name: "匿名用户" }),
    ]);
    expect(JSON.stringify(details.body)).not.toContain("10004");
  });

  it("keeps the migration idempotent", async () => {
    const db = await seeded();
    const sql = readFileSync(resolve(MIGRATIONS, "0142_plan_usage.sql"), "utf8");
    for (const statement of splitStatements(sql)) db.db.exec(statement);
    expect(db.db.prepare("SELECT count(*) AS n FROM plan_usage").get().n).toBe(0);
  });
});
