// `/api/v1/package-scores` 的读口测试：形状必须与 Supabase `package_scores()` 一致，
// 空数组也是成功（200 []），清单不 ready 或 D1 出错时 503 让客户端回退 Supabase。
import { describe, expect, it } from "vitest";
import worker from "./index.js";
import { readPackageScores } from "./snapshot-read.js";

function fakeD1({ manifest = null, rows = [], fail = false } = {}) {
  return {
    prepare(sql) {
      return {
        bind() {
          return this;
        },
        async first() {
          if (fail) throw new Error("d1 down");
          if (sql.includes("FROM snapshot_metadata")) return manifest;
          if (sql.includes("count(*)")) return { n: rows.length };
          return null;
        },
        async all() {
          if (fail) throw new Error("d1 down");
          if (!sql.includes("FROM package_scores_snapshot")) throw new Error(`unexpected sql: ${sql}`);
          return { results: rows };
        },
      };
    },
  };
}

const manifest = { generation: "g1", row_count: 1, loaded_at: "2026-12-16T00:00:00.000000Z" };

describe("readPackageScores", () => {
  it("returns flat rows with the RPC shape and SQLite booleans restored", async () => {
    const db = fakeD1({
      manifest,
      rows: [{ pkg: "a.b", uninstalls: 40, small_batch: 1, verdict: "safe", updated_at: "x", main_rom: "coloros" }],
    });
    const response = await worker.fetch(new Request("https://edge.test/api/v1/package-scores"), { DB: db });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([
      { pkg: "a.b", uninstalls: 40, small_batch: true, verdict: "safe", updated_at: "x", main_rom: "coloros" },
    ]);
  });

  it("treats an empty projection as a successful empty array", async () => {
    const db = fakeD1({ manifest: { ...manifest, row_count: 0 }, rows: [] });
    const response = await worker.fetch(new Request("https://edge.test/api/v1/package-scores"), { DB: db });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([]);
  });

  it("HEAD answers 200 with no body and never queries the table", async () => {
    const db = fakeD1({
      manifest,
      rows: [{ pkg: "a.b", uninstalls: 1, small_batch: 0, verdict: "safe", updated_at: "x", main_rom: null }],
    });
    const response = await readPackageScores(new Request("https://edge.test/api/v1/package-scores", { method: "HEAD" }), { DB: db });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("");
  });

  it("fails closed with 503 when the manifest is missing, D1 throws, or D1 is absent", async () => {
    expect((await readPackageScores(new Request("https://edge.test/api/v1/package-scores"), { DB: fakeD1({ manifest: null }) })).status).toBe(503);
    expect((await readPackageScores(new Request("https://edge.test/api/v1/package-scores"), { DB: fakeD1({ manifest, fail: true }) })).status).toBe(503);
    expect((await readPackageScores(new Request("https://edge.test/api/v1/package-scores"), {})).status).toBe(503);
  });

  it("rejects non-GET/HEAD methods", async () => {
    const response = await readPackageScores(new Request("https://edge.test/api/v1/package-scores", { method: "POST" }), { DB: fakeD1({ manifest }) });
    expect(response.status).toBe(405);
  });
});
