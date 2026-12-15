import { describe, expect, it } from "vitest";
import worker from "./index.js";

const rowsByTable = {
  plans_snapshot: [
    { id: "10", source_id_order: "10".padStart(128, "0"), title: "ten", note: "", brand: "X", model: "M", codename: "c", rom: "hyperos", rom_version: 4, rom_build: "b", sdk: 37, market_name: "", packages_json: '["pkg.a"]', owner: "10003", owner_name: "", created_at: "2026-12-15T00:00:00.000000Z", rebooted_at: "2026-12-15T00:00:00.000000Z", is_test: 0, votes: 3, comments: 1, snapshot_generation: "g1" },
    { id: "9", source_id_order: "9".padStart(128, "0"), title: "nine", note: "", brand: "X", model: "M", codename: "c", rom: "hyperos", rom_version: 4, rom_build: "b", sdk: 37, market_name: "", packages_json: '["pkg.a"]', owner: "10004", owner_name: "", created_at: "2026-12-14T00:00:00.000000Z", rebooted_at: "2026-12-14T00:00:00.000000Z", is_test: 0, votes: 2, comments: 0, snapshot_generation: "g1" },
    { id: "8", source_id_order: "8".padStart(128, "0"), title: "eight", note: "", brand: "Y", model: "N", codename: "d", rom: "oneui", rom_version: 9, rom_build: "c", sdk: 35, market_name: "", packages_json: '["pkg.b"]', owner: "10005", owner_name: "", created_at: "2026-12-13T00:00:00.000000Z", rebooted_at: "2026-12-13T00:00:00.000000Z", is_test: 0, votes: 0, comments: 0, snapshot_generation: "g1" },
  ],
  recommendations_snapshot: [
    { id: "58", source_id_order: "58".padStart(128, "0"), name: "rec58", url: "https://example.test/58", category: "tools", summary: "", license: "MIT", author: "A", author_id: "10003", icon: "", applied: 1, created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", agrees: 1, disagrees: 0, snapshot_generation: "g1" },
    { id: "57", source_id_order: "57".padStart(128, "0"), name: "rec57", url: "https://example.test/57", category: "video", summary: "", license: "MIT", author: "B", author_id: "10004", icon: "", applied: 1, created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", agrees: 2, disagrees: 0, snapshot_generation: "g1" },
    { id: "56", source_id_order: "56".padStart(128, "0"), name: "rec56", url: "https://example.test/56", category: "tools", summary: "", license: "MIT", author: "C", author_id: "10005", icon: "", applied: 0, created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", agrees: 0, disagrees: 0, snapshot_generation: "g1" },
  ],
  airport_entries_snapshot: [
    { id: "72", source_id_order: "72".padStart(128, "0"), name: "airport72", url: "https://airport.test/72", summary: "", kind: "airport", author: "A", author_id: "10003", created_at: "2026-12-15T00:00:00.000000Z", approved: 1, agrees: 1, disagrees: 0, stars: 4, rating_count: 1, detail_json: '{"traffic":"100G"}', snapshot_generation: "g1" },
    { id: "71", source_id_order: "71".padStart(128, "0"), name: "airport71", url: "https://airport.test/71", summary: "", kind: "airport", author: "B", author_id: "10004", created_at: "2026-12-14T00:00:00.000000Z", approved: 1, agrees: 2, disagrees: 0, stars: 5, rating_count: 2, detail_json: '{"traffic":"200G"}', snapshot_generation: "g1" },
    { id: "70", source_id_order: "70".padStart(128, "0"), name: "airport70", url: "https://airport.test/70", summary: "", kind: "airport", author: "C", author_id: "10005", created_at: "2026-12-13T00:00:00.000000Z", approved: 0, agrees: 0, disagrees: 0, stars: 0, rating_count: 0, detail_json: '{"traffic":""}', snapshot_generation: "g1" },
  ],
  crowd_airports_snapshot: [
    { id: "1", source_id_order: "1".padStart(128, "0"), name: "crowd1", url: "", summary: "", share: "", author: "A", author_id: "10003", target: 2, status: "active", created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", period: "month", total_price: 30, details: "", group_id: null, joined: 1, snapshot_generation: "g1" },
    { id: "2", source_id_order: "2".padStart(128, "0"), name: "crowd2", url: "", summary: "", share: "", author: "B", author_id: "10004", target: 3, status: "active", created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", period: "month", total_price: 40, details: "", group_id: null, joined: 2, snapshot_generation: "g1" },
    { id: "3", source_id_order: "3".padStart(128, "0"), name: "crowd3", url: "", summary: "", share: "", author: "C", author_id: "10005", target: 5, status: "funded", created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", period: "month", total_price: 50, details: "", group_id: null, joined: 5, snapshot_generation: "g1" },
  ],
};

class FakeD1 {
  constructor({ rows = rowsByTable, rowCountMismatch = false, emptyTables = [] } = {}) { this.rows = rows; this.rowCountMismatch = rowCountMismatch; this.emptyTables = new Set(emptyTables); this.calls = []; }
  tableForDomain(domain) {
    return ({ plans: "plans_snapshot", recommendations: "recommendations_snapshot", airport_entries: "airport_entries_snapshot", crowd_airports: "crowd_airports_snapshot" })[domain];
  }
  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("snapshot_metadata")) {
          const table = db.tableForDomain(args[0]);
          const count = db.emptyTables.has(table) ? 0 : (db.rows[table]?.length ?? 0);
          return { generation: "g1", row_count: db.rowCountMismatch ? count + 1 : count, loaded_at: "2026-12-15T08:00:00.000000Z" };
        }
        if (sql.includes("count(*) AS n")) {
          const table = ["plans_snapshot", "recommendations_snapshot", "airport_entries_snapshot", "crowd_airports_snapshot"].find((name) => sql.includes(name));
          const count = db.emptyTables.has(table) ? 0 : (db.rows[table]?.length ?? 0);
          return { n: db.rowCountMismatch ? count - 1 : count };
        }
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        const table = ["plans_snapshot", "recommendations_snapshot", "airport_entries_snapshot", "crowd_airports_snapshot"].find((name) => sql.includes(name));
        let rows = db.emptyTables.has(table) ? [] : [...(db.rows[table] ?? [])];
        let argIndex = 0;
        // Take the bound value once per filter, never inside the predicate: reading args[argIndex++]
        // in the callback advances the cursor for every candidate row, so a multi-row table would
        // compare row 2 against the LIMIT bind and silently filter everything out.
        const takeArg = () => args[argIndex++];
        for (const field of ["category", "brand", "model", "rom"]) {
          if (sql.includes(`${field} = ?`)) {
            const wanted = takeArg();
            rows = rows.filter((row) => row[field] === wanted);
          }
        }
        if (sql.includes("rom_version = ?")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.rom_version === wanted);
        }
        if (sql.includes("instr(packages_json, ?)")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.packages_json.includes(wanted));
        }
        if (sql.includes("source_id_order < ?")) {
          const before = takeArg();
          rows = rows.filter((row) => row.source_id_order < before);
        }
        const limit = args[argIndex];
        rows.sort((a, b) => b.source_id_order.localeCompare(a.source_id_order));
        return { results: rows.slice(0, limit) };
      },
    };
  }
}

function request(path, method = "GET", db = new FakeD1()) {
  return worker.fetch(new Request(`https://edge.test${path}`, { method }), { DB: db });
}

describe("public snapshot read routes", () => {
  it.each([
    ["plans", "/api/v1/plans", { id: "10", packages: ["pkg.a"], votes: 3, comments: 1 }],
    ["recommendations", "/api/v1/recommendations", { id: "58", name: "rec58", agrees: 1, disagrees: 0 }],
    ["airport entries", "/api/v1/airport-entries", { id: "72", name: "airport72", detail: { traffic: "100G" }, approved: true }],
    ["crowd airports", "/api/v1/crowd-airports", { id: "3", name: "crowd3", target: 5 }],
  ])("serves a D1-bound %s projection", async (_label, path, expected) => {
    const db = new FakeD1();
    const response = await request(`${path}?limit=2`, "GET", db);
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toContain("max-age=60");
    const body = await response.json();
    expect(body.items[0]).toMatchObject(expected);
    expect(body.nextBefore).toBeTruthy();
    expect(db.calls.some((call) => call.sql.includes("snapshot_metadata") && call.args.length === 1)).toBe(true);
    expect(db.calls.some((call) => call.sql.includes("LIMIT ?"))).toBe(true);
    expect(JSON.stringify(body)).not.toMatch(/token|device_key|voter/i);
    // The age of this copy travels in headers, so the client can refuse a stale projection.
    expect(response.headers.get("X-Snapshot-Generated-At")).toBe("2026-12-15T08:00:00.000000Z");
    const age = Number(response.headers.get("X-Snapshot-Age-Seconds"));
    expect(Number.isInteger(age)).toBe(true);
    expect(age).toBeGreaterThanOrEqual(0);
    expect(body).not.toHaveProperty("generatedAt");
  });

  it.each([
    ["plans", "/api/v1/plans", ["10", "9", "8"]],
    ["recommendations", "/api/v1/recommendations", ["58", "57", "56"]],
    ["airport entries", "/api/v1/airport-entries", ["72", "71", "70"]],
    ["crowd airports", "/api/v1/crowd-airports", ["3", "2", "1"]],
  ])("paginates every %s row exactly once", async (_label, path, expectedIds) => {
    const db = new FakeD1();
    let cursor = null;
    const seen = [];
    for (let page = 0; page < 10; page += 1) {
      const suffix = cursor ? `&before=${encodeURIComponent(cursor)}` : "";
      const body = await (await request(`${path}?limit=2${suffix}`, "GET", db)).json();
      seen.push(...body.items.map((item) => item.id));
      cursor = body.nextBefore;
      if (cursor === null) break;
    }
    expect(seen).toEqual(expectedIds);
  });

  it("allows an exact empty snapshot and fails closed on missing/mismatched metadata", async () => {
    const emptyRows = { ...rowsByTable, plans_snapshot: [] };
    const empty = await request("/api/v1/plans", "GET", new FakeD1({ rows: emptyRows }));
    expect(empty.status).toBe(200);
    expect(await empty.json()).toEqual({ items: [], nextBefore: null });

    const mismatch = await request("/api/v1/plans", "GET", new FakeD1({ rowCountMismatch: true }));
    expect(mismatch.status).toBe(503);
    expect(await mismatch.json()).toEqual({ error: "not_ready" });

    const missingManifest = new FakeD1();
    const originalPrepare = missingManifest.prepare.bind(missingManifest);
    missingManifest.prepare = (sql) => {
      const statement = originalPrepare(sql);
      if (!sql.includes("snapshot_metadata")) return statement;
      return { ...statement, async first() { return null; } };
    };
    expect((await request("/api/v1/plans", "GET", missingManifest)).status).toBe(503);
  });


  it.each([
    ["plans", "/api/v1/plans"],
    ["recommendations", "/api/v1/recommendations"],
    ["airport entries", "/api/v1/airport-entries"],
    ["crowd airports", "/api/v1/crowd-airports"],
  ])("returns an empty legal %s snapshot as an empty list", async (_name, path) => {
    const tableByPath = { "/api/v1/plans": "plans_snapshot", "/api/v1/recommendations": "recommendations_snapshot", "/api/v1/airport-entries": "airport_entries_snapshot", "/api/v1/crowd-airports": "crowd_airports_snapshot" };
    const rows = { ...rowsByTable, [tableByPath[path]]: [] };
    const response = await request(path, "GET", new FakeD1({ rows }));
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ items: [], nextBefore: null });
  });

  it("applies category/model/ROM/package filters in D1 bind order", async () => {
    const db = new FakeD1();
    const rec = await (await request("/api/v1/recommendations?category=video", "GET", db)).json();
    expect(rec.items).toHaveLength(1);
    expect(rec.items.every((row) => row.category === "video")).toBe(true);
    const plans = await (await request("/api/v1/plans?brand=X&model=M&rom=hyperos&romVersion=4&package=pkg.a", "GET", db)).json();
    expect(plans.items).toHaveLength(2);
    expect(plans.items.every((row) => row.model === "M" && row.brand === "X")).toBe(true);
  });

  it("rejects unknown fields/keys, invalid cursors and oversized pages", async () => {
    expect((await request("/api/v1/plans?token=secret")).status).toBe(400);
    expect((await request("/api/v1/recommendations?limit=101")).status).toBe(400);
    expect((await request("/api/v1/plans?before=bad")).status).toBe(400);
  });

  it("fails closed when manifest count does not match the table", async () => {
    const response = await request("/api/v1/plans", "GET", new FakeD1({ rowCountMismatch: true }));
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "not_ready" });
  });

  it("rejects writes", async () => {
    for (const path of ["/api/v1/plans", "/api/v1/recommendations", "/api/v1/airport-entries", "/api/v1/crowd-airports"]) {
      expect((await request(path, "POST")).status).toBe(405);
    }
  });
});
