-- Public HyperOS device and release catalog ingested by this Worker's scheduled scraper.
CREATE TABLE IF NOT EXISTS hyperos_releases (
  id TEXT PRIMARY KEY NOT NULL,
  release_type TEXT NOT NULL CHECK (release_type IN ('stable','beta','dev')),
  week TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL,
  update_version TEXT NOT NULL,
  release_date TEXT NOT NULL DEFAULT '',
  region TEXT NOT NULL DEFAULT '',
  branch_name TEXT NOT NULL DEFAULT '',
  android TEXT NOT NULL DEFAULT '',
  recovery TEXT NOT NULL DEFAULT '',
  fastboot TEXT NOT NULL DEFAULT '',
  source_url TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;
CREATE TABLE IF NOT EXISTS hyperos_release_devices (
  release_id TEXT NOT NULL,
  codename TEXT NOT NULL,
  device_name TEXT NOT NULL,
  android TEXT NOT NULL DEFAULT '',
  recovery TEXT NOT NULL DEFAULT '',
  fastboot TEXT NOT NULL DEFAULT '',
  PRIMARY KEY(release_id, codename),
  FOREIGN KEY(release_id) REFERENCES hyperos_releases(id) ON DELETE CASCADE
) STRICT;
CREATE INDEX IF NOT EXISTS hyperos_release_devices_codename_idx ON hyperos_release_devices(codename);
CREATE TABLE IF NOT EXISTS hyperos_devices (
  codename TEXT PRIMARY KEY NOT NULL,
  device_name TEXT NOT NULL,
  brand TEXT NOT NULL,
  source_url TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;
CREATE TABLE IF NOT EXISTS hyperos_catalog_metadata (
  source TEXT PRIMARY KEY NOT NULL,
  loaded_at TEXT NOT NULL,
  release_count INTEGER NOT NULL CHECK (release_count >= 0),
  device_count INTEGER NOT NULL CHECK (device_count >= 0),
  last_error TEXT NOT NULL DEFAULT ''
) STRICT;
