// 推荐目录的公开读接口：D1 里的一行 JSON 文档，客户端有网时读它并落盘缓存。
// 文档字段与旧的打包 recommended_apps.json 同形，老客户端升级后可直接替换数据源。
const PATH = "/api/v1/recommended-apps";
const CACHE_HEADERS = {
  "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};
const NO_STORE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};
const SELECT_CATALOG = "SELECT version, updated, payload FROM recommended_apps_catalog WHERE id = 'current'";

function jsonResponse(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: { ...NO_STORE_HEADERS, ...headers },
  });
}

/**
 * GET/HEAD /api/v1/recommended-apps
 *
 * 公开、无身份、只读。表或种子行还没有时返回 503，客户端会继续用磁盘缓存/内置保底。
 */
export async function readRecommendedApps(request, env) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return jsonResponse({ error: "method_not_allowed" }, 405, {
      ...NO_STORE_HEADERS,
      Allow: "GET, HEAD",
    });
  }
  if (typeof env?.DB?.prepare !== "function") {
    return jsonResponse({ error: "d1_not_configured" }, 503);
  }
  let row;
  try {
    row = await env.DB.prepare(SELECT_CATALOG).first();
  } catch {
    return jsonResponse({ error: "catalog_unavailable" }, 503);
  }
  if (!row || typeof row.payload !== "string" || row.payload.trim() === "") {
    return jsonResponse({ error: "catalog_not_ready" }, 503);
  }
  const headers = {
    ...CACHE_HEADERS,
    ETag: `"recommended-apps-${Number(row.version) || 0}-${String(row.updated || "").replace(/[^0-9A-Za-z_-]/g, "")}"`,
  };
  return new Response(request.method === "HEAD" ? null : row.payload, {
    status: 200,
    headers,
  });
}

export { PATH as RECOMMENDED_APPS_PATH };
