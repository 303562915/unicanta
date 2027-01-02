import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { splitStatements } from "../scripts/sql-statements.mjs";
import { groupChatPayload } from "./chat-group.js";

const CROWD_ADMIN_SQL = readFileSync(new URL("../migrations/0147_crowd_airport_admin_archive.sql", import.meta.url), "utf8");
const LEGACY_CROWD_VIEW_SQL = splitStatements(readFileSync(
  new URL("../migrations/0129_remaining_list_counts.sql", import.meta.url), "utf8",
)).find((statement) => /\bCREATE VIEW crowd_airports_visible AS\b/.test(statement));
const CROWD_FIELDS_SQL = `name TEXT NOT NULL DEFAULT 'Crowd', url TEXT NOT NULL DEFAULT '',
  summary TEXT NOT NULL DEFAULT '', share TEXT NOT NULL DEFAULT '', author TEXT NOT NULL DEFAULT '',
  author_id TEXT NOT NULL DEFAULT '10001', target INTEGER NOT NULL DEFAULT 10,
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'funded', 'closed')),
  created_at TEXT NOT NULL DEFAULT '2027-01-02T00:00:00.000000Z',
  updated_at TEXT NOT NULL DEFAULT '2027-01-02T00:00:00.000000Z',
  period TEXT NOT NULL DEFAULT '', total_price REAL, details TEXT NOT NULL DEFAULT ''`;

function groupFixture({ archived = false, legacy = false, crowd = true, invite = "abc123", source = "local", status = "open" } = {}) {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(
    "CREATE TABLE conversations (id INTEGER PRIMARY KEY, kind TEXT, invite_code TEXT UNIQUE);" +
    "CREATE TABLE conversation_members (conversation_id INTEGER, member TEXT, member_name TEXT DEFAULT '', joined_at TEXT," +
    "last_read_at TEXT, pinned_at TEXT, muted INTEGER, nickname TEXT, folded INTEGER, typing_at TEXT, PRIMARY KEY (conversation_id, member));" +
    "CREATE TABLE identity_principal (user_id TEXT PRIMARY KEY, display_name TEXT);" +
    `CREATE TABLE crowd_airports (id TEXT PRIMARY KEY, group_id TEXT, ${CROWD_FIELDS_SQL});` +
    `CREATE TABLE crowd_airports_snapshot (id TEXT PRIMARY KEY, group_id TEXT, ${CROWD_FIELDS_SQL},
      source_id_order TEXT NOT NULL DEFAULT '', joined INTEGER NOT NULL DEFAULT 0, snapshot_generation TEXT NOT NULL DEFAULT 'g1');` +
    "CREATE TABLE crowd_pledge_stats (crowd_id TEXT PRIMARY KEY, joined_delta INTEGER NOT NULL DEFAULT 0);" +
    "CREATE TABLE messages (id INTEGER PRIMARY KEY, conversation_id INTEGER, body TEXT);" +
    "CREATE TABLE message_hidden (message_id INTEGER);" +
    "CREATE TABLE group_rename_log (conversation_id INTEGER);" +
    "CREATE TABLE group_avatar_log (conversation_id INTEGER);" +
    "CREATE TABLE conversation_settings (conversation_id INTEGER PRIMARY KEY, send_locked INTEGER);" +
    "CREATE TABLE conversation_member_counts (conversation_id INTEGER PRIMARY KEY, n INTEGER);" +
    "CREATE TABLE points_ledger (user_id TEXT, delta INTEGER);" +
    "INSERT INTO identity_principal VALUES ('10001', 'updated name'), ('10002', 'new member');" +
    "INSERT INTO conversation_members (conversation_id, member, member_name) VALUES (138, '10001', 'old name');" +
    "INSERT INTO messages VALUES (1, 138, 'historical chat');" +
    "INSERT INTO conversation_settings VALUES (138, 1);"
  );
  sqlite.prepare("INSERT INTO conversations VALUES (138, 'group', ?)").run(invite);
  if (crowd) {
    const table = source === "snapshot" ? "crowd_airports_snapshot" : "crowd_airports";
    sqlite.prepare(`INSERT INTO ${table} (id, group_id, status) VALUES ('200', '138', ?)`).run(status);
  }
  // Use the actual production views for effective status, admin overrides, archive filtering,
  // and local/snapshot precedence. The pre-admin fixture uses the original 0129 public view.
  sqlite.exec(legacy ? LEGACY_CROWD_VIEW_SQL : CROWD_ADMIN_SQL);
  const archive = (crowdId = "200") => sqlite.prepare(
    "INSERT OR REPLACE INTO crowd_airport_admin_archive (crowd_id, archived, updated_at) VALUES (?, 1, '2027-01-02T00:00:00.000000Z')",
  ).run(crowdId);
  if (archived) archive();

  const DB = {
    sqlite,
    before: null,
    prepare(sql) {
      let bound = [];
      const execute = (mode) => {
        DB.before?.(sql, mode, bound);
        // D1 binds numbered parameters positionally; node:sqlite can treat them as named.
        // Expand each occurrence so repeated ?N references retain their original bound value.
        let values = bound;
        let sqliteSql = sql;
        if (/\?[1-9]/.test(sql)) {
          values = [];
          sqliteSql = sql.replace(/\?(\d+)/g, (_match, index) => {
            values.push(bound[Number(index) - 1]);
            return "?";
          });
        }
        const statement = sqlite.prepare(sqliteSql);
        if (mode === "first") return statement.get(...values) ?? null;
        if (mode === "all") return { success: true, results: statement.all(...values) };
        const result = statement.run(...values);
        return { success: true, meta: { changes: Number(result.changes) } };
      };
      return {
        bind(...values) { bound = values; return this; },
        async first() { return execute("first"); },
        async all() { return execute("all"); },
        async run() { return execute("run"); },
      };
    },
    async batch(statements) {
      sqlite.exec("BEGIN");
      try {
        const results = [];
        for (const statement of statements) results.push(await statement.run());
        sqlite.exec("COMMIT");
        return results;
      } catch (error) { sqlite.exec("ROLLBACK"); throw error; }
    },
  };
  return {
    DB, sqlite,
    async call(fn, payload = {}, me = "10001") {
      const response = await groupChatPayload({ fn, ...payload }, { DB }, me);
      return { status: response.status, body: await response.json() };
    },
    archive,
    manageStatus(value, crowdId = "200") {
      sqlite.prepare(`INSERT INTO crowd_airport_admin_overrides
        (crowd_id, name, url, share, summary, target, status, period, total_price, details, updated_at)
        SELECT id, name, url, share, summary, target, ?, period, total_price, details, '2027-01-02T00:00:00.000000Z'
          FROM crowd_airports_admin_visible WHERE id = ?
        ON CONFLICT(crowd_id) DO UPDATE SET status = excluded.status`).run(value, crowdId);
    },
    member(owner) { return sqlite.prepare("SELECT * FROM conversation_members WHERE conversation_id = 138 AND member = ?").get(owner); },
  };
}

describe("crowd archive and group membership", () => {
  it.each(["", "abc123"])("does not issue or return an invite for an archived crowd group (%s)", async (invite) => {
    const f = groupFixture({ archived: true, invite });
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe(invite);
  });

  it("rejects new invite members and preserves an existing member's idempotent response", async () => {
    const f = groupFixture({ archived: true });
    expect((await f.call("group_invite_join", { code: "ABC123" }, "10002")).body).toBeNull();
    expect(f.member("10002")).toBeUndefined();
    expect((await f.call("group_invite_join", { code: "abc123" })).body).toBe(138);
  });

  it("blocks direct additions and still refreshes an existing member's display name", async () => {
    const f = groupFixture({ archived: true });
    expect((await f.call("group_add_members", { conversation: 138, members: ["10001", "10002"] })).body)
      .toEqual({ conversation_id: 138, members: 1 });
    expect(f.member("10001").member_name).toBe("updated name");
    expect(f.member("10002")).toBeUndefined();
  });

  it.each([138, Number.MAX_SAFE_INTEGER])("normalizes numeric and text request IDs against archived TEXT group IDs (%s)", async (conversationId) => {
    const f = groupFixture({ archived: true });
    f.sqlite.prepare("UPDATE conversations SET id = ?").run(conversationId);
    f.sqlite.prepare("UPDATE conversation_members SET conversation_id = ?").run(conversationId);
    f.sqlite.prepare("UPDATE crowd_airports SET group_id = ?").run(String(conversationId));
    for (const requestId of [conversationId, String(conversationId)]) {
      expect((await f.call("group_invite_create", { conversation: requestId })).body).toBeNull();
      expect((await f.call("group_add_members", { conversation: requestId, members: ["10002"] })).body)
        .toEqual({ conversation_id: conversationId, members: 1 });
    }
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    expect(f.sqlite.prepare("SELECT 1 FROM conversation_members WHERE member = '10002'").get()).toBeUndefined();
  });

  it.each(["local", "snapshot"])("blocks new access to a closed %s crowd and preserves existing members", async (source) => {
    const f = groupFixture({ source, status: "closed" });
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("closed");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    f.sqlite.exec("UPDATE conversations SET invite_code = '' WHERE id = 138");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe("");
    f.sqlite.exec("UPDATE conversations SET invite_code = 'abc123' WHERE id = 138");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    expect((await f.call("group_invite_join", { code: "abc123" })).body).toBe(138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10001", "10002"] })).body)
      .toEqual({ conversation_id: 138, members: 1 });
    expect(f.member("10001").member_name).toBe("updated name");
    expect(f.member("10002")).toBeUndefined();
  });

  it.each(["local", "snapshot"])("closes and reopens group access through effective %s admin status", async (source) => {
    const f = groupFixture({ source });
    f.manageStatus("closed");
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("closed");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    expect((await f.call("group_add_members", { conversation: 138, members: ["10002"] })).body)
      .toEqual({ conversation_id: 138, members: 1 });
    expect(f.member("10002")).toBeUndefined();
    f.manageStatus("open");
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("open");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBe("abc123");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10003"] })).body)
      .toEqual({ conversation_id: 138, members: 3 });
  });

  it.each(["local", "snapshot"])("allows admin reopening to override a raw closed %s crowd", async (source) => {
    const f = groupFixture({ source, status: "closed" });
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    f.manageStatus("open");
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("open");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBe("abc123");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10003"] })).body)
      .toEqual({ conversation_id: 138, members: 3 });
  });

  it.each([
    ["open", "closed", "closed"],
    ["closed", "open", "closed"],
    ["funded", "closed", "funded"],
    ["open", "funded", "funded"],
  ])("uses effective status for local %s and snapshot %s (%s)", async (localStatus, snapshotStatus, expected) => {
    const f = groupFixture({ status: localStatus });
    f.sqlite.prepare("INSERT INTO crowd_airports_snapshot (id, group_id, status) VALUES ('200', '138', ?)").run(snapshotStatus);
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe(expected);
    const closed = expected === "closed";
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBe(closed ? null : "abc123");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(closed ? null : 138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10003"] })).body)
      .toEqual({ conversation_id: 138, members: closed ? 1 : 3 });
  });

  it.each(["local", "snapshot"])("accepts a %s group whose effective status becomes funded", async (source) => {
    const f = groupFixture({ source });
    f.sqlite.exec("INSERT INTO crowd_pledge_stats VALUES ('200', 10)");
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("funded");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
  });

  it.each(["open", "funded"])("permits a shared group with a closed project and another visible %s project", async (status) => {
    const f = groupFixture({ status: "closed" });
    f.sqlite.prepare("INSERT INTO crowd_airports_snapshot (id, group_id, status) VALUES ('201', '138', ?)").run(status);
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBe("abc123");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10003"] })).body)
      .toEqual({ conversation_id: 138, members: 3 });
  });

  it.each(["closed", "archived"])("rejects a shared group with one closed project and another %s project", async (otherState) => {
    const f = groupFixture({ status: "closed" });
    f.sqlite.prepare("INSERT INTO crowd_airports_snapshot (id, group_id, status) VALUES ('201', '138', ?)")
      .run(otherState === "closed" ? "closed" : "open");
    if (otherState === "archived") f.archive("201");
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    expect((await f.call("group_add_members", { conversation: 138, members: ["10002"] })).body)
      .toEqual({ conversation_id: 138, members: 1 });
    expect(f.member("10002")).toBeUndefined();
  });

  it.each(["local", "snapshot"].flatMap((source) =>
    ["group_invite_create", "group_invite_join", "group_add_members"].map((fn) => [source, fn]),
  ))("blocks a %s closure immediately before the %s mutation", async (source, fn) => {
    const f = groupFixture({ source, invite: fn === "group_invite_create" ? "" : "abc123" });
    const mutation = fn === "group_invite_create" ? "UPDATE conversations SET invite_code" : "INSERT INTO conversation_members";
    let injected = false;
    f.DB.before = (sql, mode) => {
      if (mode !== "run" || !sql.includes(mutation)) return;
      f.DB.before = null;
      injected = true;
      f.manageStatus("closed");
    };
    const payload = fn === "group_invite_join" ? { code: "abc123" } : { conversation: 138, members: ["10002"] };
    const response = await f.call(fn, payload, fn === "group_invite_join" ? "10002" : "10001");
    expect(injected).toBe(true);
    expect(f.sqlite.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("closed");
    expect(f.member("10002")).toBeUndefined();
    expect(response.body).toEqual(fn === "group_add_members" ? { conversation_id: 138, members: 1 } : null);
    if (fn === "group_invite_create") {
      expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe("");
    }
  });

  it.each(["group_invite_join", "group_add_members"])("blocks an archive immediately before the %s insertion", async (fn) => {
    const f = groupFixture();
    f.DB.before = (sql) => {
      if (sql.includes("INSERT INTO conversation_members")) {
        f.DB.before = null;
        f.archive();
      }
    };
    const response = fn === "group_invite_join"
      ? await f.call(fn, { code: "abc123" }, "10002")
      : await f.call(fn, { conversation: 138, members: ["10002"] });
    expect(f.member("10002")).toBeUndefined();
    expect(response.body).toEqual(fn === "group_invite_join" ? null : { conversation_id: 138, members: 1 });
  });

  it("does not create an invite when archived immediately before the update", async () => {
    const f = groupFixture({ invite: "" });
    f.DB.before = (sql) => {
      if (sql.includes("UPDATE conversations SET invite_code")) {
        f.DB.before = null;
        f.archive();
      }
    };
    expect((await f.call("group_invite_create", { conversation: 138 })).body).toBeNull();
    expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe("");
  });

  it("permits a shared group while another crowd project remains active", async () => {
    const f = groupFixture({ archived: true });
    f.sqlite.exec("INSERT INTO crowd_airports_snapshot (id, group_id) VALUES ('201', '138')");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
    expect(f.member("10002")).toBeDefined();
  });

  it("uses the snapshot group when a local crowd row has no group yet", async () => {
    const f = groupFixture({ archived: true });
    f.sqlite.exec("UPDATE crowd_airports SET group_id = NULL; INSERT INTO crowd_airports_snapshot (id, group_id) VALUES ('200', '138')");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBeNull();
    expect(f.member("10002")).toBeUndefined();
  });

  it("ignores a stale snapshot group when a local project moved to another group", async () => {
    const f = groupFixture({ archived: true });
    f.sqlite.exec("UPDATE crowd_airports SET group_id = '999'; INSERT INTO crowd_airports_snapshot (id, group_id) VALUES ('200', '138')");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(138);
  });

  it.each([{ legacy: true }, { crowd: false }])("keeps pre-migration and ordinary groups functional (%j)", async (options) => {
    const f = groupFixture({ ...options, invite: "" });
    const code = (await f.call("group_invite_create", { conversation: 138 })).body;
    expect(code).toMatch(/^[a-f0-9]{12}$/);
    expect((await f.call("group_invite_join", { code }, "10002")).body).toBe(138);
    expect((await f.call("group_add_members", { conversation: 138, members: ["10003"] })).body)
      .toEqual({ conversation_id: 138, members: 3 });
  });

  it.each(["group_invite_create", "group_invite_join", "group_add_members"])("does not retry %s without its guard if the view is unavailable", async (fn) => {
    const f = groupFixture({ invite: fn === "group_invite_create" ? "" : "abc123" });
    f.sqlite.exec("DROP VIEW crowd_airports_visible");
    const payload = fn === "group_invite_join" ? { code: "abc123" } : { conversation: 138, members: ["10002"] };
    await expect(f.call(fn, payload, fn === "group_invite_join" ? "10002" : "10001")).rejects.toThrow("crowd_airports_visible");
    expect(f.member("10002")).toBeUndefined();
    if (fn === "group_invite_create") {
      expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe("");
    }
  });

  it("preserves archived crowd history and settings after the last member leaves", async () => {
    const f = groupFixture({ archived: true });
    expect((await f.call("conversation_leave", { conversation: 138 })).body).toBe(true);
    expect(f.member("10001")).toBeUndefined();
    expect(f.sqlite.prepare("SELECT id FROM conversations WHERE id = 138").get()).toBeDefined();
    expect(f.sqlite.prepare("SELECT body FROM messages WHERE conversation_id = 138").get().body).toBe("historical chat");
    expect(f.sqlite.prepare("SELECT send_locked FROM conversation_settings WHERE conversation_id = 138").get().send_locked).toBe(1);
  });

  it("does not retry an invite update after an unexpected database error", async () => {
    const f = groupFixture({ invite: "" });
    let attempts = 0;
    f.DB.before = (sql) => {
      if (sql.includes("UPDATE conversations SET invite_code")) {
        attempts += 1;
        throw new Error("D1 storage unavailable");
      }
    };
    await expect(f.call("group_invite_create", { conversation: 138 })).rejects.toThrow("D1 storage unavailable");
    expect(attempts).toBe(1);
    expect(f.sqlite.prepare("SELECT invite_code FROM conversations WHERE id = 138").get().invite_code).toBe("");
  });

  it("still removes an ordinary empty group and its history", async () => {
    const f = groupFixture({ crowd: false });
    expect((await f.call("conversation_leave", { conversation: 138 })).body).toBe(true);
    expect(f.sqlite.prepare("SELECT id FROM conversations WHERE id = 138").get()).toBeUndefined();
    expect(f.sqlite.prepare("SELECT id FROM messages WHERE conversation_id = 138").get()).toBeUndefined();
  });

  it("keeps official groups' points gate", async () => {
    const f = groupFixture({ crowd: false });
    f.sqlite.exec("UPDATE conversations SET id = 12; UPDATE conversation_members SET conversation_id = 12");
    const response = await f.call("group_invite_join", { code: "abc123" }, "10002");
    expect(response).toMatchObject({ status: 403, body: { error: "points_required" } });
    f.sqlite.exec("INSERT INTO points_ledger VALUES ('10002', 30)");
    expect((await f.call("group_invite_join", { code: "abc123" }, "10002")).body).toBe(12);
  });
});
