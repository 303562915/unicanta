import { emailOf, ensureIdentity } from "./user-email.js";

/** Only the two public categories are watchable. A category means its canonical product-ID set. */
export const HAOKA_WATCH_CATEGORIES = ["mobile", "broadband"];

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

export function normalizeHaokaCategories(value) {
  if (!Array.isArray(value)) return [];
  return [...new Set(value.map(String))].filter((value) => HAOKA_WATCH_CATEGORIES.includes(value));
}

export function normalizeHaokaProductIds(value) {
  if (!Array.isArray(value)) return [];
  return [...new Set(value.map((item) => String(item ?? "").trim()).filter((item) => item && item.length <= 160))].slice(0, 40);
}

async function stateFor(env, userId) {
  const [sub, watches, products] = await Promise.all([
    env.DB.prepare(
      "SELECT email_notify, last_event_id, updated_at FROM haoka_watch_subscriptions WHERE user_id = ?",
    ).bind(userId).first(),
    env.DB.prepare(
      "SELECT category, baseline_generation, updated_at FROM haoka_watch_categories WHERE user_id = ? ORDER BY category",
    ).bind(userId).all(),
    env.DB.prepare(
      "SELECT product_id, baseline_generation, updated_at FROM haoka_watch_products WHERE user_id = ? ORDER BY product_id",
    ).bind(userId).all(),
  ]);
  return { sub, watches: watches?.results || [], products: products?.results || [] };
}

function responseState(email, state) {
  return {
    email,
    emailNotify: Boolean(state.sub?.email_notify),
    categories: state.watches.map((row) => row.category).filter((value) => HAOKA_WATCH_CATEGORIES.includes(value)),
    productIds: state.products.map((row) => row.product_id),
    lastEventId: Number(state.sub?.last_event_id || 0),
  };
}

async function currentGeneration(env) {
  const catalog = await env.DB.prepare(
    "SELECT generation, complete FROM haoka_catalog_meta WHERE id = 1",
  ).first();
  // Before the first complete snapshot, 0 means "baseline at the next snapshot", not "empty catalog".
  return Number(catalog?.complete) === 1 ? Number(catalog.generation) : 0;
}

async function saveState(env, userId, email, payload, existing) {
  if (!email) return { error: "email_not_bound" };
  const categories = normalizeHaokaCategories(payload?.categories);
  const productIds = normalizeHaokaProductIds(payload?.productIds);
  const emailNotify = payload?.emailNotify !== false ? 1 : 0;
  const now = new Date().toISOString();
  const previousCategories = new Set((existing?.watches || []).map((row) => row.category));
  const previousProducts = new Set((existing?.products || []).map((row) => row.product_id));
  const generation = await currentGeneration(env);
  const statements = [];

  for (const category of categories) {
    if (!previousCategories.has(category)) {
      statements.push(env.DB.prepare(
        `INSERT INTO haoka_watch_categories (user_id, category, baseline_generation, updated_at)
         VALUES (?,?,?,?) ON CONFLICT(user_id, category) DO NOTHING`,
      ).bind(userId, category, generation, now));
    }
  }
  for (const category of previousCategories) {
    if (!categories.includes(category)) {
      statements.push(env.DB.prepare(
        "DELETE FROM haoka_watch_categories WHERE user_id = ? AND category = ?",
      ).bind(userId, category));
    }
  }
  for (const productId of productIds) {
    if (!previousProducts.has(productId)) {
      statements.push(env.DB.prepare(
        `INSERT INTO haoka_watch_products (user_id, product_id, baseline_generation, updated_at)
         VALUES (?,?,?,?) ON CONFLICT(user_id, product_id) DO NOTHING`,
      ).bind(userId, productId, generation, now));
    }
  }
  for (const productId of previousProducts) {
    if (!productIds.includes(productId)) {
      statements.push(env.DB.prepare(
        "DELETE FROM haoka_watch_products WHERE user_id = ? AND product_id = ?",
      ).bind(userId, productId));
    }
  }
  // A brand-new subscription should not pick up historical events. Reset the cursor when nothing
  // remains followed as well: if the user later follows something, it gets a fresh baseline.
  const hadSubscription = Boolean(existing?.sub);
  const resetCursor = !hadSubscription || (categories.length === 0 && productIds.length === 0);
  const lastEventId = resetCursor ? 0 : Number(existing.sub.last_event_id || 0);
  statements.push(env.DB.prepare(
    `INSERT INTO haoka_watch_subscriptions (user_id, email_notify, last_event_id, updated_at)
     VALUES (?,?,?,?)
     ON CONFLICT(user_id) DO UPDATE SET email_notify = excluded.email_notify,
       last_event_id = excluded.last_event_id, updated_at = excluded.updated_at`,
  ).bind(userId, emailNotify, lastEventId, now));
  try {
    await env.DB.batch(statements);
  } catch (error) {
    return { error: "subscription_write_failed", message: String(error?.message || error).slice(0, 160) };
  }
}

/** GET /api/v1/haoka-updates — recent private-catalog shelf changes for the in-app updates page. */
export async function haokaUpdates(request, env = {}) {
  if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  const rawLimit = Number(new URL(request.url).searchParams.get("limit") || 100);
  const limit = Number.isFinite(rawLimit) ? Math.min(100, Math.max(1, Math.trunc(rawLimit))) : 100;
  try {
    const [events, meta, recent] = await Promise.all([
      env.DB.prepare(
        `SELECT id, category, kind, product_id, name, created_at
           FROM haoka_catalog_events
          ORDER BY id DESC LIMIT ?`,
      ).bind(limit).all(),
      env.DB.prepare("SELECT last_success_at FROM haoka_catalog_meta WHERE id = 1").first(),
      env.DB.prepare("SELECT new_products_json, updated_at FROM haoka_private_recent WHERE id = 1").first(),
    ]);
    let recentNew = [];
    try {
      const parsed = JSON.parse(String(recent?.new_products_json || "[]"));
      recentNew = Array.isArray(parsed) ? parsed.slice(0, 30) : [];
    } catch {
      recentNew = [];
    }
    return json({
      updates: (events?.results || []).map((row) => ({
        id: Number(row.id || 0),
        category: String(row.category || ""),
        kind: String(row.kind || ""),
        productId: String(row.product_id || ""),
        name: String(row.name || ""),
        createdAt: String(row.created_at || ""),
      })),
      recentNew,
      recentUpdatedAt: String(recent?.updated_at || ""),
      checkedAt: String(meta?.last_success_at || ""),
    });
  } catch (error) {
    console.warn(JSON.stringify({ task: "haoka_updates", ok: false, error: String(error?.message || error).slice(0, 200) }));
    return json({ error: "updates_read_failed" }, 503);
  }
}

/** GET/POST /api/v1/haoka-watches — account-owned category watches; email comes from profile-email. */
export async function haokaWatches(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);
  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);

  const email = String(await emailOf(env, identity.userId) || "").trim().toLowerCase();
  const existing = await stateFor(env, identity.userId);

  if (request.method === "GET") {
    return json({ subscription: responseState(email, existing) });
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (payload?.test === true) {
    if (!email) return json({ error: "email_not_bound" }, 400);
    try {
      const { sendSmtpMail } = await import("./smtp.js");
      await sendSmtpMail(env, {
        to: email,
        subject: "流量卡与宽带更新提醒 · 测试邮件",
        text: "这是一封来自 UniCanta 的测试邮件。\r\n\r\n关注号卡或宽带后，商品新上架或从在售列表消失时，会发送汇总提醒。",
      });
      return json({ ok: true, test: true });
    } catch (error) {
      return json({ ok: false, error: "test_email_failed", message: String(error?.message || error).slice(0, 160) }, 502);
    }
  }

  const saved = await saveState(env, identity.userId, email, payload, existing);
  if (saved?.error) return json(saved, 400);
  return json({ subscription: responseState(email, await stateFor(env, identity.userId)) });
}

function mailBody(rows) {
  const lines = [];
  let category = "";
  for (const row of rows) {
    if (row.category !== category) {
      category = row.category;
      lines.push(category === "broadband" ? "宽带：" : "号卡：");
    }
    lines.push(`- ${row.kind === "added" ? "新上架" : "已从在售列表消失"}：${row.name || row.product_id}`);
  }
  lines.push("", "这是定时对比私域在售清单和后台最新新品得到的提醒，商品可能已调整，请打开 UniCanta 查看最新详情。");
  return lines.join("\r\n");
}

/**
 * Send one summary per subscribed account. An event is claimed per user before SMTP; a failed
 * send keeps that user's cursor unchanged. A crash after SMTP and before the cursor update may
 * repeat one summary (at-least-once delivery), but must never silently lose a shelf change.
 */
export async function notifyHaokaWatchers(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? (async (environment, mail) => {
    const { sendSmtpMail } = await import("./smtp.js");
    return sendSmtpMail(environment, mail);
  });
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const subscriptions = await env.DB.prepare(
    `SELECT s.user_id, coalesce(nullif(e.email, ''), '') AS email, s.email_notify, s.last_event_id
       FROM haoka_watch_subscriptions s LEFT JOIN user_emails e ON e.user_id = s.user_id`,
  ).all();
  let checked = 0;
  let sent = 0;
  let failed = 0;
  const MAX_MAIL_PER_RUN = 30;
  for (const sub of subscriptions?.results || []) {
    if (sent + failed >= MAX_MAIL_PER_RUN) break;
    const email = String(sub.email || "").trim();
    if (!Number(sub.email_notify) || !email) continue;
    checked++;
    // Each event stores its category generation and product name, so a removed item remains
    // readable after the snapshot moves on. A followed category gets every change in that
    // category; a followed product gets only changes for that product. Both use their own
    // baseline generation, and the per-user cursor advances only after SMTP accepts the mail.
    const events = await env.DB.prepare(
      `SELECT DISTINCT ev.id, ev.category, ev.kind, ev.product_id,
              coalesce(nullif(ev.name, ''), ev.product_id) AS name
         FROM haoka_catalog_events ev
        WHERE ev.id > ? AND (
          EXISTS (
            SELECT 1 FROM haoka_watch_categories w
             WHERE w.user_id = ? AND w.category = ev.category
               AND ev.generation > w.baseline_generation
          ) OR EXISTS (
            SELECT 1 FROM haoka_watch_products p
             WHERE p.user_id = ? AND p.product_id = ev.product_id
               AND ev.generation > p.baseline_generation
          )
        )
        ORDER BY ev.id ASC LIMIT 500`,
    ).bind(Number(sub.last_event_id || 0), sub.user_id, sub.user_id).all();
    const rows = events?.results || [];
    if (!rows.length) continue;
    const lastId = Number(rows[rows.length - 1].id);
    const subject = `UniCanta 商品更新提醒：${rows.length} 条号卡/宽带变化`;
    try {
      await sendMail(env, { to: email, subject, text: mailBody(rows) });
      await env.DB.prepare(
        "UPDATE haoka_watch_subscriptions SET last_event_id = ?, updated_at = ? WHERE user_id = ? AND last_event_id = ?",
      ).bind(lastId, new Date().toISOString(), sub.user_id, Number(sub.last_event_id || 0)).run();
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "haoka_watch_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }
  let web = { ok: true, skipped: true };
  try {
    const { notifyHaokaWebWatchers } = await import("./haoka-web.js");
    web = await notifyHaokaWebWatchers(env, options);
  } catch (error) {
    web = { ok: false, error: "web_notify_failed" };
    console.warn(JSON.stringify({
      task: "haoka_watch_notify",
      ok: false,
      error: String(error?.message || error).slice(0, 200),
    }));
  }
  return { ok: true, checked, sent, failed, web };
}
