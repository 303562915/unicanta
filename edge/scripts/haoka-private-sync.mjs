#!/usr/bin/env node
import { fetchPrivateCatalog } from "../src/haoka-private.js";

const syncUrl = String(process.env.HAOKA_SYNC_URL || "https://unicanta-edge.303562915.workers.dev/api/v1/haoka-sync").trim();
const syncSecret = String(process.env.HAOKA_SYNC_SECRET || "").trim();
if (!syncSecret) throw new Error("HAOKA_SYNC_SECRET is required");

// fetchPrivateCatalog only needs the auth row from D1. This one-shot action keeps the
// short-lived session in memory and never prints the token.
const auth = { token: "", expires_at: 0 };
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
        }
        return { success: true };
      },
    };
    return statement;
  },
};

const snapshot = await fetchPrivateCatalog({
  ...process.env,
  DB: memoryDb,
});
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
