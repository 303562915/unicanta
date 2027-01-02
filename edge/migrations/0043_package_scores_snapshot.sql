-- 0043：给 `package_scores()`（全局聚合，不分 ROM）加一份 D1 公开投影。
--
-- 为什么单独一张表：客户端现有的 `site/db/package_scores.json` 是 `package_scores_for`
-- 的按 ROM/版本分组快照（`[{rom, rom_version, scores}]`），和全局 RPC 返回的扁平行
-- （`[{pkg, uninstalls, small_batch, verdict, updated_at, main_rom}]`）不是同一个形状/口径，
-- 不能拿它冒充总体分数。这里由 `snapshot-refresh` 从 `public.package_scores()` 灌一份。
--
-- 只投影公开聚合列，没有身份、设备或 token 列。幂等：CREATE TABLE IF NOT EXISTS +
-- 清单表 widen-and-copy（照 0006 的写法）。

CREATE TABLE IF NOT EXISTS package_scores_snapshot (
  pkg TEXT PRIMARY KEY CHECK(length(pkg)>0),
  source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
  uninstalls INTEGER NOT NULL CHECK(uninstalls>=0),
  small_batch INTEGER NOT NULL CHECK(small_batch IN (0,1)),
  verdict TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  main_rom TEXT,
  snapshot_generation TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS snapshot_metadata_v4 (
  domain TEXT PRIMARY KEY CHECK(domain IN (
    'plans','recommendations','airport_entries','crowd_airports',
    'package_votes','description_fixes','level_fixes','level_fix_ballots',
    'posts','post_comments','post_boosts','sponsor_entries','package_additions',
    'package_scores'
  )),
  generation TEXT NOT NULL, row_count INTEGER NOT NULL CHECK(row_count>=0),
  source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v4 (domain, generation, row_count, source_updated_at, loaded_at)
  SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;

DROP TABLE IF EXISTS snapshot_metadata;

ALTER TABLE snapshot_metadata_v4 RENAME TO snapshot_metadata;
