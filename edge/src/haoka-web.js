const CATEGORIES = [
  "mobile", "broadband",
  "mobile_added", "mobile_removed", "broadband_added", "broadband_removed",
];
const DEFAULT_PAGE_URL = "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/haoka/index.html";
const AGENT_EMAILS = new Set(["123456@qq.com"]);

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Access-Control-Max-Age": "86400",
  };
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders(),
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function preflight() {
  return new Response(null, { status: 204, headers: corsHeaders() });
}

function parseJson(value, fallback) {
  try {
    const parsed = JSON.parse(String(value || ""));
    return parsed && typeof parsed === "object" ? parsed : fallback;
  } catch {
    return fallback;
  }
}

function normalizeEmail(value) {
  const email = String(value || "").trim().toLowerCase();
  if (email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return "";
  return email;
}

function normalizeCategories(value) {
  if (!Array.isArray(value)) return [];
  return [...new Set(value.map(String))].filter((category) => CATEGORIES.includes(category));
}

function pageUrl(env) {
  const value = String(env.HAOKA_WEB_PAGE_URL || DEFAULT_PAGE_URL).trim();
  return value.endsWith("/") ? value : `${value}/`;
}

async function tokenFor(env, email) {
  const secret = String(env.IDENTITY_HMAC_SECRET || env.HAOKA_WEB_SECRET || "").trim();
  if (!secret) throw new Error("web_watch_secret_missing");
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = new Uint8Array(await crypto.subtle.sign("HMAC", key, encoder.encode(email)));
  let binary = "";
  for (const byte of signature) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function sameToken(expected, supplied) {
  const left = String(expected || "");
  const right = String(supplied || "");
  if (!left || left.length !== right.length) return false;
  let diff = 0;
  for (let index = 0; index < left.length; index++) diff |= left.charCodeAt(index) ^ right.charCodeAt(index);
  return diff === 0;
}

function agentCommission(value) {
  const amount = Number(value) || 0;
  return amount > 50 ? Math.round(amount * 0.65 * 100) / 100 : amount;
}

function productView(item, fallback = {}, categoryHint = "", showCommission = false) {
  const id = String(item?.id || fallback?.id || "").trim();
  const rawTags = item?.keywords ?? item?.tags ?? fallback?.keywords ?? fallback?.tags ?? "";
  const tags = (Array.isArray(rawTags) ? rawTags : String(rawTags).split(/[,，]/))
    .map((tag) => String(tag).trim())
    .filter(Boolean)
    .slice(0, 10);
  const rawCommission = Number(item?.commissionAmount ?? fallback?.commissionAmount ?? 0) || 0;
  const commissionAmount = showCommission ? agentCommission(rawCommission) : 0;
  const commissionType = showCommission ? String(item?.commissionType || fallback?.commissionType || "").trim().slice(0, 40) : "";
  const originalCommissionText = showCommission ? String(item?.commissionText || fallback?.commissionText || "").trim().slice(0, 80) : "";
  const commissionText = !showCommission ? "" : rawCommission > 50
    ? `¥${commissionAmount.toFixed(2)}${commissionType ? `(${commissionType})` : ""}`
    : (originalCommissionText || (commissionAmount ? `¥${commissionAmount.toFixed(2)}${commissionType ? `(${commissionType})` : ""}` : ""));
  return {
    id,
    name: String(item?.name || fallback?.name || "").trim().slice(0, 240),
    category: String(item?.category || fallback?.category || categoryHint || "mobile"),
    isp: String(item?.isp || fallback?.isp || "").trim().slice(0, 40),
    image: String(item?.imageBed || item?.image || fallback?.imageBed || fallback?.image || "").trim().slice(0, 500),
    sourceImage: String(item?.image || fallback?.image || "").trim().slice(0, 500),
    commissionAmount,
    commissionText,
    commissionType,
    maxMoney: showCommission ? agentCommission(Number(item?.maxMoney ?? fallback?.maxMoney ?? 0) || 0) : 0,
    nowPrice: String(item?.nowPrice || fallback?.nowPrice || "").trim().slice(0, 40),
    oldPrice: String(item?.oldPrice || fallback?.oldPrice || "").trim().slice(0, 40),
    priceUnit: String(item?.priceUnit || fallback?.priceUnit || "").trim().slice(0, 40),
    generalData: String(item?.generalData || fallback?.generalData || "").trim().slice(0, 40),
    directData: String(item?.directData || fallback?.directData || "").trim().slice(0, 40),
    minutes: String(item?.minutes || fallback?.minutes || "").trim().slice(0, 40),
    sales: Number(item?.sales ?? fallback?.sales ?? 0) || 0,
    shareUrl: String(item?.shareUrl || fallback?.shareUrl || "").trim().slice(0, 500),
    taocan: String(item?.taocan || fallback?.taocan || "").trim().slice(0, 240),
    recommended: Boolean(item?.recommended ?? fallback?.recommended),
    tags,
    age1: Number(item?.age1 || fallback?.age1 || 0) || 0,
    age2: Number(item?.age2 || fallback?.age2 || 0) || 0,
    area: String(item?.area || fallback?.area || "").trim().slice(0, 120),
    disableArea: String(item?.disableArea || fallback?.disableArea || "").trim().slice(0, 240),
    publicTime: String(item?.publicTime || fallback?.publicTime || "").trim().slice(0, 40),
  };
}

async function currentGeneration(env) {
  const row = await env.DB.prepare(
    "SELECT generation, complete FROM haoka_catalog_meta WHERE id = 1",
  ).first();
  return Number(row?.complete) === 1 ? Number(row.generation) : 0;
}

/** GET /api/v1/haoka-web — public private-card catalog + commission for the standalone web page. */
export async function haokaWeb(request, env = {}) {
  if (request.method === "OPTIONS") return preflight();
  if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);

  const requestUrl = new URL(request.url);
  const viewerEmail = normalizeEmail(requestUrl.searchParams.get("email"));
  const showCommission = AGENT_EMAILS.has(viewerEmail);
  const rawLimit = Number(requestUrl.searchParams.get("limit") || 100);
  const limit = Number.isFinite(rawLimit) ? Math.min(200, Math.max(1, Math.trunc(rawLimit))) : 100;
  try {
    const [snapshot, recent, meta, events] = await Promise.all([
      env.DB.prepare(
        "SELECT products_json, categories_json, updated_at FROM haoka_catalog_snapshot WHERE id = 1",
      ).first(),
      env.DB.prepare(
        "SELECT new_products_json, updated_at FROM haoka_private_recent WHERE id = 1",
      ).first(),
      env.DB.prepare("SELECT last_success_at FROM haoka_catalog_meta WHERE id = 1").first(),
      env.DB.prepare(
        `SELECT id, category, kind, product_id, name, created_at
           FROM haoka_catalog_events
          ORDER BY id DESC LIMIT ?`,
      ).bind(limit).all(),
    ]);

    const rawProducts = parseJson(snapshot?.products_json, []);
    const categories = parseJson(snapshot?.categories_json, {});
    const categoryById = new Map();
    for (const category of CATEGORIES) {
      for (const id of Array.isArray(categories?.[category]) ? categories[category] : []) {
        categoryById.set(String(id), category);
      }
    }
    const products = (Array.isArray(rawProducts) ? rawProducts : [])
      .filter((item) => item?.id)
      .map((item) => productView(item, {}, categoryById.get(String(item.id)) || "", showCommission));
    const productMap = new Map(products.map((item) => [item.id, item]));

    const rawRecent = parseJson(recent?.new_products_json, []);
    const recentNew = (Array.isArray(rawRecent) ? rawRecent : [])
      .filter((item) => item?.id)
      .map((item) => productView(productMap.get(String(item.id)), item, categoryById.get(String(item.id)) || "", showCommission));

    const updates = (events?.results || []).map((row) => {
      const productId = String(row.product_id || "");
      const product = productMap.get(productId);
      return {
        id: Number(row.id || 0),
        category: String(row.category || ""),
        kind: String(row.kind || ""),
        productId,
        name: String(row.name || product?.name || ""),
        createdAt: String(row.created_at || ""),
        ...(product ? { product } : {}),
      };
    });

    return json({
      ok: true,
      products,
      recentNew,
      updates,
      checkedAt: String(meta?.last_success_at || ""),
      recentUpdatedAt: String(recent?.updated_at || ""),
      updatedAt: String(snapshot?.updated_at || ""),
    });
  } catch (error) {
    console.warn(JSON.stringify({
      task: "haoka_web",
      ok: false,
      error: String(error?.message || error).slice(0, 200),
    }));
    return json({ error: "catalog_read_failed" }, 503);
  }
}

async function removeWebSubscription(env, email) {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM haoka_web_watch_categories WHERE email = ?").bind(email),
    env.DB.prepare("DELETE FROM haoka_web_watch_subscriptions WHERE email = ?").bind(email),
  ]);
}

/** GET/POST /api/v1/haoka-web-watch — email-only subscriptions for the standalone web page. */
export async function haokaWebWatch(request, env = {}) {
  if (request.method === "OPTIONS") return preflight();
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);

  const url = new URL(request.url);
  if (request.method === "GET") {
    const email = normalizeEmail(url.searchParams.get("email"));
    const supplied = String(url.searchParams.get("token") || "");
    if (!email || !supplied) return json({ error: "unsubscribe_token_required" }, 400);
    try {
      const expected = await tokenFor(env, email);
      if (!sameToken(expected, supplied)) return json({ error: "invalid_token" }, 403);
      await removeWebSubscription(env, email);
      return json({ ok: true, unsubscribed: true, email });
    } catch (error) {
      console.warn(JSON.stringify({
        task: "haoka_web_unsubscribe",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
      return json({ error: "unsubscribe_failed" }, 503);
    }
  }

  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  const email = normalizeEmail(payload?.email);
  if (!email) return json({ error: "invalid_email" }, 400);

  if (payload?.unsubscribe === true) {
    try {
      const expected = await tokenFor(env, email);
      if (!sameToken(expected, payload?.token)) return json({ error: "invalid_token" }, 403);
      await removeWebSubscription(env, email);
      return json({ ok: true, unsubscribed: true, email });
    } catch (error) {
      console.warn(JSON.stringify({
        task: "haoka_web_unsubscribe",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
      return json({ error: "unsubscribe_failed" }, 503);
    }
  }

  const categories = normalizeCategories(payload?.categories);
  if (!categories.length) return json({ error: "categories_required" }, 400);
  try {
    const [existing, existingCategories, generation] = await Promise.all([
      env.DB.prepare(
        "SELECT last_event_id FROM haoka_web_watch_subscriptions WHERE email = ?",
      ).bind(email).first(),
      env.DB.prepare(
        "SELECT category FROM haoka_web_watch_categories WHERE email = ?",
      ).bind(email).all(),
      currentGeneration(env),
    ]);
    const now = new Date().toISOString();
    const oldCategories = new Set((existingCategories?.results || []).map((row) => String(row.category)));
    const statements = [];
    for (const category of categories) {
      if (!oldCategories.has(category)) {
        statements.push(env.DB.prepare(
          `INSERT INTO haoka_web_watch_categories (email, category, baseline_generation, updated_at)
           VALUES (?,?,?,?) ON CONFLICT(email, category) DO NOTHING`,
        ).bind(email, category, generation, now));
      }
    }
    for (const category of oldCategories) {
      if (!categories.includes(category)) {
        statements.push(env.DB.prepare(
          "DELETE FROM haoka_web_watch_categories WHERE email = ? AND category = ?",
        ).bind(email, category));
      }
    }
    if (existing) {
      statements.push(env.DB.prepare(
        "UPDATE haoka_web_watch_subscriptions SET email_notify = 1, updated_at = ? WHERE email = ?",
      ).bind(now, email));
    } else {
      statements.push(env.DB.prepare(
        `INSERT INTO haoka_web_watch_subscriptions (email, email_notify, last_event_id, created_at, updated_at)
         VALUES (?,1,0,?,?)`,
      ).bind(email, now, now));
    }
    await env.DB.batch(statements);
    return json({
      ok: true,
      subscription: {
        email,
        emailNotify: true,
        categories,
        unsubscribeToken: await tokenFor(env, email),
      },
    });
  } catch (error) {
    console.warn(JSON.stringify({
      task: "haoka_web_subscribe",
      ok: false,
      error: String(error?.message || error).slice(0, 200),
    }));
    return json({ error: "subscribe_failed" }, 503);
  }
}

function mailBody(rows, link, unsubscribeUrl) {
  const lines = [];
  let category = "";
  for (const row of rows) {
    if (row.category !== category) {
      category = row.category;
      lines.push(category === "broadband" ? "宽带：" : "号卡：");
    }
    lines.push(`- ${row.kind === "added" ? "新上架" : "已从在售列表消失"}：${row.name || row.product_id}`);
  }
  lines.push("", `查看商品和佣金：${link}`, `退订：${unsubscribeUrl}`);
  return lines.join("\r\n");
}

/** Send web-page email summaries using the same event stream as the app. */
export async function notifyHaokaWebWatchers(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? (async (environment, mail) => {
    const { sendSmtpMail } = await import("./smtp.js");
    return sendSmtpMail(environment, mail);
  });
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const subscriptions = await env.DB.prepare(
    "SELECT email, last_event_id FROM haoka_web_watch_subscriptions WHERE email_notify = 1",
  ).all();
  let checked = 0;
  let sent = 0;
  let failed = 0;
  const MAX_MAIL_PER_RUN = 30;
  const link = pageUrl(env);
  for (const sub of subscriptions?.results || []) {
    if (sent + failed >= MAX_MAIL_PER_RUN) break;
    const email = normalizeEmail(sub.email);
    if (!email) continue;
    checked++;
    const events = await env.DB.prepare(
      `SELECT DISTINCT ev.id, ev.category, ev.kind, ev.product_id,
              coalesce(nullif(ev.name, ''), ev.product_id) AS name
         FROM haoka_catalog_events ev
        WHERE ev.id > ? AND EXISTS (
          SELECT 1 FROM haoka_web_watch_categories w
           WHERE w.email = ? AND (
             w.category = ev.category OR w.category = ev.category || '_' || ev.kind
           ) AND ev.generation > w.baseline_generation
        )
        ORDER BY ev.id ASC LIMIT 500`,
    ).bind(Number(sub.last_event_id || 0), email).all();
    const rows = events?.results || [];
    if (!rows.length) continue;
    const lastId = Number(rows[rows.length - 1].id);
    const token = await tokenFor(env, email);
    const unsubscribeUrl = `${link}?unsubscribe=1&email=${encodeURIComponent(email)}&token=${encodeURIComponent(token)}`;
    try {
      await sendMail(env, {
        to: email,
        subject: `UniCanta 私域卡更新提醒：${rows.length} 条号卡/宽带变化`,
        text: mailBody(rows, link, unsubscribeUrl),
      });
      await env.DB.prepare(
        "UPDATE haoka_web_watch_subscriptions SET last_event_id = ?, updated_at = ? WHERE email = ? AND last_event_id = ?",
      ).bind(lastId, new Date().toISOString(), email, Number(sub.last_event_id || 0)).run();
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "haoka_web_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }
  return { ok: true, checked, sent, failed };
}
