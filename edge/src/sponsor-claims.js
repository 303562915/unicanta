// Sponsor declarations are private until a maintainer confirms the payment.
import { identityConfigured, resolveIdentity } from "./identity.js";

const MAX_BODY_BYTES = 4096;
const MAX_AMOUNT = 100000;
const CLAIM_LIMIT = 30;
const HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: HEADERS });
}

function utc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function id(now = Date.now()) {
  return String(now * 1000 + (crypto.getRandomValues(new Uint32Array(1))[0] % 1000));
}

async function bodyOf(request) {
  const text = await request.text();
  if (text.length > MAX_BODY_BYTES) return null;
  try {
    const value = JSON.parse(text);
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
}

async function identityOf(request, env) {
  if (!identityConfigured(env)) return null;
  try {
    return await resolveIdentity(request, env);
  } catch {
    return null;
  }
}

async function isBanned(env, userId) {
  return Boolean(await env.DB.prepare("SELECT user_id FROM identity_ban WHERE user_id = ?").bind(userId).first());
}

async function submit(request, env) {
  const payload = await bodyOf(request);
  if (!payload) return json({ error: "invalid_json" }, 400);
  const amount = Number(payload.amount);
  if (!Number.isFinite(amount) || amount <= 0 || amount > MAX_AMOUNT) return json({ error: "invalid_amount" }, 400);
  if (payload.name !== undefined && typeof payload.name !== "string") return json({ error: "invalid_name" }, 400);
  if (payload.anonymous !== undefined && typeof payload.anonymous !== "boolean") return json({ error: "invalid_anonymous" }, 400);

  const identity = await identityOf(request, env);
  if (!identity) return json({ error: "identity_required" }, 401);
  if (await isBanned(env, identity.userId)) return json({ error: "banned" }, 403);

  const now = Date.now();
  const createdAt = utc(now);
  const roundedAmount = Math.round(amount * 100) / 100;
  const name = Array.from(String(payload.name ?? "").trim()).slice(0, 40).join("");
  for (let attempt = 0; attempt < 5; attempt += 1) {
    const claimId = id(now + attempt);
    try {
      await env.DB.prepare(
        `INSERT INTO sponsor_claims (id, owner, claimed_amount, name, anonymous, created_at)
         VALUES (?, ?, ?, ?, ?, ?)`,
      ).bind(claimId, identity.userId, roundedAmount, name, payload.anonymous === true ? 1 : 0, createdAt).run();
      return json({ id: Number(claimId), duplicate: false }, 200);
    } catch {
      // A colliding id is retried; schema/backend failures become a service error below.
    }
  }
  return json({ error: "write_failed" }, 503);
}

async function mine(request, env) {
  const identity = await identityOf(request, env);
  if (!identity) return json({ error: "identity_required" }, 401);
  const result = await env.DB.prepare(
    `SELECT id, claimed_amount, status, confirmed_amount, payment_time, created_at, reviewed_at
       FROM sponsor_claims WHERE owner = ? ORDER BY created_at DESC LIMIT ?`,
  ).bind(identity.userId, CLAIM_LIMIT).all();
  return json(result.results ?? []);
}

export async function sponsorClaims(request, env) {
  const url = new URL(request.url);
  if (!env || typeof env.DB?.prepare !== "function" || typeof env.DB?.batch !== "function") {
    return json({ error: "service_unavailable" }, 503);
  }
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (url.pathname === "/api/v1/sponsor-claims") return submit(request, env);
  if (url.pathname === "/api/v1/sponsor-claims/mine") return mine(request, env);
  return null;
}
