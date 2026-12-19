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
    expect(response.headers.get("Cache-Control")).toContain("public, max-age=60");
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

  it("answers 503 until the catalog row is seeded", async () => {
    const response = await readRecommendedApps(
      new Request("https://edge.test/api/v1/recommended-apps"),
      { DB: fakeDb(null) },
    );
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "catalog_not_ready" });
  });
});
