-- 旧客户端不提交看到的价格。只对曾改价商品要求升级后确认价格。
CREATE TABLE IF NOT EXISTS point_offer_repriced (
  offer_id INTEGER PRIMARY KEY
) STRICT;

CREATE TRIGGER IF NOT EXISTS point_offer_record_repricing
AFTER UPDATE OF price ON point_offers
WHEN NEW.price <> OLD.price
BEGIN
  INSERT INTO point_offer_repriced (offer_id) VALUES (NEW.id) ON CONFLICT DO NOTHING;
END;

-- 卖家删除独立于可恢复的上下架状态。保留商品、码池和订单快照。
CREATE TABLE IF NOT EXISTS point_offer_deletions (
  offer_id INTEGER PRIMARY KEY,
  deleted_at TEXT NOT NULL
) STRICT;

CREATE TRIGGER IF NOT EXISTS point_offer_deactivate_on_delete
AFTER INSERT ON point_offer_deletions
BEGIN
  UPDATE point_offers SET active = 0, updated_at = NEW.deleted_at WHERE id = NEW.offer_id;
END;

-- 管理后台仍可恢复普通下架商品，但不能覆盖卖家的删除决定。
CREATE TRIGGER IF NOT EXISTS point_offer_prevent_reactivation
BEFORE UPDATE OF active ON point_offers
WHEN NEW.active = 1 AND EXISTS (SELECT 1 FROM point_offer_deletions WHERE offer_id = OLD.id)
BEGIN
  SELECT RAISE(IGNORE);
END;
