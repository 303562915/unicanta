// 电池健康上报/历史（edge/src/battery-health.js）的套件。
//
// 用真实 SQLite（Node 内置 node:sqlite）而不是 FakeD1：这条路由的正确性一半在 SQL 的
// UNIQUE(user_id, log_capture_time, nickname) 与 ORDER BY ... LIMIT 上，FakeD1 证明不了。

import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";
import { describe, expect, it } from "vitest";

import { batteryHealth } from "./battery-health.js";
import { hmacFingerprint } from "./identity.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATION = readFileSync(resolve(HERE, "../migrations/0040_battery_reports.sql"), "utf8");

const SECRET = "fixture-battery-identity-hmac-secret-with-more-than-32-chars";
const TOKEN_A = "fixture-battery-token-user-a";
const TOKEN_B = "fixture-battery-token-user-b";
const USER_A = "10001";
const USER_B = "10002";

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec(`
      CREATE TABLE identity_principal (
        user_id TEXT PRIMARY KEY NOT NULL,
        display_name TEXT NOT NULL DEFAULT ''
      );
      CREATE TABLE identity_credential_fingerprint (
        fingerprint TEXT PRIMARY KEY NOT NULL,
        user_id TEXT NOT NULL,
        kind TEXT NOT NULL
      );
      CREATE TABLE identity_ban (
        user_id TEXT PRIMARY KEY NOT NULL,
        reason TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL DEFAULT ''
      );
      CREATE TABLE write_throttle (
        bucket TEXT NOT NULL,
        key TEXT NOT NULL,
        window_start INTEGER NOT NULL,
        count INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (bucket, key)
      );
    `);
    this.db.exec(MIGRATION);
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    return {
      bind(...values) {
        bound = values;
        return this;
      },
      async first() {
        return db.prepare(sql).get(...bound) ?? null;
      },
      async all() {
        return { results: db.prepare(sql).all(...bound) };
      },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
  }

  async batch() {
    return [];
  }

  rowCount(table) {
    return Number(this.db.prepare(`SELECT count(*) AS n FROM ${table}`).get().n);
  }
}

async function seedIdentity(db, token, userId, name) {
  const fingerprint = await hmacFingerprint(SECRET, "token", token);
  db.db.prepare("INSERT INTO identity_principal (user_id, display_name) VALUES (?, ?)").run(userId, name);
  db.db.prepare(
    "INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind) VALUES (?, ?, 'token')",
  ).run(fingerprint, userId);
}

function record(overrides = {}) {
  return {
    log_capture_time: 1_760_000_000,
    phone_brand: "Xiaomi",
    nickname: "shennong",
    system_version: "OS2.0.1.0.VNMCNMXM",
    estimated_battery_capacity: 4400,
    last_learned_battery_capacity: 4350,
    min_learned_battery_capacity: 4300,
    max_learned_battery_capacity: 4500,
    design_capacity: 5000,
    hardware_capacity: 4600,
    cycle_count: 120,
    ...overrides,
  };
}

function request(method, { token = TOKEN_A, body, query = "", path = "/api/v1/battery-reports" } = {}) {
  const headers = { "CF-Connecting-IP": "203.0.113.7" };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  return new Request(`https://edge.test${path}${query}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

function insertRow(db, userId, overrides = {}) {
  const r = record(overrides);
  db.db.prepare(`
    INSERT INTO battery_reports (
      user_id, log_capture_time, phone_brand, nickname, system_version,
      estimated_battery_capacity, last_learned_battery_capacity,
      min_learned_battery_capacity, max_learned_battery_capacity,
      design_capacity, hardware_capacity, cycle_count, created_at, updated_at
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `).run(
    userId, r.log_capture_time, r.phone_brand, r.nickname, r.system_version,
    r.estimated_battery_capacity, r.last_learned_battery_capacity,
    r.min_learned_battery_capacity, r.max_learned_battery_capacity,
    r.design_capacity, r.hardware_capacity, r.cycle_count,
    "2026-12-16T00:00:00.000Z", "2026-12-16T00:00:00.000Z",
  );
}

async function setup() {
  const db = new SqliteD1();
  await seedIdentity(db, TOKEN_A, USER_A, "甲");
  await seedIdentity(db, TOKEN_B, USER_B, "乙");
  return { db, env: { DB: db, IDENTITY_HMAC_SECRET: SECRET } };
}

describe("battery health reports", () => {
  it("rejects a request without a known token", async () => {
    const { env } = await setup();
    const response = await batteryHealth(request("GET", { token: "" }), env);
    expect(response.status).toBe(401);
    const unknown = await batteryHealth(request("GET", { token: "no-such-token-at-all" }), env);
    expect(unknown.status).toBe(401);
  });

  it("uploads a record and returns it from history", async () => {
    const { db, env } = await setup();
    const posted = await batteryHealth(request("POST", { body: record() }), env);
    expect(posted.status).toBe(200);

    const listed = await batteryHealth(request("GET"), env);
    expect(listed.status).toBe(200);
    const body = await listed.json();
    expect(body.records).toHaveLength(1);
    expect(body.records[0]).toMatchObject(record());
    expect(body.records[0].user_id).toBeUndefined();

    const stored = db.db.prepare("SELECT user_id FROM battery_reports").get();
    expect(stored.user_id).toBe(USER_A);
  });

  it("overwrites the same log time + nickname instead of adding a duplicate", async () => {
    const { db, env } = await setup();
    await batteryHealth(request("POST", { body: record() }), env);
    await batteryHealth(request("POST", { body: { record: record({ cycle_count: 121 }) } }), env);

    expect(db.rowCount("battery_reports")).toBe(1);
    const listed = await batteryHealth(request("GET"), env);
    const body = await listed.json();
    expect(body.records).toHaveLength(1);
    expect(body.records[0].cycle_count).toBe(121);
  });

  it("keeps each identity's history private and orders newest first", async () => {
    const { env } = await setup();
    await batteryHealth(request("POST", { body: record({ log_capture_time: 1_760_000_000 }) }), env);
    await batteryHealth(request("POST", { body: record({ log_capture_time: 1_760_050_000, nickname: "shennong" }) }), env);
    await batteryHealth(request("POST", { token: TOKEN_B, body: record({ nickname: "houji" }) }), env);

    const mine = await (await batteryHealth(request("GET"), env)).json();
    expect(mine.records.map((row) => row.log_capture_time)).toEqual([1_760_050_000, 1_760_000_000]);

    const limited = await (await batteryHealth(request("GET", { query: "?limit=1" }), env)).json();
    expect(limited.records).toHaveLength(1);
    expect(limited.records[0].log_capture_time).toBe(1_760_050_000);

    const theirs = await (await batteryHealth(request("GET", { token: TOKEN_B }), env)).json();
    expect(theirs.records).toHaveLength(1);
    expect(theirs.records[0].nickname).toBe("houji");
  });

  it("rejects malformed records and bad limits", async () => {
    const { db, env } = await setup();
    const negative = await batteryHealth(request("POST", { body: record({ cycle_count: -1 }) }), env);
    expect(negative.status).toBe(400);
    const missing = await batteryHealth(request("POST", { body: { ...record(), nickname: "" } }), env);
    expect(missing.status).toBe(400);
    const future = await batteryHealth(
      request("POST", { body: record({ log_capture_time: Math.floor(Date.now() / 1000) + 30 * 86400 }) }),
      env,
    );
    expect(future.status).toBe(400);
    expect(db.rowCount("battery_reports")).toBe(0);

    const badLimit = await batteryHealth(request("GET", { query: "?limit=0" }), env);
    expect(badLimit.status).toBe(400);
    const hugeLimit = await batteryHealth(request("GET", { query: "?limit=999" }), env);
    expect(hugeLimit.status).toBe(400);
  });

  it("refuses other methods and banned identities", async () => {
    const { db, env } = await setup();
    const put = await batteryHealth(request("PUT", { body: record() }), env);
    expect(put.status).toBe(405);

    db.db.prepare("INSERT INTO identity_ban (user_id, reason) VALUES (?, ?)").run(USER_A, "test");
    const banned = await batteryHealth(request("POST", { body: record() }), env);
    expect(banned.status).toBe(403);
    expect(db.rowCount("battery_reports")).toBe(0);
  });

  it("ranks reports of the same model and similar cycle count", async () => {
    const { db, env } = await setup();
    const percentOf = (capacity) => ({
      last_learned_battery_capacity: capacity,
      min_learned_battery_capacity: capacity,
      max_learned_battery_capacity: capacity,
      hardware_capacity: capacity,
      design_capacity: 5000,
    });

    // mine: 3428/5000 = 68.56%，1691 次
    insertRow(db, USER_A, { log_capture_time: 1_766_000_000, cycle_count: 1691, ...percentOf(3428) });
    insertRow(db, USER_B, { nickname: "shennong", log_capture_time: 1_766_100_000, cycle_count: 1687, ...percentOf(3274) });
    insertRow(db, USER_B, { nickname: "shennong", log_capture_time: 1_766_200_000, cycle_count: 1690, ...percentOf(3481) });
    // 循环差超过 10%（也不在 ±100 内）：不计入
    insertRow(db, USER_B, { nickname: "shennong", log_capture_time: 1_766_300_000, cycle_count: 2500, ...percentOf(4000) });
    // 别的机型：不计入
    insertRow(db, USER_B, { nickname: "houji", log_capture_time: 1_766_400_000, cycle_count: 1690, ...percentOf(4000) });

    const response = await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.total).toBe(3);
    expect(body.rank).toBe(2);
    expect(body.my_health).toBe(68.56);
    expect(body.average_health).toBe(67.89);
    expect(body.beat_percent).toBe(66.67);
    expect(body.cycle_min).toBe(1522);
    expect(body.cycle_max).toBe(1860);
    expect(body.recent.map((row) => row.log_capture_time)).toEqual([1_766_200_000, 1_766_100_000, 1_766_000_000]);
    expect(body.recent[0].user_id).toBeUndefined();
  });

  it("does not count the only report as better than itself (floating point order)", async () => {
    const { db, env } = await setup();
    insertRow(db, USER_A, {
      log_capture_time: 1_766_000_000,
      cycle_count: 100,
      last_learned_battery_capacity: 5228,
      min_learned_battery_capacity: 5228,
      max_learned_battery_capacity: 5228,
      hardware_capacity: 5228,
      design_capacity: 4996,
    });
    const response = await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.total).toBe(1);
    expect(body.rank).toBe(1);
    expect(body.beat_percent).toBe(100);
  });

  it("answers no_report without a report and refuses ranking writes", async () => {
    const { env } = await setup();
    const none = await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env);
    expect(none.status).toBe(404);
    expect((await none.json()).error).toBe("no_report");

    const post = await batteryHealth(
      request("POST", { path: "/api/v1/battery-ranking", body: record() }),
      env,
    );
    expect(post.status).toBe(405);
  });
});
