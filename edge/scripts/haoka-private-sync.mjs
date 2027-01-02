#!/usr/bin/env node
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { fetchPrivateCatalog } from "../src/haoka-private.js";
import { installHaokaCurlProxy } from "./haoka-curl-fetch.mjs";
import { fetchHaokaPublicCatalog } from "./haoka-public-catalog.mjs";
import { mirrorHaokaImage } from "./haoka-image-mirror.mjs";

const haokaProxy = String(process.env.HAOKA_PROXY || "").trim();
if (haokaProxy) installHaokaCurlProxy(haokaProxy);

const syncUrl = String(process.env.HAOKA_SYNC_URL || "https://unicanta-edge.pages.dev/api/v1/haoka-sync").trim();
const syncSecret = String(process.env.HAOKA_SYNC_SECRET || "").trim();
if (!syncSecret) throw new Error("HAOKA_SYNC_SECRET is required");

// fetchPrivateCatalog only needs the auth row from D1. This one-shot action keeps the
// short-lived session in memory (optionally in a local cache file) and never prints the token.
const tokenFile = String(process.env.HAOKA_TOKEN_FILE || "").trim();
let auth = { token: "", expires_at: 0 };
if (tokenFile && existsSync(tokenFile)) {
  try {
    const saved = JSON.parse(readFileSync(tokenFile, "utf8"));
    if (saved && typeof saved.token === "string") {
      auth = { token: saved.token, expires_at: Number(saved.expires_at || 0) };
    }
  } catch {
    auth = { token: "", expires_at: 0 };
  }
}
const saveToken = () => {
  if (!tokenFile) return;
  try {
    writeFileSync(tokenFile, JSON.stringify(auth), { mode: 0o600 });
  } catch {
    // The sync can still finish with the in-memory session.
  }
};
const memoryDb = {
  prepare(sql) {
    let args = [];
    const statement = {
      bind(...values) { args = values; return statement; },
      async first() {
        if (sql.includes("SELECT token, expires_at")) return auth.token ? { ...auth } : null;
        return null;
      },
      async run() {
        if (sql.includes("INSERT INTO haoka_private_auth")) {
          auth.token = String(args[0] || "");
          auth.expires_at = Number(args[1] || 0);
          saveToken();
        }
        return { success: true };
      },
    };
    return statement;
  },
};

async function loadExistingImages() {
  try {
    const url = new URL(syncUrl);
    url.searchParams.set("images", "1");
    const response = await fetch(url, {
      headers: {
        "X-Haoka-Sync-Secret": syncSecret,
        "User-Agent": "UniCanta/haoka-sync",
      },
    });
    if (!response.ok) return null;
    const body = await response.json().catch(() => ({}));
    if (!body.ok || !Array.isArray(body.products)) return null;
    return new Map(body.products.map((item) => [String(item.id), item]));
  } catch {
    return null;
  }
}

async function mapLimit(items, limit, worker) {
  let index = 0;
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => {
    for (;;) {
      const current = index++;
      if (current >= items.length) return;
      await worker(items[current]);
    }
  }));
}

async function enrichSnapshot(snapshot) {
  if (!haokaProxy) return;
  try {
    const publicProducts = await fetchHaokaPublicCatalog(haokaProxy);
    let matched = 0;
    for (const product of snapshot.products || []) {
      const publicItem = publicProducts.get(String(product.id));
      if (publicItem) {
        Object.assign(product, publicItem);
        matched++;
      }
    }
    console.log(JSON.stringify({ task: "haoka_public_enrich", ok: true, matched, total: publicProducts.size }));
  } catch (error) {
    console.warn(JSON.stringify({
      task: "haoka_public_enrich",
      ok: false,
      error: String(error?.message || error).slice(0, 120),
    }));
  }

  const previous = await loadExistingImages();
  if (!previous) {
    console.warn(JSON.stringify({ task: "haoka_image_mirror", ok: false, error: "snapshot_images_unavailable" }));
    return;
  }
  const tasks = [];
  for (const product of snapshot.products || []) {
    const old = previous.get(String(product.id));
    if (old && old.image === product.image && old.imageBed) {
      product.imageBed = old.imageBed;
      continue;
    }
    if (product.image) tasks.push(product);
  }
  let uploaded = 0;
  let failed = 0;
  await mapLimit(tasks, 4, async (product) => {
    const url = await mirrorHaokaImage(product.image, product.id, haokaProxy);
    if (url) {
      product.imageBed = url;
      uploaded++;
    } else {
      failed++;
    }
  });
  console.log(JSON.stringify({ task: "haoka_image_mirror", ok: true, uploaded, failed, reused: (snapshot.products?.length || 0) - tasks.length }));
}

async function fetchCatalogWithRetry() {
  let lastError;
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      return await fetchPrivateCatalog({
        ...process.env,
        DB: memoryDb,
      });
    } catch (error) {
      lastError = error;
      const message = String(error?.message || error);
      const retryable = /haoka_private_(network|count_changed|incomplete|request_limit)/.test(message);
      if (!retryable || attempt === 2) throw error;
      await new Promise((resolve) => setTimeout(resolve, 5000));
    }
  }
  throw lastError;
}

const snapshot = await fetchCatalogWithRetry();
await enrichSnapshot(snapshot);
const response = await fetch(syncUrl, {
  method: "POST",
  headers: {
    "Content-Type": "application/json",
    "X-Haoka-Sync-Secret": syncSecret,
    "User-Agent": "UniCanta/haoka-sync",
  },
  body: JSON.stringify(snapshot),
});
const body = await response.json().catch(() => ({}));
if (!response.ok || body.ok !== true) {
  throw new Error(`haoka_sync_failed:${response.status}:${String(body.error || "").slice(0, 80)}`);
}
console.log(JSON.stringify({
  ok: true,
  products: snapshot.products.length,
  mobile: snapshot.categories.mobile.length,
  broadband: snapshot.categories.broadband.length,
  newProducts: Array.isArray(snapshot.newProducts) ? snapshot.newProducts.length : 0,
  generation: body.generation,
  events: body.events,
}));
