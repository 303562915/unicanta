import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { resolve } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { normalizeAppVersion, syncIdentityAppVersion } from "./identity-app-version.js";

const MIGRATION = readFileSync(
  resolve(fileURLToPath(new URL("../migrations/0106_identity_app_version.sql", import.meta.url))),
  "utf8",
);

function makeD1() {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(MIGRATION);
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

  it("inserts once, updates on version change, and keeps the previous value when omitted", async () => {
    const db = makeD1();
    await syncIdentityAppVersion({ DB: db }, "10001", { app_version: "4.3.62" }, Date.UTC(2026, 11, 25, 10, 0, 0));
    await syncIdentityAppVersion({ DB: db }, "10001", {}, Date.UTC(2026, 11, 25, 10, 1, 0));
    expect(db.sqlite.prepare("SELECT app_version FROM identity_app_version WHERE user_id = '10001'").get())
      .toEqual({ app_version: "4.3.62" });

    await syncIdentityAppVersion({ DB: db }, "10001", { app_version: "4.3.63" }, Date.UTC(2026, 11, 25, 10, 2, 0));
    expect(db.sqlite.prepare("SELECT app_version FROM identity_app_version WHERE user_id = '10001'").get())
      .toEqual({ app_version: "4.3.63" });
    db.sqlite.close();
  });
});
