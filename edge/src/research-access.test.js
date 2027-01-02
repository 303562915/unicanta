import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { onRequest as pagesStatus } from "../../edge-pages/functions/api/v1/research-access.js";
import { onRequest as pagesApply } from "../../edge-pages/functions/api/v1/research-access/apply.js";
import { hmacFingerprint } from "./identity.js";
import worker from "./index.js";

const MIGRATIONS = [
  "0005_identity_private.sql",
  "0007_comment_write_authority.sql",
  "0020_points_authority.sql",
  "0021_ban_fingerprint.sql",
  "0148_research_applications.sql",
].map(name => readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
const SECRET = "fixture-research-access-secret-at-least-32-chars";
const NOW = "2026-12-28T10:00:00.000Z";
const STATUS = "https://edge.test/api/v1/research-access";
const APPLY = `${STATUS}/apply`;
const OWNER = "10001";
const OTHER = "10002";
const APPS = [{ packageName: "org.example.reader", name: "阅读器" }];
const APPLICATION = { consent: true, apps: APPS };
const token = owner => `fixture-research-${owner}`;

let db;
let env;

beforeEach(async () => {
  db = new DatabaseSync(":memory:");
  for (const sql of MIGRATIONS) db.exec(sql);
  env = {
    IDENTITY_HMAC_SECRET: SECRET,
    DB: {
      prepare(sql) {
        const stmt = db.prepare(sql);
        return {
          bind(...args) {
            return {
              async first() { return stmt.get(...args) ?? null; },
              async all() { return { results: stmt.all(...args) }; },
            };
          },
        };
      },
      // resolveIdentity requires a D1 binding, including batch, even on read-only paths.
      batch() { throw new Error("Unexpected batch"); },
    },
  };
  for (const owner of [OWNER, OTHER]) {
    const fingerprint = await hmacFingerprint(SECRET, "token", token(owner));
    db.prepare(`
      INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
      VALUES (?, ?, 'token', ?, ?)
    `).run(fingerprint, owner, NOW, NOW);
  }
});

afterEach(() => {
  vi.restoreAllMocks();
  db.close();
});

function post(url, body = {}, owner = OWNER, headers = {}) {
  return new Request(url, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token(owner)}`,
      "Content-Type": "application/json; charset=utf-8",
      "CF-Connecting-IP": "192.0.2.1",
      ...headers,
    },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

async function statusOf(request) {
  const response = await worker.fetch(request, env);
  expect(response.status).toBe(200);
  expect(response.headers.get("Cache-Control")).toContain("no-store");
  return response.json();
}

function ledger(owner, points, ref, reason = "check_in", created = "2026-12-28T10:00:00.000000Z") {
  db.prepare(`
    INSERT INTO points_ledger (user_id, delta, reason, ref, created_at) VALUES (?, ?, ?, ?, ?)
  `).run(owner, points, reason, ref, created);
}

function checkIns(owner, amounts = [10, 10, 10]) {
  const days = ["2026-12-01", "2026-12-14", "2026-12-27"];
  amounts.forEach((points, index) => ledger(owner, points, `checkin:${owner}:${days[index]}`));
}

function application(owner = OWNER) {
  return db.prepare("SELECT * FROM research_applications WHERE owner = ?").get(owner);
}

function review(status) {
  db.prepare(`
    UPDATE research_applications SET status = ?, reviewed_at = ?, apps_json = NULL
    WHERE owner = ? AND status = 'pending'
  `).run(status, NOW, OWNER);
}

// Hold the payload until the handler starts reading it, after its initial eligibility check.
function slowUpload(beforeRead) {
  const body = new ReadableStream({
    pull(controller) {
      beforeRead();
      controller.enqueue(new TextEncoder().encode(JSON.stringify(APPLICATION)));
      controller.close();
    },
  }, { highWaterMark: 0 });
  return new Request(APPLY, { method: "POST", headers: post(APPLY).headers, body, duplex: "half" });
}

describe("research access", () => {
  it("requires a known Bearer identity and checks both ban tables", async () => {
    expect((await worker.fetch(new Request(STATUS), env)).status).toBe(405);
    const missing = post(APPLY, { ...APPLICATION, token: token(OWNER) });
    missing.headers.delete("Authorization");
    missing.headers.set("X-Canta-Token", token(OWNER));
    expect((await worker.fetch(missing, env)).status).toBe(401);
    expect((await worker.fetch(post(STATUS, {}, "unknown"), env)).status).toBe(401);
    db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
    const fingerprint = await hmacFingerprint(SECRET, "token", token(OTHER));
    db.prepare("INSERT INTO identity_ban_fingerprint (fingerprint, kind, created_at) VALUES (?, 'token', ?)")
      .run(fingerprint, NOW);
    expect((await worker.fetch(post(STATUS), env)).status).toBe(403);
    expect((await worker.fetch(post(APPLY, APPLICATION, OTHER), env)).status).toBe(403);
    expect(application(OTHER)).toBeUndefined();
  });

  it("requires three distinct check-in days AND 30 earned points per person, independently of balance", async () => {
    checkIns(OWNER, [15, 15]);
    checkIns(OTHER, [10, 10, 9]);
    ledger(OTHER, 100, "sale", "sold");
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
    const forged = { ...APPLICATION, owner: OWNER, status: "approved", days: 3, points: 30 };
    expect(await statusOf(post(APPLY, forged, OTHER))).toEqual({ status: "locked" });
    expect(application(OTHER)).toBeUndefined();

    ledger(OWNER, 10, `checkin:${OWNER}:2026-12-27`);
    ledger(OWNER, -40, "purchase", "redeem");
    expect(await statusOf(post(STATUS))).toEqual({ status: "eligible" });
    expect(await statusOf(post(STATUS, { owner: OWNER }, OTHER))).toEqual({ status: "locked" });
  });

  it("groups imported check-ins without day refs by Shanghai day, including the last microsecond", async () => {
    ledger(OWNER, 10, "import1", "check_in", "2026-12-01T15:59:59.999999Z");
    ledger(OWNER, 10, "import2", "check_in", "2026-12-01T16:00:00.000000Z");
    ledger(OWNER, 10, "import3", "check_in", "2026-12-02T10:00:00.000000Z");
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
    ledger(OWNER, 10, "import4", "check_in", "2026-12-02T16:00:00.000000Z");
    expect(await statusOf(post(STATUS))).toEqual({ status: "eligible" });
  });

  it.each([
    [{ apps: APPS }, "consent_required"],
    [{ consent: "true", apps: APPS }, "consent_required"],
    [{ consent: false, apps: APPS }, "consent_required"],
    [{ consent: true, apps: [] }, "invalid_apps"],
    [{ consent: true, apps: [...APPS, ...APPS] }, "invalid_apps"],
    [{ consent: true, apps: [{ packageName: "../bad", name: "ok" }] }, "invalid_apps"],
    [{ consent: true, apps: [{ packageName: "org.example", name: " " }] }, "invalid_apps"],
    ["{", "invalid_json"],
  ])("rejects %j before storing an inventory", async (payload, error) => {
    checkIns(OWNER);
    const response = await worker.fetch(post(APPLY, payload), env);
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error });
    expect(application()).toBeUndefined();
  });

  it("rejects unsupported and oversized bodies without relying on Content-Length", async () => {
    checkIns(OWNER);
    const plain = post(APPLY, APPLICATION, OWNER, { "Content-Type": "text/plain" });
    expect((await worker.fetch(plain, env)).status).toBe(415);
    expect((await worker.fetch(post(APPLY, "x".repeat(1024 * 1024 + 1)), env)).status).toBe(413);
    expect(application()).toBeUndefined();
  });

  it("ties the minimized list to its sender and treats duplicate submissions as status reads", async () => {
    checkIns(OWNER);
    checkIns(OTHER);
    const payload = { consent: true, owner: OTHER, apps: [{ ...APPS[0], device: "ignored" }] };
    const pending = { status: "pending" };
    const requests = [post(APPLY, payload), post(APPLY, payload)];
    expect(await Promise.all(requests.map(statusOf))).toEqual([pending, pending]);
    const saved = application();
    expect(JSON.parse(saved.apps_json)).toEqual(APPS);
    expect(application(OTHER)).toBeUndefined();
    expect(await statusOf(post(STATUS, { owner: OWNER }, OTHER))).toEqual({ status: "eligible" });
    expect(await statusOf(post(APPLY, { consent: true, apps: [{ ...APPS[0], name: "changed" }] }))).toEqual(pending);
    db.exec(MIGRATIONS.at(-1));
    expect(application()).toEqual(saved);
  });

  it("enforces clearing on review and accepts a fresh application only after rejection", async () => {
    checkIns(OWNER);
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
    const first = application();
    expect(() => db.prepare("UPDATE research_applications SET status = 'approved', reviewed_at = ?").run(NOW))
      .toThrow(/CHECK constraint failed/);
    review("rejected");
    expect(application().apps_json).toBeNull();
    expect(await statusOf(post(STATUS))).toEqual({ status: "rejected" });
    expect((await worker.fetch(post(APPLY, { apps: APPS }), env)).status).toBe(400);
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
    expect(application().id).not.toEqual(first.id);
    expect(application().reviewed_at).toBeNull();
    review("approved");
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "approved" });
    expect(application().apps_json).toBeNull();
  });

  it("does not replay a slow upload over a newer rejection for the same owner", async () => {
    checkIns(OWNER);
    await statusOf(post(APPLY, APPLICATION));
    review("rejected");
    const newerId = crypto.randomUUID();
    // A second submission has already been reviewed by the time this upload arrives.
    const upload = slowUpload(() => {
      db.prepare("UPDATE research_applications SET id = ? WHERE owner = ?").run(newerId, OWNER);
    });
    expect(await statusOf(upload)).toEqual({ status: "rejected" });
    expect(application()).toMatchObject({ id: newerId, apps_json: null });
  });

  it("discards an in-flight upload if its credential moves to another eligible account", async () => {
    checkIns(OWNER);
    checkIns(OTHER);
    const upload = slowUpload(() => {
      db.prepare("UPDATE identity_credential_fingerprint SET user_id = ? WHERE user_id = ?").run(OTHER, OWNER);
    });
    expect((await worker.fetch(upload, env)).status).toBe(401);
    expect(application()).toBeUndefined();
    expect(application(OTHER)).toBeUndefined();
  });

  it("discards an in-flight upload if its owner is banned", async () => {
    checkIns(OWNER);
    const upload = slowUpload(() => {
      db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
    });
    expect((await worker.fetch(upload, env)).status).toBe(403);
    expect(application()).toBeUndefined();
  });

  it("honors the write switch on both Pages and Worker while keeping status available", async () => {
    checkIns(OWNER);
    env.EDGE_WRITE_KILL = "posts AIRPORT";
    const blocked = await pagesApply({ env, request: post(APPLY, APPLICATION) });
    expect(blocked.status).toBe(503);
    expect(await blocked.json()).toEqual({ error: "write_disabled", domain: "airport" });
    expect((await worker.fetch(post(APPLY, APPLICATION), env)).status).toBe(503);
    const status = await pagesStatus({ env, request: post(STATUS) });
    expect(await status.json()).toEqual({ status: "eligible" });
    env.EDGE_WRITE_KILL = "posts";
    const result = await pagesApply({ env, request: post(APPLY, APPLICATION) });
    expect(await result.json()).toEqual({ status: "pending" });
    expect(await statusOf(post(STATUS))).toEqual({ status: "pending" });
  });

  it("limits new submissions per account and IP separately, then resets the window", async () => {
    checkIns(OWNER);
    checkIns(OTHER);
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.parse(NOW));
    for (let i = 0; i < 6; i++) {
      expect((await worker.fetch(post(APPLY, {}), env)).status).toBe(400);
    }
    const moved = post(APPLY, APPLICATION, OWNER, { "CF-Connecting-IP": "192.0.2.2" });
    const limited = await worker.fetch(moved, env);
    expect(limited.status).toBe(429);
    expect(limited.headers.get("Retry-After")).toBe("60");
    expect((await worker.fetch(post(APPLY, APPLICATION, OTHER), env)).status).toBe(429);
    expect(await statusOf(post(STATUS))).toEqual({ status: "eligible" });
    clock.mockReturnValue(Date.parse(NOW) + 60_000);
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
  });
});
