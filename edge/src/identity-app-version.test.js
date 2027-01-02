import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { resolve } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { normalizeAppBuild, normalizeAppChannel, normalizeAppVersion, syncIdentityAppVersion } from "./identity-app-version.js";

const MIGRATIONS = [
  readFileSync(
    resolve(fileURLToPath(new URL("../migrations/0106_identity_app_version.sql", import.meta.url))),
    "utf8",
  ),
  readFileSync(
    resolve(fileURLToPath(new URL("../migrations/0120_identity_app_channel.sql", import.meta.url))),
    "utf8",
  ),
  readFileSync(
    resolve(fileURLToPath(new URL("../migrations/0121_identity_app_build.sql", import.meta.url))),
    "utf8",
  ),
];

function makeD1() {
  const sqlite = new DatabaseSync(":memory:");
  for (const migration of MIGRATIONS) sqlite.exec(migration);
  return {
    prepare(sql) {
      let args = [];
      return {
        bind(...values) { args = values; return this; },
        async run() {
          const result = sqlite.prepare(sql).run(...args);
          return { success: true, meta: { changes: Number(result.changes) } };
        },
      };
    },
    sqlite,
  };
}

describe("identity app version", () => {
  it("normalizes version aliases and ignores unknown or missing values", () => {
    expect(normalizeAppVersion({ app_version: " 4.3.62 " })).toBe("4.3.62");
    expect(normalizeAppVersion({ appVersion: "4.3.63" })).toBe("4.3.63");
    expect(normalizeAppVersion({ app_version: "unknown" })).toBe("");
    expect(normalizeAppVersion({})).toBe("");
  });

  it("normalizes known channels and ignores unknown or missing values", () => {
    expect(normalizeAppChannel({ app_channel: " stable " })).toBe("stable");
    expect(normalizeAppChannel({ appChannel: "BETA" })).toBe("beta");
    expect(normalizeAppChannel({ app_channel: "development" })).toBe("dev");
    expect(normalizeAppChannel({ app_channel: "nightly" })).toBe("");
    expect(normalizeAppChannel({})).toBe("");
  });

  it("normalizes dev build numbers and ignores invalid or missing values", () => {
    expect(normalizeAppBuild({ app_build: "2466" })).toBe("2466");
    expect(normalizeAppBuild({ appBuild: 2467 })).toBe("2467");
    expect(normalizeAppBuild({ app_build: "0" })).toBe("0");
    expect(normalizeAppBuild({ app_build: "dev" })).toBe("");
    expect(normalizeAppBuild({})).toBe("");
  });

  it("inserts once, updates on version/channel/build change, and keeps previous values when omitted", async () => {
    const db = makeD1();
    await syncIdentityAppVersion({ DB: db }, "10001", { app_version: "4.3.62", app_channel: "dev", app_build: "2466" }, Date.UTC(2026, 11, 25, 10, 0, 0));
    await syncIdentityAppVersion({ DB: db }, "10001", {}, Date.UTC(2026, 11, 25, 10, 1, 0));
    expect(db.sqlite.prepare("SELECT app_version, app_channel, app_build FROM identity_app_version WHERE user_id = '10001'").get())
      .toEqual({ app_version: "4.3.62", app_channel: "dev", app_build: "2466" });

    await syncIdentityAppVersion({ DB: db }, "10001", { app_version: "4.3.63" }, Date.UTC(2026, 11, 25, 10, 2, 0));
    expect(db.sqlite.prepare("SELECT app_version, app_channel, app_build FROM identity_app_version WHERE user_id = '10001'").get())
      .toEqual({ app_version: "4.3.63", app_channel: "dev", app_build: "2466" });

    await syncIdentityAppVersion({ DB: db }, "10001", { app_version: "4.3.63", app_channel: "stable", app_build: "0" }, Date.UTC(2026, 11, 25, 10, 3, 0));
    expect(db.sqlite.prepare("SELECT app_version, app_channel, app_build FROM identity_app_version WHERE user_id = '10001'").get())
      .toEqual({ app_version: "4.3.63", app_channel: "stable", app_build: "0" });
    db.sqlite.close();
  });
});
