-- Private half of the identity migration. Shadow-only: no read or write path uses these tables yet,
-- and no public route may serve them.
--
-- What is stored here is a *fingerprint*, never a credential:
--   * a token, a device key and a recovery code enter the Worker in the request body (or one header)
--     and leave it only as an HMAC-SHA-256 digest computed with env.IDENTITY_HMAC_SECRET
--     (see src/identity.js). The secret is the `wrangler secret put IDENTITY_HMAC_SECRET` value and
--     is never written into this repository;
--   * there is deliberately no column anywhere below that can hold a token, a device key, a recovery
--     code in the clear, an ANDROID_ID, or a session secret. A digest column is the whole surface;
--   * recovery *verifiers* (bcrypt) stay in Supabase (`private.identity_codes`) during the shadow
--     phase. This migration does not copy them: the only credential material accepted here is a
--     fingerprint, and `kind = 'recovery'` is reserved so a later phase can store a hash of an
--     already-verified code without changing this schema again;
--   * bans keep `user_id` + `reason` only, matching what `public.banned_identities()` already makes
--     public. Tokens and device keys are *how* a ban is enforced in Supabase; putting them in a
--     Cloudflare table would move that enforcement detail next to a public read surface.
--
-- `user_id` is TEXT because the Supabase primary key is a bigint and JS must not round it. It is
-- never re-issued: in the shadow phase it is derived from the token fingerprint (src/identity.js
-- deriveUserId), so no second numbering scheme exists and no Supabase id is rewritten. A real
-- import will write the original `canta_users.id` values here unchanged.
--
-- No FOREIGN KEY clauses on purpose: D1/SQLite foreign keys are off unless every connection turns
-- them on, so a reference would be enforced in one environment and not the other. Ordering is
-- enforced in code instead (principal row before its fingerprint rows) and an orphan principal is
-- harmless — nothing can resolve to it without a fingerprint row.
--
-- Timestamps are canonical UTC milliseconds (`toISOString()`), matching what the Worker writes.

CREATE TABLE IF NOT EXISTS identity_principal (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  -- Publicly displayable fields only. Everything else stays out of this table.
  display_name TEXT NOT NULL DEFAULT '' CHECK (length(display_name) <= 64),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 24
    AND substr(created_at, 5, 1) = '-' AND substr(created_at, 8, 1) = '-'
    AND substr(created_at, 11, 1) = 'T'
    AND substr(created_at, 14, 1) = ':' AND substr(created_at, 17, 1) = ':'
    AND substr(created_at, 20, 1) = '.' AND substr(created_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  last_seen_at TEXT NOT NULL CHECK (
    length(last_seen_at) = 24
    AND substr(last_seen_at, 5, 1) = '-' AND substr(last_seen_at, 8, 1) = '-'
    AND substr(last_seen_at, 11, 1) = 'T'
    AND substr(last_seen_at, 14, 1) = ':' AND substr(last_seen_at, 17, 1) = ':'
    AND substr(last_seen_at, 20, 1) = '.' AND substr(last_seen_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_seen_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- The only place a credential touches this database, and it touches it as a digest.
--
-- `fingerprint` is HMAC-SHA-256(secret, "<kind>\x00<value>") in lowercase hex — 64 characters, no
-- padding, no prefix. Domain separation by `kind` means the same string used as a token and as a
-- device key yields two unrelated digests. The value is trimmed and length-capped before hashing
-- (token 120, device_key 128) to match what Supabase stores (`left(p_token,120)`,
-- `left(btrim(p_device_key),128)`), so the two systems agree on what "the same credential" means.
--
-- `kind` is a CHECK-constrained set: an unknown kind is a programming error, not data.
CREATE TABLE IF NOT EXISTS identity_credential_fingerprint (
  fingerprint TEXT PRIMARY KEY NOT NULL CHECK (
    length(fingerprint) = 64 AND fingerprint NOT GLOB '*[^0-9a-f]*'
  ),
  user_id TEXT NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  kind TEXT NOT NULL CHECK (kind IN ('token', 'device_key', 'recovery')),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 24
    AND substr(created_at, 5, 1) = '-' AND substr(created_at, 8, 1) = '-'
    AND substr(created_at, 11, 1) = 'T'
    AND substr(created_at, 14, 1) = ':' AND substr(created_at, 17, 1) = ':'
    AND substr(created_at, 20, 1) = '.' AND substr(created_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  last_seen_at TEXT NOT NULL CHECK (
    length(last_seen_at) = 24
    AND substr(last_seen_at, 5, 1) = '-' AND substr(last_seen_at, 8, 1) = '-'
    AND substr(last_seen_at, 11, 1) = 'T'
    AND substr(last_seen_at, 14, 1) = ':' AND substr(last_seen_at, 17, 1) = ':'
    AND substr(last_seen_at, 20, 1) = '.' AND substr(last_seen_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(last_seen_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- Privately recorded bans: who and why, nothing about how it is enforced.
-- Public projection of the same facts is Supabase `public.banned_identities()` (id / reason / at).
CREATE TABLE IF NOT EXISTS identity_ban (
  user_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 200),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 24
    AND substr(created_at, 5, 1) = '-' AND substr(created_at, 8, 1) = '-'
    AND substr(created_at, 11, 1) = 'T'
    AND substr(created_at, 14, 1) = ':' AND substr(created_at, 17, 1) = ':'
    AND substr(created_at, 20, 1) = '.' AND substr(created_at, 24, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  )
) STRICT;

-- Lookups actually performed:
--   1. resolve / bind by credential        -> the PRIMARY KEY on `fingerprint`
--   2. "which credentials does this user hold" (conflict guard, later rotation/ban checks)
--                                          -> (user_id, kind)
-- No other index: nothing else is queried.
CREATE INDEX IF NOT EXISTS identity_credential_user_idx
  ON identity_credential_fingerprint(user_id, kind);

-- Deliberately insert no rows. The shadow tables start empty: they describe no one until an import
-- or a bind writes them, and no route outside /internal/v1/* can read them.
