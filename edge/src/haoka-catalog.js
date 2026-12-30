import { fetchPrivateCatalog } from "./haoka-private.js";

const SHOP_ID = "10eb0e6a17528dd3";
const H5_BASE = "https://h5api.lot-ml.com";
const PAGE_SIZE = 20;
const MAX_PAGES = 200;
const MAX_SUBREQUESTS = 40;
const SYNC_INTERVAL_MS = 60 * 60 * 1000;
const WEB_PRODUCT_FIELDS = [
  "image", "imageBed", "commissionAmount", "commissionText", "commissionType", "maxMoney",
  "tags", "age1", "age2", "area", "disableArea", "publicTime", "category",
  "nowPrice", "oldPrice", "priceUnit", "generalData", "directData", "minutes",
  "keywords", "sales", "shareUrl", "taocan", "recommended",
];

function encodeQuery(params) {
  return Object.entries(params)
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
    .join("&");
}

function productId(item) {
  return String(item?.productIDStr || item?.productID || "").trim();
}

async function fetchPage(operator, page) {
  // 精选 returns every category; each operator is scanned independently so a product moving
  // between operators does not look like a shelf change.
  const url = `${H5_BASE}/api/ProductEn/Index2?${encodeQuery({
    Id: SHOP_ID, title: "", Province: "全部", City: "全部",
    PriceTime: "优惠时间", LiuLiang: "可用流量", Tonghua: "通话时长",
    Operator: operator, page, limit: PAGE_SIZE,
  })}`;
  const response = await fetch(url, { headers: { "User-Agent": "Canta/haoka-watch", Accept: "application/json" } });
  if (!response.ok) throw new Error(`haoka_http_${response.status}`);
  const body = await response.json();
  if (Number(body?.code) !== 0) throw new Error(`haoka_code_${body?.code}`);
  const items = Array.isArray(body?.data) ? body.data : null;
  const total = Number(body?.count ?? body?.total);
  if (!items || !Number.isFinite(total) || total < 0) throw new Error("haoka_bad_response");
  if (items.length > 0 && total === 0) throw new Error("haoka_bad_total");
  return { items, total };
}

/** Fetch every page before touching D1. Any incomplete or ambiguous scan keeps the old snapshot. */
async function fetchCompleteCatalog() {
  const out = new Map();
  let requests = 0;
  for (const [category, operators] of [["mobile", ["移动", "联通", "电信", "广电"]], ["broadband", ["宽带"]]]) {
    const ids = new Set();
    for (const operator of operators) {
      let total = null;
      let received = 0;
      for (let page = 1; page <= MAX_PAGES; page++) {
        requests++;
        if (requests > MAX_SUBREQUESTS) throw new Error("haoka_subrequest_limit");
        const { items, total: reported } = await fetchPage(operator, page);
        if (total === null) total = reported;
        else if (reported !== total) throw new Error("haoka_count_changed");
        received += items.length;
        for (const item of items) {
          const id = productId(item);
          if (!id || id.length > 160) throw new Error("haoka_bad_product");
          ids.add(id);
          if (!out.has(id)) {
            out.set(id, {
              id,
              name: String(item.name || "").trim().slice(0, 240),
              isp: String(item.isp || "").trim().slice(0, 40),
            });
          }
        }
        if (items.length === 0) {
          if (page * PAGE_SIZE < total) throw new Error("haoka_empty_page");
          break;
        }
        if (page * PAGE_SIZE >= total) break;
        if (page === MAX_PAGES) throw new Error("haoka_pagination_limit");
      }
      if (received !== total) throw new Error("haoka_incomplete_operator");
    }
    if (!ids.size) throw new Error("haoka_empty_category");
    out.set(`category:${category}`, [...ids]);
  }
  const categories = {
    mobile: out.get("category:mobile") || [],
    broadband: out.get("category:broadband") || [],
  };
  const products = [...out.entries()].filter(([id]) => !id.startsWith("category:")).map(([, item]) => item);
  if (!categories.mobile.length || !categories.broadband.length) throw new Error("haoka_empty_category");
  return { products, categories };
}

function parseJson(value, fallback) {
  try {
    const parsed = JSON.parse(String(value || ""));
    return parsed && typeof parsed === "object" ? parsed : fallback;
  } catch {
    return fallback;
  }
}

/** Publish a complete catalog generation and its category-level shelf-change events. */
export async function syncHaokaCatalog(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const now = new Date(options.now ?? Date.now());
  const meta = await env.DB.prepare(
    "SELECT generation, complete, last_attempt_at, last_success_at FROM haoka_catalog_meta WHERE id = 1",
  ).first();
  if (!options.force && meta?.last_success_at) {
    const elapsed = now.getTime() - new Date(meta.last_success_at).getTime();
    if (Number.isFinite(elapsed) && elapsed >= 0 && elapsed < SYNC_INTERVAL_MS) {
      return { ok: true, skipped: true, reason: "interval", generation: meta.generation };
    }
  }
  const attempt = now.toISOString();
  try {
    const hasPrivateUser = Boolean(env.HAOKA_USER);
    const hasPrivatePassword = Boolean(env.HAOKA_PASSWORD);
    if (hasPrivateUser !== hasPrivatePassword) throw new Error("haoka_private_credentials_incomplete");
    const privateConfigured = hasPrivateUser && hasPrivatePassword;
    const snapshot = options.snapshot
      || (privateConfigured ? await fetchPrivateCatalog(env) : await fetchCompleteCatalog());
    if (!snapshot.categories?.mobile?.length || !snapshot.categories?.broadband?.length) {
      throw new Error("haoka_empty_category");
    }
    const generation = Number(meta?.generation || 0) + 1;
    const baselineGeneration = Number(meta?.complete) === 1 ? Number(meta.generation) : 0;

    const products = new Map();
    for (const item of snapshot.products || []) {
      const id = String(item?.id || "").trim().slice(0, 160);
      if (!id) continue;
      const existing = products.get(id) || { id, name: "", isp: "" };
      if (!existing.name) existing.name = String(item?.name || "").trim().slice(0, 240);
      if (!existing.isp) existing.isp = String(item?.isp || "").trim().slice(0, 40);
      for (const field of WEB_PRODUCT_FIELDS) {
        const value = item?.[field];
        if (value !== undefined && value !== null && value !== "") existing[field] = value;
      }
      products.set(id, existing);
    }
    const categories = {
      mobile: [...new Set(snapshot.categories.mobile.map(String).filter(Boolean))],
      broadband: [...new Set(snapshot.categories.broadband.map(String).filter(Boolean))],
    };
    if (products.size > 5000 || categories.mobile.length + categories.broadband.length > 10000) {
      throw new Error("haoka_catalog_too_large");
    }
    const mobileIds = new Set(categories.mobile);
    for (const item of products.values()) {
      if (!item.category) item.category = mobileIds.has(item.id) ? "mobile" : "broadband";
    }

    let previousCategories = { mobile: [], broadband: [] };
    let previousProducts = new Map();
    const previousRecentIds = new Set();
    if (baselineGeneration > 0) {
      const previous = await env.DB.prepare(
        "SELECT products_json, categories_json FROM haoka_catalog_snapshot WHERE id = 1 AND generation = ?",
      ).bind(baselineGeneration).first();
      if (!previous) throw new Error("haoka_snapshot_missing");
      previousCategories = parseJson(previous.categories_json, {});
      if (!Array.isArray(previousCategories.mobile) || !Array.isArray(previousCategories.broadband)) {
        throw new Error("haoka_snapshot_invalid");
      }
      const previousRaw = parseJson(previous.products_json, []);
      const previousList = Array.isArray(previousRaw)
        ? previousRaw
        : Array.isArray(previousRaw?.products) ? previousRaw.products : [];
      for (const item of previousList) {
        if (item?.id) previousProducts.set(String(item.id), item);
      }
      const previousRecentRow = await env.DB.prepare(
        "SELECT new_products_json FROM haoka_private_recent WHERE id = 1",
      ).first();
      const previousRecent = parseJson(previousRecentRow?.new_products_json, []);
      if (Array.isArray(previousRecent)) {
        for (const item of previousRecent) {
          if (item?.id) previousRecentIds.add(String(item.id));
        }
      }
    }

    const events = [];
    if (baselineGeneration > 0) {
      for (const category of ["mobile", "broadband"]) {
        const currentIds = categories[category];
        const previousIds = new Set((previousCategories[category] || []).map(String));
        const currentSet = new Set(currentIds);
        for (const id of currentIds) {
          if (!previousIds.has(id)) {
            events.push({ category, kind: "added", product_id: id, name: products.get(id)?.name || "" });
          }
        }
        for (const id of previousIds) {
          if (!currentSet.has(id)) {
            events.push({
              category,
              kind: "removed",
              product_id: id,
              name: previousProducts.get(id)?.name || products.get(id)?.name || "",
            });
          }
        }
      }
    }

    const recentNew = Array.isArray(snapshot.newProducts) ? snapshot.newProducts.slice(0, 30) : [];
    if (baselineGeneration > 0) {
      const addedIds = new Set(events.filter((event) => event.kind === "added").map((event) => event.product_id));
      for (const item of recentNew) {
        const id = String(item?.id || "").trim();
        if (!id || previousRecentIds.has(id) || addedIds.has(id)) continue;
        events.push({
          category: item.category === "broadband" ? "broadband" : "mobile",
          kind: "added",
          product_id: id,
          name: String(item?.name || "").trim().slice(0, 240),
        });
      }
    }

    if (events.length > 2000) throw new Error("haoka_events_too_large");
    const db = env.DB;
    const statements = [
      db.prepare(
        `INSERT INTO haoka_catalog_meta (id, generation, complete, last_attempt_at, last_success_at, last_error, product_count)
         VALUES (1,?,1,?,?, '', ?)
         ON CONFLICT(id) DO UPDATE SET generation=excluded.generation, complete=1,
           last_attempt_at=excluded.last_attempt_at, last_success_at=excluded.last_success_at,
           last_error='', product_count=excluded.product_count`,
      ).bind(generation, attempt, attempt, products.size),
      db.prepare(
        `INSERT INTO haoka_catalog_snapshot (id, generation, products_json, categories_json, updated_at)
         VALUES (1,?,?,?,?)
         ON CONFLICT(id) DO UPDATE SET generation=excluded.generation,
           products_json=excluded.products_json, categories_json=excluded.categories_json,
           updated_at=excluded.updated_at`,
      ).bind(generation, JSON.stringify([...products.values()]), JSON.stringify(categories), attempt),
      db.prepare(
        `INSERT INTO haoka_private_recent (id, new_products_json, updated_at)
         VALUES (1,?,?)
         ON CONFLICT(id) DO UPDATE SET new_products_json=excluded.new_products_json, updated_at=excluded.updated_at`,
      ).bind(JSON.stringify(recentNew), attempt),
    ];
    if (events.length) {
      // One bound JSON parameter avoids D1's per-query parameter cap when a refresh changes
      // many products at once. The Worker's D1 runtime has SQLite JSON1 available.
      statements.push(db.prepare(
        `INSERT INTO haoka_catalog_events (category, kind, product_id, name, generation, baseline_generation, created_at)
         SELECT json_extract(value, '$.category'), json_extract(value, '$.kind'),
                json_extract(value, '$.product_id'), coalesce(json_extract(value, '$.name'), ''),
                ?, ?, ?
           FROM json_each(?)`,
      ).bind(generation, baselineGeneration, attempt, JSON.stringify(events)));
    }
    await db.batch(statements);
    return { ok: true, generation, products: products.size, events: events.length };
  } catch (error) {
    await env.DB.prepare(
      "INSERT INTO haoka_catalog_meta (id, generation, complete, last_attempt_at, last_error) VALUES (1,0,0,?,?) ON CONFLICT(id) DO UPDATE SET last_attempt_at=excluded.last_attempt_at, last_error=excluded.last_error",
    ).bind(attempt, String(error?.message || error).slice(0, 200)).run().catch(() => {});
    console.warn(JSON.stringify({ task: "haoka_catalog_sync", ok: false, error: String(error?.message || error).slice(0, 200) }));
    return { ok: false, error: String(error?.message || error).slice(0, 200) };
  }
}

/** One cron tick: hourly catalog sync + per-account email summaries. */
export async function runHaokaCron(env = {}, options = {}) {
  const { notifyHaokaWatchers } = await import("./haoka-watches.js");
  if (env.HAOKA_SYNC_EXTERNAL === "true") {
    // The scheduled GitHub Action fetches the private backend and posts a snapshot to
    // /api/v1/haoka-sync. This Worker still owns storage and email delivery.
    const notified = await notifyHaokaWatchers(env, options);
    return { synced: { ok: true, skipped: true, reason: "external" }, notified };
  }
  const synced = await syncHaokaCatalog(env, options);
  if (synced.skipped) {
    return { synced, notified: { ok: true, skipped: true, reason: "catalog_not_synced" } };
  }
  const notified = await notifyHaokaWatchers(env, options);
  return { synced, notified };
}
