const EVENT_SCHEMA_VERSION = 1;
const EVENT_TYPES = new Set(["comment.upsert", "comment.delete"]);
const COMMENT_KINDS = new Set(["plan", "app", "recommend", "airport"]);
const MAX_BATCH_SIZE = 100;
const MAX_ID_LENGTH = 128;
const MAX_TEXT_LENGTH = 100_000;
const MAX_EVENT_ID_LENGTH = 64;
const MAX_BATCH_BYTES = 512_000;
const SOURCE_SYSTEM = "supabase";

const EVENT_INSERT_SQL = `
  INSERT INTO comment_events_processed (event_id, payload_hash, processed_at)
  VALUES (?, ?, NULL)
  ON CONFLICT(event_id) DO NOTHING
`;
const EVENT_SELECT_SQL = `
  SELECT payload_hash, processed_at FROM comment_events_processed WHERE event_id = ?
`;
// `author_id` 排在列尾（绑定位置也排在 eventId 前面），这样 0001 那 15 个绑定位次一个都不动。
// DO UPDATE 里那一行 CASE：老格式事件（没有 authorId）落到空串，不许把已经认出来的身份号抹掉。
const COMMENT_UPSERT_SQL = `
  INSERT INTO community_comments_shadow (
    source_system, source_id, source_id_order, source_version, source_version_order, kind, target, parent_source_id,
    author, device_model, system_name, body, created_at, created_at_order, author_id, deleted_at
  ) SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL
  WHERE EXISTS (
    SELECT 1 FROM comment_events_processed
    WHERE event_id = ? AND payload_hash = ? AND processed_at IS NULL
  )
  ON CONFLICT(source_system, source_id) DO UPDATE SET
    source_version = excluded.source_version,
    source_id_order = excluded.source_id_order,
    source_version_order = excluded.source_version_order,
    kind = excluded.kind,
    target = excluded.target,
    parent_source_id = excluded.parent_source_id,
    author = excluded.author,
    author_id = CASE WHEN excluded.author_id <> '' THEN excluded.author_id ELSE community_comments_shadow.author_id END,
    device_model = excluded.device_model,
    system_name = excluded.system_name,
    body = excluded.body,
    created_at = excluded.created_at,
    created_at_order = excluded.created_at_order,
    deleted_at = NULL
  WHERE excluded.source_version_order > community_comments_shadow.source_version_order
`;
const COMMENT_DELETE_SQL = `
  INSERT INTO community_comments_shadow (
    source_system, source_id, source_id_order, source_version, source_version_order, deleted_at
  ) SELECT ?, ?, ?, ?, ?, ?
  WHERE EXISTS (
    SELECT 1 FROM comment_events_processed
    WHERE event_id = ? AND payload_hash = ? AND processed_at IS NULL
  )
  ON CONFLICT(source_system, source_id) DO UPDATE SET
    source_version = excluded.source_version,
    source_version_order = excluded.source_version_order,
    deleted_at = excluded.deleted_at,
    kind = NULL, target = NULL, parent_source_id = NULL,
    author = NULL, author_id = '', device_model = NULL, system_name = NULL,
    body = NULL, created_at = NULL
  WHERE excluded.source_version_order > community_comments_shadow.source_version_order
`;
const EVENT_MARK_SQL = `
  UPDATE comment_events_processed SET processed_at = ?
  WHERE event_id = ? AND payload_hash = ? AND processed_at IS NULL
`;

function responseJson(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function isPlainObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function hasExactKeys(value, keys) {
  if (!isPlainObject(value)) return false;
  const actual = Object.keys(value).sort();
  const expected = [...keys].sort();
  return actual.length === expected.length && actual.every((key, index) => key === expected[index]);
}

function validIdentifier(value) {
  return typeof value === "string" && value.length > 0 && value.length <= MAX_ID_LENGTH;
}

function validSourceId(value) {
  return typeof value === "string" && /^[1-9][0-9]*$/.test(value) && value.length <= MAX_ID_LENGTH;
}

function validOpaqueVersion(value) {
  return typeof value === "string" && /^[1-9][0-9]*$/.test(value) && value.length <= 128;
}

function versionOrderKey(value) {
  return value.padStart(128, "0");
}

function idOrderKey(value) {
  return value.padStart(128, "0");
}

function canonicalTimestamp(value) {
  // Wire timestamps are already canonical UTC with six microseconds. Preserve them
  // verbatim; JavaScript Date would truncate the last three digits.
  return value;
}

function validTimestamp(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/.test(value)) return false;
  const milliseconds = Date.parse(value);
  if (Number.isNaN(milliseconds)) return false;
  const isoPrefix = new Date(milliseconds).toISOString().slice(0, 19);
  return isoPrefix === value.slice(0, 19);
}

function safeDisplayText(value, maxLength) {
  return typeof value === "string" && value.length <= maxLength;
}

const ENVELOPE_KEYS = ["eventId", "eventType", "sourceTable", "sourceId", "aggregateVersion", "schemaVersion", "payload"];
const SOURCE_TABLES = new Set(["community_comments"]);
const UPSERT_PAYLOAD_KEYS = ["kind", "target", "parentSourceId", "author", "deviceModel", "systemName", "body", "createdAt"];
// 可选的身份号。老事件没有这个键，**必须照旧收**（判成 invalid_payload 就是 400，等于把同步整条打断）。
// `author_id` 是上游列名的写法，两个别名只允许出现一个。
const OPTIONAL_AUTHOR_KEYS = ["authorId", "author_id"];
const DELETE_PAYLOAD_KEYS = ["deletedAt"];
const FORBIDDEN_PAYLOAD_KEYS = /^(?:p?_?token|access_token|refresh_token|apikey|api_key|authorization|cookie|device_key|service_role|secret)$/i;

/**
 * payload 里的身份号：没有 → 空串（老事件，落库口径与今天一致）；有但不合法 → null（整批 400）。
 * 两个别名同时给也判 null：谁赢都不明显，宁可让上游改清楚。
 */
function authorIdOf(payload) {
  const keys = Object.keys(payload);
  const present = OPTIONAL_AUTHOR_KEYS.filter((key) => keys.includes(key));
  if (present.length === 0) return "";
  if (present.length > 1) return null;
  const value = payload[present[0]];
  return typeof value === "string" && value.length <= MAX_ID_LENGTH ? value : null;
}

/** upsert payload 的键集：必填那 8 个之外，最多再带一个作者号别名。 */
function hasUpsertPayloadKeys(payload) {
  const required = Object.create(null);
  for (const [key, value] of Object.entries(payload)) {
    if (!OPTIONAL_AUTHOR_KEYS.includes(key)) required[key] = value;
  }
  return hasExactKeys(required, UPSERT_PAYLOAD_KEYS);
}

function validateEnvelope(envelope) {
  if (!hasExactKeys(envelope, ENVELOPE_KEYS) || envelope.schemaVersion !== EVENT_SCHEMA_VERSION ||
      !EVENT_TYPES.has(envelope.eventType) || !SOURCE_TABLES.has(envelope.sourceTable) ||
      !validIdentifier(envelope.eventId) || envelope.eventId.length > MAX_EVENT_ID_LENGTH ||
      !validSourceId(envelope.sourceId) || !validOpaqueVersion(envelope.aggregateVersion) || !isPlainObject(envelope.payload)) {
    return "invalid_envelope";
  }

  if (Object.keys(envelope.payload).some((key) => FORBIDDEN_PAYLOAD_KEYS.test(key))) return "sensitive_payload_key";

  if (envelope.eventType === "comment.delete") {
    return hasExactKeys(envelope.payload, DELETE_PAYLOAD_KEYS) && validTimestamp(envelope.payload.deletedAt)
      ? null
      : "invalid_payload";
  }

  const payload = envelope.payload;
  if (!hasUpsertPayloadKeys(payload) || authorIdOf(payload) === null || !COMMENT_KINDS.has(payload.kind) ||
      !validIdentifier(payload.target) ||
      !(payload.parentSourceId === null || validIdentifier(payload.parentSourceId)) ||
      !safeDisplayText(payload.author, 256) || !safeDisplayText(payload.deviceModel, 256) ||
      !safeDisplayText(payload.systemName, 256) || !safeDisplayText(payload.body, MAX_TEXT_LENGTH) ||
      !validTimestamp(payload.createdAt)) {
    return "invalid_payload";
  }
  return null;
}

async function constantTimeSecretEqual(left, right) {
  const encoder = new TextEncoder();
  const [leftDigest, rightDigest] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(left)),
    crypto.subtle.digest("SHA-256", encoder.encode(right)),
  ]);
  const a = new Uint8Array(leftDigest);
  const b = new Uint8Array(rightDigest);
  let difference = 0;
  for (let index = 0; index < a.length; index += 1) difference |= a[index] ^ b[index];
  return difference === 0 && left.length === right.length;
}

function canonicalJson(value) {
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(",")}]`;
  if (isPlainObject(value)) {
    return `{${Object.keys(value).sort().map((key) => `${JSON.stringify(key)}:${canonicalJson(value[key])}`).join(",")}}`;
  }
  return JSON.stringify(value);
}

async function fingerprint(envelope) {
  const bytes = new TextEncoder().encode(canonicalJson(envelope));
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function eventStatements(db, envelope, payloadHash, processedAt) {
  const { eventId, eventType, sourceId, aggregateVersion, payload } = envelope;
  const versionOrder = versionOrderKey(aggregateVersion);
  const statements = [db.prepare(EVENT_INSERT_SQL).bind(eventId, payloadHash)];
  if (eventType === "comment.upsert") {
    statements.push(db.prepare(COMMENT_UPSERT_SQL).bind(
      SOURCE_SYSTEM, sourceId, idOrderKey(sourceId), aggregateVersion,
      versionOrder, payload.kind, payload.target,
      payload.parentSourceId, payload.author, payload.deviceModel, payload.systemName,
      payload.body, payload.createdAt, canonicalTimestamp(payload.createdAt),
      // 老事件没有这个键 → 空串，与 0022 之前的落库口径完全一致。
      authorIdOf(payload) ?? "",
      eventId, payloadHash,
    ));
  } else {
    statements.push(db.prepare(COMMENT_DELETE_SQL).bind(
      SOURCE_SYSTEM, sourceId, idOrderKey(sourceId), aggregateVersion, versionOrder, payload.deletedAt,
      eventId, payloadHash,
    ));
  }
  statements.push(db.prepare(EVENT_MARK_SQL).bind(processedAt, eventId, payloadHash));
  return statements;
}

async function readBoundedText(request) {
  const reader = request.body?.getReader();
  if (!reader) return "";
  const chunks = [];
  let total = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_BATCH_BYTES) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const joined = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    joined.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return new TextDecoder().decode(joined);
}

export async function applyCommentEvents(request, env) {
  if (request.method !== "POST") {
    return responseJson({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }

  const configuredSecret = env.SYNC_SECRET;
  const suppliedSecret = request.headers.get("X-Comment-Sync-Secret");
  if (typeof configuredSecret !== "string" || configuredSecret.length < 32 ||
      typeof suppliedSecret !== "string" || suppliedSecret.length < 32 ||
      !(await constantTimeSecretEqual(suppliedSecret, configuredSecret))) {
    return responseJson({ error: "unauthorized" }, 401);
  }

  if (!env.DB || typeof env.DB.prepare !== "function" || typeof env.DB.batch !== "function") {
    return responseJson({ error: "service_unavailable" }, 503);
  }
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return responseJson({ error: "unsupported_media_type" }, 415);
  }

  const text = await readBoundedText(request);
  if (text === null) return responseJson({ error: "payload_too_large" }, 413);

  let payload;
  try {
    payload = JSON.parse(text);
  } catch {
    return responseJson({ error: "invalid_json" }, 400);
  }

  if (!hasExactKeys(payload, ["schemaVersion", "events"]) || payload.schemaVersion !== EVENT_SCHEMA_VERSION ||
      !Array.isArray(payload.events) || payload.events.length === 0 || payload.events.length > MAX_BATCH_SIZE) {
    return responseJson({ error: "invalid_batch" }, 400);
  }

  const validationErrors = payload.events.map(validateEnvelope);
  const invalidReason = validationErrors.find(Boolean);
  if (invalidReason) return responseJson({ error: invalidReason }, 400);

  const batchEventIds = new Set();
  for (const envelope of payload.events) {
    if (batchEventIds.has(envelope.eventId)) return responseJson({ error: "duplicate_event_id_in_batch" }, 400);
    batchEventIds.add(envelope.eventId);
  }

  let applied = 0;
  let duplicates = 0;
  for (const envelope of payload.events) {
    try {
      const payloadHash = await fingerprint(envelope);
      const existing = await env.DB.prepare(EVENT_SELECT_SQL).bind(envelope.eventId).first();
      if (existing) {
        if (existing.payload_hash !== payloadHash) return responseJson({ error: "event_id_conflict" }, 409);
        duplicates += 1;
        continue;
      }
      const statements = eventStatements(env.DB, envelope, payloadHash, new Date().toISOString());
      await env.DB.batch(statements);
      const committed = await env.DB.prepare(EVENT_SELECT_SQL).bind(envelope.eventId).first();
      if (!committed || committed.payload_hash !== payloadHash) {
        return responseJson({ error: "event_id_conflict" }, 409);
      }
      applied += committed.processed_at ? 1 : 0;
    } catch {
      // Do not include the payload or D1 exception in a response/log; the source can retry.
      return responseJson({ error: "apply_failed" }, 503);
    }
  }

  return responseJson({ accepted: payload.events.length, applied, duplicates }, 202);
}
