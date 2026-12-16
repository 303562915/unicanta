-- 0056：package_scores_snapshot 的源改为 D1 本地 telemetry_events 聚合（逻辑在
-- edge/src/snapshot-domains.js 的 package_scores.localSql，两个 runner 共用）。
--
-- 表结构与既有基线行都不动；这里只加一个覆盖索引，让按 pkg/rom/kind/batch_bucket/received_at
-- 聚合时不必回表。索引只是优化，缺失时代码照常工作；CREATE INDEX IF NOT EXISTS 可重放。

CREATE INDEX IF NOT EXISTS telemetry_events_scores_idx
  ON telemetry_events(pkg, rom, kind, batch_bucket, received_at);
