import { describe, expect, it } from "vitest";
import { isChatWriteFunction, writeChatPayload } from "./chat-write.js";

function fakeDb(changes) {
  const calls = [];
  return {
    calls,
    prepare(sql) {
      return {
        bind(...values) {
          calls.push({ sql, args: values });
          return this;
        },
        async run() {
          return { success: true, meta: { changes } };
        },
        async first() {
          return null;
        },
        async all() {
          return { results: [] };
        },
      };
    },
  };
}

describe("chat write: conversations_mark_all_read", () => {
  it("is routed as a chat write function", () => {
    expect(isChatWriteFunction("conversations_mark_all_read")).toBe(true);
  });

  it("updates only the caller's member rows and returns the changed count", async () => {
    const db = fakeDb(4);
    const response = await writeChatPayload(
      { fn: "conversations_mark_all_read", owner: "10001" },
      { DB: db },
      "10001",
      "小明",
    );
    expect(response.status).toBe(200);
    expect(await response.json()).toBe(4);
    expect(db.calls).toHaveLength(1);
    expect(db.calls[0].sql).toContain("UPDATE conversation_members SET last_read_at");
    expect(db.calls[0].args[1]).toBe("10001");
  });
});

describe("chat write: message_send_share", () => {
  function shareDb() {
    const calls = [];
    return {
      calls,
      prepare(sql) {
        return {
          bind(...values) {
            calls.push({ sql, args: values });
            return this;
          },
          async run() {
            return { success: true, meta: { changes: 1 } };
          },
          async first() {
            if (sql.includes("FROM conversation_members")) return { last_read_at: null };
            if (sql.includes("RETURNING next_message")) return { id: 500 };
            return null;
          },
          async all() {
            return { results: [] };
          },
        };
      },
      async batch(statements) {
        return statements.map(() => ({ success: true, meta: { changes: 1 } }));
      },
    };
  }

  it("accepts a post card and stores kind=share with a JSON body", async () => {
    const db = shareDb();
    const response = await writeChatPayload(
      {
        fn: "message_send_share",
        owner: "10001",
        conversation: 9,
        kind: "post",
        target: "42",
        title: "帖子标题",
        note: "帖子摘要",
      },
      { DB: db },
      "10001",
      "小明",
    );
    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({ id: 500 });
    const insert = db.calls.find((call) => call.sql.includes("INSERT INTO messages"));
    expect(insert).toBeTruthy();
    expect(insert.sql).toContain("'share'");
    const body = JSON.parse(insert.args[4]);
    expect(body).toMatchObject({ k: "post", t: "42", n: "帖子标题", d: "帖子摘要" });
  });

  it("rejects an unknown share kind", async () => {
    const db = shareDb();
    const response = await writeChatPayload(
      { fn: "message_send_share", owner: "10001", conversation: 9, kind: "bogus", target: "42" },
      { DB: db },
      "10001",
      "小明",
    );
    expect(response.status).toBe(200);
    expect(await response.json()).toBe(null);
  });
});
