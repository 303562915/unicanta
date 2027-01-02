import { syncHaokaCatalog } from "./haoka-catalog.js";
import { notifyHaokaWatchers } from "./haoka-watches.js";

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/**
 * POST /api/v1/haoka-sync — accepts a snapshot fetched by the scheduled GitHub Action.
 * The Worker can write D1 and send mail even when its own egress cannot reach the 172 origin.
 */
export async function haokaSync(request, env = {}) {
  if (request.method !== "POST" && request.method !== "GET") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  const expected = String(env.HAOKA_SYNC_SECRET || "");
  const supplied = String(request.headers.get("X-Haoka-Sync-Secret") || "");
  if (!expected || supplied !== expected) return json({ error: "unauthorized" }, 401);

  if (request.method === "GET") {
    try {
      const row = await env.DB.prepare(
        "SELECT products_json FROM haoka_catalog_snapshot WHERE id = 1",
      ).first();
      let raw = [];
      try {
        const parsed = JSON.parse(String(row?.products_json || "[]"));
        raw = Array.isArray(parsed) ? parsed : Array.isArray(parsed?.products) ? parsed.products : [];
      } catch {
        raw = [];
      }
      return json({
        ok: true,
        products: raw
          .filter((item) => item?.id)
          .map((item) => ({
            id: String(item.id),
            image: String(item.image || ""),
            imageBed: String(item.imageBed || ""),
          })),
      });
    } catch (error) {
      console.warn(JSON.stringify({
        task: "haoka_sync_images",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
      return json({ error: "snapshot_read_failed" }, 503);
    }
  }

  let snapshot;
  try {
    snapshot = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!snapshot || typeof snapshot !== "object" || !Array.isArray(snapshot.products)) {
    return json({ error: "invalid_snapshot" }, 400);
  }
  if (!Array.isArray(snapshot.categories?.mobile) || !Array.isArray(snapshot.categories?.broadband)) {
    return json({ error: "invalid_categories" }, 400);
  }
  if (snapshot.products.length > 6000 || snapshot.categories.mobile.length + snapshot.categories.broadband.length > 12000) {
    return json({ error: "snapshot_too_large" }, 413);
  }
  const synced = await syncHaokaCatalog(env, { snapshot, force: true });
  if (!synced.ok) return json({ ok: false, error: synced.error }, 500);
  const notified = await notifyHaokaWatchers(env).catch(() => ({ ok: false, error: "notify_failed" }));
  return json({ ok: true, generation: synced.generation, events: synced.events, notified });
}
