-- 兑换中心订单历史（0055）：把每一笔成交的展示字段在成交那一刻固化下来。
--
-- 背景：0020 当时只建了账本 / 货架 / 码池，没有 point_orders。`point-my-orders` 只能从码池行
-- （`claimed_by = 我`）∪ 账本里非码池的 `redeem` 流水投影，标题与价格是联 `point_offers` 现查的。
-- 卖家事后改商品名 / 改价，历史订单展示就跟着变；这与 Supabase 旧 `public.point_orders` 的口径
-- （下单时把 title / price / seller / deliverable 写进订单行）不一致。
--
-- 这张表保存成交时的快照：商品名、说明、价格（积分）、类型、卖家署名与身份、买家身份、交付内容、
-- 状态、成交时间。读接口仍然返回旧结构（`id / offer_id / title / code / taken_at / price`），并
-- 追加 `deliverable / created_at / seller / seller_id / detail / kind / status`，老客户端只读旧键即可。
--
-- 幂等：
--   * DDL 全部 `IF NOT EXISTS`；
--   * `UNIQUE (source, source_key)` 是导入与写路径的数据库级闸：同一笔成交重复导入 / 重放不会多一行。
--     - edge 写路径：码池成交 `code:<码行 id>`；交付式成交 `ledger:<买家扣分流水 id>`；
--     - 历史导入：`supabase:<旧订单 id>` / `d1:ledger:<D1 流水 id>`。
--   * 时间仍用 27 位微秒 UTC，与 0020 / `canonicalUtc()` 一致。
--
-- 状态：正常成交 `completed`；扣分成功后交付/给卖家记账失败，会退款并置 `refunded`（读接口只出
-- `completed`）。展示字段（title / price / seller / deliverable / created_at 等）写入后不再改。
--
-- 不碰既有 0020 四张表；不建外键（D1 既有约定，孤儿由写侧与对账脚本兜）。

CREATE TABLE IF NOT EXISTS point_orders (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  offer_id INTEGER NOT NULL CHECK (offer_id > 0),
  title TEXT NOT NULL DEFAULT '' CHECK (length(title) <= 80),
  detail TEXT NOT NULL DEFAULT '' CHECK (length(detail) <= 400),
  price INTEGER NOT NULL DEFAULT 0 CHECK (price BETWEEN 0 AND 5000),
  kind TEXT NOT NULL DEFAULT 'other' CHECK (kind IN ('airport', 'invite', 'account', 'other')),
  seller TEXT NOT NULL DEFAULT '' CHECK (length(seller) <= 60),
  seller_id TEXT NOT NULL DEFAULT ''
    CHECK (seller_id = ''
      OR (length(seller_id) BETWEEN 1 AND 20 AND seller_id NOT GLOB '*[^0-9]*')),
  buyer TEXT NOT NULL
    CHECK (length(buyer) BETWEEN 1 AND 20 AND buyer NOT GLOB '*[^0-9]*'),
  deliverable TEXT NOT NULL DEFAULT '' CHECK (length(deliverable) <= 600),
  status TEXT NOT NULL DEFAULT 'completed' CHECK (status IN ('completed', 'refunded')),
  created_at TEXT NOT NULL CHECK (
    length(created_at) = 27 AND substr(created_at, 20, 1) = '.' AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'
  ),
  -- edge = 0055 上线后的新成交；legacy_supabase = Supabase 旧 point_orders 回灌；
  -- legacy_d1 = 0055 之前只在 D1 码池 / 账本里有痕迹的成交（补录）。
  source TEXT NOT NULL DEFAULT 'edge'
    CHECK (source IN ('edge', 'legacy_supabase', 'legacy_d1')),
  source_key TEXT NOT NULL CHECK (length(source_key) BETWEEN 1 AND 120),
  code_id INTEGER NOT NULL DEFAULT 0 CHECK (code_id >= 0),
  ledger_id INTEGER NOT NULL DEFAULT 0 CHECK (ledger_id >= 0),
  UNIQUE (source, source_key)
) STRICT;

-- 「我的订单」按买家 + 倒序取；与 `MY_ORDERS_SQL` 的 WHERE / ORDER BY 列序一致。
CREATE INDEX IF NOT EXISTS point_orders_buyer_idx
  ON point_orders(buyer, created_at DESC, id DESC);

-- 按商品回查历史成交（对账 / 排查卖家改价影响用）。
CREATE INDEX IF NOT EXISTS point_orders_offer_idx
  ON point_orders(offer_id, id);
