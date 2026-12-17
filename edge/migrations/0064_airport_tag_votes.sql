-- 机场多维标签投票（纯净度 / 性价比 / 便宜 / 速度快 / 备用 / 跑AI）。
-- 一人一条目一标签一行；D1 本地写入，读取走 /api/v1/airport-tags。
CREATE TABLE IF NOT EXISTS airport_tag_votes (
  entry_id TEXT NOT NULL CHECK(length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK(length(voter) BETWEEN 1 AND 60),
  tag TEXT NOT NULL CHECK(tag IN ('pure', 'value', 'cheap', 'fast', 'backup', 'ai')),
  created_at TEXT NOT NULL,
  PRIMARY KEY (entry_id, voter, tag)
) STRICT;

CREATE INDEX IF NOT EXISTS airport_tag_votes_entry_idx ON airport_tag_votes(entry_id, tag);
CREATE INDEX IF NOT EXISTS airport_tag_votes_voter_idx ON airport_tag_votes(voter);
