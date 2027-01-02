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
const MIGRATIONS = ["0040_battery_reports.sql", "0061_battery_device_details.sql"]
  .map((name) => readFileSync(resolve(HERE, `../migrations/${name}`), "utf8"))
  .join("\n");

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
    this.db.exec(MIGRATIONS);
  }

  prepare(sql) {
    const db = this;
    let bound = [];
    return {
      bind(...values) {
        bound = values;
        return this;
      },
      async first() {
        return db.db.prepare(sql).get(...bound) ?? null;
      },
      async all() {
        return { results: db.db.prepare(sql).all(...bound) };
      },
      async run() {
        const result = db.db.prepare(sql).run(...bound);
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
    system_version: "OS2.0.1.0.VNMCNXM",
    estimated_battery_capacity: 4400,
    last_learned_battery_capacity: 4350,
    min_learned_battery_capacity: 4300,
    max_learned_battery_capacity: 4500,
    design_capacity: 5000,
    hardware_capacity: 4600,
    cycle_count: 120,
    market_name: "Redmi K70",
    screen_size: "6.67 inch",
    memory_size_gb: 12,
    memory_vendor: "Micron",
    storage_size_gb: 256,
    storage_vendor: "SK hynix",
    storage_model: "HN8T174EJKX075 X104",
    storage_health_a: "10%~20%",
    storage_health_b: "0%~10%",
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
  db.db.prepare(`
    INSERT INTO battery_report_device_details (
      user_id, log_capture_time, nickname, market_name, screen_vendor, screen_size,
      memory_size_gb, memory_vendor, storage_size_gb, storage_vendor, storage_model,
      storage_health_a, storage_health_b
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `).run(
    userId, r.log_capture_time, r.nickname, r.market_name, r.screen_vendor ?? "",
    r.screen_size, r.memory_size_gb, r.memory_vendor, r.storage_size_gb,
    r.storage_vendor, r.storage_model, r.storage_health_a, r.storage_health_b,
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

  it("uploads battery and hardware details and serves them back", async () => {
    const { db, env } = await setup();
    const posted = await batteryHealth(request("POST", { body: record() }), env);
    expect(posted.status).toBe(200);
    expect((await posted.json()).record).toMatchObject(record());

    const listed = await batteryHealth(request("GET"), env);
    expect(listed.status).toBe(200);
    const body = await listed.json();
    expect(body.records).toHaveLength(1);
    expect(body.records[0]).toMatchObject(record());
    expect(body.records[0].user_id).toBeUndefined();
    expect(db.db.prepare("SELECT user_id FROM battery_reports").get().user_id).toBe(USER_A);
  });

  it("accepts old clients without optional device detail keys", async () => {
    const { env } = await setup();
    const oldRecord = record();
    for (const key of [
      "market_name", "screen_size", "memory_size_gb", "memory_vendor", "storage_size_gb",
      "storage_vendor", "storage_model", "storage_health_a", "storage_health_b",
    ]) delete oldRecord[key];
    const response = await batteryHealth(request("POST", { body: oldRecord }), env);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.record).toMatchObject({
      market_name: "", screen_size: "", memory_size_gb: 0, memory_vendor: "",
      storage_size_gb: 0, storage_vendor: "", storage_model: "", storage_health_a: "", storage_health_b: "",
    });
  });

  it("overwrites the same log time + nickname instead of adding a duplicate", async () => {
    const { db, env } = await setup();
    await batteryHealth(request("POST", { body: record() }), env);
    await batteryHealth(request("POST", { body: { record: record({ cycle_count: 121, storage_model: "updated-model" }) } }), env);
    expect(db.rowCount("battery_reports")).toBe(1);
    const listed = await batteryHealth(request("GET"), env);
    const body = await listed.json();
    expect(body.records).toHaveLength(1);
    expect(body.records[0].cycle_count).toBe(121);
    expect(body.records[0].storage_model).toBe("updated-model");
  });

  it("keeps each identity's history private and orders newest first", async () => {
    const { env } = await setup();
    await batteryHealth(request("POST", { body: record({ log_capture_time: 1_760_000_000 }) }), env);
    await batteryHealth(request("POST", { body: record({ log_capture_time: 1_760_050_000 }) }), env);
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

  it("rejects malformed measurements and invalid limits", async () => {
    const { db, env } = await setup();
    expect((await batteryHealth(request("POST", { body: record({ cycle_count: -1 }) }), env)).status).toBe(400);
    expect((await batteryHealth(request("POST", { body: record({ nickname: "" }) }), env)).status).toBe(400);
    expect((await batteryHealth(request("POST", { body: record({ memory_size_gb: -1 }) }), env)).status).toBe(400);
    expect(db.rowCount("battery_reports")).toBe(0);
    expect((await batteryHealth(request("GET", { query: "?limit=0" }), env)).status).toBe(400);
    expect((await batteryHealth(request("GET", { query: "?limit=999" }), env)).status).toBe(400);
  });

  it("refuses other methods and banned identities", async () => {
    const { db, env } = await setup();
    expect((await batteryHealth(request("PUT", { body: record() }), env)).status).toBe(405);
    db.db.prepare("INSERT INTO identity_ban (user_id, reason) VALUES (?, ?)").run(USER_A, "test");
    expect((await batteryHealth(request("POST", { body: record() }), env)).status).toBe(403);
    expect(db.rowCount("battery_reports")).toBe(0);
  });

  it("ranks the same model and similar cycle reports and includes hardware details", async () => {
    const { db, env } = await setup();
    const capacity = (value) => ({
      last_learned_battery_capacity: value,
      min_learned_battery_capacity: value,
      max_learned_battery_capacity: value,
      hardware_capacity: value,
      design_capacity: 5000,
    });
    insertRow(db, USER_A, { log_capture_time: 1_766_000_000, cycle_count: 1691, ...capacity(3428) });
    insertRow(db, USER_B, { log_capture_time: 1_766_100_000, cycle_count: 1687, ...capacity(3274) });
    insertRow(db, USER_B, { log_capture_time: 1_766_200_000, cycle_count: 1690, ...capacity(3481) });
    insertRow(db, USER_B, { log_capture_time: 1_766_300_000, cycle_count: 2500, ...capacity(4000) });
    insertRow(db, USER_B, { nickname: "houji", log_capture_time: 1_766_400_000, cycle_count: 1690, ...capacity(4000) });
    const response = await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env);
    const body = await response.json();
    expect(response.status).toBe(200);
    expect(body).toMatchObject({ total: 3, rank: 2, my_health: 68.56, average_health: 67.89, beat_percent: 66.67 });
    expect(body.recent.map((row) => row.log_capture_time)).toEqual([1_766_200_000, 1_766_100_000, 1_766_000_000]);
    expect(body.recent[0]).toMatchObject({ market_name: "Redmi K70", screen_size: "6.67 inch", storage_size_gb: 256 });
    expect(body.recent[0].user_id).toBeUndefined();
  });

  it("does not rank a record as better than itself because of float rounding", async () => {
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
    const body = await (await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env)).json();
    expect(body).toMatchObject({ total: 1, rank: 1, beat_percent: 100 });
  });

  it("answers no_report and disallows ranking writes", async () => {
    const { env } = await setup();
    const none = await batteryHealth(request("GET", { path: "/api/v1/battery-ranking" }), env);
    expect(none.status).toBe(404);
    expect((await none.json()).error).toBe("no_report");
    expect((await batteryHealth(request("POST", { path: "/api/v1/battery-ranking", body: record() }), env)).status).toBe(405);
  });
});
