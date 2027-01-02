import { describe, expect, it } from "vitest";
import { readAiDeletionContext } from "./ai-deletion-context.js";

const SECRET = "s".repeat(40);
const url = "https://worker.test/internal/v1/ai-deletion-context";

function request(body, token = SECRET) {
  return new Request(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-AI-Context-Token": token },
    body: JSON.stringify(body),
  });
}

function db(rows, expectedOwners = ["10", "20"]) {
  return {
    prepare(sql) {
      expect(sql).toContain("FROM deletion_records");
      return {
        bind(...owners) {
          expect(owners).toEqual(expectedOwners);
          return { all: async () => ({ results: rows }) };
        },
      };
    },
  };
}

describe("AI deletion context", () => {
  it("requires the dedicated service token", async () => {
    const response = await readAiDeletionContext(request({ requester: "10", sharedOwners: [] }, "bad"), {
      AI_CONTEXT_TOKEN: SECRET,
    });
    expect(response.status).toBe(401);
  });

  it("returns requester and explicitly shared private rows", async () => {
    const response = await readAiDeletionContext(request({ requester: "10", sharedOwners: ["20", "20"] }), {
      AI_CONTEXT_TOKEN: SECRET,
      DB: db([
        { owner: "10", uninstall_json: '["pkg.self"]', frozen_json: "[]", is_public: 0 },
        { owner: "20", uninstall_json: "[]", frozen_json: '["pkg.private"]', is_public: 0 },
      ]),
    });
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.records).toHaveLength(2);
    expect(body.records[0].owner).toBe("10");
    expect(body.records[0].uninstall).toEqual(["pkg.self"]);
    expect(body.records[1].owner).toBe("20");
    expect(body.records[1].frozen).toEqual(["pkg.private"]);
  });

  it("returns service-authorized shared records, bounds owner count, and fails malformed D1 data", async () => {
    const response = await readAiDeletionContext(request({ requester: "10", sharedOwners: ["20"] }), {
      AI_CONTEXT_TOKEN: SECRET,
      DB: db([
        { owner: "10", uninstall_json: "[]", frozen_json: "[]", is_public: 0 },
        { owner: "20", uninstall_json: "[]", frozen_json: '["pkg.public"]', is_public: 1 },
      ]),
    });
    expect((await response.json()).records.map((row) => row.owner)).toEqual(["10", "20"]);

    const excessive = await readAiDeletionContext(
      request({ requester: "10", sharedOwners: Array(9).fill("20") }),
      { AI_CONTEXT_TOKEN: SECRET, DB: db([], ["10"]) },
    );
    expect(excessive.status).toBe(400);

    const corrupt = await readAiDeletionContext(request({ requester: "10", sharedOwners: ["20"] }), {
      AI_CONTEXT_TOKEN: SECRET,
      DB: db([{ owner: "10", uninstall_json: "{bad", frozen_json: "[]", is_public: 0 }]),
    });
    expect(corrupt.status).toBe(503);
    expect(await corrupt.json()).toEqual({ error: "read_failed" });
  });
});
