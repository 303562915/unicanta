-- 0067：按 (rom, rom_version) 的包评分投影，补回旧 package_scores_for / package_scores.json
-- 的 ROM/版本维度；同时把 snapshot_metadata 的 domain 白名单扩到新域。
--
-- 背景：0043 的 package_scores_snapshot 只有全局聚合（每包一行 + main_rom），而遥测事件
-- telemetry_events 本来就带 rom / rom_version / batch_bucket / kind，因此可以离线（D1 本地）
-- 按同一套计数与 verdict 公式重算：
--   * 精确版本组：(pkg, rom, rom_version)；
--   * 家族汇总组：(pkg, rom, -1)（rom_version = -1 是旧客户端的家族约定）。
-- 两个组都由 snapshot-domains.js 的 package_scores_rom.localSql 生成，和全局域共用同一份
-- 公式；全局 uninstalls 等于所有精确 (rom, rom_version) 组之和，家族 uninstalls 等于该
-- rom 下所有精确版本之和。既有基线按 (rom, rom_version, pkg) 保留（空事件/证据弱时不删）。
--
-- 表只投影公开聚合列，没有身份、设备或 token。全部幂等：CREATE TABLE IF NOT EXISTS +
-- snapshot_metadata widen-and-copy（照 0043 的写法）。

CREATE TABLE IF NOT EXISTS package_scores_rom_snapshot (
  rom TEXT NOT NULL CHECK(length(rom) > 0),
  rom_version INTEGER NOT NULL CHECK(rom_version >= -1),
  pkg TEXT NOT NULL CHECK(length(pkg) > 0),
  source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  uninstalls INTEGER NOT NULL CHECK(uninstalls >= 0),
  small_batch INTEGER NOT NULL CHECK(small_batch IN (0, 1)),
  verdict TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  snapshot_generation TEXT NOT NULL,
  PRIMARY KEY (rom, rom_version, pkg)
) STRICT;

CREATE TABLE IF NOT EXISTS snapshot_metadata_v5 (
  domain TEXT PRIMARY KEY CHECK(domain IN (
    'plans','recommendations','airport_entries','crowd_airports',
    'package_votes','description_fixes','level_fixes','level_fix_ballots',
    'posts','post_comments','post_boosts','sponsor_entries','package_additions',
    'package_scores','package_scores_rom'
  )),
  generation TEXT NOT NULL, row_count INTEGER NOT NULL CHECK(row_count >= 0),
  source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v5 (domain, generation, row_count, source_updated_at, loaded_at)
  SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;

DROP TABLE IF EXISTS snapshot_metadata;

ALTER TABLE snapshot_metadata_v5 RENAME TO snapshot_metadata;
