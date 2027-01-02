import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { onRequest as pagesConfig } from "../../edge-pages/functions/api/v1/research-access/config.js";
import { splitStatements } from "../scripts/sql-statements.mjs";
import worker from "./index.js";
import { RESEARCH_CONFIG_KEY, validResearchConfig } from "./research-config.js";

const MIGRATIONS = readdirSync(new URL("../migrations/", import.meta.url))
  .filter(name => name.endsWith(".sql")).sort()
  .map(name => readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
const URL_CONFIG = "https://edge.test/api/v1/research-access/config";
const STAMP = "2027-01-02T10:00:00.000000Z";
let db;
let env;

beforeEach(() => {
  db = new DatabaseSync(":memory:");
  for (const migration of MIGRATIONS) for (const sql of splitStatements(migration)) db.exec(sql);
  env = { DB: {
    prepare(sql) {
      let values = [];
      const statement = {
        bind(...args) { values = args; return statement; },
        async first() { return db.prepare(sql).get(...values) ?? null; },
      };
      return statement;
    },
  } };
});

afterEach(() => db.close());

function save(value, published = 1) {
  db.prepare(`INSERT INTO admin_system_configs (key, value_json, published, updated_at) VALUES (?, ?, ?, ?)
    ON CONFLICT(key) DO UPDATE SET value_json = excluded.value_json, published = excluded.published, updated_at = excluded.updated_at`)
    .run(RESEARCH_CONFIG_KEY, JSON.stringify(value), published, STAMP);
}

for (const [name, read] of [
  ["Worker", (request, bindings) => worker.fetch(request, bindings)],
  ["Pages", (request, bindings) => pagesConfig({ request, env: bindings })],
]) {
  describe(`${name} research entry configuration`, () => {
    it("is publicly readable, defaults open without a row, and exposes only the published typed setting", async () => {
      const missing = await read(new Request(URL_CONFIG), env);
      expect(missing.status).toBe(200);
      expect(await missing.json()).toEqual({ restricted: false, updated_at: null });
      save({ restricted: true }, 0);
      expect(await (await read(new Request(URL_CONFIG), env)).json()).toEqual({ restricted: false, updated_at: STAMP });
      save({ restricted: true });
      const restricted = await read(new Request(URL_CONFIG), env);
      expect(restricted.headers.get("Cache-Control")).toBe("no-store");
      expect(restricted.headers.get("X-Content-Type-Options")).toBe("nosniff");
      expect(await restricted.json()).toEqual({ restricted: true, updated_at: STAMP });
      save({ restricted: false });
      expect(await (await read(new Request(URL_CONFIG), env)).json()).toEqual({ restricted: false, updated_at: STAMP });
    });

    it("supports a bodyless HEAD and rejects writes without reading or changing the setting", async () => {
      save({ restricted: true });
      const head = await read(new Request(URL_CONFIG, { method: "HEAD" }), env);
      expect(head.status).toBe(200);
      expect(await head.text()).toBe("");
      const post = await read(new Request(URL_CONFIG, { method: "POST", body: '{"restricted":false}' }), env);
      expect(post.status).toBe(405);
      expect(post.headers.get("Allow")).toBe("GET, HEAD");
      expect(await post.json()).toEqual({ error: "method_not_allowed" });
      expect(db.prepare("SELECT value_json FROM admin_system_configs WHERE key = ?").get(RESEARCH_CONFIG_KEY).value_json)
        .toBe('{"restricted":true}');
    });

    it.each([null, [], {}, { restricted: "false" }, { restricted: 0 }, { restricted: true, owner: "10001" }].map(value => [value]))(
      "returns an unavailable response for an invalid published value %j", async value => {
        save(value);
        const response = await read(new Request(URL_CONFIG), env);
        expect(response.status).toBe(503);
        expect(response.headers.get("Cache-Control")).toBe("no-store");
        expect(await response.json()).toEqual({ error: "config_unavailable" });
        const head = await read(new Request(URL_CONFIG, { method: "HEAD" }), env);
        expect(head.status).toBe(503);
        expect(await head.text()).toBe("");
      },
    );

    it("returns unavailable for database errors so clients can retain their last successful setting", async () => {
      save({ restricted: true });
      db.exec("DROP TABLE admin_system_configs");
      const response = await read(new Request(URL_CONFIG), env);
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "config_unavailable" });
      expect(await (await read(new Request(URL_CONFIG, { method: "HEAD" }), env)).text()).toBe("");
    });
  });
}

describe("research entry setting shape", () => {
  it("requires exactly one boolean field", () => {
    expect(validResearchConfig({ restricted: true })).toBe(true);
    expect(validResearchConfig({ restricted: false })).toBe(true);
    for (const value of [undefined, null, true, false, 0, "false", [], {}, { restricted: null },
      { restricted: "true" }, { restricted: true, extra: false }]) expect(validResearchConfig(value)).toBe(false);
  });
});
