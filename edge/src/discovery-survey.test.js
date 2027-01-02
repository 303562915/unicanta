import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";
import { describe, expect, it } from "vitest";

import { discoverySurvey } from "./discovery-survey.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATION = readFileSync(resolve(HERE, "../migrations/0135_discovery_source_survey.sql"), "utf8");

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec(MIGRATION);
  }

  prepare(sql) {
    let bound = [];
    const db = this.db;
    const statement = {
      bind(...values) { bound = values; return statement; },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
    return statement;
  }

  rows() {
    return this.db.prepare("SELECT id, source, source_link, created_at FROM discovery_source_surveys ORDER BY id").all();
  }
}

function request(body, { method = "POST", path = "/api/v1/discovery-survey", contentType = "application/json" } = {}) {
  return new Request(`https://edge.test${path}`, {
    method,
    headers: contentType ? { "Content-Type": contentType } : {},
    body: method === "POST" ? JSON.stringify(body) : undefined,
  });
}

const id = "0123456789abcdef0123456789abcdef";

describe("anonymous discovery survey D1 route", () => {
  it("stores a source, optional link, and no identity fields", async () => {
    const DB = new SqliteD1();
    const response = await discoverySurvey(request({ id, source: "douyin", link: "https://v.douyin.com/example" }), { DB });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(DB.rows()).toHaveLength(1);
    expect(DB.rows()[0]).toMatchObject({ id, source: "douyin", source_link: "https://v.douyin.com/example" });
    expect(Object.keys(DB.rows()[0]).sort()).toEqual(["created_at", "id", "source", "source_link"]);
  });

  it("accepts a skipped answer and is idempotent for retries", async () => {
    const DB = new SqliteD1();
    for (let attempt = 0; attempt < 2; attempt += 1) {
      const response = await discoverySurvey(request({ id, source: "skipped", link: "" }), { DB });
      expect(response.status).toBe(200);
    }
    expect(DB.rows()).toHaveLength(1);
    expect(DB.rows()[0].source).toBe("skipped");
  });

  it("accepts Coolapk and friend with empty links", async () => {
    const DB = new SqliteD1();
    for (const [answerId, source] of [[id, "coolapk"], ["fedcba9876543210fedcba9876543210", "friend"]]) {
      const response = await discoverySurvey(request({ id: answerId, source, link: "" }), { DB });
      expect(response.status).toBe(200);
    }
    expect(DB.rows().map((row) => row.source).sort()).toEqual(["coolapk", "friend"]);
  });

  it("rejects invalid sources, links, and unsupported link fields", async () => {
    const DB = new SqliteD1();
    expect((await discoverySurvey(request({ id, source: "unknown", link: "" }), { DB })).status).toBe(400);
    expect((await discoverySurvey(request({ id, source: "douyin", link: "file:///etc/passwd" }), { DB })).status).toBe(400);
    expect((await discoverySurvey(request({ id, source: "friend", link: "https://example.com" }), { DB })).status).toBe(400);
    expect(DB.rows()).toHaveLength(0);
  });

  it("enforces route methods and content type", async () => {
    const DB = new SqliteD1();
    expect((await discoverySurvey(request(null, { method: "GET" }), { DB })).status).toBe(405);
    expect((await discoverySurvey(request({ id, source: "friend", link: "" }, { contentType: "text/plain" }), { DB })).status).toBe(415);
    expect(await discoverySurvey(request({ id }, { path: "/api/v1/other" }), { DB })).toBeNull();
  });
});
