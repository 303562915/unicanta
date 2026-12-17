import { describe, expect, it, vi } from "vitest";
import worker from "./index.js";
import { readHyperosCatalog, refreshHyperosCatalog } from "./hyperos-catalog.js";

function fakeD1() {
  const statements = [];
  const rows = { releases: [], devices: [], releaseDevices: [], meta: null };
  return {
    rows, statements,
    prepare(sql) {
      let params = [];
      return {
        sql,
        bind(...values) { params = values; return this; },
        async first() { return sql.includes("hyperos_catalog_metadata") ? rows.meta : null; },
        async all() {
          if (sql.includes("FROM hyperos_releases")) return { results: rows.releases };
          if (sql.includes("FROM hyperos_devices")) return { results: rows.devices };
          if (sql.includes("FROM hyperos_release_devices")) return { results: rows.releaseDevices };
          return { results: [] };
        },
        _exec() {
          statements.push(sql);
          if (sql.startsWith("DELETE FROM hyperos_releases")) rows.releases = [];
          if (sql.startsWith("DELETE FROM hyperos_devices")) rows.devices = [];
          if (sql.startsWith("DELETE FROM hyperos_release_devices")) rows.releaseDevices = [];
          if (sql.startsWith("INSERT INTO hyperos_releases")) rows.releases.push({ id: params[0], releaseType: params[1], week: params[2], title: params[3], updateVersion: params[4], releaseDate: params[5], region: params[6], branchName: params[7], android: params[8], recovery: params[9], fastboot: params[10], sourceUrl: params[11] });
          if (sql.startsWith("INSERT INTO hyperos_release_devices")) rows.releaseDevices.push({ release_id: params[0], codename: params[1], deviceName: params[2], android: params[3], recovery: params[4], fastboot: params[5] });
          if (sql.startsWith("INSERT INTO hyperos_devices")) {
            const row = { codename: params[0], deviceName: params[1], brand: params[2], series: params[3], supports: params[4], android: params[5], regions: params[6], sourceUrl: params[7] };
            const existingIndex = rows.devices.findIndex((device) => device.codename === row.codename);
            if (existingIndex < 0) rows.devices.push(row);
            else rows.devices[existingIndex] = row;
          }
          if (sql.includes("INSERT INTO hyperos_catalog_metadata")) rows.meta = { loaded_at: params[0], release_count: 2, device_count: 1, last_error: sql.includes("last_error=excluded.last_error") ? String(params[3] || "") : "" };
        },
      };
    },
    async batch(items) {
      if (items.length > 100) throw new Error("D1 batch limit exceeded");
      statements.push(...items.map((item) => item.sql));
      for (const item of items) item._exec();
      return [];
    },
  };
}

const deviceIndex = [
  { device: "cupid", codename: "cupid", name: { zh: "小米 12", en: "Xiaomi 12" }, brand: ["Xiaomi"], series: [{ brand: "xiaomi", zh: "小米系列", en: "Xiaomi Series" }], supports: ["HyperOS 3"], android: ["16"], regions: ["cn", "global"] },
  { device: "warsaw", codename: "warsaw", name: { zh: "REDMI K90 至尊版", en: "REDMI K90 Ultra" }, brand: ["REDMI"] },
  { device: "warsaw_k100", codename: "warsaw", name: { zh: "REDMI K100", en: "REDMI K100" }, brand: ["REDMI"] },
];
const devIndex = { latest: 700, weeks: [{ week: 700, region: "cn", title: { zh: "公告" }, versions: "OS4.0.1.DEV", release: "2026-12-17", devices: ["cupid"] }] };
const releaseDetail = { week: 700, region: "cn", title: { zh: "澎湃 OS Beta 公告" }, versions: "OS4.0.1.DEV", release: "2026-12-17", description: [{ zh: "更新说明" }], roms: [{ device: "cupid", name: { zh: "小米 12" }, version: "OS4.0.1.DEV", android: "16", recovery: "recovery.zip", fastboot: "" }] };
const romIndex = [{ os: "OS4", count: 1, deviceCount: 1 }];
const romRows = [{ os: "OS4", device: "cupid", name: { zh: "小米 12" }, version: "OS4.0.1.0.XMCCNXM", release: "2026-12-17", region: "cn", branchName: { zh: "中国大陆正式版" }, android: "16", recovery: "cupid.zip", fastboot: "" }];
const releaseIndex = { totalRoms: 1, years: [], maxDate: "2026-12-17" };
function fixtureFetch() {
  return vi.fn(async (url) => {
    const value = String(url);
    if (value === "https://api.miuier.com/api/v3/index.json") return Response.json(deviceIndex);
    if (value === "https://api.miuier.com/api/v3/dev/index.json") return Response.json(devIndex);
    if (value === "https://api.miuier.com/api/v3/roms/index.json") return Response.json(romIndex);
    if (value === "https://api.miuier.com/api/v3/releases/index.json") return Response.json(releaseIndex);
    if (value === "https://api.miuier.com/api/v3/roms/OS4.json") return Response.json(romRows);
    if (value === "https://api.miuier.com/api/v3/dev/cn/700.json") return Response.json(releaseDetail);
    return new Response("not found", { status: 404 });
  });
}

describe("HyperOS D1 catalog", () => {
  it("reads Hub device and stable/dev release JSON and populates D1", async () => {
    const DB = fakeD1();
    const result = await refreshHyperosCatalog({ DB }, { fetchImpl: fixtureFetch() });
    expect(result).toMatchObject({ ok: true, deviceCount: 2, releaseCount: 2 });
    expect(DB.rows.releases.find((row) => row.releaseType === "dev")).toMatchObject({ updateVersion: "OS4.0.1.DEV", week: "700", id: "dev:cn:700" });
    expect(DB.statements.filter((sql) => sql.startsWith("INSERT INTO hyperos_releases")).length).toBe(4);
    expect(DB.rows.releases.find((row) => row.releaseType === "stable")).toMatchObject({ updateVersion: "OS4.0.1.0.XMCCNXM", android: "16", recovery: "cupid.zip" });
    expect(DB.rows.releaseDevices.some((row) => row.codename === "cupid" && row.android === "16" && row.recovery === "recovery.zip")).toBe(true);
    expect(DB.rows.devices.find((row) => row.codename === "cupid")).toMatchObject({ brand: "Xiaomi", series: '["小米系列","Xiaomi Series","xiaomi"]', supports: '["HyperOS 3"]', android: '["16"]', regions: '["cn","global"]' });
     const deviceResponse = await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog?type=devices"), { DB });
     expect((await deviceResponse.json()).items.find((row) => row.codename === "cupid")).toMatchObject({ series: ["小米系列", "Xiaomi Series", "xiaomi"], supports: ["HyperOS 3"], android: ["16"], regions: ["cn", "global"] });
    expect(DB.rows.devices.find((row) => row.codename === "warsaw")).toMatchObject({ deviceName: "REDMI K100" });
    expect(DB.statements.filter((sql) => sql.startsWith("INSERT INTO hyperos_releases")).length).toBeGreaterThan(0);
    const repeated = await refreshHyperosCatalog({ DB }, { fetchImpl: vi.fn() });
    expect(repeated).toMatchObject({ ok: true, skipped: true, reason: "interval_guard" });
  });

  it("preserves catalog rows and records a retryable error when an upstream source fails", async () => {
    const DB = fakeD1();
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 2, device_count: 1, last_error: "" };
    DB.rows.releases.push({ id: "kept" });
    DB.rows.devices.push({ codename: "kept-device", deviceName: "Kept device", brand: "Xiaomi", sourceUrl: "https://example.test" });
    const result = await refreshHyperosCatalog({ DB }, { fetchImpl: async () => new Response("", { status: 503 }) });
    expect(result).toMatchObject({ ok: false, error: "source_http_503" });
    expect(DB.rows.releases).toEqual([{ id: "kept" }]);
    expect(DB.rows.meta.last_error).toBe("failed: source_http_503");
    expect((await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog"), { DB })).status).toBe(200);
  });

  it("serves D1 data with filtering and rejects unknown query keys", async () => {
    const DB = fakeD1();
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 1, device_count: 1, last_error: "" };
    DB.rows.releases.push({ id: "fixture", releaseType: "stable", title: "Fixture", updateVersion: "OS4", releaseDate: "2026-12-16", region: "cn", branchName: "", android: "", recovery: "", fastboot: "", sourceUrl: "https://example.test" });
    DB.rows.devices.push({ codename: "cupid", deviceName: "小米 12", brand: "Xiaomi", series: '["Xiaomi 12"]', supports: '["HyperOS 3"]', android: '["16"]', regions: '["cn","global"]', sourceUrl: "https://example.test" });
    const response = await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog?type=devices&q=cupid"), { DB });
    expect(response.status).toBe(200);
    expect((await response.json()).items).toHaveLength(1);
    expect((await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog?brand=mi"), { DB })).status).toBe(400);
  });

  it("routes the public GET endpoint through the Worker", async () => {
    const DB = fakeD1();
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 1, device_count: 1, last_error: "" };
    DB.rows.releases.push({ id: "fixture", releaseType: "stable", title: "Fixture", updateVersion: "OS4", releaseDate: "2026-12-16", region: "cn", branchName: "", android: "", recovery: "", fastboot: "", sourceUrl: "https://example.test" });
    DB.rows.devices.push({ codename: "cupid", deviceName: "小米 12", brand: "Xiaomi", series: '["Xiaomi 12"]', supports: '["HyperOS 3"]', android: '["16"]', regions: '["cn","global"]', sourceUrl: "https://example.test" });
    const response = await worker.fetch(new Request("https://edge.test/api/v1/hyperos-catalog?type=devices"), { DB });
    expect(response.status).toBe(200);
    expect((await response.json()).items).toHaveLength(1);
  });
});
