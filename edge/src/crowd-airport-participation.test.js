// Endpoint integration coverage for the complete D1 schema. Run by cloud CI only.
import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it } from "vitest";
import { splitStatements } from "../scripts/sql-statements.mjs";
import { airportWrite } from "./airport-write.js";
import { groupChatPayload } from "./chat-group.js";
import { hmacFingerprint } from "./identity.js";

const MIGRATIONS = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");
const SECRET = "fixture-crowd-participation-secret-over-32-characters";
const STAMP = "2027-01-01T07:32:17.114000Z";
const IDENTITY_STAMP = "2027-01-01T07:32:17.114Z";
const CROWD_ID = "1798788737114236";
const CROWDS = "/api/v1/crowd-airports";
const PLEDGES = "/api/v1/crowd-airport-pledges";
const accounts = await Promise.all([
  ["10003", "fixture-crowd-owner-0123456789"],
  ["10009", "fixture-crowd-joiner-0123456789"],
  ["10011", "fixture-crowd-third-0123456789"],
].map(async ([id, token]) => ({ id, token, fingerprint: await hmacFingerprint(SECRET, "token", token) })));
const [owner, joiner, third] = accounts;
const databases = [];

class SqliteD1 {
  constructor() {
    this.sqlite = new DatabaseSync(":memory:");
    this.before = null;
    databases.push(this.sqlite);
    this.sqlite.exec("PRAGMA foreign_keys = ON");
    for (const name of readdirSync(MIGRATIONS).filter((file) => file.endsWith(".sql")).sort()) {
      for (const statement of splitStatements(readFileSync(resolve(MIGRATIONS, name), "utf8"))) {
        try { this.sqlite.exec(statement); } catch (error) { throw new Error(`${name}: ${error.message}`); }
      }
    }
  }

  prepare(sql) {
    let bound = [];
    const execute = (mode) => {
      this.before?.(sql, mode, bound);
      // D1 binds numbered parameters positionally. Expanding repeated ?N placeholders also
      // works with node:sqlite versions that classify them as named parameters.
      let values = bound;
      let sqliteSql = sql;
      if (/\?[1-9]/.test(sql)) {
        values = [];
        sqliteSql = sql.replace(/\?(\d+)/g, (_match, index) => {
          values.push(bound[Number(index) - 1]);
          return "?";
        });
      }
      const statement = this.sqlite.prepare(sqliteSql);
      if (mode === "first") return statement.get(...values) ?? null;
      if (mode === "all") return { success: true, results: statement.all(...values) };
      if (/\bRETURNING\b/i.test(sql)) {
        const results = statement.all(...values);
        return { success: true, results, meta: { changes: results.length } };
      }
      const result = statement.run(...values);
      return { success: true, meta: { changes: Number(result.changes) } };
    };
    return {
      bind(...values) { bound = values; return this; },
      async first() { return execute("first"); },
      async all() { return execute("all"); },
      async run() { return execute("run"); },
    };
  }

  async batch(statements) {
    this.sqlite.exec("BEGIN");
    try {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      this.sqlite.exec("COMMIT");
      return results;
    } catch (error) {
      this.sqlite.exec("ROLLBACK");
      throw error;
    }
  }

  run(sql, ...values) { return this.sqlite.prepare(sql).run(...values); }
  get(sql, ...values) { return this.sqlite.prepare(sql).get(...values) ?? null; }
}

afterEach(() => {
  for (const sqlite of databases.splice(0)) sqlite.close();
});

function fixture({ source = "snapshot", status = "open", target = 5, joined = 2, groupId = "138" } = {}) {
  const DB = new SqliteD1();
  // Historical migrations seed demonstration crowds. Each endpoint fixture owns only its rows.
  DB.run("DELETE FROM crowd_airport_pledges");
  DB.run("DELETE FROM crowd_airports");
  DB.run("DELETE FROM crowd_airports_snapshot");
  DB.run("DELETE FROM crowd_airport_admin_overrides");
  DB.run("DELETE FROM crowd_airport_admin_archive");
  for (const account of accounts) {
    DB.run("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
      account.id, `user ${account.id}`, IDENTITY_STAMP, IDENTITY_STAMP);
    DB.run(`INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
      VALUES (?, ?, 'token', ?, ?)`, account.fingerprint, account.id, IDENTITY_STAMP, IDENTITY_STAMP);
  }
  DB.run(`INSERT INTO crowd_airports_snapshot
    (id, source_id_order, name, url, summary, share, author, author_id, target, status,
     created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation)
    VALUES (?, ?, 'Original crowd', '', '', '', 'owner', ?, ?, ?, ?, ?, 'month', 30, 'original details', ?, ?, 'g1')`,
  CROWD_ID, CROWD_ID.padStart(128, "0"), owner.id, target, status, STAMP, STAMP, groupId, joined);
  if (source === "local") {
    DB.run(`INSERT INTO crowd_airports
      (id, name, author_id, target, status, created_at, updated_at) VALUES (?, 'Original crowd', ?, ?, ?, ?, ?)`,
    CROWD_ID, owner.id, target, status, STAMP, STAMP);
  }
  if (groupId !== null) {
    DB.run(`INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at)
      VALUES (?, 'group', 'Historical group', ?, ?, ?)`, Number(groupId), owner.id, STAMP, STAMP);
    DB.run(`INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at)
      VALUES (?, ?, 'owner', ?, ?)`, Number(groupId), owner.id, STAMP, STAMP);
  }
  return { DB, IDENTITY_HMAC_SECRET: SECRET };
}

function manage(env, { name = "Managed crowd", status = "open", target = 5 } = {}) {
  env.DB.run(`INSERT INTO crowd_airport_admin_overrides
    (crowd_id, name, url, share, summary, target, status, period, total_price, details, updated_at)
    VALUES (?, ?, '', '', 'managed summary', ?, ?, 'month', 30, 'managed details', ?)
    ON CONFLICT(crowd_id) DO UPDATE SET name = excluded.name, target = excluded.target, status = excluded.status`,
  CROWD_ID, name, target, status, STAMP);
}

function archive(env) {
  env.DB.run(`INSERT INTO crowd_airport_admin_archive (crowd_id, archived, reason, actor, updated_at)
    VALUES (?, 1, 'test archive', 'fixture admin', ?)
    ON CONFLICT(crowd_id) DO UPDATE SET archived = 1`, CROWD_ID, STAMP);
}

function pledgeRow(env, account, baseline = 0) {
  env.DB.run(`INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at, baseline_present) VALUES (?, ?, ?, ?)`,
    CROWD_ID, account.id, STAMP, baseline);
}

async function call(env, path, body, account = joiner) {
  const request = new Request(`https://edge.test${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${account.token}`, "CF-Connecting-IP": "203.0.113.7" },
    body: JSON.stringify(body),
  });
  const response = await airportWrite(request, env);
  return { status: response.status, body: await response.json() };
}

async function chatCall(env, fn, payload, account = owner) {
  const response = await groupChatPayload({ fn, ...payload }, env, account.id);
  return { status: response.status, body: await response.json() };
}

const pledgeCount = (env) => env.DB.get("SELECT count(*) AS n FROM crowd_airport_pledges WHERE crowd_id = ?", CROWD_ID).n;
const membership = (env, account = joiner) => env.DB.get("SELECT * FROM conversation_members WHERE conversation_id = 138 AND member = ?", account.id);

describe("crowd airport participation with the complete D1 schema", () => {
  it("persists the funded status for unmanaged local crowds read by the legacy bridge", async () => {
    const env = fixture({ source: "local", target: 3, joined: 2 });
    expect((await call(env, PLEDGES, { p_id: CROWD_ID })).body)
      .toMatchObject({ joined: 3, target: 3, status: "funded", pledged: true });
    const pledge = env.DB.get("SELECT created_at FROM crowd_airport_pledges WHERE crowd_id = ?", CROWD_ID);
    expect(env.DB.get("SELECT status, updated_at FROM crowd_airports WHERE id = ?", CROWD_ID))
      .toEqual({ status: "funded", updated_at: pledge.created_at });
  });

  it.each(["local", "snapshot"])("rejects pledges after an administrator closes a %s crowd", async (source) => {
    const env = fixture({ source });
    manage(env, { status: "closed" });
    expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({ status: 200, body: null });
    expect(pledgeCount(env)).toBe(0);
    expect(membership(env)).toBeNull();
  });

  it.each(["local", "snapshot"])("blocks every group admission route for an administrator-closed %s crowd", async (source) => {
    const env = fixture({ source });
    manage(env, { status: "closed" });
    // Closed projects stay public; group admission must use their effective status as well.
    expect(env.DB.get("SELECT status, group_id FROM crowd_airports_visible WHERE id = ?", CROWD_ID))
      .toMatchObject({ status: "closed", group_id: "138" });
    for (const invite of [null, "abc123"]) {
      env.DB.run("UPDATE conversations SET invite_code = ? WHERE id = 138", invite);
      expect(await chatCall(env, "group_invite_create", { conversation: 138 }))
        .toEqual({ status: 200, body: null });
      expect(env.DB.get("SELECT invite_code FROM conversations WHERE id = 138").invite_code).toBe(invite);
    }
    expect(await chatCall(env, "group_invite_join", { code: "abc123" }, joiner))
      .toEqual({ status: 200, body: null });
    expect(await chatCall(env, "group_add_members", { conversation: 138, members: [joiner.id, third.id] }))
      .toEqual({ status: 200, body: { conversation_id: 138, members: 1 } });
    expect(membership(env)).toBeNull();
    expect(membership(env, third)).toBeNull();
    expect(membership(env, owner)).toMatchObject({ member: owner.id });
  });

  it.each(["local", "snapshot"])("restores group admission when an administrator reopens a closed %s crowd", async (source) => {
    const env = fixture({ source, status: "closed" });
    manage(env, { status: "open" });
    env.DB.run("UPDATE conversations SET invite_code = NULL WHERE id = 138");
    expect(env.DB.get("SELECT status FROM crowd_airports_visible WHERE id = ?", CROWD_ID).status).toBe("open");
    const invite = (await chatCall(env, "group_invite_create", { conversation: 138 })).body;
    expect(invite).toMatch(/^[a-f0-9]{12}$/);
    expect(await chatCall(env, "group_invite_join", { code: invite }, joiner))
      .toEqual({ status: 200, body: 138 });
    expect(await chatCall(env, "group_add_members", { conversation: 138, members: [third.id] }))
      .toEqual({ status: 200, body: { conversation_id: 138, members: 3 } });
    expect(membership(env)).toMatchObject({ member: joiner.id });
    expect(membership(env, third)).toMatchObject({ member: third.id });
  });

  it.each(["group_invite_create", "group_invite_join", "group_add_members"])("blocks an administrator close immediately before the %s write", async (fn) => {
    const env = fixture();
    const invite = fn === "group_invite_create" ? null : "abc123";
    env.DB.run("UPDATE conversations SET invite_code = ? WHERE id = 138", invite);
    const write = fn === "group_invite_create" ? "UPDATE conversations SET invite_code" : "INSERT INTO conversation_members";
    let injected = false;
    env.DB.before = (sql, mode) => {
      if (mode !== "run" || !sql.includes(write)) return;
      injected = true;
      env.DB.before = null;
      manage(env, { status: "closed" });
    };
    const payload = fn === "group_invite_join" ? { code: invite } : { conversation: 138, members: [joiner.id] };
    expect(await chatCall(env, fn, payload, fn === "group_invite_join" ? joiner : owner))
      .toEqual({ status: 200, body: fn === "group_add_members" ? { conversation_id: 138, members: 1 } : null });
    expect(injected).toBe(true);
    expect(membership(env)).toBeNull();
    expect(env.DB.get("SELECT invite_code FROM conversations WHERE id = 138").invite_code).toBe(invite);
    expect(env.DB.get("SELECT status FROM crowd_airports_visible WHERE id = ?", CROWD_ID).status).toBe("closed");
  });

  it("lets an existing pledge holder reenter a closed crowd after leaving its group", async () => {
    const env = fixture();
    expect((await call(env, PLEDGES, { p_id: CROWD_ID })).body).toMatchObject({ pledged: true, group_id: 138 });
    const pledge = env.DB.get("SELECT * FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?", CROWD_ID, joiner.id);
    expect(await chatCall(env, "conversation_leave", { conversation: 138 }, joiner))
      .toEqual({ status: 200, body: true });
    expect(membership(env)).toBeNull();
    manage(env, { status: "closed" });
    expect(await call(env, CROWDS, { action: "enter", p_id: CROWD_ID }))
      .toEqual({ status: 200, body: { group_id: 138 } });
    expect(membership(env)).toMatchObject({ member: joiner.id });
    expect(env.DB.get("SELECT * FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?", CROWD_ID, joiner.id)).toEqual(pledge);
    expect(env.DB.get("SELECT status FROM crowd_airports_visible WHERE id = ?", CROWD_ID).status).toBe("closed");
  });

  it.each(["local", "snapshot"])("reopens a closed %s crowd and follows administrator target changes", async (source) => {
    const env = fixture({ source, status: "closed", target: 3 });
    manage(env, { target: 4 });
    expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({
      status: 200, body: { joined: 3, target: 4, status: "open", pledged: true, group_id: 138 },
    });
    manage(env, { target: 3 });
    expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({
      status: 200, body: { joined: 3, target: 3, status: "funded", pledged: true, group_id: 138 },
    });
    manage(env, { target: 6 });
    expect(await call(env, PLEDGES, { p_id: CROWD_ID }, third)).toEqual({
      status: 200, body: { joined: 4, target: 6, status: "open", pledged: true, group_id: 138 },
    });
    expect(pledgeCount(env)).toBe(2);
    expect(membership(env)).toMatchObject({ member: joiner.id });
  });

  it("rejects both pledging and participant reentry after archive while retaining history", async () => {
    const env = fixture();
    pledgeRow(env, joiner, 1);
    archive(env);
    expect(await call(env, PLEDGES, { p_id: CROWD_ID }, third)).toEqual({ status: 200, body: null });
    expect(await call(env, CROWDS, { action: "enter", p_id: CROWD_ID })).toEqual({
      status: 404, body: { error: "group_unavailable" },
    });
    expect(pledgeCount(env)).toBe(1);
    expect(membership(env)).toBeNull();
    expect(membership(env, owner)).toMatchObject({ member: owner.id });
    expect(env.DB.get("SELECT id FROM conversations WHERE id = 138")).toMatchObject({ id: 138 });
  });

  it.each(["local", "snapshot"])("preserves imported baseline pledges when an administrator reopens a %s crowd", async (source) => {
    const env = fixture({ source, status: "closed", joined: 8, target: 9 });
    pledgeRow(env, joiner, 1);
    manage(env, { target: 9 });
    const before = env.DB.get("SELECT * FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?", CROWD_ID, joiner.id);
    expect((await call(env, PLEDGES, { p_id: CROWD_ID })).body).toMatchObject({ joined: 8, status: "open" });
    expect(env.DB.get("SELECT * FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?", CROWD_ID, joiner.id)).toEqual(before);
    expect((await call(env, PLEDGES, { p_id: CROWD_ID }, third)).body).toMatchObject({ joined: 9, status: "funded" });
    expect(pledgeCount(env)).toBe(2);
  });

  it.each(["local", "snapshot"])("blocks original and renamed %s submissions for managed and archived crowds", async (source) => {
    const env = fixture({ source });
    manage(env);
    for (const archived of [false, true]) {
      if (archived) archive(env);
      for (const name of ["Original crowd", "Managed crowd"]) {
        const response = await call(env, CROWDS, { p_name: name, p_target: 99 }, owner);
        expect(response.status).toBe(409);
        expect(response.body).toMatchObject({ error: archived ? "crowd_archived" : "crowd_managed" });
      }
    }
    expect(env.DB.get("SELECT count(*) AS n FROM crowd_airports").n).toBe(source === "local" ? 1 : 0);
    expect(env.DB.get("SELECT count(*) AS n FROM crowd_airports_snapshot").n).toBe(1);
    expect(env.DB.get("SELECT target FROM crowd_airports_snapshot WHERE id = ?", CROWD_ID).target).toBe(5);
  });

  it.each(["override", "archive"])("rejects historical author claims when an administrator %s lands before INSERT", async (action) => {
    const env = fixture();
    pledgeRow(env, joiner, 1);
    const original = env.DB.get("SELECT * FROM crowd_airports_snapshot WHERE id = ?", CROWD_ID);
    let injected = false;
    env.DB.before = (sql, mode) => {
      if (mode !== "run" || !sql.includes("INSERT INTO crowd_airports")) return;
      injected = true;
      env.DB.before = null;
      if (action === "archive") archive(env);
      else manage(env);
    };
    const response = await call(env, CROWDS, { p_name: "Original crowd", p_target: 99 }, owner);
    expect(response.status).toBe(409);
    expect(response.body.error).toMatch(/^crowd_(managed|archived)$/);
    expect(injected).toBe(true);
    expect(env.DB.get("SELECT count(*) AS n FROM crowd_airports").n).toBe(0);
    expect(env.DB.get("SELECT * FROM crowd_airports_snapshot WHERE id = ?", CROWD_ID)).toEqual(original);
    expect(pledgeCount(env)).toBe(1);
    expect(membership(env, owner)).toMatchObject({ member: owner.id });
    expect(membership(env)).toBeNull();
  });

  it("does not insert membership when archive lands between reentry read and member INSERT", async () => {
    const env = fixture();
    pledgeRow(env, joiner, 1);
    let injected = false;
    env.DB.before = (sql, mode) => {
      if (mode !== "run" || !sql.includes("INSERT INTO conversation_members")) return;
      injected = true;
      env.DB.before = null;
      archive(env);
    };
    expect(await call(env, CROWDS, { action: "enter", p_id: CROWD_ID })).toEqual({
      status: 503, body: { error: "write_failed" },
    });
    expect(injected).toBe(true);
    expect(membership(env)).toBeNull();
    expect(pledgeCount(env)).toBe(1);
  });

  it("does not insert a pledge when archive lands between state read and pledge INSERT", async () => {
    const env = fixture();
    let injected = false;
    env.DB.before = (sql, mode) => {
      if (mode !== "run" || !sql.includes("INSERT INTO crowd_airport_pledges")) return;
      injected = true;
      env.DB.before = null;
      archive(env);
    };
    expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({ status: 200, body: null });
    expect(injected).toBe(true);
    expect(pledgeCount(env)).toBe(0);
    expect(membership(env)).toBeNull();
  });

  it("removes only a new pledge when archive lands after INSERT and before confirmation", async () => {
    const env = fixture();
    pledgeRow(env, third, 1);
    env.DB.before = (sql, mode) => {
      if (mode !== "first" || !sql.includes("SELECT 1 AS ok FROM crowd_airport_pledges")) return;
      env.DB.before = null;
      archive(env);
    };
    expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({ status: 200, body: null });
    expect(env.DB.get("SELECT owner, baseline_present FROM crowd_airport_pledges WHERE crowd_id = ?", CROWD_ID))
      .toMatchObject({ owner: third.id, baseline_present: 1 });
    expect(pledgeCount(env)).toBe(1);
  });

  it.each(["public", "admin"])("fails closed for a broken %s view without a legacy-table fallback", async (broken) => {
    const env = fixture({ source: "local" });
    if (broken === "public") {
      env.DB.sqlite.exec("DROP VIEW crowd_airports_visible");
      expect(await call(env, PLEDGES, { p_id: CROWD_ID })).toEqual({ status: 503, body: { error: "write_failed" } });
      expect(await call(env, CROWDS, { action: "enter", p_id: CROWD_ID }, owner)).toEqual({ status: 503, body: { error: "write_failed" } });
    } else {
      env.DB.sqlite.exec("DROP VIEW crowd_airports_admin_visible");
      expect(await call(env, CROWDS, { p_name: "Original crowd", p_target: 99 }, owner))
        .toEqual({ status: 503, body: { error: "write_failed" } });
    }
    expect(pledgeCount(env)).toBe(0);
    expect(env.DB.get("SELECT target FROM crowd_airports WHERE id = ?", CROWD_ID).target).toBe(5);
    expect(env.DB.get("SELECT count(*) AS n FROM crowd_airports").n).toBe(1);
  });
});
