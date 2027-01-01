-- 无记录时默认在架，管理员的 active 独立生效。
CREATE TABLE IF NOT EXISTS point_offer_listing (
  offer_id INTEGER PRIMARY KEY,
  listed INTEGER NOT NULL CHECK (listed IN (0, 1)),
  updated_at TEXT NOT NULL
) STRICT;
CREATE INDEX IF NOT EXISTS point_offers_seller_idx ON point_offers(seller_id, id DESC) WHERE active = 1;
