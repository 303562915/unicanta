#!/usr/bin/env node
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { fetchPrivateCatalog } from "../src/haoka-private.js";
import { installHaokaCurlProxy } from "./haoka-curl-fetch.mjs";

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
