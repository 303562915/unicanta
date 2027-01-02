import { describe, expect, it } from "vitest";
import { readRecommendedApps } from "./recommended-apps.js";

function fakeDb(row) {
  return {
    prepare(sql) {
      expect(sql).toContain("recommended_apps_catalog");
      return {
        async first() {
          return row;
        },
      };
    },
  };
}

describe("recommended-apps read", () => {
  it("returns the stored catalog JSON with public cache headers", async () => {
    const payload = JSON.stringify({
      version: 19,
      updated: "2026-12-19",
      apps: [{ id: "stellar", name: "Stellar" }],
    });
    const response = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps"),
      { DB: fakeDb({ version: 19, updated: "2026-12-19", payload }) },
    );
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(await response.json()).toEqual(JSON.parse(payload));
  });

  it("supports HEAD and rejects other methods", async () => {
    const env = { DB: fakeDb({ version: 19, updated: "2026-12-19", payload: "{}" }) };
    const head = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps", { method: "HEAD" }),
      env,
    );
    expect(head.status).toBe(200);
    expect(await head.text()).toBe("");

    const post = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps", { method: "POST" }),
      env,
    );
    expect(post.status).toBe(405);
    expect(post.headers.get("Allow")).toBe("GET, HEAD");
  });

  it("answers 304 when the client already has the current ETag", async () => {
    const payload = JSON.stringify({ version: 19, updated: "2026-12-19", apps: [] });
    const env = { DB: fakeDb({ version: 19, updated: "2026-12-19", payload }) };
    const current = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps"),
      env,
    );
    const etag = current.headers.get("ETag");
    expect(etag).toBe('"recommended-apps-19-2026-12-19"');
    const cached = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps", {
        headers: { "If-None-Match": etag },
      }),
      env,
    );
    expect(cached.status).toBe(304);
    expect(cached.headers.get("ETag")).toBe(etag);
    expect(await cached.text()).toBe("");
  });

  it("sends a fresh body when the client ETag is stale", async () => {
    const payload = JSON.stringify({ version: 20, updated: "2026-12-20", apps: [] });
    const response = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps", {
        headers: { "If-None-Match": '"recommended-apps-19-2026-12-19"' },
      }),
      { DB: fakeDb({ version: 20, updated: "2026-12-20", payload }) },
    );
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(JSON.parse(payload));
  });

  it("answers 503 until the catalog row is seeded", async () => {
    const response = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps"),
      { DB: fakeDb(null) },
    );
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "catalog_not_ready" });
  });
});
