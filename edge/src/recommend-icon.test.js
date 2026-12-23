import { describe, expect, it } from "vitest";

import { githubProjectParts, iconSlug, resolveRecommendationIcon, uploadRecommendationIcon } from "./recommend-icon.js";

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

describe("recommendation icon upload to the image bed", () => {
  const raw = "https://raw.githubusercontent.com/owner/repo/abc/ic_launcher.png";
  const hosted = "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/推荐图标/owner-repo.png";

  it("downloads the raw icon and posts it as multipart to the image bed", async () => {
    const calls = [];
    const result = await uploadRecommendationIcon(raw, "https://github.com/owner/repo", "42", {
      fetchImpl: async (url, init) => {
        calls.push({ url, init });
        if (url === raw) {
          return {
            ok: true,
            status: 200,
            headers: new Headers({ "content-type": "image/png" }),
            arrayBuffer: async () => new Uint8Array([0x89, 0x50, 0x4e, 0x47]).buffer,
          };
        }
        return { ok: true, status: 200, json: async () => ({ code: 0, url: hosted }) };
      },
    });
    expect(result).toBe(hosted);
    expect(iconSlug("https://github.com/owner/repo")).toBe("owner-repo");
    expect(calls).toHaveLength(2);
    expect(calls[0].url).toBe(raw);
    expect(calls[1].url).toBe("https://cloudflare-imgbed-erh.pages.dev/api/upload");
    expect(calls[1].init.method).toBe("POST");
    expect(calls[1].init.body).toBeInstanceOf(FormData);
    expect(calls[1].init.body.get("folder")).toBe("unicanta/推荐图标");
    expect(calls[1].init.body.get("fileName")).toBe("owner-repo.png");
    expect(calls[1].init.body.get("overwrite")).toBe("1");
    expect(calls[1].init.body.get("file")).toBeTruthy();
  });

  it("returns null when the image bed refuses or the download fails", async () => {
    const refused = await uploadRecommendationIcon(raw, "https://github.com/owner/repo", "42", {
      fetchImpl: async (url) => url === raw
        ? { ok: true, status: 200, headers: new Headers({ "content-type": "image/png" }), arrayBuffer: async () => new Uint8Array([0x89, 0x50, 0x4e, 0x47]).buffer }
        : { ok: false, status: 500, json: async () => ({ code: 1, msg: "nope" }) },
    });
    expect(refused).toBeNull();
    const missing = await uploadRecommendationIcon(raw, "https://github.com/owner/repo", "42", {
      fetchImpl: async () => ({ ok: false, status: 404, headers: new Headers() }),
    });
    expect(missing).toBeNull();
  });
});
