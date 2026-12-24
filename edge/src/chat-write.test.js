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
