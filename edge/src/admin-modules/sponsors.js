// W11：赞助申报、赞助榜条目与款项核对的后台动作。
//
// 申报与榜单都在 Cloudflare D1：sponsor_claims / sponsor_entries；审核历史写
// admin_sponsor_claim_events，审计走 admin-core 的 auditEvent。
// 通过核对用 D1 batch 原子插入 sponsor_entries + 条件更新 sponsor_claims；
// 重复核对不会重复创建 entry，冲突时补偿本次新建的 entry。

import {
  json,
  canonicalUtc,
  parseId,
  parseHidden,
  cleanSearch,
  escapeLike,
  readPaging,
  paged,
  auditEvent,
  requireRole,
} from "../admin-core.js";

const CLAIM_STATUSES = new Set(["pending", "approved", "rejected", "all"]);
const ENTRY_KINDS = new Set(["money", "ai", "other", "all"]);

const CLAIM_SELECT = `
  id, owner, claimed_amount, confirmed_amount, name, anonymous, status, created_at,
  payment_time, reviewed_at, reviewer, sponsor_entry_id
`;
const ENTRY_SELECT = `
  id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
`;

function parseTimeBound(value) {
  if (value === undefined || value === null || value === "") return { ok: true, value: null };
  const ms = typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ms)) return { ok: false };
  return { ok: true, value: canonicalUtc(ms) };
}

function canonicalPaymentTime(value) {
  if (typeof value !== "string" && typeof value !== "number") return null;
  const ms = typeof value === "number" ? value : Date.parse(value);
  if (!Number.isFinite(ms)) return null;
  return canonicalUtc(ms);
}

function readAmountFilter(value) {
  if (value === undefined || value === null || value === "") return { ok: true, value: null };
  const n = Number(value);
  if (!Number.isFinite(n) || n < 0) return { ok: false };
  return { ok: true, value: n };
}

function readFlagFilter(value) {
  if (value === undefined || value === null || value === "") return { ok: true, value: null };
  if (String(value).trim().toLowerCase() === "all") return { ok: true, value: null };
  const parsed = parseHidden(value);
  if (parsed === null) return { ok: false };
  return { ok: true, value: parsed ? 1 : 0 };
}

function mapClaim(row) {
  return {
    id: String(row?.id ?? ""),
    owner: row?.owner ?? "",
    claimed_amount: Number(row?.claimed_amount ?? 0),
    confirmed_amount: row?.confirmed_amount === null || row?.confirmed_amount === undefined
      ? null
      : Number(row.confirmed_amount),
    name: row?.name ?? "",
    anonymous: Boolean(row?.anonymous),
    status: row?.status ?? "",
    created_at: row?.created_at ?? "",
    payment_time: row?.payment_time ?? null,
    reviewed_at: row?.reviewed_at ?? null,
    reviewer: row?.reviewer ?? "",
    sponsor_entry_id: row?.sponsor_entry_id ?? null,
  };
}

function mapEntry(row) {
  return {
    id: String(row?.id ?? ""),
    owner: row?.owner ?? "",
    name: row?.name ?? "",
    amount_yuan: Number(row?.amount_yuan ?? 0),
    token_count: Number(row?.token_count ?? 0),
    kind: row?.kind ?? "",
    note: row?.note ?? "",
    anonymous: Boolean(row?.anonymous),
    hidden: Boolean(row?.hidden),
    source: row?.source ?? "",
    created_at: row?.created_at ?? "",
    claim_id: row?.claim_id === null || row?.claim_id === undefined || row?.claim_id === ""
      ? null
      : String(row.claim_id),
  };
}

function mapEvent(row) {
  return {
    id: Number(row?.id ?? 0),
    claim_id: String(row?.claim_id ?? ""),
    action: row?.action ?? "",
    actor: row?.actor ?? "",
    detail: row?.detail ?? "",
    created_at: row?.created_at ?? "",
  };
}

function actorOf(ctx) {
  return String(ctx?.actor ?? "admin").trim().slice(0, 60) || "admin";
}

function newSponsorEntryId() {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(Date.now() * 1000 + random);
}

async function recordClaimEvent(env, claimId, action, actor, detail, now) {
  try {
    await env.DB.prepare(
      `INSERT INTO admin_sponsor_claim_events (claim_id, action, actor, detail, created_at)
       VALUES (?, ?, ?, ?, ?)`,
    ).bind(
      String(claimId).slice(0, 40),
      String(action).slice(0, 40),
      String(actor).slice(0, 80),
      String(detail ?? "").slice(0, 500),
      now,
    ).run();
  } catch {
    // 历史写入失败不回滚已完成的审核结果；审计仍会记录本次动作。
  }
}

async function sponsorClaimsV2(env, payload) {
  const p = payload ?? {};
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(id = ? OR id LIKE ? ESCAPE '\\' OR name LIKE ? ESCAPE '\\' OR owner LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like);
  }
  const status = String(p.status ?? "all").trim().toLowerCase();
  if (!CLAIM_STATUSES.has(status)) return json({ error: "invalid_status" }, 400);
  if (status !== "all") {
    where.push("status = ?");
    binds.push(status);
  }
  const minAmount = readAmountFilter(p.min_amount);
  if (!minAmount.ok) return json({ error: "invalid_min_amount" }, 400);
  if (minAmount.value !== null) {
    where.push("claimed_amount >= ?");
    binds.push(minAmount.value);
  }
  const maxAmount = readAmountFilter(p.max_amount);
  if (!maxAmount.ok) return json({ error: "invalid_max_amount" }, 400);
  if (maxAmount.value !== null) {
    where.push("claimed_amount <= ?");
    binds.push(maxAmount.value);
  }
  const from = parseTimeBound(p.from);
  if (!from.ok) return json({ error: "invalid_from" }, 400);
  if (from.value) {
    where.push("created_at >= ?");
    binds.push(from.value);
  }
  const to = parseTimeBound(p.to);
  if (!to.ok) return json({ error: "invalid_to" }, 400);
  if (to.value) {
    where.push("created_at <= ?");
    binds.push(to.value);
  }
  const whereSql = where.length > 0 ? where.join(" AND ") : "1=1";
  const { limit, offset } = readPaging(p);
  const result = await env.DB.prepare(
    `SELECT ${CLAIM_SELECT} FROM sponsor_claims
      WHERE ${whereSql}
      ORDER BY created_at DESC, id DESC
      LIMIT ? OFFSET ?`,
  ).bind(...binds, limit, offset).all();
  const count = await env.DB.prepare(
    `SELECT count(*) AS n FROM sponsor_claims WHERE ${whereSql}`,
  ).bind(...binds).first();
  return json(paged((result.results ?? []).map(mapClaim), Number(count?.n ?? 0), { limit, offset }));
}

async function sponsorClaimDetail(env, payload) {
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const claim = await env.DB.prepare(
    `SELECT ${CLAIM_SELECT} FROM sponsor_claims WHERE id = ?`,
  ).bind(id).first();
  if (!claim) return json({ error: "not_found" }, 404);

  let entry = null;
  if (claim.sponsor_entry_id !== null && claim.sponsor_entry_id !== undefined && String(claim.sponsor_entry_id) !== "") {
    entry = await env.DB.prepare(
      `SELECT ${ENTRY_SELECT} FROM sponsor_entries WHERE id = ?`,
    ).bind(String(claim.sponsor_entry_id)).first();
  }
  const events = await env.DB.prepare(
    `SELECT id, claim_id, action, actor, detail, created_at
       FROM admin_sponsor_claim_events
      WHERE claim_id = ?
      ORDER BY created_at DESC, id DESC`,
  ).bind(id).all();
  return json({
    claim: mapClaim(claim),
    entry: entry ? mapEntry(entry) : null,
    events: (events.results ?? []).map(mapEvent),
  });
}

async function approveClaim(env, ctx, claim, payload, id, note) {
  const amountRaw = payload.confirmed_amount ?? payload.amount ?? claim.claimed_amount;
  const amount = Number(amountRaw);
  if (!Number.isFinite(amount) || amount <= 0 || amount > 100000) {
    return json({ error: "invalid_amount" }, 400);
  }
  const confirmed = Math.round(amount * 100) / 100;
  const paymentTime = canonicalPaymentTime(payload.payment_time ?? payload.paid_at);
  if (!paymentTime) return json({ error: "invalid_payment_time" }, 400);

  const now = canonicalUtc();
  const reviewer = actorOf(ctx);
  const entryNote = "verified sponsorship";
  let lastError = null;

  for (let attempt = 0; attempt < 3; attempt += 1) {
    const entryId = newSponsorEntryId();
    const insertEntry = env.DB.prepare(
      `INSERT INTO sponsor_entries (
         id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
       )
       SELECT ?, owner, name, ?, 0, 'money', ?, anonymous, 0, 'admin', ?
         FROM sponsor_claims
        WHERE id = ? AND status = 'pending' AND sponsor_entry_id IS NULL`,
    ).bind(entryId, confirmed, entryNote, paymentTime, id);
    const updateClaim = env.DB.prepare(
      `UPDATE sponsor_claims
          SET status = 'approved', confirmed_amount = ?, payment_time = ?,
              reviewed_at = ?, reviewer = ?, sponsor_entry_id = ?
        WHERE id = ? AND status = 'pending' AND sponsor_entry_id IS NULL`,
    ).bind(confirmed, paymentTime, now, reviewer, entryId, id);

    let results;
    try {
      results = await env.DB.batch([insertEntry, updateClaim]);
    } catch (error) {
      lastError = error;
      continue;
    }

    const inserted = Number(results?.[0]?.meta?.changes ?? 0);
    const updated = Number(results?.[1]?.meta?.changes ?? 0);
    if (inserted === 1 && updated === 1) {
      await recordClaimEvent(env, id, "approve", reviewer, note, now);
      await auditEvent(env, ctx, {
        action: "sponsor-claim-review-v2",
        domain: "sponsors",
        targetId: id,
        detail: `approve amount=${confirmed} time=${paymentTime}${note ? ` note=${note}` : ""}`,
        reason: note,
        before: {
          status: claim.status,
          confirmed_amount: claim.confirmed_amount ?? null,
          payment_time: claim.payment_time ?? null,
          reviewer: claim.reviewer ?? "",
          sponsor_entry_id: claim.sponsor_entry_id ?? null,
        },
        after: {
          status: "approved",
          confirmed_amount: confirmed,
          payment_time: paymentTime,
          reviewer,
          sponsor_entry_id: entryId,
        },
      });
      return json({ ok: true, id, status: "approved", sponsor_entry_id: entryId });
    }

    // 条件更新失败：若本次 INSERT 已落行，按新建 id 补偿删除，避免遗留无主 entry。
    if (inserted === 1) {
      try {
        await env.DB.prepare("DELETE FROM sponsor_entries WHERE id = ?").bind(entryId).run();
      } catch {
        // 补偿失败保留原始冲突响应；该 entry 以 source='admin' 可人工识别。
      }
    }
    return json({ error: "conflict" }, 409);
  }
  return json({ error: "write_failed", detail: lastError ? "retry_exhausted" : "conflict" }, 503);
}

async function rejectClaim(env, ctx, claim, id, note) {
  const now = canonicalUtc();
  const reviewer = actorOf(ctx);
  const result = await env.DB.prepare(
    `UPDATE sponsor_claims
        SET status = 'rejected', reviewed_at = ?, reviewer = ?
      WHERE id = ? AND status = 'pending'`,
  ).bind(now, reviewer, id).run();
  if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  await recordClaimEvent(env, id, "reject", reviewer, note, now);
  await auditEvent(env, ctx, {
    action: "sponsor-claim-review-v2",
    domain: "sponsors",
    targetId: id,
    detail: `reject${note ? ` note=${note}` : ""}`,
    reason: note,
    before: {
      status: claim.status,
      confirmed_amount: claim.confirmed_amount ?? null,
      payment_time: claim.payment_time ?? null,
      reviewer: claim.reviewer ?? "",
      sponsor_entry_id: claim.sponsor_entry_id ?? null,
    },
    after: {
      status: "rejected",
      confirmed_amount: claim.confirmed_amount ?? null,
      payment_time: claim.payment_time ?? null,
      reviewer,
      sponsor_entry_id: claim.sponsor_entry_id ?? null,
    },
  });
  return json({
    ok: true,
    id,
    status: "rejected",
    sponsor_entry_id: claim.sponsor_entry_id ?? null,
  });
}

async function sponsorClaimReviewV2(env, payload, ctx) {
  const roleError = requireRole(ctx, ["sponsor"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const action = String(p.action ?? "").trim().toLowerCase();
  if (!["approve", "reject"].includes(action)) return json({ error: "invalid_action" }, 400);
  const note = cleanSearch(p.note ?? p.reason, 500);

  const claim = await env.DB.prepare(
    `SELECT ${CLAIM_SELECT} FROM sponsor_claims WHERE id = ?`,
  ).bind(id).first();
  if (!claim) return json({ error: "not_found" }, 404);
  if (claim.status !== "pending") {
    return json({ error: "already_reviewed", status: claim.status }, 409);
  }

  if (action === "reject") return rejectClaim(env, ctx, claim, id, note);
  return approveClaim(env, ctx, claim, p, id, note);
}

async function sponsorClaimReopen(env, payload, ctx) {
  const roleError = requireRole(ctx, ["sponsor"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const reason = cleanSearch(p.reason, 300);
  if (reason === "") return json({ error: "reason_required" }, 400);

  const claim = await env.DB.prepare(
    `SELECT ${CLAIM_SELECT} FROM sponsor_claims WHERE id = ?`,
  ).bind(id).first();
  if (!claim) return json({ error: "not_found" }, 404);
  if (claim.status !== "approved" && claim.status !== "rejected") {
    return json({ error: "invalid_status", status: claim.status }, 409);
  }

  const now = canonicalUtc();
  const actor = actorOf(ctx);
  const oldEntryId = claim.sponsor_entry_id === null || claim.sponsor_entry_id === undefined
    ? ""
    : String(claim.sponsor_entry_id);
  const statements = [
    env.DB.prepare(
      `UPDATE sponsor_claims
          SET status = 'pending', confirmed_amount = NULL, payment_time = NULL,
              reviewed_at = NULL, reviewer = '', sponsor_entry_id = NULL
        WHERE id = ? AND status IN ('approved', 'rejected')`,
    ).bind(id),
  ];
  if (oldEntryId !== "") {
    // 仅当申报仍处于重开后的 pending 状态才隐藏旧榜单条目；不物理删除。
    statements.push(
      env.DB.prepare(
        `UPDATE sponsor_entries
            SET hidden = 1
          WHERE id = ?
            AND EXISTS (
              SELECT 1 FROM sponsor_claims
               WHERE id = ? AND status = 'pending' AND sponsor_entry_id IS NULL
            )`,
      ).bind(oldEntryId, id),
    );
  }
  const results = await env.DB.batch(statements);
  if (Number(results?.[0]?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  await recordClaimEvent(env, id, "reopen", actor, reason, now);
  await auditEvent(env, ctx, {
    action: "sponsor-claim-reopen",
    domain: "sponsors",
    targetId: id,
    detail: `reopen reason=${reason}${oldEntryId ? ` entry=${oldEntryId}` : ""}`,
    reason,
    before: {
      status: claim.status,
      confirmed_amount: claim.confirmed_amount ?? null,
      payment_time: claim.payment_time ?? null,
      reviewer: claim.reviewer ?? "",
      sponsor_entry_id: claim.sponsor_entry_id ?? null,
    },
    after: {
      status: "pending",
      confirmed_amount: null,
      payment_time: null,
      reviewer: "",
      sponsor_entry_id: null,
      entry_hidden: oldEntryId !== "" ? 1 : 0,
    },
  });
  return json({ ok: true, id, status: "pending", sponsor_entry_id: null });
}

async function sponsorEntries(env, payload) {
  const p = payload ?? {};
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(e.id = ? OR e.id LIKE ? ESCAPE '\\' OR e.name LIKE ? ESCAPE '\\'
        OR e.owner LIKE ? ESCAPE '\\' OR e.note LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like, like);
  }
  const kind = String(p.kind ?? "all").trim().toLowerCase();
  if (!ENTRY_KINDS.has(kind)) return json({ error: "invalid_kind" }, 400);
  if (kind !== "all") {
    where.push("e.kind = ?");
    binds.push(kind);
  }
  const hidden = readFlagFilter(p.hidden);
  if (!hidden.ok) return json({ error: "invalid_hidden" }, 400);
  if (hidden.value !== null) {
    where.push("e.hidden = ?");
    binds.push(hidden.value);
  }
  const anonymous = readFlagFilter(p.anonymous);
  if (!anonymous.ok) return json({ error: "invalid_anonymous" }, 400);
  if (anonymous.value !== null) {
    where.push("e.anonymous = ?");
    binds.push(anonymous.value);
  }
  const minAmount = readAmountFilter(p.min_amount);
  if (!minAmount.ok) return json({ error: "invalid_min_amount" }, 400);
  if (minAmount.value !== null) {
    where.push("e.amount_yuan >= ?");
    binds.push(minAmount.value);
  }
  const maxAmount = readAmountFilter(p.max_amount);
  if (!maxAmount.ok) return json({ error: "invalid_max_amount" }, 400);
  if (maxAmount.value !== null) {
    where.push("e.amount_yuan <= ?");
    binds.push(maxAmount.value);
  }
  const from = parseTimeBound(p.from);
  if (!from.ok) return json({ error: "invalid_from" }, 400);
  if (from.value) {
    where.push("e.created_at >= ?");
    binds.push(from.value);
  }
  const to = parseTimeBound(p.to);
  if (!to.ok) return json({ error: "invalid_to" }, 400);
  if (to.value) {
    where.push("e.created_at <= ?");
    binds.push(to.value);
  }
  const whereSql = where.length > 0 ? where.join(" AND ") : "1=1";
  const { limit, offset } = readPaging(p);

  const result = await env.DB.prepare(
    `SELECT e.id, e.owner, e.name, e.amount_yuan, e.token_count, e.kind, e.note,
            e.anonymous, e.hidden, e.source, e.created_at, c.claim_id AS claim_id
       FROM sponsor_entries e
       LEFT JOIN (
         SELECT sponsor_entry_id, MAX(id) AS claim_id
           FROM sponsor_claims
          WHERE sponsor_entry_id IS NOT NULL AND sponsor_entry_id <> ''
          GROUP BY sponsor_entry_id
       ) c ON c.sponsor_entry_id = e.id
      WHERE ${whereSql}
      ORDER BY e.created_at DESC, e.id DESC
      LIMIT ? OFFSET ?`,
  ).bind(...binds, limit, offset).all();
  const count = await env.DB.prepare(
    `SELECT count(*) AS n FROM sponsor_entries e WHERE ${whereSql}`,
  ).bind(...binds).first();
  return json(paged((result.results ?? []).map(mapEntry), Number(count?.n ?? 0), { limit, offset }));
}

async function sponsorEntryDetail(env, payload) {
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const entry = await env.DB.prepare(
    `SELECT ${ENTRY_SELECT} FROM sponsor_entries WHERE id = ?`,
  ).bind(id).first();
  if (!entry) return json({ error: "not_found" }, 404);

  const claim = await env.DB.prepare(
    `SELECT ${CLAIM_SELECT} FROM sponsor_claims
      WHERE sponsor_entry_id = ?
      ORDER BY created_at DESC, id DESC
      LIMIT 1`,
  ).bind(id).first();
  let events = [];
  if (claim) {
    const result = await env.DB.prepare(
      `SELECT id, claim_id, action, actor, detail, created_at
         FROM admin_sponsor_claim_events
        WHERE claim_id = ?
        ORDER BY created_at DESC, id DESC`,
    ).bind(String(claim.id)).all();
    events = result.results ?? [];
  }
  return json({
    entry: mapEntry(entry),
    claim: claim ? mapClaim(claim) : null,
    events: events.map(mapEvent),
  });
}

async function sponsorEntryUpdate(env, payload, ctx) {
  const roleError = requireRole(ctx, ["sponsor"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const entry = await env.DB.prepare(
    `SELECT ${ENTRY_SELECT} FROM sponsor_entries WHERE id = ?`,
  ).bind(id).first();
  if (!entry) return json({ error: "not_found" }, 404);

  const sets = [];
  const binds = [];
  const before = {};
  const after = {};

  if (p.name !== undefined) {
    if (typeof p.name !== "string") return json({ error: "invalid_name" }, 400);
    const name = p.name.trim();
    if (name.length > 40) return json({ error: "invalid_name" }, 400);
    sets.push("name = ?");
    binds.push(name);
    before.name = entry.name ?? "";
    after.name = name;
  }
  if (p.amount_yuan !== undefined) {
    const amount = Number(p.amount_yuan);
    if (!Number.isFinite(amount) || amount < 0) return json({ error: "invalid_amount" }, 400);
    const rounded = Math.round(amount * 100) / 100;
    sets.push("amount_yuan = ?");
    binds.push(rounded);
    before.amount_yuan = Number(entry.amount_yuan ?? 0);
    after.amount_yuan = rounded;
  }
  if (p.note !== undefined) {
    if (typeof p.note !== "string") return json({ error: "invalid_note" }, 400);
    const note = p.note.trim();
    if (note.length > 200) return json({ error: "invalid_note" }, 400);
    sets.push("note = ?");
    binds.push(note);
    before.note = entry.note ?? "";
    after.note = note;
  }
  if (p.anonymous !== undefined) {
    const anonymous = parseHidden(p.anonymous);
    if (anonymous === null) return json({ error: "invalid_anonymous" }, 400);
    sets.push("anonymous = ?");
    binds.push(anonymous ? 1 : 0);
    before.anonymous = Boolean(entry.anonymous);
    after.anonymous = anonymous;
  }
  if (p.hidden !== undefined) {
    const hidden = parseHidden(p.hidden);
    if (hidden === null) return json({ error: "invalid_hidden" }, 400);
    sets.push("hidden = ?");
    binds.push(hidden ? 1 : 0);
    before.hidden = Boolean(entry.hidden);
    after.hidden = hidden;
  }
  if (sets.length === 0) return json({ error: "no_changes" }, 400);

  const result = await env.DB.prepare(
    `UPDATE sponsor_entries SET ${sets.join(", ")} WHERE id = ?`,
  ).bind(...binds, id).run();
  if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  await auditEvent(env, ctx, {
    action: "sponsor-entry-update",
    domain: "sponsors",
    targetId: id,
    detail: `fields=${Object.keys(after).join(",")}`,
    before,
    after,
  });
  return json({ ok: true, id });
}

async function sponsorEntryDelete(env, payload, ctx) {
  const roleError = requireRole(ctx, ["sponsor"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);

  const entry = await env.DB.prepare(
    `SELECT ${ENTRY_SELECT} FROM sponsor_entries WHERE id = ?`,
  ).bind(id).first();
  if (!entry) return json({ error: "not_found" }, 404);

  const results = await env.DB.batch([
    env.DB.prepare(
      "DELETE FROM sponsor_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?",
    ).bind(id),
    env.DB.prepare("DELETE FROM sponsor_entries WHERE id = ?").bind(id),
    env.DB.prepare("DELETE FROM sponsor_entries_snapshot WHERE id = ?").bind(id),
    env.DB.prepare(
      "UPDATE snapshot_metadata SET row_count = (SELECT count(*) FROM sponsor_entries_snapshot) WHERE domain = 'sponsor_entries'",
    ),
  ]);
  if (Number(results[1]?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  await auditEvent(env, ctx, {
    action: "sponsor-entry-delete",
    domain: "sponsors",
    targetId: id,
    detail: "deleted sponsor entry and same-id snapshot copy",
    before: {
      owner: entry.owner,
      name: entry.name,
      amount_yuan: entry.amount_yuan,
      token_count: entry.token_count,
      kind: entry.kind,
      hidden: entry.hidden,
    },
  });
  return json({ ok: true, id });
}

export const actions = {
  "sponsor-claims-v2": async (env, payload) => sponsorClaimsV2(env, payload),
  "sponsor-claim-detail": async (env, payload) => sponsorClaimDetail(env, payload),
  "sponsor-claim-review-v2": async (env, payload, ctx) => sponsorClaimReviewV2(env, payload, ctx),
  "sponsor-claim-reopen": async (env, payload, ctx) => sponsorClaimReopen(env, payload, ctx),
  "sponsor-entries": async (env, payload) => sponsorEntries(env, payload),
  "sponsor-entry-detail": async (env, payload) => sponsorEntryDetail(env, payload),
  "sponsor-entry-update": async (env, payload, ctx) => sponsorEntryUpdate(env, payload, ctx),
  "sponsor-entry-delete": async (env, payload, ctx) => sponsorEntryDelete(env, payload, ctx),
};
