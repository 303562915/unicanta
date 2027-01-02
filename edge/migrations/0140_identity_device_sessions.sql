-- 0140: per-account device sessions for account security and remote device revocation.
-- Credentials remain HMAC fingerprints in identity_credential_fingerprint; the API only sees a
-- random opaque device_id. The private fingerprint -> device_id table is the single ownership map,
-- so an API id can never be mistaken for a device-key credential (or a hash exposed to clients).
-- Existing installations appear after their next identity-bind.

CREATE TABLE IF NOT EXISTS identity_device_session (
  device_id TEXT PRIMARY KEY NOT NULL CHECK (length(device_id) = 32 AND device_id NOT GLOB '*[^0-9a-f]*'),
  user_id TEXT NOT NULL CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  device_name TEXT NOT NULL DEFAULT 'Canta 设备' CHECK (length(device_name) <= 100),
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 100),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 80),
  rom_version INTEGER NOT NULL DEFAULT 0 CHECK (rom_version >= 0),
  platform TEXT NOT NULL DEFAULT '' CHECK (length(platform) <= 40),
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

CREATE INDEX IF NOT EXISTS identity_device_session_user_idx
  ON identity_device_session(user_id, last_seen_at DESC);

CREATE TABLE IF NOT EXISTS identity_device_session_credential (
  fingerprint TEXT PRIMARY KEY NOT NULL CHECK (length(fingerprint) = 64 AND fingerprint NOT GLOB '*[^0-9a-f]*'),
  kind TEXT NOT NULL CHECK (kind IN ('token', 'device_key')),
  device_id TEXT NOT NULL CHECK (length(device_id) = 32 AND device_id NOT GLOB '*[^0-9a-f]*'),
  user_id TEXT NOT NULL CHECK (length(user_id) BETWEEN 1 AND 20 AND user_id NOT GLOB '*[^0-9]*'),
  UNIQUE (kind, fingerprint)
) STRICT;

CREATE INDEX IF NOT EXISTS identity_device_session_credential_device_idx
  ON identity_device_session_credential(device_id, user_id);
CREATE INDEX IF NOT EXISTS identity_device_session_credential_token_idx
  ON identity_device_session_credential(fingerprint, kind);
