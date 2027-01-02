// Pages Functions 入口的方法转发回归：线上客户端真正请求的是 `edge-pages/functions`，
// 这里直接调 `onRequest`，确保读写同路的路由没有退化成「只有快照读、POST 一律 405」。
import { describe, expect, it } from "vitest";

import { onRequest as levelFixes } from "../../edge-pages/functions/api/v1/level-fixes.js";
import { onRequest as updateReports } from "../../edge-pages/functions/api/v1/update-reports.js";

async function call(handler, path, method, body) {
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers: body === undefined ? undefined : { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return handler({ request, env: {} });
}

describe("Pages Functions 路由方法转发", () => {
  it("level-fixes 的 POST 先交给写侧，GET 仍回落快照读侧", async () => {
    const post = await call(levelFixes, "/api/v1/level-fixes", "POST", {});
    expect(post.status).toBe(503);
    expect((await post.json()).error).toBe("service_unavailable");

    const get = await call(levelFixes, "/api/v1/level-fixes", "GET");
    expect(get.status).toBe(503);
    expect((await get.json()).error).toBe("not_ready");

    const put = await call(levelFixes, "/api/v1/level-fixes", "PUT");
    expect(put.status).toBe(405);
    expect(put.headers.get("Allow")).toBe("POST");
  });

  it("update-reports 无读侧时返回与 Worker 一致的 501，而不是 undefined", async () => {
    const get = await call(updateReports, "/api/v1/update-reports", "GET");
    expect(get.status).toBe(501);
    expect((await get.json()).error).toBe("not_implemented");

    const post = await call(updateReports, "/api/v1/update-reports", "POST", {});
    expect(post.status).toBe(503);
    expect((await post.json()).error).toBe("service_unavailable");
  });
});
