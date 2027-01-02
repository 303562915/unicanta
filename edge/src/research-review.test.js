import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { onRequest as pagesList } from "../../edge-pages/functions/api/v1/research-review/list.js";
import { onRequest as pagesDetail } from "../../edge-pages/functions/api/v1/research-review/detail.js";
import { onRequest as pagesReview } from "../../edge-pages/functions/api/v1/research-review/review.js";
import { onRequest as pagesAdmin } from "../../edge-pages/functions/api/v1/admin/[action].js";
import worker from "./index.js";
import { researchReview } from "./research-review.js";

const MIGRATIONS = [
  "0005_identity_private.sql", "0007_comment_write_authority.sql", "0020_points_authority.sql",
  "0069_admin_console.sql", "0110_admin_management.sql", "0148_research_applications.sql",
  "0150_research_notifications.sql",
].map(name => readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
const KEY = "A".repeat(43);
const WRONG_KEY = "B".repeat(43);
const ADMIN = "fixture-existing-admin-token-123456";
const hash = value => createHash("sha256").update(value, "utf8").digest("hex");
const SHA = hash(KEY);
const IP = "192.0.2.29";
const NOW = "2027-01-02T01:00:00.000Z";
const STAMP = "2027-01-02T01:00:00.000000Z";
const ID = "12345678-1234-4234-8234-123456789abc";
const OTHER_ID = "22345678-1234-4234-8234-123456789abc";
const NEW_ID = "32345678-1234-4234-8234-123456789abc";
const APPS = [{ name: "私有阅读器", packageName: "org.example.private.reader" }];
const ORIGIN = "https://edge.test";
const URL_BASE = `${ORIGIN}/api/v1/research-review`;
const PAGES = { list: pagesList, detail: pagesDetail, review: pagesReview };
let db;
let env;
let queries;

function d1Binding() {
  return {
    prepare(sql) {
      queries.push(sql);
      let args = [];
      const statement = {
        bind(...values) { args = values; return statement; },
        async first() { return db.prepare(sql).get(...args) ?? null; },
        async all() { return { results: db.prepare(sql).all(...args) }; },
        async run() {
          const result = db.prepare(sql).run(...args);
          return { success: true, meta: { changes: Number(result.changes) } };
        },
      };
      return statement;
    },
    async batch(statements) {
      db.exec("BEGIN");
      try {
        const result = [];
        for (const statement of statements) result.push(await statement.run());
        db.exec("COMMIT");
        return result;
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
  };
}

beforeEach(() => {
  vi.spyOn(Date, "now").mockReturnValue(Date.parse(NOW));
  db = new DatabaseSync(":memory:");
  for (const migration of MIGRATIONS) db.exec(migration);
  queries = [];
  env = { DB: d1Binding(), RESEARCH_REVIEW_KEY_SHA256: SHA, ADMIN_TOKEN_SHA256: hash(ADMIN) };
  for (const [owner, name] of [["10001", "研究员甲"], ["10002", "研究员乙"]]) {
    db.prepare("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)")
      .run(owner, name, NOW, NOW);
  }
  seed(ID, "10001");
  seed(OTHER_ID, "10002");
});

afterEach(() => {
  vi.restoreAllMocks();
  db.close();
});

function seed(id, owner, status = "pending") {
  db.prepare("INSERT INTO research_applications (id, owner, status, apps_json, created_at, reviewed_at) VALUES (?, ?, ?, ?, ?, ?)")
    .run(id, owner, status, status === "pending" ? JSON.stringify(APPS) : null, NOW, status === "pending" ? null : STAMP);
}

function request(action, body = {}, headers = {}, key = KEY) {
  const result = new Request(`${URL_BASE}/${action}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "CF-Connecting-IP": IP,
      ...(key === null ? {} : { "X-Research-Review-Key": key }),
      ...headers,
    },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
  return result;
}

function fetchVia(surface, action, req = request(action), binding = env) {
  return surface === "Worker" ? worker.fetch(req, binding) : PAGES[action]({ request: req, env: binding });
}

function stored(id = ID) {
  return db.prepare("SELECT * FROM research_applications WHERE id = ?").get(id);
}

function expectPrivate(response) {
  expect(response.headers.get("Cache-Control")).toBe("private, no-store");
  expect(response.headers.get("Referrer-Policy")).toBe("no-referrer");
  expect(response.headers.get("X-Content-Type-Options")).toBe("nosniff");
  expect(response.headers.get("Access-Control-Allow-Origin")).toBeNull();
}

for (const surface of ["Worker", "Pages"]) describe(`standalone research review — ${surface}`, () => {
  it("requires its header capability and never accepts query/body/admin credentials or a digest instead", async () => {
    for (const key of [null, "bad", WRONG_KEY, SHA, `${KEY}x`, `${KEY.slice(1)}!`]) {
      const req = request("list", { token: KEY, key: KEY }, { Authorization: `Bearer ${ADMIN}`, "X-Admin-Token": ADMIN }, key);
      const response = await fetchVia(surface, "list", req);
      expect(response.status).toBe(401);
      expectPrivate(response);
      expect(await response.json()).toEqual({ error: "unauthorized" });
    }
    const queryOnly = new Request(`${URL_BASE}/list?key=${KEY}`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: "{}",
    });
    expect((await fetchVia(surface, "list", queryOnly)).status).toBe(401);
    expect(stored().status).toBe("pending");
  });

  it.each([undefined, "", KEY, "f".repeat(63), "z".repeat(64), `${SHA},${SHA}`])("fails closed for malformed or missing configured digest %s", async configured => {
    const response = await fetchVia(surface, "list", request("list"), { ...env, RESEARCH_REVIEW_KEY_SHA256: configured });
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "review_not_configured" });
    expectPrivate(response);
  });

  it("fails closed when D1, the rate limiter, or the application table is unavailable", async () => {
    for (const DB of [undefined, {}, { prepare() { throw new Error(`private ${KEY}`); }, batch() {} }]) {
      const response = await fetchVia(surface, "list", request("list"), { ...env, DB });
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "service_unavailable" });
      expectPrivate(response);
    }
    db.exec("DROP TABLE research_applications");
    const missing = await fetchVia(surface, "list");
    expect(missing.status).toBe(503);
    expect(await missing.json()).toEqual({ error: "service_unavailable" });
  });

  it("rejects methods, cross-origin calls and permissive content types without CORS", async () => {
    for (const method of ["GET", "HEAD", "OPTIONS", "PUT"]) {
      const response = await fetchVia(surface, "list", new Request(`${URL_BASE}/list`, { method }));
      expect(response.status).toBe(405);
      expect(response.headers.get("Allow")).toBe("POST");
      expectPrivate(response);
    }
    for (const headers of [{ Origin: "https://other.test" }, { Origin: "null" }, { "Sec-Fetch-Site": "cross-site" }]) {
      const response = await fetchVia(surface, "list", request("list", {}, headers));
      expect(response.status).toBe(403);
      expectPrivate(response);
    }
    expect((await fetchVia(surface, "list", request("list", {}, { Origin: ORIGIN }))).status).toBe(200);
    const unsupported = await fetchVia(surface, "list", request("list", {}, { "Content-Type": "text/plain" }));
    expect(unsupported.status).toBe(415);
    expectPrivate(unsupported);
  });

  it("bounds actual UTF-8 bytes, even with no Content-Length or a false small length", async () => {
    const body = JSON.stringify({ q: "汉".repeat(6000) });
    expect(body.length).toBeLessThan(16 * 1024);
    for (const headers of [{}, { "Content-Length": "1" }, { "Content-Length": String(16 * 1024 + 1) }]) {
      const response = await fetchVia(surface, "list", request("list", body, headers));
      expect(response.status).toBe(413);
      expect(await response.json()).toEqual({ error: "payload_too_large" });
      expectPrivate(response);
    }
    for (const body of ["", "{", "null", "[]", "true"]) {
      expect((await fetchVia(surface, "list", request("list", body))).status).toBe(400);
    }
  });

  it("lists only pending metadata, escapes search and never queries inventories while listing", async () => {
    db.prepare("UPDATE research_applications SET status = 'approved', apps_json = NULL, reviewed_at = ? WHERE id = ?").run(STAMP, OTHER_ID);
    const response = await fetchVia(surface, "list");
    expect(response.status).toBe(200);
    expectPrivate(response);
    expect(await response.json()).toEqual({
      items: [{ id: ID, owner: "10001", display_name: "研究员甲", created_at: NOW }],
      total: 1, limit: 20, offset: 0, has_more: false,
    });
    expect(queries.filter(sql => /select/i.test(sql)).every(sql => !sql.includes("apps_json"))).toBe(true);
    for (const q of ["%", "_", APPS[0].name, APPS[0].packageName]) {
      expect((await (await fetchVia(surface, "list", request("list", { q }))).json()).total).toBe(0);
    }
    expect((await (await fetchVia(surface, "list", request("list", { q: "研究员甲" }))).json()).total).toBe(1);
    expect((await (await fetchVia(surface, "list", request("list", { q: "10001" }))).json()).total).toBe(1);
  });

  it("reveals an inventory only for the exact pending application ID", async () => {
    const response = await fetchVia(surface, "detail", request("detail", { id: ID, owner: "10002" }));
    expect(response.status).toBe(200);
    expectPrivate(response);
    expect(await response.json()).toEqual({ id: ID, apps: APPS });
    expect((await fetchVia(surface, "detail", request("detail", { id: "10001" }))).status).toBe(400);
    expect((await fetchVia(surface, "detail", request("detail", { id: NEW_ID }))).status).toBe(409);
  });

  it.each([["approve", "approved"], ["reject", "rejected"]])("%s clears the inventory atomically and cannot be repeated", async (action, status) => {
    const payload = { id: ID, action, owner: "10002", role: "superadmin", actor: KEY };
    const response = await fetchVia(surface, "review", request("review", payload));
    expect(response.status).toBe(200);
    expectPrivate(response);
    expect(await response.json()).toEqual({ ok: true, id: ID, status, notification: "queued" });
    expect(stored()).toMatchObject({ status, apps_json: null, reviewed_at: expect.any(String) });
    const queued = db.prepare("SELECT * FROM research_notification_outbox WHERE application_id = ?").get(ID);
    expect(queued).toEqual({
      application_id: ID, owner: "10001", status, created_at: stored().reviewed_at,
      next_attempt_at: stored().reviewed_at, attempts: 0, sent_at: null, lease_until: null, cancelled: 0,
    });
    expect(stored(OTHER_ID)).toMatchObject({ status: "pending", apps_json: JSON.stringify(APPS), reviewed_at: null });
    expect((await fetchVia(surface, "detail", request("detail", { id: ID }))).status).toBe(409);
    expect((await fetchVia(surface, "review", request("review", payload))).status).toBe(409);
    expect(db.prepare("SELECT * FROM research_notification_outbox WHERE application_id = ?").get(ID)).toEqual(queued);
    expect(db.prepare("SELECT count(*) AS n FROM research_notification_outbox WHERE application_id = ?").get(ID).n).toBe(1);
    const events = db.prepare("SELECT * FROM admin_audit_events").all();
    expect(events).toHaveLength(1);
    expect(events[0]).toMatchObject({ actor: "research-direct", role: "research-review", target_id: ID, after_json: JSON.stringify({ status }) });
    const audit = JSON.stringify([events, db.prepare("SELECT * FROM admin_audit_log").all()]);
    for (const privateValue of [KEY, SHA, APPS[0].name, APPS[0].packageName, IP]) expect(audit).not.toContain(privateValue);
  });

  it("rejects arbitrary actions and resolves competing decisions with a single winner", async () => {
    expect((await fetchVia(surface, "review", request("review", { id: ID, action: "ban" }))).status).toBe(400);
    const responses = await Promise.all(["approve", "reject"].map(action => fetchVia(surface, "review", request("review", { id: ID, action }))));
    expect(responses.map(response => response.status).sort()).toEqual([200, 409]);
    expect(stored().apps_json).toBeNull();
    expect(db.prepare("SELECT count(*) AS n FROM research_notification_outbox WHERE application_id = ?").get(ID).n).toBe(1);
    expect(db.prepare("SELECT count(*) AS n FROM admin_audit_events").get().n).toBe(1);
  });

  it("never lets an old review act on a replacement application for the same owner", async () => {
    await fetchVia(surface, "review", request("review", { id: ID, action: "reject" }));
    db.prepare("UPDATE research_applications SET id = ?, status = 'pending', apps_json = ?, reviewed_at = NULL WHERE id = ?")
      .run(NEW_ID, JSON.stringify(APPS), ID);
    expect((await fetchVia(surface, "review", request("review", { id: ID, action: "approve" }))).status).toBe(409);
    expect(stored(NEW_ID)).toMatchObject({ status: "pending", apps_json: JSON.stringify(APPS), reviewed_at: null });
  });

  it.each(["airport", "all"])("honors the %s write kill switch while allowing read-only review pages", async kill => {
    env.EDGE_WRITE_KILL = kill;
    expect((await fetchVia(surface, "list")).status).toBe(200);
    expect((await fetchVia(surface, "detail", request("detail", { id: ID }))).status).toBe(200);
    const response = await fetchVia(surface, "review", request("review", { id: ID, action: "approve" }));
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "write_disabled", domain: "airport" });
    expectPrivate(response);
    expect(stored().status).toBe("pending");
  });

  it("limits auth failures and total traffic using only scoped IP digests", async () => {
    const windowStart = Math.floor(Date.now() / 1000 / 60) * 60;
    const ipDigest = hash(`research-review-ip:${IP}`);
    db.prepare("INSERT INTO write_throttle VALUES ('research_review_auth_fail', ?, ?, 10)").run(ipDigest, windowStart);
    const invalid = await fetchVia(surface, "list", request("list", {}, {}, WRONG_KEY));
    expect(invalid.status).toBe(429);
    expect(Number(invalid.headers.get("Retry-After"))).toBeGreaterThan(0);
    expectPrivate(invalid);
    expect((await fetchVia(surface, "list")).status).toBe(200);
    db.prepare("UPDATE write_throttle SET count = 120 WHERE bucket = 'research_review_api'").run();
    expect((await fetchVia(surface, "list")).status).toBe(429);
    const counters = db.prepare("SELECT * FROM write_throttle").all();
    expect(counters.every(row => row.key === ipDigest)).toBe(true);
    for (const privateValue of [IP, KEY, SHA]) expect(JSON.stringify(counters)).not.toContain(privateValue);
  });
});

describe("research capability isolation", () => {
  it("never dispatches generic admin actions or path aliases", async () => {
    for (const action of ["ban", "research-application-review", "../admin/ban", "review/extra", "list/"]) {
      const response = await researchReview(request(action, { id: ID, action: "approve" }), env);
      expect(response.status).toBe(404);
      expectPrivate(response);
      expect((await worker.fetch(request(action), env)).status).not.toBe(200);
    }
    expect(stored().status).toBe("pending");
  });

  it("keeps full-admin authentication and research role requirements independent", async () => {
    async function admin(action, headers = {}) {
      const req = new Request(`${ORIGIN}/api/v1/admin/${action}`, {
        method: "POST", headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP, ...headers }, body: "{}",
      });
      return pagesAdmin({ request: req, env, params: { action } });
    }
    expect((await admin("research-applications", { "X-Research-Review-Key": KEY })).status).toBe(401);
    expect((await admin("research-applications", { "X-Admin-Token": KEY })).status).toBe(401);
    expect((await admin("check", { "X-Admin-Token": KEY })).status).toBe(401);
    expect((await admin("research-applications", { "X-Admin-Token": ADMIN })).status).toBe(200);
    for (const role of ["readonly", "airport"]) {
      const token = `fixture-${role}-admin-123456789`;
      const digest = hash(token);
      db.prepare("INSERT INTO admin_credential (token_sha256, label, created_at) VALUES (?, ?, ?)").run(digest, role, NOW);
      db.prepare("INSERT INTO admin_credential_roles (token_sha256, role, updated_at) VALUES (?, ?, ?)").run(digest, role, NOW);
      expect((await admin("research-applications", { "X-Admin-Token": token })).status).toBe(role === "airport" ? 200 : 403);
    }
  });
});
