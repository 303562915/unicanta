import { describe, expect, it, vi } from "vitest";
import worker from "./index.js";
import { readHyperosCatalog, refreshHyperosCatalog } from "./hyperos-catalog.js";

function fakeD1() {
  const statements = [];
  const rows = { releases: [], devices: [], releaseDevices: [], meta: null };
  let failNextBatch = false;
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
          if (sql.includes("INSERT INTO hyperos_releases")) rows.releases.push(...JSON.parse(params[0]).map((row) => ({
            id: row.id, releaseType: row.release_type, week: row.week, title: row.title, updateVersion: row.update_version,
            releaseDate: row.release_date, region: row.region, branchName: row.branch_name, android: row.android,
            recovery: row.recovery, fastboot: row.fastboot, sourceUrl: row.source_url,
          })));
          if (sql.includes("INSERT INTO hyperos_release_devices")) rows.releaseDevices.push(...JSON.parse(params[0]).map((row) => ({
            release_id: row.release_id, codename: row.codename, deviceName: row.device_name, android: row.android,
            recovery: row.recovery, fastboot: row.fastboot,
          })));
          if (sql.includes("INSERT INTO hyperos_devices")) rows.devices.push(...JSON.parse(params[0]).map((row) => ({
            codename: row.codename, deviceName: row.device_name, brand: row.brand, series: row.series,
            supports: row.supports, android: row.android, regions: row.regions, sourceUrl: row.source_url,
          })));
          if (sql.includes("INSERT INTO hyperos_catalog_metadata")) {
            if (sql.includes("last_error=excluded.last_error")) {
              rows.meta = { ...(rows.meta || {}), loaded_at: rows.meta?.loaded_at || params[0], last_error: String(params[3] || "") };
            } else {
              rows.meta = { loaded_at: params[0], release_count: params[1], device_count: params[2], last_error: "" };
            }
          }
        },
      };
    },
    async batch(items) {
      if (items.length > 100) throw new Error("D1 batch limit exceeded");
      if (failNextBatch) { failNextBatch = false; throw new Error("simulated_atomic_batch_failure"); }
      for (const item of items) item._exec();
      return [];
    },
    failNextBatch() { failNextBatch = true; },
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
    expect(result).toMatchObject({ ok: true, deviceCount: 3, releaseCount: 2 });
    expect(DB.rows.releases.find((row) => row.releaseType === "dev")).toMatchObject({ updateVersion: "OS4.0.1.DEV", week: "700", id: "dev:cn:700" });
    expect(DB.statements.filter((sql) => sql.startsWith("INSERT INTO hyperos_releases")).length).toBe(1);
    expect(DB.statements.filter((sql) => sql.startsWith("INSERT INTO hyperos_release_devices")).length).toBe(1);
    expect(DB.statements.filter((sql) => sql.startsWith("INSERT INTO hyperos_devices")).length).toBe(1);
    expect(DB.statements.length).toBe(7);
    expect(DB.rows.releases.find((row) => row.releaseType === "stable")).toMatchObject({ updateVersion: "OS4.0.1.0.XMCCNXM", android: "16", recovery: "cupid.zip" });
    expect(DB.rows.releaseDevices.some((row) => row.codename === "cupid" && row.android === "16" && row.recovery === "recovery.zip")).toBe(true);
    expect(DB.rows.devices.find((row) => row.codename === "cupid")).toMatchObject({ brand: "Xiaomi", series: '["小米系列","Xiaomi Series","xiaomi"]', supports: '["HyperOS 3"]', android: '["16"]', regions: '["cn","global"]' });
     const deviceResponse = await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog?type=devices"), { DB });
     expect((await deviceResponse.json()).items.find((row) => row.codename === "cupid")).toMatchObject({ series: ["小米系列", "Xiaomi Series", "xiaomi"], supports: ["HyperOS 3"], android: ["16"], regions: ["cn", "global"] });
    expect(DB.rows.devices.find((row) => row.codename === "warsaw")).toMatchObject({ deviceName: "REDMI K90 至尊版" });
    expect(DB.rows.devices.find((row) => row.codename === "warsaw_k100")).toMatchObject({ deviceName: "REDMI K100" });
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
    expect(DB.rows.meta.loaded_at).toBe("2026-12-16T00:00:00Z");
    expect((await readHyperosCatalog(new Request("https://edge.test/api/v1/hyperos-catalog"), { DB })).status).toBe(200);
  });

  it("keeps the previous snapshot when any requested OS ROM catalog fails", async () => {
    const DB = fakeD1();
    const oldRelease = { id: "kept-release" };
    DB.rows.releases.push(oldRelease);
    DB.rows.devices.push({ codename: "kept-device", deviceName: "Kept device" });
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 1, device_count: 1, last_error: "" };
    const baseFetch = fixtureFetch();
    const fetchImpl = vi.fn(async (url) => {
      const value = String(url);
      if (value === "https://api.miuier.com/api/v3/roms/index.json") return Response.json([{ os: "OS4" }, { os: "OS3" }]);
      if (value.endsWith("/roms/OS3.json")) return new Response("", { status: 503 });
      return baseFetch(url);
    });

    const result = await refreshHyperosCatalog({ DB }, { fetchImpl });

    expect(result).toMatchObject({ ok: false, error: "source_http_503" });
    expect(DB.rows.releases).toEqual([oldRelease]);
    expect(DB.rows.devices.map((row) => row.codename)).toEqual(["kept-device"]);
    expect(DB.rows.meta).toMatchObject({ loaded_at: "2026-12-16T00:00:00Z", last_error: "failed: source_http_503" });
  });

  it("keeps the previous snapshot when any requested developer week fails", async () => {
    const DB = fakeD1();
    const oldRelease = { id: "kept-release" };
    DB.rows.releases.push(oldRelease);
    DB.rows.devices.push({ codename: "kept-device", deviceName: "Kept device" });
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 1, device_count: 1, last_error: "" };
    const baseFetch = fixtureFetch();
    const fetchImpl = vi.fn(async (url) => String(url).endsWith("/dev/cn/700.json")
      ? new Response("", { status: 503 })
      : baseFetch(url));

    const result = await refreshHyperosCatalog({ DB }, { fetchImpl });

    expect(result).toMatchObject({ ok: false, error: "source_http_503" });
    expect(DB.rows.releases).toEqual([oldRelease]);
    expect(DB.rows.devices.map((row) => row.codename)).toEqual(["kept-device"]);
    expect(DB.rows.meta).toMatchObject({ loaded_at: "2026-12-16T00:00:00Z", last_error: "failed: source_http_503" });
  });

  it("keeps the prior snapshot and loaded_at when the atomic replacement batch fails", async () => {
    const DB = fakeD1();
    const oldRelease = { id: "kept-release", releaseType: "stable", title: "Kept", updateVersion: "OS3.CNXM", releaseDate: "2026-12-16", region: "cn", branchName: "", android: "", recovery: "", fastboot: "", sourceUrl: "fixture" };
    const oldDevice = { codename: "kept-device", deviceName: "Kept device", brand: "Xiaomi", series: "[]", supports: '["OS3"]', android: "[]", regions: '["cn"]', sourceUrl: "fixture" };
    const oldRelation = { release_id: "kept-release", codename: "kept-device", deviceName: "Kept device", android: "", recovery: "", fastboot: "" };
    DB.rows.releases.push(oldRelease);
    DB.rows.devices.push(oldDevice);
    DB.rows.releaseDevices.push(oldRelation);
    DB.rows.meta = { loaded_at: "2026-12-16T00:00:00Z", release_count: 1, device_count: 1, last_error: "" };
    DB.failNextBatch();

    const result = await refreshHyperosCatalog({ DB }, { fetchImpl: fixtureFetch() });

    expect(result).toMatchObject({ ok: false, error: "simulated_atomic_batch_failure" });
    expect(DB.rows.releases).toEqual([oldRelease]);
    expect(DB.rows.devices).toEqual([oldDevice]);
    expect(DB.rows.releaseDevices).toEqual([oldRelation]);
    expect(DB.rows.meta).toMatchObject({ loaded_at: "2026-12-16T00:00:00Z", last_error: "failed: simulated_atomic_batch_failure" });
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
