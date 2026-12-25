// 澎湃更新「讨论」评价（edge/src/hyperos-reviews.js）的套件。
// 用真实 SQLite（node:sqlite，与 D1 同引擎）验证 UNIQUE(author_id,target_type,target_key) 的覆盖写与聚合读。

import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";
import { describe, expect, it } from "vitest";

import { hyperosReviews } from "./hyperos-reviews.js";
import { hmacFingerprint } from "./identity.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATION = readFileSync(resolve(HERE, "../migrations/0091_hyperos_reviews.sql"), "utf8");
const SECRET = "fixture-hyperos-reviews-identity-hmac-secret-over-32-chars";
const TOKEN_A = "fixture-hyperos-review-token-user-a";
const TOKEN_B = "fixture-hyperos-review-token-user-b";

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec(`
      CREATE TABLE identity_principal (user_id TEXT PRIMARY KEY NOT NULL, display_name TEXT NOT NULL DEFAULT '');
      CREATE TABLE identity_credential_fingerprint (fingerprint TEXT PRIMARY KEY NOT NULL, user_id TEXT NOT NULL, kind TEXT NOT NULL);
      CREATE TABLE identity_ban (user_id TEXT PRIMARY KEY NOT NULL, reason TEXT NOT NULL DEFAULT '', created_at TEXT NOT NULL DEFAULT '');
      CREATE TABLE write_throttle (bucket TEXT NOT NULL, key TEXT NOT NULL, window_start INTEGER NOT NULL, count INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (bucket, key));
      CREATE TABLE admin_hyperos_review_moderation (review_id INTEGER PRIMARY KEY NOT NULL, hidden INTEGER NOT NULL DEFAULT 0, reason TEXT NOT NULL DEFAULT '', updated_at TEXT NOT NULL);
    `);
    this.db.exec(MIGRATION);
  }

  prepare(sql) {
    const db = this;
    let bound = [];
    return {
      bind(...values) { bound = values; return this; },
      async first() { return db.db.prepare(sql).get(...bound) ?? null; },
      async all() { return { results: db.db.prepare(sql).all(...bound) }; },
      async run() {
        const result = db.db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
  }

  async batch() { return []; }
}

async function seedIdentity(db, token, userId, name) {
  const fingerprint = await hmacFingerprint(SECRET, "token", token);
  db.db.prepare("INSERT INTO identity_principal (user_id, display_name) VALUES (?, ?)").run(userId, name);
  db.db.prepare(
    "INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind) VALUES (?, ?, 'token')",
  ).run(fingerprint, userId);
}

function request(method, { token, body, query = "", ip = "203.0.113.7" } = {}) {
  const headers = { "CF-Connecting-IP": ip };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  return new Request(`https://edge.test/api/v1/hyperos-reviews${query}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

function review(overrides = {}) {
  return {
    targetType: "device",
    targetKey: "houji",
    targetName: "小米 14",
    rating: 5,
    body: "流畅，续航不错",
    deviceModel: "Redmi K70",
    systemName: "HyperOS 4",
    ...overrides,
  };
}

async function setup() {
  const d1 = new SqliteD1();
  await seedIdentity(d1, TOKEN_A, "10001", "用户A");
  await seedIdentity(d1, TOKEN_B, "10002", "用户B");
  const env = { DB: d1, IDENTITY_HMAC_SECRET: SECRET };
  return { d1, env };
}

describe("HyperOS reviews", () => {
  it("reads empty list anonymously", async () => {
    const { env } = await setup();
    const response = await hyperosReviews(request("GET", { query: "?type=device" }), env);
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ items: [] });
  });

  it("requires identity to write", async () => {
    const { env } = await setup();
    const response = await hyperosReviews(request("POST", { body: review() }), env);
    expect(response.status).toBe(401);
    expect((await response.json()).error).toBe("identity_required");
  });

  it("rejects invalid rating and target type", async () => {
    const { env } = await setup();
    const badRating = await hyperosReviews(request("POST", { token: TOKEN_A, body: review({ rating: 6 }) }), env);
    expect(badRating.status).toBe(400);
    const badType = await hyperosReviews(request("POST", { token: TOKEN_A, body: review({ targetType: "post" }) }), env);
    expect(badType.status).toBe(400);
  });

  it("aggregates device reviews and overwrites the same author's review", async () => {
    const { env } = await setup();
    await hyperosReviews(request("POST", { token: TOKEN_A, body: review({ rating: 5 }) }), env);
    await hyperosReviews(request("POST", { token: TOKEN_B, body: review({ rating: 3, body: "一般" }) }), env);
    await hyperosReviews(request("POST", { token: TOKEN_A, body: review({ rating: 4, body: "改口" }) }), env);

    const response = await hyperosReviews(request("GET", { query: "?type=device" }), env);
    const body = await response.json();
    expect(body.items).toHaveLength(1);
    expect(body.items[0]).toMatchObject({ targetKey: "houji", targetName: "小米 14", count: 2, rating: 3.5 });
    expect(body.items[0].reviews).toHaveLength(2);
  });

  it("keeps system reviews separate from device reviews", async () => {
    const { env } = await setup();
    await hyperosReviews(request("POST", {
      token: TOKEN_A,
      body: review({ targetType: "system", targetKey: "OS4.0.5.0.XOZCNXM", targetName: "OS4.0.5.0.XOZCNXM", rating: 4 }),
    }), env);
    const devices = await (await hyperosReviews(request("GET", { query: "?type=device" }), env)).json();
    const systems = await (await hyperosReviews(request("GET", { query: "?type=system" }), env)).json();
    expect(devices.items).toEqual([]);
    expect(systems.items).toHaveLength(1);
    expect(systems.items[0]).toMatchObject({ targetKey: "OS4.0.5.0.XOZCNXM", count: 1, rating: 4 });
  });
});
