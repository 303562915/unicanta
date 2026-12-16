// 兑换中心：余额 / 货架 / 贴码上架 / 兑换 / 我的码。D1 是权威写入点。
//
// 背景与 comment-write.js / post-write.js / airport-write.js 完全一样：Supabase 数据面整体 402
// （`exceed_egress_quota`），`points_account` / `point_offers` / `point_offer_publish_codes` /
// `point_offer_redeem` / `point_my_codes` 一起写不进去，兑换中心整块空白。骨架照那几份：按
// `method + pathname` 分发，身份只认凭据（请求头优先，见下面 `credentialRequest` 的注释），
// `identity_ban` 命中就 403，限速走 0007 的 `write_throttle`（principal + IP 双 key 各记一次）。
// identity.js 只 import，不改。
//
// 八条路由（都是 POST；GET/HEAD 返回 null，好让 index.js 把读请求照旧交给后面的路由表）：
//   POST /api/v1/points-account        ← `points_account`       （余额 + 签到状态）
//   POST /api/v1/points-check-in       ← `points_check_in`      （每天 +10，幂等）
//   POST /api/v1/point-offers          ← `point_offers`         （货架 + 余额）
//   POST /api/v1/point-offers/publish  ← `point_offer_publish_codes` / `point_offer_publish`
//   POST /api/v1/point-offers/redeem   ← `point_offer_redeem`
//   POST /api/v1/point-my-codes        ← `point_my_codes`       （我取走的码，顶层是数组）
//   POST /api/v1/point-my-orders       ← `point_orders`         （我兑换过的，顶层是数组）
//   POST /api/v1/point-ledger          ← `points_ledger`        （我的积分流水，顶层是数组）
//
// `publish` 一条路由顶两个原函数：贴一批码（`point_offer_publish_codes`）和写一段交付内容 +
// 有几份（`point_offer_publish`）。判据是**有没有码**，见 `publishOffer()`。
// `myOrders` 从 0055 的 `point_orders` 订单快照表读：成交那一刻把商品名、价格、卖家、买家、交付
// 内容、状态与时间固化下来，卖家事后改商品不会再改掉历史订单。读接口保持原来的键名（`code` /
// `taken_at`）并追加 `deliverable` / `created_at` / `seller` / `seller_id` 等新键，老客户端照旧能画。
// `ledger` 也是新长的：余额只有 `sum(delta)` 一个数，用户问「分怎么少了」时只有流水答得出来。
//
// 签到是唯一的「从无到有」入口：没有它，新用户余额永远是 0，兑换这条路搬过来也是死的。
//
// 回包照原函数：**业务拒绝是 200 + `{ok:false,error}`**（客户端 `CommunityRpc.post` 只在 2xx 时
// 读正文，把它做成 4xx 会让「积分不够」掉进"网络没通"那一支）。只有三种情况用非 2xx：
//   * 请求本身畸形（字段类型不对）→ 400 `{error:"invalid_body",field}`；
//   * 一条有效码都没解析出来 → 400 `{error:"no_codes",message}`：原函数是 `raise exception`，
//     PostgREST 答 400 + `{"message":…}`，客户端正是靠这个 `message` 把理由说给用户听；
//   * 认不出身份而这条路由又必须认（publish / redeem / check-in）→ 401。**这是与原函数唯一的有意偏离**：
//     原文 publish 答 JSON `null`、redeem 答 `{ok:false,error}`、check_in 答 `null`，都是 200。
//     改成 401 是为了跟 comment/post/vote 那几份骨架一致（缺凭据是传输层的事），客户端看到的一句话
//     一样是「没认出身份，登录一下再来」。
// 所有非 2xx 的正文都多带一个 `message`：`CommunityRpc` 拿它当 `lastError`，页面直接把这句话
// 显示给用户，没有它就只能显示一段 JSON。
//
// 积分是账本不是余额列（0020）：余额 = `sum(delta)`，所以「扣分」本身就是一次带条件的 INSERT，
// 见 `redeemOffer` 里的注释。

import { identityConfigured, resolveIdentity } from "./identity.js";

const ACCOUNT_PATH = "/api/v1/points-account";
const CHECK_IN_PATH = "/api/v1/points-check-in";
const OFFERS_PATH = "/api/v1/point-offers";
const PUBLISH_PATH = "/api/v1/point-offers/publish";
const REDEEM_PATH = "/api/v1/point-offers/redeem";
const MY_CODES_PATH = "/api/v1/point-my-codes";
const MY_ORDERS_PATH = "/api/v1/point-my-orders";
const LEDGER_PATH = "/api/v1/point-ledger";

// 路径 → 动作 + 限速桶 + 是否必须认出身份。桶名沿用 Supabase 的
// `private.throttle_write('<bucket>', max, 60)`，所以对账时两边桶名能对上。
//
// `identity` 为 false 的四条读路由照原函数的语义：认不出身份照样答（余额 0、`mine` 全 false、
// 我的码 / 我的订单空表），货架是公开的，不该因为一台还没绑定的设备就整页空白。
// `ledger` 是**例外**：账本里全是钱，认不出身份就 401，不去猜「是不是这台设备」。
const ROUTES = new Map([
  [ACCOUNT_PATH, { action: "account", bucket: "points_account", identity: false }],
  [CHECK_IN_PATH, { action: "checkIn", bucket: "points_check_in", identity: true }],
  [OFFERS_PATH, { action: "offers", bucket: "point_offers", identity: false }],
  [PUBLISH_PATH, { action: "publish", bucket: "point_offer_publish_codes", identity: true }],
  [REDEEM_PATH, { action: "redeem", bucket: "point_offer_redeem", identity: true }],
  [MY_CODES_PATH, { action: "myCodes", bucket: "point_my_codes", identity: false }],
  [MY_ORDERS_PATH, { action: "myOrders", bucket: "point_my_orders", identity: false }],
  [LEDGER_PATH, { action: "ledger", bucket: "point_ledger", identity: true }],
]);

// 额度：publish 6、redeem 30 —— 照原函数的 `throttle_write` 原文。四条读路由原文**没有**限速
// （它们是 `stable` 函数，一个 Gate 都不带），这里按本轮口径给 20/min。
// 签到原文是 20/min，本轮按 lead 的口径收紧到 6（与 publish 一个量级：一天只需要一次）。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["point_offer_publish_codes", 6],
  ["point_offer_redeem", 30],
  ["points_check_in", 6],
  ["points_account", 20],
  ["point_offers", 20],
  ["point_my_codes", 20],
  ["point_my_orders", 20],
  ["point_ledger", 20],
]);

// 长度口径逐个对齐原函数的 `left()` 与 0020 的 CHECK：标题 80、说明 400、码 600、署名 60、
// 每条流水的原因 40 / 关联 80。
const MAX_TITLE_LENGTH = 80;
const MAX_DETAIL_LENGTH = 400;
const MAX_CODE_LENGTH = 600;
const MAX_SELLER_LENGTH = 60;
const MAX_CODES = 200;
// 价格夹在 1–5000（`private.point_price_min/max`），库存夹在 0–999（`private.point_stock_max`）。
const PRICE_MIN = 1;
const PRICE_MAX = 5000;
const STOCK_MIN = 0;
const STOCK_MAX = 999;
const MAX_ID_LENGTH = 20;
// 200 条 × 600 字 = 120 KB 上限，留一倍余量：这是唯一一个可能很大的请求体。
const MAX_BODY_BYTES = 256 * 1024;
const SHELF_LIMIT = 120;
const MY_CODES_LIMIT = 100;
// 「我兑换过的」上限 50：一个人真正常买的也就几十条，50 条足够画出「最近换过什么」。
const MY_ORDERS_LIMIT = 50;
// 积分明细上限 100：与「我的码」同一个量级。明细是账本最原始的那一份，翻得比订单更勤。
const LEDGER_LIMIT = 100;
const STREAK_LOOKBACK = 400;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;

// 余额、收支全从账本算：没有余额列，就没有「两处数字不一致」这种状态。
const WALLET_SQL = `
  SELECT coalesce(sum(delta), 0) AS balance,
         coalesce(sum(CASE WHEN delta > 0 THEN delta ELSE 0 END), 0) AS earned,
         coalesce(sum(CASE WHEN delta < 0 THEN -delta ELSE 0 END), 0) AS spent
    FROM points_ledger WHERE user_id = ?
`;
const BALANCE_SQL = `SELECT coalesce(sum(delta), 0) AS balance FROM points_ledger WHERE user_id = ?`;
const CHECKIN_TODAY_SQL = `SELECT points FROM points_checkins WHERE user_id = ? AND day = ?`;
const CHECKIN_DAYS_SQL = `
  SELECT day FROM points_checkins WHERE user_id = ? AND day <= ?
   ORDER BY day DESC LIMIT ${STREAK_LOOKBACK}
`;

// ---------------------------------------------------------------- 签到
//
// 每天 +10（`private.point_checkin_reward()`），按 Asia/Shanghai 换日（`private.point_day()`）。
//
// **幂等靠账本那一行，不靠签到表**：`ref = 'checkin:<user_id>:<day>'`，0020 里
// `points_ledger_checkin_ref_idx` 是 `UNIQUE (ref) WHERE reason = 'check_in'`，所以
// `ON CONFLICT DO NOTHING` 的第二个请求拿到 `meta.changes = 0`，一分都不加。
//
// 两条写的顺序是**先账本、后签到表**，理由见 `checkIn()`。
const CHECKIN_REWARD = 10;
const CHECKIN_REF_PREFIX = "checkin:";
const CHECKIN_LEDGER_SQL = `
  INSERT INTO points_ledger (user_id, delta, reason, ref, created_at)
  VALUES (?, ?, 'check_in', ?, ?)
  ON CONFLICT DO NOTHING
`;
// 签到表那一行只是派生记录（`streak` / `today_points` 靠它），撞主键就是「今天已经有一行」。
const CHECKIN_ROW_SQL = `
  INSERT INTO points_checkins (user_id, day, points, created_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id, day) DO NOTHING
`;

// 货架：排序照原函数（`where active order by price asc, created_at desc limit 120`）。
const SHELF_SQL = `
  SELECT id, title, detail, price, stock, kind, seller, seller_id, active, sold, created_at
    FROM point_offers
   WHERE active = 1
   ORDER BY price ASC, created_at DESC, id DESC
   LIMIT ${SHELF_LIMIT}
`;

const OFFER_INSERT_SQL = `
  INSERT INTO point_offers (
    title, detail, price, stock, kind, deliverable, seller, seller_id, active, sold, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, 0, ?, ?)
  RETURNING id
`;
// 一批码一条语句：`json_each` 把 JSON 数组展开成行，参数只有两个（D1 单条语句有 100 个绑定参数
// 的上限，按 200 条 × 2 个参数拼 VALUES 会超）。写侧已经去过重，`unique (offer_id, code)` 不会冲突。
const CODES_INSERT_SQL = `
  INSERT INTO point_offer_codes (offer_id, code)
  SELECT ?, value FROM json_each(?)
`;
// 上架半途失败时的收尾：库存按码池真实条数改回去（0 就是「卖完了」），不留一个「有库存但没码」的
// 架位 —— 那种架位会让买家点了兑换才知道没货。
const OFFER_STOCK_SYNC_SQL = `
  UPDATE point_offers
     SET stock = (SELECT count(*) FROM point_offer_codes WHERE offer_id = ?), updated_at = ?
   WHERE id = ?
`;
// 一件商品 + 「有没有码池」。`has_pool` 是原函数 `point_offer_redeem` 里那个 `select exists(...)`
// （20261124150000_point_cdk.sql:200）：有池就取一个码，没有池就交出 `deliverable` 那一段话。
// 两条路都得知道池子在不在，所以跟商品行一起读回来，省一次往返。
const OFFER_ROW_SQL = `
  SELECT o.id AS id, o.title AS title, o.detail AS detail, o.price AS price, o.kind AS kind,
         o.seller AS seller, o.seller_id AS seller_id, o.active AS active, o.stock AS stock,
         o.deliverable AS deliverable,
         EXISTS (SELECT 1 FROM point_offer_codes c WHERE c.offer_id = o.id) AS has_pool
    FROM point_offers o
   WHERE o.id = ?
`;

// 0055 订单快照：成交那一刻把商品名 / 说明 / 价格 / 类型 / 卖家 / 买家 / 交付内容写死。
// `source_key` 是幂等键：码池成交 `code:<码行 id>`，交付式成交 `ledger:<买家扣分流 id>`。
const ORDER_INSERT_SQL = `
  INSERT INTO point_orders (
    offer_id, title, detail, price, kind, seller, seller_id, buyer, deliverable,
    status, created_at, source, source_key, code_id, ledger_id
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'completed', ?, 'edge', ?, ?, ?)
  RETURNING id
`;
// 扣分之后交付 / 给卖家记账失败：退款同时把订单标成 refunded（读接口只出 completed）。
const ORDER_REFUND_SQL = `
  UPDATE point_orders SET status = 'refunded' WHERE id = ? AND status = 'completed'
`;

// 兑换三条语句的顺序与理由见 redeemOffer()。
const CODE_CLAIM_SQL = `
  UPDATE point_offer_codes
     SET claimed_by = ?, claimed_at = ?
   WHERE id = (SELECT id FROM point_offer_codes
                WHERE offer_id = ? AND claimed_by IS NULL
                ORDER BY id LIMIT 1)
  RETURNING id, code
`;
const CODE_RELEASE_SQL = `
  UPDATE point_offer_codes SET claimed_by = NULL, claimed_at = NULL
   WHERE id = ? AND claimed_by = ?
`;
// 扣分是**带条件的一条 INSERT**：余额（账本求和）不够就一行都不插，`changes = 0`。因为这条语句
// 自己负责读自己的求和，SQLite 在写语句开始时就把快照定下来，所以两笔同时扣不会都看到旧余额。
// `RETURNING id` 把这一笔扣分流水的 id 带回来，0055 订单表用它当交付式成交的幂等键。
const LEDGER_DEBIT_SQL = `
  INSERT INTO points_ledger (user_id, delta, reason, ref, created_at)
  SELECT ?, ?, 'redeem', ?, ?
    FROM (SELECT 1 AS one)
   WHERE (SELECT coalesce(sum(delta), 0) FROM points_ledger WHERE user_id = ?) >= ?
  RETURNING id
`;
const LEDGER_CREDIT_SQL = `
  INSERT INTO points_ledger (user_id, delta, reason, ref, created_at)
  VALUES (?, ?, ?, ?, ?)
`;
const OFFER_STOCK_SQL = `
  UPDATE point_offers SET stock = stock - 1, sold = sold + 1, updated_at = ?
   WHERE id = ? AND stock > 0
`;
// 交付式商品（没有码池）兑换半途失败时的补偿：把刚占下的那一份放回去。
// 为什么必须先占库存再扣分（不是反过来）：先扣分的话，库存被并发买空时得退一笔钱，
// 账本上就多两条「扣了又退」的流水；先占库存时失败只需把那一份放回去，分一分没动。
const OFFER_STOCK_RESTORE_SQL = `
  UPDATE point_offers SET stock = stock + 1, sold = sold - 1, updated_at = ?
   WHERE id = ?
`;
const MY_CODES_SQL = `
  SELECT c.id AS id, c.offer_id AS offer_id, coalesce(o.title, '') AS title,
         c.code AS code, coalesce(c.claimed_at, '') AS claimed_at
    FROM point_offer_codes c
    LEFT JOIN point_offers o ON o.id = c.offer_id
   WHERE c.claimed_by = ?
   ORDER BY c.claimed_at DESC, c.id DESC
   LIMIT ${MY_CODES_LIMIT}
`;
// 我兑换过的：从 0055 的 `point_orders` 快照表读，只出 `completed`（退款失败单不进列表）。
//
// 老客户端读 `code` / `taken_at`，新客户端读 `deliverable` / `created_at`；回包两组键都给，
// 同一份值，结构保持向后兼容。标题 / 价格 / 交付内容都是成交那一刻写进订单行的快照，不联当前商品。
const MY_ORDERS_SQL = `
  SELECT id, offer_id, title, detail, price, kind, seller, seller_id, deliverable, status, created_at
    FROM point_orders
   WHERE buyer = ? AND status = 'completed'
   ORDER BY created_at DESC, id DESC
   LIMIT ${MY_ORDERS_LIMIT}
`;
// 积分明细：账本最原始的那一份，最近的在前。只出五栏，`user_id` 不回（就是请求的人，多送回一份
// 「谁的账」没有用）。
const LEDGER_SQL = `
  SELECT id, delta, reason, ref, created_at
    FROM points_ledger
   WHERE user_id = ?
   ORDER BY created_at DESC, id DESC
   LIMIT ${LEDGER_LIMIT}
`;

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/** 字面量回包：`point_offer_publish_codes` 认不出身份/标题空时原文回 JSON `null`。 */
function literalReply(literal, status = 200) {
  return new Response(literal, {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/** 业务拒绝：200 + `{ok:false,...}`，与原函数一样（客户端只在 2xx 时读正文）。 */
function refusal(body) {
  return reply({ ok: false, ...body }, 200);
}

/**
 * 非 2xx 的回包：多带一个 `message`。
 *
 * `CommunityRpc.post` 在非 2xx 时只认正文里的 `message`（PostgREST 的拒绝就长这样），把它当
 * `lastError` 显示给用户；只给 `error` 的话页面会显示一段原始 JSON。
 */
function failure(status, code, message, body = {}, headers = {}) {
  return reply({ error: code, message, ...body }, status, headers);
}

function hasD1(env) {
  return Boolean(env)
    && typeof env.DB?.prepare === "function"
    // `batch` 本轮一次都不用（D1 没有跨语句事务，见文件头），但 `identity.js` 的 hasD1 要求它，
    // 少一个就会把「身份认不出来」当成「这台设备没绑定」，所以这里同口径判。
    && typeof env.DB?.batch === "function";
}

/** 与 post-write.js / comment-write.js 同一个格式：UTC 六位微秒定长。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 按 Asia/Shanghai 的日期（原函数 `private.point_day()`）：UTC+8 固定偏移，没有夏令时。 */
function shanghaiDay(now = Date.now()) {
  return new Date(now + 8 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

function previousDay(day) {
  const date = new Date(`${day}T00:00:00.000Z`);
  date.setUTCDate(date.getUTCDate() - 1);
  return date.toISOString().slice(0, 10);
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 数字 id 同时接受 JSON 数字与十进制字符串；不合法返回 null。 */
function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return Number(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value) && value.length <= MAX_ID_LENGTH) {
    return Number(value);
  }
  return null;
}

/** 按**字符**截断（与 PostgreSQL 的 `left()` 一致）：`slice` 会把代理对劈开。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 两条都记（而不是超了就提前返回），否则换身份继续刷时 IP 计数永远不会累加。
 */
async function throttle(env, bucket, keys, now) {
  const max = QUOTA.get(bucket) ?? 0;
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > max && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

/** 基线读失败当空：附表缺一行不该让这次请求 503。 */
async function baselineFirst(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

/**
 * 客户端发的是 Supabase 的函数式参数名（`p_title` / `p_detail` / `p_price` / `p_codes` /
 * `p_kind` / `p_stock` / `p_deliverable` / `p_owner` / `p_offer_id`），而这条端点自己用短名。
 * 做一层别名映射，端点就能直接顶替那五个 RPC：客户端只改 URL，body 一个字不用动。只在短名
 * 缺席时才看长名。
 *
 * `p_stock` / `p_deliverable` 是 `point_offer_publish` 那一支的参数：贴码上架用不到它们，
 * 写一段交付内容上架时用（`p_codes` 为空的判据见 `publishOffer()`）。
 *
 * `p_owner` 在 publish 里是**署名**（`CdkStore.publish` 的 `ownerName`），不是身份；身份只认
 * 凭据。`p_owner_id` 原函数留着但不参与任何判断，这里同样忽略。
 */
const PARAM_ALIASES = {
  title: ["p_title"],
  detail: ["p_detail"],
  price: ["p_price"],
  codes: ["p_codes"],
  stock: ["p_stock"],
  deliverable: ["p_deliverable"],
  kind: ["p_kind"],
  seller: ["p_owner"],
  offerId: ["p_offer_id"],
};

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  return normalized;
}

/**
 * 凭据：请求头优先（`Authorization: Bearer` / `X-Canta-Token`），其次请求体里的 `p_token`。
 *
 * 为什么要兜底：`CdkStore` 现在把 token 放在 body 的 `p_token` 里（`CommunityRpc.post` 只发
 * apikey 与 Content-Type），接线时如果只改 URL，身份就整条丢了 —— 余额恒为 0、兑换恒被拒。
 * 兜底把 token 塞进一个临时请求的 `X-Canta-Token` 头交给 `resolveIdentity`，明文只活在这一行的
 * 内存里：不落 D1、不进日志、不进回包（`identity.js` 只把它 HMAC 成指纹）。
 */
function credentialRequest(request, payload) {
  const headers = new Headers(request.headers);
  if (headers.get("Authorization") || headers.get("X-Canta-Token")) return request;
  const token = typeof payload?.p_token === "string" ? payload.p_token.trim() : "";
  if (token === "") return request;
  headers.set("X-Canta-Token", token);
  return new Request(request.url, { method: request.method, headers });
}

/** 价格：接受 JSON 数字与数字字符串；读不懂返回 null（调用方转 400）。 */
function parsePrice(value) {
  if (value === undefined || value === null) return 0;
  if (typeof value === "number" && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? Math.trunc(parsed) : null;
  }
  return null;
}

/**
 * 一批码：按**空白或逗号**切（从表格里复制出来常常是逗号分隔的），去空、去重（保留第一次出现的
 * 位置）、每条截 600 字、最多 200 条 —— 与 `point_offer_publish_codes` 里那段
 * `regexp_split_to_table(... '[\s,]+') … group by 1 order by min(ord) limit 200` 逐条对齐。
 */
function parseCodes(raw) {
  const seen = new Set();
  const codes = [];
  for (const piece of String(raw ?? "").split(/[\s,]+/)) {
    const code = leftChars(piece.trim(), MAX_CODE_LENGTH);
    if (code === "" || seen.has(code)) continue;
    seen.add(code);
    codes.push(code);
    if (codes.length >= MAX_CODES) break;
  }
  return codes;
}

function parsePublishPayload(payload) {
  for (const field of ["title", "detail", "codes", "kind", "seller", "deliverable"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  const price = parsePrice(payload.price);
  if (price === null) return { field: "price" };
  // 库存与价格同一个读法（数字或数字字符串）；没带就按原函数的默认值 1
  // （`p_stock integer default 1`），读不懂就 400，而不是悄悄当成 1。
  const stock = payload.stock === undefined || payload.stock === null ? 1 : parsePrice(payload.stock);
  if (stock === null) return { field: "stock" };

  let kind = String(payload.kind ?? "").trim().toLowerCase();
  if (!["airport", "invite", "account", "other"].includes(kind)) kind = "other";

  return {
    value: {
      title: leftChars((payload.title ?? "").trim(), MAX_TITLE_LENGTH),
      detail: leftChars((payload.detail ?? "").trim(), MAX_DETAIL_LENGTH),
      // 夹在 1–5000：手指滑到边上不该报错（原函数 `greatest(min, least(max, …))`）。
      price: Math.min(Math.max(price, PRICE_MIN), PRICE_MAX),
      codes: parseCodes(payload.codes),
      // 交付内容（原函数 `point_offer_publish` 的 `p_deliverable`）：只在没有码池的那一支用来
      // 上架 / 交付。截断口径与码一样是 600（0020 的 CHECK 也是 600）。
      deliverable: leftChars((payload.deliverable ?? "").trim(), MAX_CODE_LENGTH),
      // 有码池时库存由码条数决定，这个数不用；没有码池时它就是「有几份」，夹在 0–999。
      stock: Math.min(Math.max(stock, STOCK_MIN), STOCK_MAX),
      kind,
      seller: leftChars((payload.seller ?? "").trim(), MAX_SELLER_LENGTH),
    },
  };
}

function parseRedeemPayload(payload) {
  const offerId = parseId(payload.offerId);
  if (!offerId) return { field: "offerId" };
  return { value: { offerId } };
}

/** 钱包 + 签到状态：`points_account` 的形状逐字照原函数。 */
async function accountView(env, userId, now) {
  const day = shanghaiDay(now);
  const reward = CHECKIN_REWARD;
  if (!userId) {
    return {
      owner: "",
      balance: 0,
      earned: 0,
      spent: 0,
      day,
      reward,
      checked_in_today: false,
      streak: 0,
      today_points: 0,
    };
  }

  const wallet = (await baselineFirst(env, WALLET_SQL, [userId])) ?? {};
  const today = await baselineFirst(env, CHECKIN_TODAY_SQL, [userId, day]);

  // 连签：从今天往回数，日期连续就算一天；断一天就停（原函数的 row_number 窗口是同一个意思）。
  let streak = 0;
  try {
    const rows = await env.DB.prepare(CHECKIN_DAYS_SQL).bind(userId, day).all();
    let expected = day;
    for (const row of rows?.results ?? []) {
      if (String(row?.day ?? "") !== expected) break;
      streak += 1;
      expected = previousDay(expected);
    }
  } catch {
    streak = 0;
  }

  return {
    owner: userId,
    balance: Number(wallet.balance ?? 0),
    earned: Number(wallet.earned ?? 0),
    spent: Number(wallet.spent ?? 0),
    day,
    reward,
    checked_in_today: Boolean(today),
    streak,
    today_points: Number(today?.points ?? 0),
  };
}

/**
 * 今天的签到：一天一次，+10。同一天再调不加分，但回包明确说「已经签过」（`already: true`、
 * `awarded: 0`）—— 页面刷新一次不该变成刷分。
 *
 * 为什么**先写账本、后写签到表**（两条都不是事务，顺序决定能不能自愈）：
 *
 *   * 账本那一行带唯一闸（`ref = checkin:<user>:<day>`），它是「今天这 10 分发过没有」的唯一真相。
 *     写成功 changes = 1，写不进去 changes = 0 —— 并发、重放、崩溃重试都只有一个人拿到 1。
 *   * 签到表那一行只用来算连签天数。它没写成（或上一次崩在两条语句之间）时，**下一次调用会补上**：
 *     账本那条 `ON CONFLICT DO NOTHING` 不再加分（awarded = 0、already = true），签到表那条照旧插。
 *     两种「只成功一半」的残留都会在下次调用时收敛，而且都不再多给分。
 *   * 反过来（先签到表、后账本）就不自愈：签到表插进去了、账本没写成功，之后每次调用第一条语句
 *     都撞主键 changes = 0，于是永远跳过加分 —— 那 10 分再也发不出去。
 */
async function checkIn(env, identity, now) {
  const userId = identity.userId;
  const day = shanghaiDay(now);
  const stamp = canonicalUtc(now);
  const ref = `${CHECKIN_REF_PREFIX}${userId}:${day}`;

  let awarded = false;
  try {
    const credited = await env.DB.prepare(CHECKIN_LEDGER_SQL)
      .bind(userId, CHECKIN_REWARD, ref, stamp)
      .run();
    awarded = Number(credited?.meta?.changes ?? 0) === 1;
  } catch {
    return failure(503, "write_failed", "签到没写成，稍后再试");
  }

  // 第二条失败不改结论：分已经在账本里了，签到表那一行下一次调用补（见上面的注释）。
  try {
    await env.DB.prepare(CHECKIN_ROW_SQL).bind(userId, day, CHECKIN_REWARD, stamp).run();
  } catch {
    // 派生记录，允许缺；连签天数会少算一天，下一次签到自动补回来。
  }

  const view = await accountView(env, userId, now);
  return reply({
    // 原文 `points_check_in` 的六个键。
    awarded: awarded ? CHECKIN_REWARD : 0,
    balance: view.balance,
    checked_in_today: true,
    already: !awarded,
    reward: CHECKIN_REWARD,
    day,
    // 原文 check_in 没有、account 有：页面签完一次就能把余额条与连签天数一起刷新，不必再拉一遍。
    owner: view.owner,
    earned: view.earned,
    spent: view.spent,
    streak: view.streak,
    today_points: awarded ? CHECKIN_REWARD : view.today_points,
  }, 200);
}

/** 货架 + 余额。**不带**交付内容：码只在兑换成功的那一次回答里出现。 */async function offersView(env, userId, now) {
  const wallet = userId ? await baselineFirst(env, BALANCE_SQL, [userId]) : null;
  const rows = await env.DB.prepare(SHELF_SQL).all();
  const offers = (rows?.results ?? []).map((row) => {
    const stock = Number(row.stock ?? 0);
    return {
      id: Number(row.id),
      title: String(row.title ?? ""),
      detail: String(row.detail ?? ""),
      price: Number(row.price ?? 0),
      stock,
      kind: String(row.kind ?? "other"),
      // `seller` 是署名、`seller_id` 是收分的身份（两个都发，名字分开，免得拿署名当身份比）。
      seller: String(row.seller ?? ""),
      seller_id: String(row.seller_id ?? ""),
      // 这三个必须是 JSON 布尔：客户端读的是 `booleanOrNull`，发 1/0 会变成 null，
      // 于是 `active != false` 恒真、`sold_out` 恒假，卖完的东西看起来还能兑。
      active: Number(row.active ?? 1) === 1,
      sold: Number(row.sold ?? 0),
      created_at: String(row.created_at ?? ""),
      mine: userId !== "" && String(row.seller_id ?? "") === userId,
      sold_out: stock <= 0,
    };
  });
  return { balance: Number(wallet?.balance ?? 0), offers };
}

/** 我的码：顶层是**数组**（客户端 `jsonArray.map`），不是 `{codes}`。 */
async function myCodesView(env, userId) {
  if (!userId) return [];
  const rows = await env.DB.prepare(MY_CODES_SQL).bind(userId).all();
  return (rows?.results ?? []).map((row) => ({
    id: Number(row.id),
    offer_id: Number(row.offer_id),
    title: String(row.title ?? ""),
    code: String(row.code ?? ""),
    taken_at: String(row.claimed_at ?? ""),
  }));
}

/**
 * 我兑换过的（店页「我的兑换」那一栏）：顶层是**数组**，从 0055 的 `point_orders` 快照表读。
 *
 * 旧的键（`id / offer_id / title / code / taken_at / price`）照原样保留，另外追加
 * `deliverable / created_at / seller / seller_id / detail / kind / status`；老客户端只读旧键即可。
 * 标题、价格、交付内容都来自成交时的订单行，卖家后来改商品不会影响这里。
 *
 * 只读 `status = 'completed'`：扣分后交付失败、已经退款的订单不显示成「买到的东西」。
 */
async function myOrdersView(env, userId) {
  if (!userId) return [];
  const rows = await env.DB.prepare(MY_ORDERS_SQL).bind(userId).all();
  return (rows?.results ?? []).map((row) => {
    const deliverable = String(row.deliverable ?? "");
    const createdAt = String(row.created_at ?? "");
    return {
      id: Number(row.id),
      offer_id: Number(row.offer_id),
      title: String(row.title ?? ""),
      // 旧客户端读 code / taken_at；与新增的 deliverable / created_at 同值。
      code: deliverable,
      taken_at: createdAt,
      price: Number(row.price ?? 0),
      deliverable,
      created_at: createdAt,
      seller: String(row.seller ?? ""),
      seller_id: String(row.seller_id ?? ""),
      detail: String(row.detail ?? ""),
      kind: String(row.kind ?? "other"),
      status: String(row.status ?? "completed"),
    };
  });
}

/**
 * 我的积分明细：顶层是**数组**，最近的在前，最多 100 条。
 *
 * 五栏：`id / delta / reason / ref / created_at`。`delta` 正数进账、负数花出去；`reason` 是原因码
 * （`check_in` / `redeem` / `sold` / `refund`），`ref` 指回那一笔关联的东西（`code:<码行 id>`、
 * `offer:<商品 id>:<时间戳>`、`checkin:<身份>:<日期>`）。
 *
 * **要身份**（`ROUTES` 里 `identity: true`）：账本行全是钱，认不出身份就 401，不去猜。
 * 认出了身份但一条流水都没有（新账号）时答空数组，不是 null。
 */
async function ledgerView(env, userId) {
  if (!userId) return [];
  const rows = await env.DB.prepare(LEDGER_SQL).bind(userId).all();
  return (rows?.results ?? []).map((row) => ({
    id: Number(row.id),
    delta: Number(row.delta ?? 0),
    reason: String(row.reason ?? ""),
    ref: String(row.ref ?? ""),
    created_at: String(row.created_at ?? ""),
  }));
}

/**
 * 上架一件商品：`{id, codes, stock}`。一条或两条语句（商品行，有码时再加码行），顺序不能反：
 * 码要 `offer_id`。
 *
 * **一条路由顶两个原函数**，判据是「这一批里有没有码」：
 *
 *   * **有码**（`p_codes` 里解析出至少一条）→ `point_offer_publish_codes`：库存 = 真正入库的
 *     条数，`deliverable` 留空，交付内容在池子里。
 *   * **没码但有交付内容**（`p_codes` 空、`p_deliverable` 非空）→ `point_offer_publish`：
 *     `stock` 用 `p_stock`（夹在 0–999），交付内容写进 `deliverable`，一份库存换一份那段话。
 *     这条是本轮补的兼容：以前这里硬要 codes，非码池商品（客户端 `OfferComposerDialog` 那一支）
 *     只能落回 Supabase 那条 402 的 RPC。
 *   * **两样都没有** → 400（原函数是 `raise exception`，PostgREST 答 400 + `message`，客户端
 *     靠那句 message 说话）。
 *
 * 半途失败会不会留下一个空架位：会，但只到「库存 0 的架子」为止 —— 收尾那条 `OFFER_STOCK_SYNC_SQL`
 * 把库存改成码池真实条数，页面显示「卖完了」而不是「点了兑换才发现没货」。积分一分不动（发布免费）。
 */
async function publishOffer(env, identity, parsed, now) {
  if (parsed.title === "") return literalReply("null");
  const codeMode = parsed.codes.length > 0;
  if (!codeMode && parsed.deliverable === "") {
    return failure(400, "no_codes", "没解析出可兑换的码：一行贴一个；或者写一段交付内容 + 有几份");
  }
  const stock = codeMode ? parsed.codes.length : parsed.stock;

  const createdAt = canonicalUtc(now);
  let offerId;
  try {
    const inserted = await env.DB.prepare(OFFER_INSERT_SQL)
      .bind(
        parsed.title,
        parsed.detail,
        parsed.price,
        stock,
        parsed.kind,
        codeMode ? "" : parsed.deliverable,
        parsed.seller,
        identity.userId,
        createdAt,
        createdAt,
      )
      .all();
    offerId = Number(inserted?.results?.[0]?.id ?? 0);
  } catch {
    return failure(503, "write_failed", "上架没写成，稍后再试");
  }
  if (!offerId) return failure(503, "write_failed", "上架没写成，稍后再试");

  // 交付式商品没有码行：商品行写完就是全部，库存已经是 `p_stock`。
  if (!codeMode) return reply({ id: offerId, codes: 0, stock }, 200);

  try {
    await env.DB.prepare(CODES_INSERT_SQL)
      .bind(offerId, JSON.stringify(parsed.codes))
      .run();
  } catch {
    // 码行没写进去：把库存改成真实条数（= 0），别留一个「有库存但没码」的架位。
    try {
      await env.DB.prepare(OFFER_STOCK_SYNC_SQL).bind(offerId, canonicalUtc(Date.now()), offerId).run();
    } catch {
      // 收尾也失败就让它留在架上，下一次核对库存时会被这条语句修正。
    }
    return failure(503, "write_failed", "码没写进去，这次不算上架");
  }

  return reply({ id: offerId, codes: parsed.codes.length, stock }, 200);
}

/**
 * 兑换一件商品。**本轮唯一真正危险的一段**：一次请求里要同时发生「码给出去」和「分扣掉」，
 * 而 D1 没有跨语句事务、也不允许一条请求里发 `/batch`。
 *
 * 压法（三条各自带条件的语句，没有一条是"先查再写"）：
 *
 *   1. `UPDATE point_offer_codes … WHERE id = (SELECT … ORDER BY id LIMIT 1) RETURNING code`
 *      —— 单语句领码。子查询只挑 `claimed_by IS NULL` 的行，UPDATE 把 `claimed_by` 写上，
 *      `RETURNING` 把码带回来。两个请求同时进来时，第二个的 UPDATE 要么看到第一个已经写上的行
 *      （子查询选到下一个），要么在 SQLite 的写锁上等；**同一个码不可能被两个人拿到**。
 *   2. `INSERT INTO points_ledger … SELECT … WHERE (SELECT sum(delta) …) >= price`
 *      —— 扣分也是一条带条件的语句：余额不够就一行都不插，`changes = 0`。余额只能靠追加负
 *      delta 变少，所以**它不可能被扣成负数**（`sum(delta) >= price` 是这条 INSERT 自己的
 *      前置条件，没有中间态）。
 *   3. `UPDATE point_offers SET stock = stock - 1, sold = sold + 1 WHERE id = ? AND stock > 0`
 *      —— 库存带 `stock > 0` 的条件，卖完的架子不会变成 -1。
 *
 * 为什么是「先领码、后扣分」而不是反过来：
 *   * 先扣分后领码，领码失败就得退款（一条 +price 的补偿流水）。退款能补回分，但**码池已空时
 *     每一步都在动钱**，用户看到的是一次「扣了又退」，对账里多两条无意义的流水。
 *   * 先领码后扣分，扣分失败就把码放回池子（`CODE_RELEASE_SQL`，条件是 `claimed_by = 我`），
 *     分一分没动。失败路径上唯一的残留是「码被标成已领但没人收到」，**不会白送给任何人**：
 *     码要等所有步骤成功之后才写进回包，中途失败的回包里没有码。
 *
 * 中途失败到底会不会白送一个码：**不会**。最坏情况是进程在第 1、2 步之间挂掉（catch 都没跑到），
 * 那个码停在 `claimed_by = 某人` 上而这个人没收到也没付分 —— 少一个码，不是白送一个码，
 * 对账时 `claimed_by` 有值但 `points_ledger` 里没有对应 `ref` 的那一行就是它，一条 UPDATE 就能放回。
 * 这个残留写进档案里了，不要以为它是零。
 *
 * 同一个人能不能重复兑换同一件商品：能，原函数没有每人限领（`point_orders` 只是全量追加），
 * 唯一的闸是库存和余额。这里照原样。
 *
 * **没有码池的商品**（原函数 `has_pool = false` 那一支，`point_offers.deliverable` 那一段话）：
 * 没有码可领，于是把「领码」这一步换成「占一份库存」（同一条 `OFFER_STOCK_SQL`，`stock > 0` 是
 * 语句自己的条件），失败（并发买走最后一份）就把那一份放回去（`OFFER_STOCK_RESTORE_SQL`）。
 * 顺序仍是**先占、后扣分**：先扣分的话，库存被并发买空时得退一笔钱，账本上多两条「扣了又退」的
 * 流水；先占库存时失败只需放回那一份，分一分没动。ref 写成 `offer:<id>:<时间>`；有码池那一支
 * 还是 `code:<码行 id>`，对账各按各的键找得到。
 */
async function redeemOffer(env, identity, parsed, now) {
  const buyer = identity.userId;
  const offer = await baselineFirst(env, OFFER_ROW_SQL, [parsed.offerId]);
  if (!offer) return refusal({ error: "这件商品不在了", balance: 0 });
  if (Number(offer.active ?? 0) !== 1) return refusal({ error: "这件商品已经下架" });
  if (String(offer.seller_id ?? "") === buyer) return refusal({ error: "自己挂的东西不用兑" });
  if (Number(offer.stock ?? 0) <= 0) return refusal({ error: "卖完了" });

  const price = Number(offer.price ?? 0);
  const title = String(offer.title ?? "");
  // 成交快照的另一半：卖家署名 / 卖家身份 / 说明 / 类型。统一在商品行读回来这一刻定下来，
  // 之后写进 point_orders，卖家再改商品不会影响这笔订单。
  const detail = String(offer.detail ?? "");
  const kind = String(offer.kind ?? "other");
  const seller = String(offer.seller ?? "");
  const sellerId = String(offer.seller_id ?? "");
  // 池子在不在决定交付什么（原函数第 200 行那个 `select exists(...)`）：有池取一个码，
  // 没池交 `deliverable`。没有池又没写交付内容的架位不给成交 —— 原函数那样做会把分扣掉、
  // 回一段空字符串，那种「扣了分什么也没拿到」这里不做。
  const hasPool = Number(offer.has_pool ?? 0) === 1;
  const giveaway = String(offer.deliverable ?? "");
  if (!hasPool && giveaway === "") return refusal({ error: "码已经发完了" });

  // 这一步的余额只用来拼「还差 N 分」那句话，不当判断依据（真正的判断在下面那条带条件的 INSERT）。
  const wallet = await baselineFirst(env, BALANCE_SQL, [buyer]);
  const before = Number(wallet?.balance ?? 0);
  if (before < price) {
    return refusal({ error: `积分不够：还差 ${price - before} 分`, balance: before });
  }

  const claimedAt = canonicalUtc(now);
  let claimed = null;
  /** 交付式商品已经占下一份库存：失败路径要放回去（有码池那一支放回的是码）。 */
  let reserved = false;
  if (hasPool) {
    try {
      const result = await env.DB.prepare(CODE_CLAIM_SQL).bind(buyer, claimedAt, parsed.offerId).all();
      claimed = result?.results?.[0] ?? null;
    } catch {
      return failure(503, "write_failed", "兑换没写成，稍后再试");
    }
    if (!claimed) return refusal({ error: "码已经发完了", balance: before });
  } else {
    try {
      const stocked = await env.DB.prepare(OFFER_STOCK_SQL).bind(claimedAt, parsed.offerId).run();
      if (Number(stocked?.meta?.changes ?? 0) !== 1) return refusal({ error: "卖完了", balance: before });
    } catch {
      return failure(503, "write_failed", "兑换没写成，稍后再试");
    }
    reserved = true;
  }

  const codeId = claimed ? Number(claimed.id) : 0;
  const code = hasPool ? String(claimed.code ?? "") : giveaway;
  const ref = hasPool ? `code:${codeId}` : `offer:${parsed.offerId}:${claimedAt}`;

  let debitId = 0;
  try {
    // `RETURNING id`：`.all()` 读结果行（与领码同一口径；node:sqlite / D1 都回 results）。
    const debit = await env.DB.prepare(LEDGER_DEBIT_SQL)
      .bind(buyer, -price, ref, claimedAt, buyer, price)
      .all();
    debitId = Number(debit?.results?.[0]?.id ?? 0);
  } catch {
    debitId = 0;
  }
  const debited = debitId > 0;

  if (!debited) {
    // 余额在占位与扣分之间被别处花掉了（同一件商品的两次并发兑换）：把占下的东西放回去，分不动。
    if (reserved) {
      await restoreStock(env, parsed.offerId, Date.now());
    } else {
      await releaseCode(env, codeId, buyer);
    }
    const latest = await baselineFirst(env, BALANCE_SQL, [buyer]);
    const balance = Number(latest?.balance ?? 0);
    return refusal({ error: `积分不够：还差 ${Math.max(price - balance, 0)} 分`, balance });
  }

  // 扣分成功后立刻固化订单快照（0055）。顺序放在「给卖家记账 / 最终扣库存」之前：
  //   * 这一步行之前，后面任何一步失败都只涉及买家退款与放回码 / 库存，卖家还没收钱；
  //   * 订单写失败就完整回滚买家扣分与占位，返回 503 —— 不把「付了分却没有订单」的成功路径留下来。
  // `source_key`：码池成交用 `code:<码行 id>`（码只能被领一次）；交付式成交用 `ledger:<扣分流 id>`
  // （同一毫秒两笔同价同商品的成交也不会撞键）。
  const sourceKey = hasPool ? `code:${codeId}` : `ledger:${debitId}`;
  let orderId = 0;
  try {
    const inserted = await env.DB.prepare(ORDER_INSERT_SQL)
      .bind(
        parsed.offerId, title, detail, price, kind, seller, sellerId, buyer, code,
        claimedAt, sourceKey, codeId, debitId,
      )
      .all();
    orderId = Number(inserted?.results?.[0]?.id ?? 0);
    if (!orderId) throw new Error("order insert failed");
  } catch {
    await refundRedeem(env, { buyer, price, ref, now: Date.now() });
    if (reserved) {
      await restoreStock(env, parsed.offerId, Date.now());
    } else {
      await releaseCode(env, codeId, buyer);
    }
    return failure(503, "write_failed", "兑换没写成，分已经退回");
  }

  // 到这里钱已经动了。后面任何一步失败都要退：退款流水 + 把码/那一份库存放回去 + 订单标退款。
  try {
    // **顺序是有意的：先扣库存，再把钱给卖家。**
    //
    // 反过来的话有一条会凭空造分的路径：卖家先 +price，然后扣库存失败（并发买走最后一件）→
    // 走到下面的退款分支，那里只把买家的钱退回，**没有人把卖家那笔收回来** → 账本上平白多出 price 分。
    // 连退款也救不了，因为 `refundRedeem` 只认买家。
    // 换成先扣库存：库存这步失败时卖家还没被记账，退款 + 放回码就把两边都还原了。
    // 交付式商品在领码那一步已经占过库存了（`reserved`），这里不再扣第二次。
    if (!reserved) {
      const stocked = await env.DB.prepare(OFFER_STOCK_SQL).bind(claimedAt, parsed.offerId).run();
      if (Number(stocked?.meta?.changes ?? 0) !== 1) throw new Error("stock race");
    }
    // 卖家拿全款：这套积分只在用户之间转，平台不抽成（原函数同一句注释）。
    if (sellerId !== "" && sellerId !== buyer) {
      await env.DB.prepare(LEDGER_CREDIT_SQL)
        .bind(sellerId, price, "sold", ref, claimedAt)
        .run();
    }
  } catch {
    await markOrderRefunded(env, orderId);
    await refundRedeem(env, { buyer, price, ref, now: Date.now() });
    if (reserved) {
      await restoreStock(env, parsed.offerId, Date.now());
    } else {
      await releaseCode(env, codeId, buyer);
    }
    return failure(503, "write_failed", "兑换没写成，分已经退回");
  }

  const latest = await baselineFirst(env, BALANCE_SQL, [buyer]);
  const balance = Number(latest?.balance ?? 0);

  return reply({
    ok: true,
    balance,
    // 有码池的商品把码放在 `code` 里，`deliverable` 是同一份（老客户端读它，新页面读 `code`）。
    // 没有码池的商品两者都是 `point_offers.deliverable` 那一段话（原函数同一口径）。
    deliverable: code,
    code,
    title,
    price,
    // 0055 的 point_orders 订单 id（成交后立刻写入，`myOrders` 读的就是它）。
    order_id: orderId,
  }, 200);
}

/** 把码放回池子：条件是「这个码现在写着我的名」，别把别人刚领走的行放回去。 */
async function releaseCode(env, codeId, buyer) {
  try {
    await env.DB.prepare(CODE_RELEASE_SQL).bind(codeId, buyer).run();
  } catch {
    // 放不回去就留一条「已领未付」的码，对账时按 ref 找得到（档案里记了这个残留）。
  }
}

/** 把交付式商品占下的那一份库存放回去（它没有码可放回）。 */
async function restoreStock(env, offerId, now) {
  try {
    await env.DB.prepare(OFFER_STOCK_RESTORE_SQL).bind(canonicalUtc(now), offerId).run();
  } catch {
    // 放不回去就少一份可卖的：对账时 `sold` 会比账本里 `redeem` 的笔数多一。
  }
}

/** 退款时把刚固化的订单标成 refunded（写侧失败收尾，失败就留着 completed 由对账兜）。 */
async function markOrderRefunded(env, orderId) {
  if (!orderId) return;
  try {
    await env.DB.prepare(ORDER_REFUND_SQL).bind(orderId).run();
  } catch {
    // 标记失败就留一条 completed 的残留，对账时按 ref 与退款流水能找到。
  }
}

/** 退一次兑换：追加一条 +price 的流水（账本只追加，不改历史）。 */
async function refundRedeem(env, { buyer, price, ref, now }) {
  try {
    await env.DB.prepare(LEDGER_CREDIT_SQL)
      .bind(buyer, price, "refund", ref, canonicalUtc(now))
      .run();
  } catch {
    // 退款也失败：用户在账本里看到一笔负数、没有对应退款，对账按 ref 能找到并手工补。
  }
}

/**
 * 七条路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这七个路径上的 GET/HEAD 会这样，好让 index.js 把读请求
 * 照旧交给后面的路由表。
 */
export async function pointsWrite(request, env) {
  const { pathname } = new URL(request.url);
  const route = ROUTES.get(pathname);
  if (!route) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  if (request.method !== "POST") {
    return failure(405, "method_not_allowed", "这条路由只收 POST", {}, { Allow: "GET, POST" });
  }

  if (!hasD1(env)) return failure(503, "service_unavailable", "服务暂时不可用");
  if (!identityConfigured(env)) return failure(503, "identity_not_configured", "服务暂时不可用");

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return failure(415, "unsupported_media_type", "请求体要是 application/json");
  }

  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return failure(413, "payload_too_large", "请求体太大");
  if (parsedBody.invalid) return failure(400, "invalid_json", "请求体不是 JSON");
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return failure(400, "invalid_body", "请求体形状不对", { field: "body" });
  }

  let identity;
  try {
    identity = await resolveIdentity(credentialRequest(request, payload), env);
  } catch {
    return failure(503, "identity_not_configured", "服务暂时不可用");
  }
  if (!identity && route.identity) {
    return failure(401, "identity_required", "没认出身份，登录一下再来");
  }

  if (identity) {
    try {
      if (await isBanned(env, identity.userId)) {
        return failure(403, "banned", "这个身份被封了");
      }
    } catch {
      // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而整片写不进去。
    }
  }

  let validated = { value: {} };
  if (route.action === "publish") {
    validated = parsePublishPayload(payload);
  } else if (route.action === "redeem") {
    validated = parseRedeemPayload(payload);
  }
  if (validated.field) {
    return failure(400, "invalid_body", "请求字段不对", { field: validated.field });
  }

  const now = Date.now();
  const keys = identity ? [`principal:${identity.userId}`, `ip:${clientIp(request)}`] : [`ip:${clientIp(request)}`];
  try {
    const retryAfter = await throttle(env, route.bucket, keys, now);
    if (retryAfter > 0) {
      return failure(429, "rate_limited", "点太快了，等一会儿再试", { retryAfter }, { "Retry-After": String(retryAfter) });
    }
  } catch {
    return failure(503, "service_unavailable", "服务暂时不可用");
  }

  try {
    if (route.action === "account") {
      return reply(await accountView(env, identity?.userId ?? "", now), 200);
    }
    if (route.action === "checkIn") {
      return await checkIn(env, identity, now);
    }
    if (route.action === "offers") {
      return reply(await offersView(env, identity?.userId ?? "", now), 200);
    }
    if (route.action === "myCodes") {
      return reply(await myCodesView(env, identity?.userId ?? ""), 200);
    }
    if (route.action === "myOrders") {
      return reply(await myOrdersView(env, identity?.userId ?? ""), 200);
    }
    if (route.action === "ledger") {
      // 这条路由必须认身份（见 ROUTES 的注释），走到这里 identity 一定在。
      return reply(await ledgerView(env, identity.userId), 200);
    }
    if (route.action === "publish") {
      return await publishOffer(env, identity, validated.value, now);
    }
    return await redeemOffer(env, identity, validated.value, now);
  } catch {
    return failure(503, "write_failed", "没写成，稍后再试");
  }
}

/** 给测试与探针用的常量出口：不要在别处复制这些数字。 */
export const POINTS_ROUTES = Object.freeze({
  ACCOUNT_PATH,
  CHECK_IN_PATH,
  OFFERS_PATH,
  PUBLISH_PATH,
  REDEEM_PATH,
  MY_CODES_PATH,
  MY_ORDERS_PATH,
  LEDGER_PATH,
  WINDOW_SECONDS,
  MAX_CODES,
  MAX_CODE_LENGTH,
  MAX_TITLE_LENGTH,
  MAX_DETAIL_LENGTH,
  PRICE_MIN,
  PRICE_MAX,
  STOCK_MIN,
  STOCK_MAX,
  SHELF_LIMIT,
  MY_CODES_LIMIT,
  MY_ORDERS_LIMIT,
  LEDGER_LIMIT,
});
