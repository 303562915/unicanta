import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import { afterEach, describe, expect, it, vi } from "vitest";
import { hmacFingerprint } from "./identity.js";
import { promotionAmbassadors } from "./promotion-ambassadors.js";
import { onRequest as pagesRoute } from "../../edge-pages/functions/api/v1/promotion-ambassadors.js";
import worker from "./index.js";
import { adminConsole } from "./admin-console.js";
import { titlesForBody, titlesOfBody } from "./title-read.js";
import { splitStatements } from "../scripts/sql-statements.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATIONS = resolve(HERE, "..", "migrations");
const TOKEN = "ambassador-user-token-0123456789";
const WHEN = "2027-01-02T03:00:00.000Z";
const DATABASES = [];

function makeDb() {
  const db = new DatabaseSync(":memory:");
  DATABASES.push(db);
  for (const name of readdirSync(MIGRATIONS).filter((file) => file.endsWith(".sql")).sort()) {
    for (const sql of splitStatements(readFileSync(resolve(MIGRATIONS, name), "utf8"))) db.exec(sql);
  }
  const d1 = {
    db,
    prepare(sql) {
      let values = [];
      const statement = {
        bind(...args) { values = args; return statement; },
        async first() { return db.prepare(sql).get(...values) ?? null; },
        async all() { return { results: db.prepare(sql).all(...values) }; },
        async run() { const result = db.prepare(sql).run(...values); return { meta: { changes: Number(result.changes), last_row_id: String(result.lastInsertRowid) } }; },
      };
      return statement;
    },
    async batch(statements) {
      db.exec("BEGIN");
      try { const results = []; for (const statement of statements) results.push(await statement.run()); db.exec("COMMIT"); return results; }
      catch (error) { db.exec("ROLLBACK"); throw error; }
    },
  };
  return d1;
}

async function addIdentity(env, owner = "10001", token = TOKEN, name = "Alice") {
  const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  env.DB.db.prepare("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)").run(owner, name, WHEN, WHEN);
  env.DB.db.prepare("INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)").run(fingerprint, owner, WHEN, WHEN);
}

async function envWithIdentity() {
  const env = { DB: makeDb(), IDENTITY_HMAC_SECRET: "promotion-ambassador-test-secret-minimum-32-chars" };
  await addIdentity(env);
  return env;
}

function titleGrants(env) {
  return env.DB.db.prepare("SELECT owner, title, granted_at, expires_at FROM title_grant ORDER BY owner, title").all();
}

function userRequest(method, body, token = TOKEN) {
  return new Request("https://edge.test/api/v1/promotion-ambassadors", {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: method === "GET" || method === "HEAD" ? undefined : JSON.stringify(body),
  });
}

async function answer(request, env) {
  const response = await promotionAmbassadors(request, env);
  return { status: response.status, headers: response.headers, body: await response.json() };
}

function adminRequest(action, token, body) {
  return new Request(`https://edge.test/api/v1/admin/${action}`, {
    method: "POST", headers: { "Content-Type": "application/json", "X-Admin-Token": token }, body: JSON.stringify(body),
  });
}

async function adminAnswer(env, action, body, role) {
  const token = `${role}-token-1234567890`;
  const hash = createHash("sha256").update(token).digest("hex");
  env.DB.db.prepare("INSERT INTO admin_credential (token_sha256, label, created_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").run(hash, role, WHEN);
  env.DB.db.prepare("INSERT INTO admin_credential_roles (token_sha256, role, updated_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").run(hash, role, WHEN);
  const response = await adminConsole(adminRequest(action, token, body), env, action);
  return { status: response.status, body: await response.json() };
}

const claim = {
  platform: "coolapk", post_url: "https://www.coolapk.com/feed/123456", evidence_url: "https://images.example/evidence.png",
  views: 10001, favorites: 0, likes: 0, note: "推广帖",
};

afterEach(() => {
  vi.restoreAllMocks();
  while (DATABASES.length) DATABASES.pop().close();
});

describe("promotion ambassador claims", () => {
  it.each(["submit", "points, SUBMIT posts", "all"])("pauses submissions but keeps both boards readable under %s", async (domains) => {
    const env = await envWithIdentity();
    env.EDGE_WRITE_KILL = domains;
    for (const route of [pagesRoute, ({ request, env }) => worker.fetch(request, env)]) {
      const blocked = await route({ request: userRequest("POST", claim), env });
      expect(blocked.status).toBe(503);
      expect(await blocked.json()).toEqual({ error: "write_disabled", domain: "submit" });
      const board = await route({ request: userRequest("GET"), env });
      expect(board.status).toBe(200);
      expect((await board.json()).items).toEqual([]);
    }
  });

  it("allows Pages submissions when only unrelated writes are paused", async () => {
    const env = await envWithIdentity();
    env.EDGE_WRITE_KILL = "posts,points";
    const response = await pagesRoute({ request: userRequest("POST", claim), env });
    expect(response.status).toBe(201);
    expect(await response.json()).toMatchObject({ status: "pending", requested_level: 1 });
  });

  it("serves the public board without identity and rejects anonymous submission", async () => {
    const env = await envWithIdentity();
    const anonymousRead = await answer(userRequest("GET", null, ""), env);
    expect(anonymousRead.status).toBe(200);
    expect(anonymousRead.body.items).toEqual([]);
    expect((await answer(userRequest("POST", claim, ""), env)).status).toBe(401);
  });

  it("submits an eligible claim using the resolved identity and reads its own row first", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", claim), env);
    expect(submitted.status).toBe(201);
    expect(submitted.body).toMatchObject({ owner: "10001", status: "pending", requested_level: 1 });
    const read = await answer(userRequest("GET"), env);
    expect(read.status).toBe(200);
    expect(read.body.items).toHaveLength(1);
    expect(read.body.items[0]).toMatchObject({ owner: "10001", platform: "coolapk", status: "pending" });
    expect(read.body.me).toBeNull();
    expect(JSON.stringify(read.body)).not.toContain(TOKEN);
  });

  it("ignores a spoofed owner and keeps proof and notes private after approval", async () => {
    const env = await envWithIdentity();
    const otherToken = "ambassador-other-user-token-0123456789";
    const name = "<img src=x onerror=alert(1)>";
    await addIdentity(env, "10002", otherToken, name);
    const submitted = await answer(userRequest("POST", { ...claim, owner: "10001", name: "spoof", note: "private campaign note" }, otherToken), env);
    expect(submitted.body.owner).toBe("10002");
    expect((await answer(userRequest("GET"), env)).body.items).toEqual([]);
    const mine = await answer(userRequest("GET", null, otherToken), env);
    expect(mine.body.items[0]).toMatchObject({ owner: "10002", name, post_url: claim.post_url, evidence_url: claim.evidence_url });
    expect(mine.headers.get("Cache-Control")).toBe("private, no-store");
    const approved = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve", note: "private review note" }, "sponsor");
    expect(approved.status).toBe(200);
    const anonymous = await answer(userRequest("GET", null, ""), env);
    expect(anonymous.body.items).toEqual([]);
    expect(anonymous.body.leaderboard).toMatchObject([{ owner: "10002", name, level: 1 }]);
    const publicJson = JSON.stringify(anonymous.body);
    for (const secret of [claim.post_url, claim.evidence_url, otherToken, "private campaign note", "private review note", "reviewer"]) {
      expect(publicJson).not.toContain(secret);
    }
    const attemptedOverride = new Request("https://edge.test/api/v1/promotion-ambassadors?owner=10002", { headers: { Authorization: `Bearer ${TOKEN}` } });
    expect((await answer(attemptedOverride, env)).body.error).toBe("invalid_query");
  });

  it("blocks identities banned by token fingerprint", async () => {
    const env = await envWithIdentity();
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", TOKEN);
    env.DB.db.prepare("INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at) VALUES (?, 'token', 'test', ?)")
      .run(fingerprint, WHEN);
    const read = await answer(userRequest("GET"), env);
    expect(read.status).toBe(403);
    expect(read.body.error).toBe("banned");
  });

  it("blocks direct identity bans for reading and submitting", async () => {
    const env = await envWithIdentity();
    env.DB.db.prepare("INSERT INTO identity_ban (user_id, reason, created_at) VALUES (?, ?, ?)").run("10001", "test", WHEN);
    expect((await answer(userRequest("GET"), env)).status).toBe(403);
    expect((await answer(userRequest("POST", claim), env)).status).toBe(403);
    expect((await answer(userRequest("GET", null, ""), env)).status).toBe(200);
  });

  it("rejects unauthenticated, invalid, below-threshold, and duplicate pending claims", async () => {
    const env = await envWithIdentity();
    expect((await answer(userRequest("POST", claim, "unknown-token-123456"), env)).status).toBe(401);
    expect((await answer(userRequest("POST", { ...claim, post_url: "javascript:alert(1)" }), env)).status).toBe(400);
    expect((await answer(userRequest("POST", { ...claim, views: 10, likes: 0 }), env)).status).toBe(422);
    expect((await answer(userRequest("POST", claim), env)).status).toBe(201);
    expect((await answer(userRequest("POST", claim), env)).status).toBe(409);
  });

  it("returns method and identity service failures without concealing them as an unknown user", async () => {
    const env = await envWithIdentity();
    const method = await answer(userRequest("PUT", claim), env);
    expect(method.status).toBe(405);
    expect(method.headers.get("Allow")).toBe("GET, POST");
    expect(await promotionAmbassadors(new Request("https://edge.test/elsewhere"), {})).toBeNull();
    expect((await answer(userRequest("POST", claim), { DB: env.DB })).status).toBe(503);
    env.DB.db.exec("DROP TABLE identity_credential_fingerprint");
    const failure = await answer(userRequest("POST", claim), env);
    expect(failure).toMatchObject({ status: 503, body: { error: "service_unavailable" } });
  });

  it("catches unreadable, non-object, malformed, and oversized request bodies", async () => {
    const env = await envWithIdentity();
    const consumed = userRequest("POST", claim);
    await consumed.text();
    expect((await answer(consumed, env)).body.error).toBe("invalid_json");
    for (const value of [null, [], 42, "text"]) {
      expect((await answer(userRequest("POST", value), env)).body.error).toBe("invalid_json");
    }
    const malformed = new Request("https://edge.test/api/v1/promotion-ambassadors", { method: "POST", headers: { Authorization: `Bearer ${TOKEN}` }, body: "{" });
    expect((await answer(malformed, env)).body.error).toBe("invalid_json");
    expect((await answer(userRequest("POST", { ...claim, note: "中".repeat(1500) }), env)).body.error).toBe("invalid_json");
  });

  it("accepts only numeric whole counts and bounded text with safe HTTP links", async () => {
    const env = await envWithIdentity();
    for (const value of [null, true, false, "10001", "", -1, 1.5, 2_000_000_001]) {
      expect((await answer(userRequest("POST", { ...claim, views: value }), env)).body.error).toBe("invalid_counts");
    }
    for (const value of [null, 7, [], "x".repeat(501)]) {
      expect((await answer(userRequest("POST", { ...claim, note: value }), env)).body.error).toBe("invalid_note");
    }
    for (const value of ["javascript:alert(1)", "file:///tmp/proof", "//example.com/post", "https:example.com/post", "https://user:password@example.com/post", "https://example.com/a\nb", `https://example.com/${"x".repeat(500)}`]) {
      expect((await answer(userRequest("POST", { ...claim, evidence_url: value }), env)).body.error).toBe("invalid_material");
    }
    const trimmed = await answer(userRequest("POST", { ...claim, post_url: `  ${claim.post_url}  `, evidence_url: `  ${claim.evidence_url}  `, views: 2_000_000_000, note: "  verified metrics  " }), env);
    expect(trimmed.status).toBe(201);
    expect((await answer(userRequest("GET"), env)).body.items[0]).toMatchObject({ post_url: claim.post_url, evidence_url: claim.evidence_url, note: "verified metrics", requested_level: 3 });
  });

  it("deduplicates two submissions racing for the same pending post", async () => {
    const env = await envWithIdentity();
    const responses = await Promise.all([answer(userRequest("POST", claim), env), answer(userRequest("POST", claim), env)]);
    expect(responses.map((response) => response.status).sort()).toEqual([201, 409]);
    expect(responses[0].body.id).toBe(responses[1].body.id);
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(1);
  });

  it("limits distinct post URLs per principal and restores the budget in the next fixed window", async () => {
    const windowStart = Date.parse(WHEN);
    const clock = vi.spyOn(Date, "now").mockReturnValue(windowStart + 15_000);
    const env = await envWithIdentity();
    for (let index = 0; index < 10; index++) {
      expect((await answer(userRequest("POST", { ...claim, post_url: `https://example.com/quota/${index}` }), env)).status).toBe(201);
    }
    const blocked = await answer(userRequest("POST", { ...claim, post_url: "https://example.com/quota/blocked" }), env);
    expect(blocked).toMatchObject({ status: 429, body: { error: "rate_limited", retryAfter: 45 } });
    expect(blocked.headers.get("Retry-After")).toBe("45");
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(10);
    clock.mockReturnValue(windowStart + 59_999);
    const lastSecond = await answer(userRequest("POST", { ...claim, post_url: "https://example.com/quota/last-second" }), env);
    expect(lastSecond).toMatchObject({ status: 429, body: { retryAfter: 1 } });
    expect(lastSecond.headers.get("Retry-After")).toBe("1");
    clock.mockReturnValue(windowStart + 60_000);
    expect((await answer(userRequest("POST", { ...claim, post_url: "https://example.com/quota/next-window" }), env)).status).toBe(201);
    expect(env.DB.db.prepare("SELECT window_start, count FROM write_throttle WHERE bucket = ? AND key = ?")
      .get("promotion_ambassador_submit", "principal:10001"))
      .toEqual({ window_start: windowStart / 1000 + 60, count: 1 });
  });

  it("keeps budgets independent by resolved principal across token and IP changes", async () => {
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(WHEN));
    const env = await envWithIdentity();
    const otherToken = "ambassador-quota-other-token-0123456789";
    const rotatedToken = "ambassador-quota-rotated-token-0123456789";
    await addIdentity(env, "10002", otherToken, "Bob");
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", rotatedToken);
    env.DB.db.prepare("INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)")
      .run(fingerprint, "10001", WHEN, WHEN);
    for (let index = 0; index < 10; index++) {
      const request = userRequest("POST", { ...claim, owner: "10002", post_url: `https://example.com/identity-quota/${index}` }, index % 2 ? rotatedToken : TOKEN);
      request.headers.set("CF-Connecting-IP", `198.51.100.${index + 1}`);
      expect((await answer(request, env)).status).toBe(201);
    }
    const rotated = userRequest("POST", { ...claim, post_url: "https://example.com/identity-quota/rotated" }, rotatedToken);
    rotated.headers.set("CF-Connecting-IP", "203.0.113.1");
    expect((await answer(rotated, env)).status).toBe(429);
    const other = userRequest("POST", { ...claim, post_url: "https://example.com/identity-quota/other" }, otherToken);
    other.headers.set("CF-Connecting-IP", "203.0.113.1");
    expect((await answer(other, env)).status).toBe(201);
    expect(env.DB.db.prepare("SELECT key, count FROM write_throttle WHERE bucket = ? ORDER BY key").all("promotion_ambassador_submit"))
      .toEqual([{ key: "principal:10001", count: 11 }, { key: "principal:10002", count: 1 }]);
  });

  it("atomically caps concurrent distinct claims at the principal budget", async () => {
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(WHEN));
    const env = await envWithIdentity();
    const responses = await Promise.all(Array.from({ length: 14 }, (_, index) =>
      answer(userRequest("POST", { ...claim, post_url: `https://example.com/concurrent-quota/${index}` }), env)));
    expect(responses.filter((response) => response.status === 201)).toHaveLength(10);
    const rejected = responses.filter((response) => response.status === 429);
    expect(rejected).toHaveLength(4);
    for (const response of rejected) {
      expect(response.body).toEqual({ error: "rate_limited", retryAfter: 60 });
      expect(response.headers.get("Retry-After")).toBe("60");
    }
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(10);
    expect(env.DB.db.prepare("SELECT count FROM write_throttle WHERE bucket = ? AND key = ?")
      .get("promotion_ambassador_submit", "principal:10001").count).toBe(14);
  });

  it("counts a normal submission once and leaves reads, invalid claims, and pending retries outside the budget", async () => {
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(WHEN));
    const env = await envWithIdentity();
    const first = await answer(userRequest("POST", claim), env);
    expect(first.status).toBe(201);
    for (let index = 0; index < 12; index++) {
      expect((await answer(userRequest("POST", claim), env))).toMatchObject({ status: 409, body: { id: first.body.id } });
      expect((await answer(userRequest("GET"), env)).status).toBe(200);
    }
    expect((await answer(userRequest("POST", { ...claim, views: "10001" }), env)).status).toBe(400);
    expect((await answer(userRequest("POST", { ...claim, views: 10000 }), env)).status).toBe(422);
    expect(env.DB.db.prepare("SELECT count FROM write_throttle WHERE bucket = ? AND key = ?")
      .get("promotion_ambassador_submit", "principal:10001").count).toBe(1);
    for (let index = 0; index < 9; index++) {
      expect((await answer(userRequest("POST", { ...claim, post_url: `https://example.com/retry-quota/${index}` }), env)).status).toBe(201);
    }
    expect((await answer(userRequest("POST", { ...claim, post_url: "https://example.com/retry-quota/blocked" }), env)).status).toBe(429);
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(10);
  });

  it("fails closed when the throttle write fails and accepts a retry after recovery", async () => {
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(WHEN));
    const env = await envWithIdentity();
    env.DB.db.exec(`CREATE TRIGGER fail_promotion_throttle BEFORE INSERT ON write_throttle
      WHEN NEW.bucket = 'promotion_ambassador_submit' BEGIN SELECT RAISE(ABORT, 'injected throttle failure'); END`);
    expect((await answer(userRequest("POST", claim), env))).toMatchObject({ status: 503, body: { error: "data_unavailable" } });
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(0);
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM write_throttle WHERE bucket = ?").get("promotion_ambassador_submit").n).toBe(0);
    env.DB.db.exec("DROP TRIGGER fail_promotion_throttle");
    expect((await answer(userRequest("POST", claim), env)).status).toBe(201);
    expect(env.DB.db.prepare("SELECT count FROM write_throttle WHERE bucket = ? AND key = ?")
      .get("promotion_ambassador_submit", "principal:10001").count).toBe(1);
  });

  it("uses strict platform thresholds and advertises three view tiers", async () => {
    const env = await envWithIdentity();
    const belowBilibili = await answer(userRequest("POST", { ...claim, platform: "bilibili", views: 5000, favorites: 0, likes: 0 }), env);
    expect(belowBilibili.status).toBe(422);
    const bilibili = await answer(userRequest("POST", { ...claim, platform: "bilibili", views: 5001 }), env);
    expect(bilibili.body.requested_level).toBe(1);
    const belowDouyin = await answer(userRequest("POST", { ...claim, platform: "douyin", post_url: "https://www.douyin.com/video/123457", views: 10000, favorites: 0, likes: 0 }), env);
    expect(belowDouyin.status).toBe(422);
    const douyin = await answer(userRequest("POST", { ...claim, platform: "douyin", post_url: "https://www.douyin.com/video/123458", views: 10001 }), env);
    expect(douyin.body.requested_level).toBe(1);
    const read = await answer(userRequest("GET"), env);
    expect(read.body.rules.coolapk.map((rule) => rule.views)).toEqual([10000, 20000, 30000]);
    expect(read.body.rules.bilibili.map((rule) => rule.views)).toEqual([5000, 10000, 15000]);
  });

  it("qualifies through either signal independently using strict engagement tier boundaries", async () => {
    const env = await envWithIdentity();
    for (const [index, metrics, level] of [
      [0, { platform: "coolapk", views: 0, favorites: 50, likes: 30 }, null],
      [1, { platform: "coolapk", views: 0, favorites: 51, likes: 0 }, 1],
      [2, { platform: "coolapk", views: 0, favorites: 100, likes: 0 }, 1],
      [3, { platform: "coolapk", views: 0, favorites: 101, likes: 0 }, 2],
      [4, { platform: "coolapk", views: 0, favorites: 151, likes: 0 }, 3],
      [5, { platform: "bilibili", views: 0, favorites: 0, likes: 91 }, 3],
      [6, { platform: "douyin", views: 20001, favorites: 0, likes: 0 }, 2],
      [7, { platform: "other", views: 0, favorites: 0, likes: 61 }, 2],
    ]) {
      const result = await answer(userRequest("POST", { ...claim, ...metrics, post_url: `https://example.com/threshold/${index}` }), env);
      if (level === null) expect(result).toMatchObject({ status: 422, body: { error: "threshold_not_met" } });
      else expect(result).toMatchObject({ status: 201, body: { requested_level: level } });
    }
  });

  it("approval atomically grants the reviewed title and the claim cannot be reviewed twice", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", claim), env);
    const readonly = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "readonly");
    expect(readonly.status).toBe(403);
    const detail = await adminAnswer(env, "promotion-ambassador-claims", { id: submitted.body.id }, "sponsor");
    expect(detail.status).toBe(200);
    expect(detail.body).toMatchObject({ id: submitted.body.id, owner: "10001", platform: "coolapk" });
    const approved = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve", level: 1, note: "已核验" }, "sponsor");
    expect(approved.status).toBe(200);
    expect(env.DB.db.prepare("SELECT title FROM title_grant WHERE owner = ?").all("10001")).toEqual([{ title: "promotion_ambassador_l1" }]);
    const dashboard = await answer(userRequest("GET"), env);
    expect(dashboard.body.recent_grants).toMatchObject([{ claim_id: submitted.body.id, owner: "10001", level: 1 }]);
    const again = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "reject", note: "late rejection" }, "sponsor");
    expect(again.status).toBe(409);
  });

  it("allows only sponsor and superadmin roles to read proofs or review claims", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", claim), env);
    for (const role of ["readonly", "content", "airport", "system"]) {
      const list = await adminAnswer(env, "promotion-ambassador-claims", {}, role);
      expect(list).toMatchObject({ status: 403, body: { error: "forbidden" } });
      expect(JSON.stringify(list.body)).not.toContain(claim.evidence_url);
      expect((await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, role)).status).toBe(403);
    }
    expect((await adminAnswer(env, "promotion-ambassador-claims", { id: submitted.body.id }, "superadmin")).body.evidence_url).toBe(claim.evidence_url);
    expect((await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "superadmin")).status).toBe(200);
  });

  it("filters the review inbox and keeps reviewed details available by id", async () => {
    const env = await envWithIdentity();
    const first = await answer(userRequest("POST", claim), env);
    const pending = await answer(userRequest("POST", { ...claim, post_url: "https://example.com/new-promotion" }), env);
    await adminAnswer(env, "promotion-ambassador-review", { id: first.body.id, action: "approve" }, "sponsor");
    const inbox = await adminAnswer(env, "promotion-ambassador-claims", {}, "sponsor");
    expect(inbox.body.total).toBe(1);
    expect(inbox.body.items).toMatchObject([{ id: pending.body.id, status: "pending" }]);
    const approved = await adminAnswer(env, "promotion-ambassador-claims", { status: "approved", q: "Alice" }, "sponsor");
    expect(approved.body.items).toMatchObject([{ id: first.body.id, status: "approved" }]);
    expect((await adminAnswer(env, "promotion-ambassador-claims", { status: "all", q: "%" }, "sponsor")).body.total).toBe(0);
    expect((await adminAnswer(env, "promotion-ambassador-claims", { id: first.body.id }, "sponsor")).body.status).toBe("approved");
    expect((await adminAnswer(env, "promotion-ambassador-claims", { id: "99999" }, "sponsor")).status).toBe(404);
    expect((await adminAnswer(env, "promotion-ambassador-claims", { status: "unsupported" }, "sponsor")).body.error).toBe("invalid_status");
  });

  it("validates review ids, levels, and reasons without changing a pending claim", async () => {
    const env = await envWithIdentity();
    const grantsBefore = titleGrants(env);
    const submitted = await answer(userRequest("POST", claim), env);
    const base = { id: submitted.body.id, action: "approve" };
    for (const id of [null, true, [], 0, 1.5, "1e0", "9007199254740992"]) {
      expect((await adminAnswer(env, "promotion-ambassador-review", { ...base, id }, "sponsor")).body.error).toBe("invalid_id");
      expect((await adminAnswer(env, "promotion-ambassador-claims", { id }, "sponsor")).body.error).toBe("invalid_id");
    }
    for (const level of [null, true, "1", 0, 2, 1.5]) {
      expect((await adminAnswer(env, "promotion-ambassador-review", { ...base, level }, "sponsor")).body.error).toBe("invalid_level");
    }
    for (const note of [null, 7, "x".repeat(501)]) {
      expect((await adminAnswer(env, "promotion-ambassador-review", { ...base, note }, "sponsor")).body.error).toBe("invalid_note");
    }
    for (const note of [undefined, "", "  \n 	"]) {
      expect((await adminAnswer(env, "promotion-ambassador-review", { ...base, action: "reject", note }, "sponsor")).body.error).toBe("invalid_note");
    }
    expect((await adminAnswer(env, "promotion-ambassador-review", { ...base, action: "ignore" }, "sponsor")).body.error).toBe("invalid_action");
    expect(env.DB.db.prepare("SELECT status, reviewed_level, reviewed_at FROM promotion_ambassador_claims WHERE id = ?").get(submitted.body.id))
      .toEqual({ status: "pending", reviewed_level: null, reviewed_at: null });
    expect(titleGrants(env)).toEqual(grantsBefore);
  });

  it("rejects with a reason and permits a corrected claim without granting a title", async () => {
    const env = await envWithIdentity();
    const grantsBefore = titleGrants(env);
    const submitted = await answer(userRequest("POST", claim), env);
    const rejected = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "reject", note: "  截图缺少指标  " }, "sponsor");
    expect(rejected).toMatchObject({ status: 200, body: { status: "rejected", level: null, title: "" } });
    const mine = await answer(userRequest("GET"), env);
    expect(mine.body.items[0]).toMatchObject({ status: "rejected", reviewed_level: null, review_note: "截图缺少指标" });
    expect(mine.body.me).toBeNull();
    expect(mine.body.recent_grants).toEqual([]);
    expect(titleGrants(env)).toEqual(grantsBefore);
    const corrected = await answer(userRequest("POST", { ...claim, evidence_url: "https://images.example/corrected.png" }), env);
    expect(corrected.status).toBe(201);
    expect(corrected.body.id).not.toBe(submitted.body.id);
  });

  it("grants the reviewed lower tier and records the moderation audit", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", { ...claim, views: 30001 }), env);
    expect(submitted.body.requested_level).toBe(3);
    const approved = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve", level: 2, note: "only L2 verified" }, "sponsor");
    expect(approved).toMatchObject({ status: 200, body: { level: 2, title: "promotion_ambassador_l2" } });
    expect(env.DB.db.prepare("SELECT title, expires_at FROM title_grant WHERE owner = ?").all("10001"))
      .toEqual([{ title: "promotion_ambassador_l2", expires_at: null }]);
    const audited = env.DB.db.prepare("SELECT role, before_json, after_json FROM admin_audit_events WHERE action = ?").get("promotion-ambassador-approve");
    expect(audited.role).toBe("sponsor");
    expect(JSON.parse(audited.before_json)).toMatchObject({ status: "pending", level: null });
    expect(JSON.parse(audited.after_json)).toMatchObject({ status: "approved", level: 2 });
    expect((await answer(userRequest("GET"), env)).body.me).toMatchObject({ level: 2 });
  });

  it("rolls back the reviewed row when a title grant fails and allows a retry", async () => {
    const env = await envWithIdentity();
    const grantsBefore = titleGrants(env);
    const submitted = await answer(userRequest("POST", claim), env);
    env.DB.db.exec(`CREATE TRIGGER fail_promotion_title BEFORE INSERT ON title_grant
      WHEN NEW.title LIKE 'promotion_ambassador_%' BEGIN SELECT RAISE(ABORT, 'injected grant failure'); END`);
    const failed = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "sponsor");
    expect(failed).toMatchObject({ status: 503, body: { error: "data_unavailable" } });
    expect(env.DB.db.prepare("SELECT status, reviewed_level, reviewed_at, reviewer FROM promotion_ambassador_claims WHERE id = ?").get(submitted.body.id))
      .toEqual({ status: "pending", reviewed_level: null, reviewed_at: null, reviewer: "" });
    expect(titleGrants(env)).toEqual(grantsBefore);
    env.DB.db.exec("DROP TRIGGER fail_promotion_title");
    expect((await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "sponsor")).status).toBe(200);
  });

  it("returns an unavailable response when the review data cannot be read", async () => {
    const env = await envWithIdentity();
    env.DB.db.exec("DROP TABLE promotion_ambassador_claims");
    expect((await adminAnswer(env, "promotion-ambassador-review", { id: "1", action: "approve" }, "sponsor")))
      .toMatchObject({ status: 503, body: { error: "data_unavailable" } });
  });

  it("does not re-grant for a stale review by the same administrator in the same millisecond", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", claim), env);
    vi.spyOn(Date, "now").mockReturnValue(Date.parse(WHEN));
    env.DB.db.exec("CREATE TABLE grant_writes (kind TEXT NOT NULL) STRICT");
    env.DB.db.exec("CREATE TRIGGER log_grant_insert AFTER INSERT ON title_grant BEGIN INSERT INTO grant_writes VALUES ('insert'); END");
    env.DB.db.exec("CREATE TRIGGER log_grant_update AFTER UPDATE ON title_grant BEGIN INSERT INTO grant_writes VALUES ('update'); END");
    const batch = env.DB.batch.bind(env.DB);
    let winningReview;
    env.DB.batch = async (statements) => {
      env.DB.batch = batch;
      // The losing request already read pending; let an otherwise identical
      // request commit before its conditional UPDATE reaches the database.
      winningReview = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "sponsor");
      return batch(statements);
    };
    const stale = await adminAnswer(env, "promotion-ambassador-review", { id: submitted.body.id, action: "approve" }, "sponsor");
    expect(winningReview.status).toBe(200);
    expect(stale).toMatchObject({ status: 409, body: { error: "conflict" } });
    expect(env.DB.db.prepare("SELECT kind FROM grant_writes").all()).toEqual([{ kind: "insert" }]);
    expect(env.DB.db.prepare("SELECT count(*) AS n FROM admin_audit_events WHERE action = ?").get("promotion-ambassador-approve").n).toBe(1);
  });

  it("counts a post once when its later approved submission earns a higher tier", async () => {
    const env = await envWithIdentity();
    const first = await answer(userRequest("POST", claim), env);
    expect((await adminAnswer(env, "promotion-ambassador-review", { id: first.body.id, action: "approve" }, "sponsor")).status).toBe(200);
    const upgraded = await answer(userRequest("POST", { ...claim, views: 30001 }), env);
    expect((await adminAnswer(env, "promotion-ambassador-review", { id: upgraded.body.id, action: "approve" }, "sponsor")).status).toBe(200);
    const mine = await answer(userRequest("GET"), env);
    expect(mine.body.items).toHaveLength(2);
    expect(mine.body.me).toMatchObject({ owner: "10001", level: 3, approved_count: 1 });
    expect(mine.body.recent_grants).toHaveLength(2);
  });

  it("includes the current ambassador beyond the public top hundred", async () => {
    const env = await envWithIdentity();
    const insert = env.DB.db.prepare(`INSERT INTO promotion_ambassador_claims
      (owner, platform, post_url, evidence_url, requested_level, status, reviewed_level, created_at, reviewed_at, reviewer)
      VALUES (?, 'other', ?, ?, ?, 'approved', ?, ?, ?, 'test-reviewer')`);
    for (let i = 0; i < 101; i++) {
      insert.run(String(20000 + i), `https://example.com/post/${i}`, claim.evidence_url, 3, 3, WHEN, WHEN);
    }
    insert.run("10001", claim.post_url, claim.evidence_url, 1, 1, WHEN, WHEN);
    const anonymous = await answer(userRequest("GET", null, ""), env);
    expect(anonymous.body.leaderboard).toHaveLength(100);
    expect(anonymous.body.me).toBeNull();
    const mine = await answer(userRequest("GET"), env);
    expect(mine.body.leaderboard).toHaveLength(101);
    expect(mine.body.me).toMatchObject({ rank: 102, owner: "10001", level: 1 });
  });

  it("rejects inconsistent approved or rejected states at the database boundary", async () => {
    const env = await envWithIdentity();
    const submitted = await answer(userRequest("POST", claim), env);
    expect(() => env.DB.db.prepare("UPDATE promotion_ambassador_claims SET status = 'approved', reviewed_level = 3, reviewed_at = ?, reviewer = 'test' WHERE id = ?").run(WHEN, submitted.body.id)).toThrow();
    expect(() => env.DB.db.prepare("UPDATE promotion_ambassador_claims SET status = 'rejected', reviewed_at = ?, reviewer = 'test' WHERE id = ?").run(WHEN, submitted.body.id)).toThrow();
    expect(() => env.DB.db.prepare("UPDATE promotion_ambassador_claims SET views = 2000000001 WHERE id = ?").run(submitted.body.id)).toThrow();
  });
});

describe("promotion ambassador title directory", () => {
  it("maps all three granted keys to display titles and compact titles", () => {
    const manual = ["promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3"];
    expect(titlesForBody("10001", { sponsor: 0, plans: 0, comments: 0, targets: 0, staff: false, founder: false }, manual).items.slice(-3).map((item) => item.label))
      .toEqual(["推广大使 L1", "推广大使 L2", "推广大使 L3"]);
    expect(titlesOfBody({ sponsor: 0, plans: 0, comments: 0, targets: 0, staff: false, founder: false }, manual).map((item) => item.label))
      .toEqual(["推广大使 L1", "推广大使 L2", "推广大使 L3"]);
  });
});
