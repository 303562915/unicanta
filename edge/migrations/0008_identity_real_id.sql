-- Real (Supabase) user id for a token fingerprint.
--
-- Why a second table instead of a column on identity_principal:
--
--   * `identity_principal.user_id` is the row key, and today it holds a *derived* shadow id
--     (`deriveUserId` = the first 12 hex characters of the token fingerprint, src/identity.js).
--     Turning it into the real `canta_users.id` would mean re-keying all 10,891 existing rows
--     *and* the 22,753 fingerprint rows that point at them, in one migration, on a live table.
--     A wrong re-key there silently re-points comments, plans and bans at another person.
--   * A side table can be filled incrementally (import-identity.mjs) and is additive: an empty
--     alias table means "no real id known", which is exactly the shadow phase we are in, and the
--     Worker then falls back to `deriveUserId` unchanged.
--   * The lookup key is the credential fingerprint, not the shadow id, so the alias survives even
--     if a shadow id was already derived with different parameters later.
--
-- Trade-off of the side table: two rows describe one principal, so a reader must join through
-- `identity_credential_fingerprint` (fingerprint -> alias.real_user_id). That join is a single
-- primary-key hit and the Worker already reads the fingerprint row, so it costs one extra query per
-- bind — not per resolve.
--
-- `real_user_id` is INTEGER here while `identity_principal.user_id` is TEXT: Supabase ids are a
-- bigint well inside the 64-bit SQLite range, and INTEGER keeps the `real_user_id > 0` CHECK honest
-- (a text column would accept "0x10" or ","). The Worker converts to string at the response edge
-- because the client contract says `userId` is numeric text.
--
-- `at` is epoch milliseconds (not the canonical ISO TEXT the 0005 tables use) because it is written
-- by the importer straight from Postgres `extract(epoch …) * 1000`, so a re-run reproduces the exact
-- same value and the upsert can be guarded by "value changed" — that is what keeps `changes=0`.
--
-- No FOREIGN KEY, same reason as 0005: D1/SQLite foreign keys are per-connection, so a reference
-- would be enforced in one environment and silently ignored in another.
--
-- Nothing here can hold a credential: the only key is a 64-hex HMAC digest.

CREATE TABLE IF NOT EXISTS identity_principal_alias (
  fingerprint TEXT PRIMARY KEY NOT NULL CHECK (
    length(fingerprint) = 64 AND fingerprint NOT GLOB '*[^0-9a-f]*'
  ),
  real_user_id INTEGER NOT NULL CHECK (real_user_id > 0),
  -- Where the mapping came from: 'legacy_import' (import-identity.mjs) today, so a later source can
  -- be told apart instead of being overwritten blindly.
  source TEXT NOT NULL CHECK (length(source) BETWEEN 1 AND 32),
  -- Epoch milliseconds, source-derived (never `now()`): see the note above about idempotency.
  at INTEGER NOT NULL CHECK (at > 0)
) STRICT;

-- Lookups actually performed:
--   1. bind by token fingerprint -> the PRIMARY KEY on `fingerprint`
--   2. "is this id a real imported one" (the `derived` flag in the bind response), and the importer's
--      own audit of one id -> real_user_id
CREATE INDEX IF NOT EXISTS identity_principal_alias_user_idx
  ON identity_principal_alias(real_user_id);

-- Empty on purpose: an absent row means "real id unknown", and the Worker then derives a shadow id
-- exactly as it did before this table existed.
