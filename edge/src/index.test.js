import { describe, expect, it, vi } from "vitest";
import worker from "./index.js";

function request(path, method = "GET", headers = {}) {
  return worker.fetch(new Request(`https://edge.test${path}`, { method, headers }));
}

describe("edge worker starter", () => {
  it("serves health with a public cache policy", async () => {
    const response = await request("/health");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ status: "ok" });
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=30, s-maxage=60");
  });

  it("allows HEAD on health", async () => {
    const response = await request("/health", "HEAD");

    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=30, s-maxage=60");
  });

  it("does not cache unsupported methods", async () => {
    const response = await request("/health", "POST");

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, HEAD");
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("explicitly rejects unimplemented API paths without caching", async () => {
    const response = await request("/api/v1/plans");

    expect(response.status).toBe(501);
    expect(await response.json()).toEqual({
      error: "not_implemented",
      message: "This API route is not implemented.",
    });
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("serves fixed public metadata without source data", async () => {
    const response = await request("/api/v1/meta");
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.get("Cache-Control")).toBe(
      "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
    );
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it.each([
    ['"unicanta-edge-meta-v1"', "exact validator"],
    ['"other", "unicanta-edge-meta-v1"', "validator list"],
    ["*", "wildcard validator"],
  ])("returns 304 for matching If-None-Match (%s: %s)", async (ifNoneMatch) => {
    const response = await request("/api/v1/meta", "GET", { "If-None-Match": ifNoneMatch });

    expect(response.status).toBe(304);
    expect(await response.text()).toBe("");
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
    expect(response.headers.get("Cache-Control")).toContain("public");
  });

  it("returns 200 for a non-matching If-None-Match", async () => {
    const response = await request("/api/v1/meta", "GET", { "If-None-Match": '"different-version"' });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it("keeps metadata body and ETag stable regardless of query string", async () => {
    const baseline = await request("/api/v1/meta");
    const queried = await request("/api/v1/meta?apikey=fixture&x=2&x=1");

    expect(await queried.text()).toBe(await baseline.text());
    expect(queried.headers.get("ETag")).toBe(baseline.headers.get("ETag"));
  });

  it("does not access global fetch or source services", async () => {
    const originalFetch = globalThis.fetch;
    const fetchSpy = vi.fn(() => { throw new Error("unexpected source access"); });
    globalThis.fetch = fetchSpy;

    try {
      const response = await request("/api/v1/meta");
      expect(response.status).toBe(200);
      expect(fetchSpy).not.toHaveBeenCalled();
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it("supports HEAD metadata with no body and the same validator", async () => {
    const response = await request("/api/v1/meta", "HEAD");

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("");
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it("rejects non-GET/HEAD metadata methods without caching", async () => {
    const response = await request("/api/v1/meta", "POST");

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, HEAD");
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("ignores sensitive request headers and never echoes them", async () => {
    const response = await request("/api/v1/meta", "GET", {
      Cookie: "session=fixture-secret",
      Authorization: "Bearer fixture-secret",
      apikey: "fixture-secret",
    });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.has("Set-Cookie")).toBe(false);
    expect(response.headers.has("Authorization")).toBe(false);
  });

  it("does not treat a prefixed path as the health endpoint", async () => {
    const response = await request("/public/health");

    expect(response.status).toBe(501);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });
});
