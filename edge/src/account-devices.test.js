import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { describe, expect, it } from "vitest";
import { accountDevices } from "./account-devices.js";
import { identityBindPublic, hmacFingerprint } from "./identity.js";

const SECRET = "fixture-device-session-secret-at-least-32-chars";
const MIGRATIONS = [
  "../migrations/0005_identity_private.sql",
  "../migrations/0007_comment_write_authority.sql",
  "../migrations/0021_ban_fingerprint.sql",
  "../migrations/0140_identity_device_sessions.sql",
];

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    for (const name of MIGRATIONS) this.db.exec(readFileSync(new URL(name, import.meta.url), "utf8"));
  }
  prepare(sql) {
    const db = this.db;
    let args = [];
    const stmt = {
      bind(...values) { args = values; return stmt; },
      async first() { return db.prepare(sql).get(...args) ?? null; },
      async all() { return { results: db.prepare(sql).all(...args) }; },
      async run() {
        const result = db.prepare(sql).run(...args);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
      _sql: sql,
      _args: () => args,
    };
    return stmt;
  }
  async batch(statements) {
    this.db.exec("BEGIN");
    try {
      const results = [];
      for (const stmt of statements) results.push(await stmt.run());
      this.db.exec("COMMIT");
      return results;
    } catch (error) {
      this.db.exec("ROLLBACK");
      throw error;
    }
  }
}

const env = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: SECRET });

async function bind(db, token, deviceKey, model, ownerId = null) {
  if (ownerId) {
    const tokenFingerprint = await hmacFingerprint(SECRET, "token", token);
    const deviceFingerprint = await hmacFingerprint(SECRET, "device_key", deviceKey);
    const now = new Date().toISOString();
    db.db.prepare(
      "INSERT OR IGNORE INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)",
    ).run(tokenFingerprint, ownerId, now, now);
    db.db.prepare(
      "INSERT OR IGNORE INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'device_key', ?, ?)",
    ).run(deviceFingerprint, ownerId, now, now);
  }
  const request = new Request("https://edge.test/api/v1/identity-bind", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({ token, deviceKey, model }),
  });
  const response = await identityBindPublic(request, env(db));
  expect(response.status).toBe(200);
  return response.json();
}

function devicesRequest(token, body) {
  return new Request("https://edge.test/api/v1/account-devices", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify(body),
  });
}

describe("account device sessions", () => {
  it("lists two devices of one account and revokes only the selected device", async () => {
    const db = new SqliteD1();
    const first = await bind(db, "first-token-0123456789", "first-device-key", "Phone A");
    const second = await bind(db, "second-token-0123456789", "second-device-key", "Phone B", first.userId);
    expect(second.userId).toBe(first.userId);

    const listed = await accountDevices(devicesRequest("first-token-0123456789", { action: "list" }), env(db));
    expect(listed.status).toBe(200);
    const body = await listed.json();
    expect(body.devices).toHaveLength(2);
    expect(body.devices.find((row) => row.model === "Phone A").current).toBe(true);
    const target = body.devices.find((row) => row.model === "Phone B");
    expect(target.current).toBe(false);
    expect(target.id).toMatch(/^[0-9a-f]{32}$/);

    const revoked = await accountDevices(
      devicesRequest("first-token-0123456789", { action: "revoke", deviceId: target.id }),
      env(db),
    );
    expect(revoked.status).toBe(200);
    const secondFingerprint = await hmacFingerprint(SECRET, "token", "second-token-0123456789");
    expect(db.db.prepare("SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ?").get(secondFingerprint))
      .toBeUndefined();
    const firstFingerprint = await hmacFingerprint(SECRET, "token", "first-token-0123456789");
    expect(db.db.prepare("SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ?").get(firstFingerprint))
      .toBeTruthy();
  });

  it("does not let one account revoke another account's device", async () => {
    const db = new SqliteD1();
    await bind(db, "owner-token-0123456789", "owner-device-key", "Owner");
    await bind(db, "other-token-0123456789", "other-device-key", "Other");
    const ownerList = await (await accountDevices(
      devicesRequest("owner-token-0123456789", { action: "list" }), env(db),
    )).json();
    const otherList = await (await accountDevices(
      devicesRequest("other-token-0123456789", { action: "list" }), env(db),
    )).json();
    expect(ownerList.devices).toHaveLength(1);
    expect(otherList.devices).toHaveLength(1);
    expect(ownerList.devices[0].id).not.toBe(otherList.devices[0].id);

    const response = await accountDevices(
      devicesRequest("owner-token-0123456789", { action: "revoke", deviceId: otherList.devices[0].id }),
      env(db),
    );
    expect(response.status).toBe(404);
    expect(db.db.prepare("SELECT count(*) AS n FROM identity_device_session").get().n).toBe(2);
  });
});
