import { describe, expect, it } from "vitest";

import {
  normalizeDeviceMeta,
  regionOf,
  resolveMarketName,
  syncIdentityDeviceMeta,
  upsertDeviceMeta,
  upsertIdentityProfile,
} from "./identity-device-meta.js";

class FakeD1 {
  constructor({ failWrite = false } = {}) {
    this.deviceMeta = new Map();
    this.profiles = new Map();
    this.publicDevice = new Map();
    this.planMarketNames = new Map();
    this.deviceNames = new Map(); // 0076：小写 model -> 营销名
    this.sql = [];
    this.failWrite = failWrite;
  }

  prepare(sql) {
    const db = this;
    let args = [];
    const statement = {
      bind(...values) {
        args = values;
        return statement;
      },
      async first() {
        db.sql.push({ sql, args });
        if (sql.includes("FROM device_names")) {
          const marketName = db.deviceNames.get(String(args[0]).toLowerCase());
          return marketName ? { market_name: marketName } : null;
        }
        if (sql.includes("trim(market_name)")) {
          const marketName = db.planMarketNames.get(String(args[0]).toLowerCase());
          return marketName ? { market_name: marketName } : null;
        }
        return null;
      },
      async run() {
        db.sql.push({ sql, args });
        if (sql.includes("INSERT INTO identity_public_device")) {
          if (db.failWrite) throw new Error("no such table: identity_public_device");
          const [userId, androidId, deviceKeyShort, updatedAt] = args;
          const previous = db.publicDevice.get(userId) ?? {
            android_id: "", device_key_short: "", updated_at: "",
          };
          const changed = (androidId !== "" && androidId !== previous.android_id)
            || (deviceKeyShort !== "" && deviceKeyShort !== previous.device_key_short);
          if (changed) {
            db.publicDevice.set(userId, {
              android_id: androidId !== "" ? androidId : previous.android_id,
              device_key_short: deviceKeyShort !== "" ? deviceKeyShort : previous.device_key_short,
              updated_at: updatedAt,
            });
          }
          return { success: true, meta: { changes: changed ? 1 : 0 } };
        }
        if (sql.includes("INSERT INTO identity_profile")) {
          if (db.failWrite) throw new Error("no such table: identity_profile");
          const [userId, model, codename, updatedAt] = args;
          const previous = db.profiles.get(userId) ?? { model: "", codename: "", updated_at: "" };
          const changed = (model !== "" && model !== previous.model)
            || (codename !== "" && codename !== previous.codename);
          if (changed) {
            db.profiles.set(userId, {
              model: model !== "" ? model : previous.model,
              codename: codename !== "" ? codename : previous.codename,
              updated_at: updatedAt,
            });
          }
          return { success: true, meta: { changes: changed ? 1 : 0 } };
        }
        if (!sql.includes("INSERT INTO identity_device_meta")) return { success: true, meta: { changes: 0 } };
        if (db.failWrite) throw new Error("no such table: identity_device_meta");
        const [userId, rom, romVersion, romBuild, ipRegion, marketName, updatedAt] = args;
        const previous = db.deviceMeta.get(userId) ?? {
          rom: "", rom_version: 0, rom_build: "", ip_region: "", market_name: "", updated_at: "",
        };
        const changed = (rom !== "" && rom !== previous.rom)
          || (Number(romVersion) > 0 && Number(romVersion) !== previous.rom_version)
          || (romBuild !== "" && romBuild !== previous.rom_build)
          || (ipRegion !== "" && ipRegion !== previous.ip_region)
          || (marketName !== "" && marketName !== previous.market_name);
        if (changed) {
          db.deviceMeta.set(userId, {
            rom: rom !== "" ? rom : previous.rom,
            rom_version: Number(romVersion) > 0 ? Number(romVersion) : previous.rom_version,
            rom_build: romBuild !== "" ? romBuild : previous.rom_build,
            ip_region: ipRegion !== "" ? ipRegion : previous.ip_region,
            market_name: marketName !== "" ? marketName : previous.market_name,
            updated_at: updatedAt,
          });
        }
        return { success: true, meta: { changes: changed ? 1 : 0 } };
      },
    };
    return statement;
  }

  async batch() {
    return [];
  }
}

const envOf = (db) => ({ DB: db });

describe("normalizeDeviceMeta", () => {
  it("keeps real values, caps lengths, and treats missing/unknown as absent", () => {
    const normalized = normalizeDeviceMeta({
      model: " SM-F9710 ",
      codename: "b5q",
      brand: "unknown",
      rom: "oneui",
      rom_version: 8,
      rom_build: "UP1A.231005.007",
      market_name: "Galaxy Z Fold8",
    });
    expect(normalized).toEqual({
      model: "SM-F9710",
      codename: "b5q",
      brand: "",
      rom: "oneui",
      romVersion: 8,
      romBuild: "UP1A.231005.007",
      marketName: "Galaxy Z Fold8",
      androidId: "",
      deviceKeyShort: "",
    });

    const aliases = normalizeDeviceMeta({
      p_model: "M",
      p_codename: "C",
      p_brand: "B",
      p_rom: "R",
      p_rom_version: "3",
      p_rom_build: "RB",
      p_market_name: "MN",
      p_android_id: "0123456789abcdef",
      deviceKey: "abcdef0123456789-rest",
    });
    expect(aliases).toEqual({
      model: "M", codename: "C", brand: "B", rom: "R", romVersion: 3, romBuild: "RB", marketName: "MN",
      androidId: "0123456789abcdef", deviceKeyShort: "abcdef0123456789",
    });

    const badVersion = normalizeDeviceMeta({ rom_version: -1 });
    expect(badVersion.romVersion).toBe(0);
    const capped = normalizeDeviceMeta({ rom: "r".repeat(200), rom_build: "b".repeat(200), market_name: "m".repeat(200) });
    expect(capped.rom).toHaveLength(80);
    expect(capped.romBuild).toHaveLength(60);
    expect(capped.marketName).toHaveLength(80);
  });
});

describe("regionOf", () => {
  it("uses Cloudflare region first, then country, then CF-IPCountry", () => {
    expect(regionOf({ cf: { region: "Guangdong", country: "CN" }, headers: new Headers() })).toBe("Guangdong");
    expect(regionOf({ cf: { country: "JP" }, headers: new Headers() })).toBe("JP");
    expect(regionOf({ headers: new Headers({ "CF-IPCountry": "KR" }) })).toBe("KR");
    expect(regionOf({ headers: new Headers() })).toBe("");
    expect(regionOf({ headers: new Headers({ "CF-IPCountry": "XX" }) })).toBe("");
    expect(regionOf({ cf: { region: "unknown" }, headers: new Headers() })).toBe("");
  });
});

describe("syncIdentityDeviceMeta", () => {
  it("upserts real fields and preserves existing values when later payloads omit them", async () => {
    const db = new FakeD1();
    const env = envOf(db);
    const userId = "10003";

    await syncIdentityDeviceMeta(env, userId, {
      model: "23013RK75C",
      codename: "marble",
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      market_name: "Redmi Note 12 Turbo",
    }, { cf: { region: "Guangdong" }, headers: new Headers() }, 1_700_000_000_000);
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "Guangdong",
      market_name: "Redmi Note 12 Turbo",
    });

    // 老客户端只带 token/deviceKey，且这次没有 CF 地区：不清空已有值。
    const oldClient = await syncIdentityDeviceMeta(env, userId, {}, { headers: new Headers() });
    expect(oldClient.written).toBe(false);
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "Guangdong",
      market_name: "Redmi Note 12 Turbo",
    });

    // 只更新带来的字段。
    await syncIdentityDeviceMeta(env, userId, { rom: "oneui", rom_version: 3 }, {
      cf: { country: "JP" }, headers: new Headers(),
    }, 1_700_000_060_000);
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "oneui",
      rom_version: 3,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "JP",
      market_name: "Redmi Note 12 Turbo",
    });

    // 主页公开设备：ANDROID_ID 与设备键前 16 位，后报覆盖、缺省不清空、完整键不落表。
    await syncIdentityDeviceMeta(env, userId, {
      android_id: "0123456789abcdef",
      deviceKey: "fedcba9876543210-rest-of-key",
    }, { headers: new Headers() }, 1_700_000_120_000);
    expect(db.publicDevice.get(userId)).toMatchObject({
      android_id: "0123456789abcdef",
      device_key_short: "fedcba9876543210",
    });
    await syncIdentityDeviceMeta(env, userId, { rom: "hyperos" }, { headers: new Headers() }, 1_700_000_180_000);
    expect(db.publicDevice.get(userId)).toMatchObject({
      android_id: "0123456789abcdef",
      device_key_short: "fedcba9876543210",
    });
    expect(JSON.stringify([...db.publicDevice.values()])).not.toContain("rest-of-key");
  });

  it("resolves market_name from existing plans only when the client did not send one", async () => {
    const db = new FakeD1();
    db.planMarketNames.set("sm-f9710", "Galaxy Z Fold8");
    const env = envOf(db);

    await syncIdentityDeviceMeta(env, "10003", { model: "SM-F9710", codename: "b5q" }, { headers: new Headers() });
    expect(db.deviceMeta.get("10003").market_name).toBe("Galaxy Z Fold8");

    await syncIdentityDeviceMeta(env, "10004", {
      model: "SM-F9710", market_name: "Client Market Name",
    }, { headers: new Headers() });
    expect(db.deviceMeta.get("10004").market_name).toBe("Client Market Name");
  });

  it("persists model/codename into identity_profile so the admin users view shows the device", async () => {
    const db = new FakeD1();
    const env = envOf(db);
    await syncIdentityDeviceMeta(env, "10003", { model: "SM-F9710", codename: "b5q" }, { headers: new Headers() });
    expect(db.profiles.get("10003")).toMatchObject({ model: "SM-F9710", codename: "b5q" });
    // 后续没带机型 / codename 的 bind 不清空已有值。
    await syncIdentityDeviceMeta(env, "10003", {}, { headers: new Headers() });
    expect(db.profiles.get("10003")).toMatchObject({ model: "SM-F9710", codename: "b5q" });
    // 只带 model 时保留 codename。
    await syncIdentityDeviceMeta(env, "10003", { model: "SM-NEW" }, { headers: new Headers() });
    expect(db.profiles.get("10003")).toMatchObject({ model: "SM-NEW", codename: "b5q" });
  });

  it("skips identity_profile writes for invalid user ids or empty model/codename", async () => {
    const db = new FakeD1();
    expect(await upsertIdentityProfile(envOf(db), "not-a-user", { model: "Pixel" })).toBe(false);
    expect(await upsertIdentityProfile(envOf(db), "10003", {})).toBe(false);
    expect(db.sql).toHaveLength(0);
  });

  it("does not invent a market_name from the model when no plan row can resolve it", async () => {
    const db = new FakeD1();
    await syncIdentityDeviceMeta(envOf(db), "10003", { model: "SM-UNKNOWN" }, { headers: new Headers() });
    expect(db.deviceMeta.size).toBe(0);
  });

  it("skips invalid user ids and writes nothing when every field is absent", async () => {
    const db = new FakeD1();
    const env = envOf(db);
    expect(await upsertDeviceMeta(env, "not-a-user", { rom: "hyperos" })).toBe(false);
    expect(await syncIdentityDeviceMeta(env, "10003", {}, { headers: new Headers() })).toEqual({
      written: false,
      values: {
        model: "", codename: "",
        rom: "", romVersion: 0, romBuild: "", ipRegion: "", marketName: "",
        androidId: "", deviceKeyShort: "",
      },
    });
    expect(db.sql).toHaveLength(0);
  });

  it("surfaces D1 write errors to the caller so the write entry can degrade gracefully", async () => {
    const db = new FakeD1({ failWrite: true });
    await expect(syncIdentityDeviceMeta(envOf(db), "10003", { rom: "hyperos" }, { headers: new Headers() }))
      .rejects.toThrow("no such table");
  });

  it("resolves market names from D1 plans/plans_snapshot via prepared reads", async () => {
    const db = new FakeD1();
    db.planMarketNames.set("marble", "Redmi Note 12 Turbo");
    expect(await resolveMarketName(envOf(db), "", "marble")).toBe("Redmi Note 12 Turbo");
    expect(await resolveMarketName(envOf(db), "missing", "")).toBe("");
  });

  it("falls back to device_names when no plan row names the model (0076)", async () => {
    const db = new FakeD1();
    db.deviceNames.set("sm-f7660", "Galaxy Z Flip7");
    expect(await resolveMarketName(envOf(db), "SM-F7660", "")).toBe("Galaxy Z Flip7");
    expect(db.sql.some((entry) => entry.sql.includes("FROM device_names"))).toBe(true);
  });
});
