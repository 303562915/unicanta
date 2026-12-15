// Private identity half on the edge.
//
// The old identity is two things: a random 32-hex token the phone keeps (DeviceIdentity.kt) and a
// device key it computes from ANDROID_ID + build fingerprint. Supabase stores both in the clear and
// answers `identity_bind` / `private.identity_of` from them. D1 must never do that: the projection
// it will eventually serve is public, and a leaked token is the account. So the only thing that
// crosses into D1 is an HMAC-SHA-256 fingerprint keyed by a Worker secret, and the only thing that
// comes back out is a user id plus a display name.
//
// Nothing here reads or writes a Supabase row, and no public `/api/v1/*` route exposes any of it.
// The three operations are idempotent: `hmacFingerprint` is a pure function of (secret, kind, value),
// `resolveIdentity` only reads, and `identityBind` writes with `ON CONFLICT ... DO NOTHING` and then
// re-reads the winner, so a repeated call cannot create a second row or a second user id.

/** Supabase refuses tokens shorter than 8 (`identity_bind`, `user_login`, `identity_code_set`). */
export const TOKEN_MIN_LENGTH = 8;
/** Supabase stores `left(p_token, 120)`; hashing more than that would split one identity in two. */
export const TOKEN_STORED_LENGTH = 120;
/** Supabase stores `left(btrim(p_device_key), 128)`. */
export const DEVICE_KEY_STORED_LENGTH = 128;
/** A recovery code is user-chosen; Supabase only requires 8. The cap keeps a paste bounded. */
export const RECOVERY_CODE_STORED_LENGTH = 200;
/** Same floor as `SYNC_SECRET`: a short HMAC key is a guessable HMAC key. */
export const IDENTITY_SECRET_MIN_LENGTH = 32;
/** How many fingerprint hex characters the derived shadow user id is built from. */
export const DERIVED_ID_HEX_LENGTH = 12;
const MAX_BODY_BYTES = 8 * 1024;

const KIND_LENGTHS = new Map([
  ["token", TOKEN_STORED_LENGTH],
  ["device_key", DEVICE_KEY_STORED_LENGTH],
  ["recovery", RECOVERY_CODE_STORED_LENGTH],
]);

const FINGERPRINT_SELECT_SQL = `
  SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint WHERE fingerprint = ?
`;
const FINGERPRINT_INSERT_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, ?, ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;
const FINGERPRINT_TOUCH_SQL = `
  UPDATE identity_credential_fingerprint SET last_seen_at = ? WHERE fingerprint = ?
`;
const PRINCIPAL_SELECT_SQL = `
  SELECT user_id, display_name FROM identity_principal WHERE user_id = ?
`;
const PRINCIPAL_INSERT_SQL = `
  INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO NOTHING
`;
const PRINCIPAL_TOUCH_SQL = `
  UPDATE identity_principal SET last_seen_at = ? WHERE user_id = ?
`;
const TOKEN_OWNER_SQL = `
  SELECT fingerprint FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind = 'token' LIMIT 1
`;
const RESOLVE_SQL = `
  SELECT f.user_id AS user_id, coalesce(p.display_name, '') AS display_name
    FROM identity_credential_fingerprint f
    LEFT JOIN identity_principal p ON p.user_id = f.user_id
   WHERE f.fingerprint = ? AND f.kind = 'token'
`;

/** No usable `IDENTITY_HMAC_SECRET`. Every identity route must answer 503 and do nothing else. */
export class IdentityNotConfiguredError extends Error {
  constructor() {
    super("identity_not_configured");
    this.name = "IdentityNotConfiguredError";
    this.code = "identity_not_configured";
  }
}

function replyJson(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/**
 * Whether the HMAC key is usable at all.
 *
 * Missing, empty, non-string or shorter than IDENTITY_SECRET_MIN_LENGTH all count as unconfigured.
 * There is deliberately no fallback: an empty key would still produce a stable "fingerprint" that
 * anybody can compute, which is strictly worse than failing closed.
 */
export function identityConfigured(env) {
  const secret = env?.IDENTITY_HMAC_SECRET;
  return typeof secret === "string" && secret.length >= IDENTITY_SECRET_MIN_LENGTH;
}

function secretOf(env) {
  if (!identityConfigured(env)) throw new IdentityNotConfiguredError();
  return env.IDENTITY_HMAC_SECRET;
}

/**
 * HMAC-SHA-256(secret, "<kind>\u0000<trimmed value>") as 64 lowercase hex characters.
 *
 * The value is trimmed and capped per kind before hashing, mirroring the truncation Supabase applies
 * when it stores the credential. The kind is part of the message, so the same string used as a token
 * and as a device key produces two unrelated digests (no cross-kind lookup).
 *
 * Throws IdentityNotConfiguredError when the secret is unusable — never hashes with an empty key.
 */
export async function hmacFingerprint(secret, kind, value) {
  if (typeof secret !== "string" || secret.length < IDENTITY_SECRET_MIN_LENGTH) {
    throw new IdentityNotConfiguredError();
  }
  const limit = KIND_LENGTHS.get(kind);
  if (!limit) throw new TypeError(`unknown credential kind: ${String(kind)}`);

  const trimmed = String(value ?? "").trim().slice(0, limit);
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("HMAC", key, encoder.encode(`${kind}\u0000${trimmed}`));
  return Array.from(new Uint8Array(signature), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * The shadow user id for a token fingerprint: the first 12 hex characters read as a number.
 *
 * This exists only so the shadow table has a stable key without inventing a second sequence and
 * without rewriting any Supabase id. It is 48 bits, so two different tokens could in principle land
 * on the same id; `identityBind` refuses that case (409) instead of silently merging two people.
 * A real import replaces this with the original `canta_users.id` values.
 */
export function deriveUserId(fingerprint) {
  if (typeof fingerprint !== "string" || !/^[0-9a-f]{64}$/.test(fingerprint)) return "";
  const head = fingerprint.slice(0, DERIVED_ID_HEX_LENGTH);
  const value = BigInt(`0x${head}`);
  // "0" is not a user id anywhere in this system (Supabase starts at 10000), and the STRICT CHECK
  // wants at least one digit. The odds are 2^-48; this is just so the row is always representable.
  return (value === 0n ? 1n : value).toString(10);
}

function credentialFromRequest(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  const header = request.headers.get("X-Canta-Token");
  return typeof header === "string" ? header.trim() : "";
}

async function constantTimeSecretEqual(left, right) {
  const encoder = new TextEncoder();
  const [leftDigest, rightDigest] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(left)),
    crypto.subtle.digest("SHA-256", encoder.encode(right)),
  ]);
  const a = new Uint8Array(leftDigest);
  const b = new Uint8Array(rightDigest);
  let difference = 0;
  for (let index = 0; index < a.length; index += 1) difference |= a[index] ^ b[index];
  return difference === 0 && left.length === right.length;
}

/**
 * The same service gate as `POST /internal/v1/comment-events`: `SYNC_SECRET` plus a matching
 * `X-Comment-Sync-Secret` header. These routes are for service callers only; nothing reachable from
 * a client app and nothing under `/api/v1/*`.
 */
async function serviceAuthorized(request, env) {
  const configured = env?.SYNC_SECRET;
  const supplied = request.headers.get("X-Comment-Sync-Secret");
  if (typeof configured !== "string" || configured.length < 32) return false;
  if (typeof supplied !== "string" || supplied.length < 32) return false;
  return constantTimeSecretEqual(supplied, configured);
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

async function displayNameOf(env, userId) {
  const row = await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(userId).first();
  return row?.display_name ?? "";
}

async function touch(env, { fingerprint, userId, now }) {
  if (fingerprint) await env.DB.prepare(FINGERPRINT_TOUCH_SQL).bind(now, fingerprint).run();
  if (userId) await env.DB.prepare(PRINCIPAL_TOUCH_SQL).bind(now, userId).run();
}

/** The rows for one identity, written in one D1 batch so a principal never half-exists. */
function bindStatements(env, { userId, fingerprint, now }) {
  return [
    env.DB.prepare(PRINCIPAL_INSERT_SQL).bind(userId, "", now, now),
    env.DB.prepare(FINGERPRINT_INSERT_SQL).bind(fingerprint, userId, "token", now, now),
  ];
}

/**
 * Which identity this request speaks for, or null when the credential is unknown.
 *
 * Reads `Authorization: Bearer <token>` (falling back to `X-Canta-Token`), hashes it, and looks the
 * fingerprint up as a `token`. A token shorter than 8 characters cannot be one we issued, so it is
 * "unknown" rather than an error — the same answer `private.identity_of` gives. A known token with
 * no principal row still resolves: the fingerprint row is the binding.
 *
 * Throws IdentityNotConfiguredError when the secret is missing. There is no fallback path that
 * answers "unknown" for a misconfigured Worker, because a caller cannot tell that apart from a
 * genuinely unknown token.
 */
export async function resolveIdentity(request, env) {
  const secret = secretOf(env);
  if (!hasD1(env)) return null;

  const token = credentialFromRequest(request);
  if (token.length < TOKEN_MIN_LENGTH) return null;

  const fingerprint = await hmacFingerprint(secret, "token", token);
  const row = await env.DB.prepare(RESOLVE_SQL).bind(fingerprint).first();
  if (!row) return null;
  return { userId: row.user_id, displayName: row.display_name ?? "" };
}

/**
 * `POST /internal/v1/identity-bind` — body `{ "token": "...", "deviceKey": "..." }` (deviceKey
 * optional), both from the body, never from a query string.
 *
 * Semantics copied from `public.identity_bind` in `20261119110000_device_identity.sql`, minus
 * everything that returns a credential:
 *   * device key already bound -> the token that got there first wins. The caller's new token is
 *     *not* recorded, exactly like Supabase's caller dropping it; the answer is the owner's id.
 *   * fresh device key -> bound to the fingerprint of the current token, then the identity is
 *     returned. Two installs racing: the insert that wins is what the loser re-reads, so both get
 *     the same answer.
 *   * no device key -> identify by token alone (web builds have no stable device value).
 *
 * The response is `{ userId, displayName, source: "cloudflare", via }` and never contains the token,
 * the device key, a fingerprint or a hash. `source` tells the client this is a shadow identity that
 * Supabase does not know about yet.
 */
export async function identityBind(request, env) {
  if (request.method !== "POST") {
    return replyJson({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  if (!(await serviceAuthorized(request, env))) return replyJson({ error: "unauthorized" }, 401);
  if (!hasD1(env)) return replyJson({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return replyJson({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return replyJson({ error: "unsupported_media_type" }, 415);
  }

  const body = await readJson(request);
  if (body.tooLarge) return replyJson({ error: "payload_too_large" }, 413);
  if (body.invalid) return replyJson({ error: "invalid_json" }, 400);
  const payload = body.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return replyJson({ error: "invalid_body" }, 400);
  }
  const keys = Object.keys(payload);
  if (keys.some((key) => key !== "token" && key !== "deviceKey")) {
    return replyJson({ error: "invalid_body" }, 400);
  }
  if (typeof payload.token !== "string") return replyJson({ error: "invalid_body" }, 400);
  if (payload.deviceKey !== undefined && typeof payload.deviceKey !== "string") {
    return replyJson({ error: "invalid_body" }, 400);
  }

  const token = payload.token.trim();
  if (token.length < TOKEN_MIN_LENGTH) return replyJson({ error: "token_too_short" }, 400);
  // Supabase trims and caps the device key; doing the same keeps "the same device" meaning the same
  // thing on both sides.
  const deviceKey = (payload.deviceKey ?? "").trim().slice(0, DEVICE_KEY_STORED_LENGTH);

  const secret = secretOf(env);
  const tokenFingerprint = await hmacFingerprint(secret, "token", token);
  const userId = deriveUserId(tokenFingerprint);
  const deviceFingerprint = deviceKey === "" ? null : await hmacFingerprint(secret, "device_key", deviceKey);
  const now = new Date().toISOString();

  const shadow = (resolvedUserId, via) => ({
    userId: resolvedUserId,
    displayName: "",
    source: "cloudflare",
    via,
  });

  try {
    if (deviceFingerprint) {
      const existing = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(deviceFingerprint).first();
      if (existing?.kind === "device_key") {
        // The token that reached this device first wins; the one in this request is dropped.
        await touch(env, { fingerprint: deviceFingerprint, userId: existing.user_id, now });
        return replyJson(
          { ...shadow(existing.user_id, "device"), displayName: await displayNameOf(env, existing.user_id) },
          200,
        );
      }

      // Fresh device key. Claim it with this token's identity, then re-read: if another install won
      // the insert, its identity is the answer and this token's fingerprint is never written (the
      // loser must not leave a token resolving to a ghost user).
      await env.DB.prepare(FINGERPRINT_INSERT_SQL)
        .bind(deviceFingerprint, userId, "device_key", now, now)
        .run();
      const claimed = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(deviceFingerprint).first();
      if (!claimed) return replyJson({ error: "bind_failed" }, 503);
      if (claimed.user_id !== userId) {
        await touch(env, { fingerprint: deviceFingerprint, userId: claimed.user_id, now });
        return replyJson(
          { ...shadow(claimed.user_id, "device"), displayName: await displayNameOf(env, claimed.user_id) },
          200,
        );
      }
    }

    // Fail closed on a derived-id collision: the same numeric id already holds a different token.
    const owner = await env.DB.prepare(TOKEN_OWNER_SQL).bind(userId).first();
    if (owner && owner.fingerprint !== tokenFingerprint) {
      return replyJson({ error: "identity_conflict" }, 409);
    }

    await env.DB.batch(bindStatements(env, { userId, fingerprint: tokenFingerprint, now }));

    const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(tokenFingerprint).first();
    if (!written || written.user_id !== userId) {
      // Someone else claimed this fingerprint between the read and the write: their answer stands.
      return written
        ? replyJson({ ...shadow(written.user_id, deviceFingerprint ? "device" : "token"), displayName: await displayNameOf(env, written.user_id) }, 200)
        : replyJson({ error: "bind_failed" }, 503);
    }

    await touch(env, { userId, now });
    return replyJson(
      { ...shadow(userId, deviceFingerprint ? "device" : "token"), displayName: await displayNameOf(env, userId) },
      200,
    );
  } catch {
    // Never echo the D1 exception: it can carry SQL text and bound values.
    return replyJson({ error: "bind_failed" }, 503);
  }
}

/**
 * `GET|POST /internal/v1/identity-resolve` — the read side, for a service caller that already holds
 * the credential. Answer is `{ userId, displayName, source }` or `404 identity_not_found`.
 *
 * It exists so the shadow table can be exercised end to end without opening anything public: there
 * is no `/api/v1/*` route that reveals whether a token exists.
 */
export async function identityResolve(request, env) {
  if (request.method !== "GET" && request.method !== "POST") {
    return replyJson({ error: "method_not_allowed" }, 405, { Allow: "GET, POST" });
  }
  if (!(await serviceAuthorized(request, env))) return replyJson({ error: "unauthorized" }, 401);
  if (!hasD1(env)) return replyJson({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return replyJson({ error: "identity_not_configured" }, 503);

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return replyJson({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return replyJson({ error: "identity_not_found" }, 404);

  return replyJson(
    { userId: identity.userId, displayName: identity.displayName, source: "cloudflare" },
    200,
  );
}
