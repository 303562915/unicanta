import { describe, expect, it, vi, afterEach } from "vitest";
import { fetchPrivateCatalog } from "./haoka-private.js";

function fakeDb(initial = null) {
  const state = { auth: initial ? { ...initial } : null };
  return {
    state,
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("SELECT token, expires_at")) return state.auth ? { ...state.auth } : null;
          return null;
        },
        async run() {
          if (sql.includes("INSERT INTO haoka_private_auth")) {
            state.auth = { token: args[0], expires_at: args[1], updated_at: args[2] };
          }
          return { success: true };
        },
      };
      return stmt;
    },
  };
}

function jsonResponse(body) {
  return new Response(JSON.stringify(body), { status: 200, headers: { "Content-Type": "application/json" } });
}

function queryPage(url) {
  const parsed = new URL(url);
  const isKuan = parsed.searchParams.get("IsKuan");
  return isKuan === "1"
    ? { productIDStr: "b1", productName: "宽带一号", operator: "电信" }
    : { productIDStr: "m1", productName: "号卡一号", operator: "移动" };
}

afterEach(() => vi.unstubAllGlobals());

describe("private haoka catalog", () => {
  it("uses a cached backend token and scans both private categories", async () => {
    const db = fakeDb({ token: "cached-token", expires_at: Math.floor(Date.now() / 1000) + 3600 });
    const calls = [];
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      calls.push(String(url));
      if (String(url).includes("/api/Products/Query")) {
        return jsonResponse({ code: 0, count: 1, data: [queryPage(String(url))] });
      }
      if (String(url).includes("/api/Products/NewProduct")) {
        return jsonResponse({ code: 0, count: 0, data: [] });
      }
      throw new Error(`unexpected ${url}`);
    }));

    const result = await fetchPrivateCatalog({ DB: db, HAOKA_USER: "fixture", HAOKA_PASSWORD: "fixture" });

    expect(result.categories.mobile).toEqual(["m1"]);
    expect(result.categories.broadband).toEqual(["b1"]);
    expect(result.products.map((item) => item.id)).toEqual(["m1", "b1"]);
    expect(calls).toHaveLength(3);
    expect(calls.filter((url) => url.includes("Products/Query"))).toHaveLength(2);
    expect(calls.some((url) => url.includes("Products/NewProduct"))).toBe(true);
  });

  it("logs in through OCR when the stored token is expired", async () => {
    const db = fakeDb({ token: "expired-token", expires_at: 1 });
    const calls = [];
    vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
      const target = String(url);
      calls.push(target);
      if (target.endsWith("/api/User/ImgCode")) {
        return jsonResponse({ code: 0, data: "data:image/png;base64,AA==" });
      }
      if (target.includes("ocr.space/parse/image")) {
        return jsonResponse({ ParsedResults: [{ ParsedText: "[Note: demo key]\ntYN5%" }] });
      }
      if (target.endsWith("/api/User/Login")) {
        const body = JSON.parse(options.body);
        expect(body.UserName).toBe("fixture-user");
        expect(body.PassWord).toBe("fixture-password");
        expect(body.Code).toBe("tYN5");
        return jsonResponse({ code: 0, data: { token: "fresh-token" } });
      }
      if (target.includes("/api/Products/Query")) {
        return jsonResponse({ code: 0, count: 1, data: [queryPage(target)] });
      }
      if (target.includes("/api/Products/NewProduct")) {
        return jsonResponse({ code: 0, count: 0, data: [] });
      }
      throw new Error(`unexpected ${target}`);
    }));

    const result = await fetchPrivateCatalog({
      DB: db,
      HAOKA_USER: "fixture-user",
      HAOKA_PASSWORD: "fixture-password",
      OCR_SPACE_API_KEY: "fixture-ocr",
    });

    expect(result.products).toHaveLength(2);
    expect(db.state.auth.token).toBe("fresh-token");
    expect(calls.filter((url) => url.endsWith("/api/User/Login"))).toHaveLength(1);
  });
});
