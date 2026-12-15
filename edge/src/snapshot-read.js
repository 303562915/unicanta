// Private, bounded read APIs for the public community snapshots in D1.
//
// These snapshots are read projections only. There is no write method here; the source of truth
// remains Supabase. The data contains no identities or vote-owner lists, only public aggregates.

const MAX_LIMIT = 100;
const DEFAULT_LIMIT = 30;
const SNAPSHOT_SQL = `
  SELECT generation, row_count FROM snapshot_metadata WHERE domain = ?
`;

// Public, identity-free projections: safe for a shared cache, and cheap to revalidate.
const SNAPSHOT_HEADERS = {
  "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: SNAPSHOT_HEADERS });
}

function missing() {
  return json({ error: "not_ready" }, 503);
}

function validateCursor(raw) {
  if (raw === null) return null;
  if (!/^[1-9][0-9]{0,37}$/.test(raw)) return false;
  return raw;
}

function parseLimit(url) {
  const raw = url.searchParams.get("limit");
  if (raw === null) return DEFAULT_LIMIT;
  if (!/^[1-9][0-9]{0,2}$/.test(raw)) return null;
  const n = Number(raw);
  return n <= MAX_LIMIT ? n : null;
}

const ROUTES = {
  plans: {
    domain: "plans",
    table: "plans_snapshot",
    select: `id,title,note,brand,model,codename,rom,rom_version,rom_build,sdk,market_name,packages_json,owner,owner_name,created_at,rebooted_at,is_test,votes,comments`,
    orderBy: "source_id_order DESC",
  },
  recommendations: {
    domain: "recommendations",
    table: "recommendations_snapshot",
    select: `id,name,url,category,summary,license,author,author_id,icon,applied,created_at,updated_at,agrees,disagrees`,
    orderBy: "source_id_order DESC",
  },
  airportEntries: {
    domain: "airport_entries",
    table: "airport_entries_snapshot",
    select: `id,name,url,summary,kind,author,author_id,created_at,approved,agrees,disagrees,stars,rating_count,detail_json`,
    orderBy: "source_id_order DESC",
  },
  crowdAirports: {
    domain: "crowd_airports",
    table: "crowd_airports_snapshot",
    select: `id,name,url,summary,share,author,author_id,target,status,created_at,updated_at,period,total_price,details,group_id,joined`,
    orderBy: "source_id_order DESC",
  },
};

/** Check that the snapshot was fully loaded and its live row count still matches the manifest. */
async function isReady(db, domain, table) {
  const manifest = await db.prepare(SNAPSHOT_SQL).bind(domain).first();
  if (!manifest || typeof manifest.generation !== "string" || !Number.isInteger(manifest.row_count)) return false;
  const count = await db.prepare(`SELECT count(*) AS n FROM ${table}`).first();
  return Number(count?.n) === manifest.row_count;
}

export async function readSnapshot(request, env, kind) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return json({ error: "method_not_allowed" }, 405);
  }
  const route = ROUTES[kind];
  if (!route || !env.DB?.prepare) return missing();

  const url = new URL(request.url);
  const limit = parseLimit(url);
  if (limit === null) return json({ error: "invalid_query" }, 400);

  const allowed = new Set(["limit", "before", "category", "brand", "model", "rom", "romVersion", "package"]);
  for (const [key] of url.searchParams) if (!allowed.has(key)) return json({ error: "invalid_query" }, 400);
  const before = validateCursor(url.searchParams.get("before"));
  if (before === false) return json({ error: "invalid_query" }, 400);

  try {
    if (!(await isReady(env.DB, route.domain, route.table))) return missing();
    // HEAD answers the same readiness question with no body; it never scans the snapshot itself.
    if (request.method === "HEAD") return new Response(null, { status: 200, headers: SNAPSHOT_HEADERS });
    const filters = [];
    const binds = [];
    if (kind === "recommendations") {
      const category = url.searchParams.get("category");
      if (category) { filters.push("category = ?"); binds.push(category); }
    } else if (kind === "plans") {
      for (const field of ["brand", "model", "rom"]) {
        const value = url.searchParams.get(field);
        if (value) { filters.push(`${field} = ?`); binds.push(value); }
      }
      const version = url.searchParams.get("romVersion");
      if (version !== null) {
        if (!/^\d{1,3}$/.test(version)) return json({ error: "invalid_query" }, 400);
        filters.push("rom_version = ?");
        binds.push(Number(version));
      }
      const pkg = url.searchParams.get("package");
      if (pkg) { filters.push("instr(packages_json, ?) > 0"); binds.push(pkg); }
    }
    if (before !== null) {
      filters.push("source_id_order < ?");
      binds.push(before.padStart(128, "0"));
    }
    const where = filters.length ? `WHERE ${filters.join(" AND ")}` : "";
    const sql = `SELECT ${route.select}, source_id_order FROM ${route.table} ${where} ORDER BY ${route.orderBy} LIMIT ?`;
    const statement = env.DB.prepare(sql).bind(...binds, limit + 1);
    const result = await statement.all();
    if (!result || !Array.isArray(result.results)) return missing();

    const hasMore = result.results.length > limit;
    const visibleRows = result.results.slice(0, limit);
    const items = visibleRows.map((row) => {
      const { source_id_order, ...publicRow } = row;
      if (kind === "plans") {
        const { packages_json, is_test, ...rest } = publicRow;
        return { ...rest, packages: JSON.parse(packages_json), isTest: Boolean(is_test) };
      }
      if (kind === "airportEntries") {
        const { detail_json, approved, ...rest } = publicRow;
        return { ...rest, detail: JSON.parse(detail_json), approved: Boolean(approved) };
      }
      if (kind === "recommendations") return { ...publicRow, applied: Boolean(publicRow.applied) };
      return publicRow;
    });
    return json({ items, nextBefore: hasMore ? String(visibleRows.at(-1)?.id ?? "") : null });
  } catch {
    return missing();
  }
}
