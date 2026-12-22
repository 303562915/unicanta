import { describe, expect, it } from "vitest";

import { githubProjectParts, resolveRecommendationIcon } from "./recommend-icon.js";

function head(status, type, url) {
  return {
    ok: status >= 200 && status < 300,
    status,
    url,
    headers: new Headers(type ? { "content-type": type } : {}),
  };
}

describe("recommendation upload icon resolver", () => {
  it("accepts GitHub project roots only", () => {
    expect(githubProjectParts("https://github.com/303562915/v3ray")).toEqual(["303562915", "v3ray"]);
    expect(githubProjectParts("https://github.com/owner/repo/")).toEqual(["owner", "repo"]);
    expect(githubProjectParts("https://gitlab.com/owner/repo")).toBeNull();
    expect(githubProjectParts("https://github.com/owner/repo/tree/main")).toBeNull();
    expect(githubProjectParts("https://github.com/owner/.git")).toBeNull();
  });

  it("returns the first valid raster icon at its commit-pinned raw URL", async () => {
    const calls = [];
    const pinned = "https://raw.githubusercontent.com/owner/repo/abc123/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png";
    const result = await resolveRecommendationIcon("https://github.com/owner/repo", {
      fetchImpl: async (url, init) => {
        calls.push({ url, method: init.method, redirect: init.redirect });
        if (url.includes("fastlane/metadata")) return head(404, "text/html", url);
        if (url.endsWith("app/src/main/res/mipmap-xxxhdpi/ic_launcher.png")) return head(200, "image/png", pinned);
        return head(404, "text/html", url);
      },
    });
    expect(result).toBe(pinned);
    expect(calls.every((call) => call.method === "HEAD" && call.redirect === "follow")).toBe(true);
  });

  it("ignores SVG and HTML responses and returns null when no raster icon is found", async () => {
    const result = await resolveRecommendationIcon("https://github.com/owner/repo", {
      fetchImpl: async (url) => head(200, url.includes("ic_launcher.png") ? "image/svg+xml" : "text/html", url),
    });
    expect(result).toBeNull();
  });

  it("falls back to an icon/logo image found in the README", async () => {
    const pinned = "https://raw.githubusercontent.com/owner/repo/abc123/app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png";
    const result = await resolveRecommendationIcon("https://github.com/owner/repo", {
      fetchImpl: async (url, init) => {
        if (init.method === "HEAD") {
          return url.endsWith("ic_launcher_round.png")
            ? head(200, "image/png", pinned)
            : head(404, "text/html", url);
        }
        if (url.endsWith("/README.md")) {
          return {
            ok: true,
            status: 200,
            url,
            headers: new Headers({ "content-type": "text/plain" }),
            text: async () => '<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" alt="App Icon">',
          };
        }
        return head(404, "text/html", url);
      },
    });
    expect(result).toBe(pinned);
  });

  it("returns null on malformed input without issuing requests", async () => {
    let calls = 0;
    const result = await resolveRecommendationIcon("not a url", { fetchImpl: async () => { calls += 1; return null; } });
    expect(result).toBeNull();
    expect(calls).toBe(0);
  });
});
