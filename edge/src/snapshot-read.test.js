import { describe, expect, it } from "vitest";
import worker from "./index.js";

const rowsByTable = {
  plans_snapshot: [
    { id: "10", source_id_order: "10".padStart(128, "0"), title: "ten", note: "", brand: "X", model: "M", codename: "c", rom: "hyperos", rom_version: 4, rom_build: "b", sdk: 37, market_name: "", packages_json: '["pkg.a"]', owner: "10003", owner_name: "", created_at: "2026-12-15T00:00:00.000000Z", rebooted_at: "2026-12-15T00:00:00.000000Z", is_test: 0, votes: 3, comments: 1, snapshot_generation: "g1" },
    { id: "9", source_id_order: "9".padStart(128, "0"), title: "nine", note: "", brand: "X", model: "M", codename: "c", rom: "hyperos", rom_version: 4, rom_build: "b", sdk: 37, market_name: "", packages_json: '["pkg.a"]', owner: "10004", owner_name: "", created_at: "2026-12-14T00:00:00.000000Z", rebooted_at: "2026-12-14T00:00:00.000000Z", is_test: 0, votes: 2, comments: 0, snapshot_generation: "g1" },
    { id: "8", source_id_order: "8".padStart(128, "0"), title: "eight", note: "", brand: "Y", model: "N", codename: "d", rom: "oneui", rom_version: 9, rom_build: "c", sdk: 35, market_name: "", packages_json: '["pkg.b"]', owner: "10005", owner_name: "", created_at: "2026-12-13T00:00:00.000000Z", rebooted_at: "2026-12-13T00:00:00.000000Z", is_test: 0, votes: 0, comments: 0, snapshot_generation: "g1" },
  ],
  recommendations_snapshot: [
    { id: "58", source_id_order: "58".padStart(128, "0"), name: "rec58", url: "https://example.test/58", category: "tools", summary: "", license: "MIT", author: "A", author_id: "10003", icon: "", applied: 1, created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", agrees: 1, disagrees: 0, snapshot_generation: "g1" },
    { id: "57", source_id_order: "57".padStart(128, "0"), name: "rec57", url: "https://example.test/57", category: "video", summary: "", license: "MIT", author: "B", author_id: "10004", icon: "", applied: 1, created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", agrees: 2, disagrees: 0, snapshot_generation: "g1" },
    { id: "56", source_id_order: "56".padStart(128, "0"), name: "rec56", url: "https://example.test/56", category: "tools", summary: "", license: "MIT", author: "C", author_id: "10005", icon: "", applied: 0, created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", agrees: 0, disagrees: 0, snapshot_generation: "g1" },
  ],
  airport_entries_snapshot: [
    { id: "72", source_id_order: "72".padStart(128, "0"), name: "airport72", url: "https://airport.test/72", summary: "", kind: "airport", author: "A", author_id: "10003", created_at: "2026-12-15T00:00:00.000000Z", approved: 1, has_subscription: 1, agrees: 1, disagrees: 0, stars: 4, rating_count: 1, detail_json: '{"traffic":"100G"}', snapshot_generation: "g1" },
    { id: "71", source_id_order: "71".padStart(128, "0"), name: "airport71", url: "https://airport.test/71", summary: "", kind: "airport", author: "B", author_id: "10004", created_at: "2026-12-14T00:00:00.000000Z", approved: 1, has_subscription: 0, agrees: 2, disagrees: 0, stars: 5, rating_count: 2, detail_json: '{"traffic":"200G"}', snapshot_generation: "g1" },
    { id: "70", source_id_order: "70".padStart(128, "0"), name: "airport70", url: "https://airport.test/70", summary: "", kind: "airport", author: "C", author_id: "10005", created_at: "2026-12-13T00:00:00.000000Z", approved: 0, has_subscription: 0, agrees: 0, disagrees: 0, stars: 0, rating_count: 0, detail_json: '{"traffic":""}', snapshot_generation: "g1" },
  ],
  crowd_airports_snapshot: [
    { id: "1", source_id_order: "1".padStart(128, "0"), name: "crowd1", url: "", summary: "", share: "", author: "A", author_id: "10003", target: 2, status: "active", created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", period: "month", total_price: 30, details: "", group_id: null, joined: 1, snapshot_generation: "g1" },
    { id: "2", source_id_order: "2".padStart(128, "0"), name: "crowd2", url: "", summary: "", share: "", author: "B", author_id: "10004", target: 3, status: "active", created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", period: "month", total_price: 40, details: "", group_id: null, joined: 2, snapshot_generation: "g1" },
    { id: "3", source_id_order: "3".padStart(128, "0"), name: "crowd3", url: "", summary: "", share: "", author: "C", author_id: "10005", target: 5, status: "funded", created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", period: "month", total_price: 50, details: "", group_id: null, joined: 5, snapshot_generation: "g1" },
  ],
  // Aggregates have no upstream id to sort on, so `source_id_order` is the page key itself: the row
  // the API returns first carries the highest value (3 -> 1 in the fixture below).
  package_votes_snapshot: [
    { pkg: "pkg.a", source_id_order: "3".padStart(128, "0"), yes_votes: 5, no_votes: 2, unknown_votes: 1, total_votes: 8, snapshot_generation: "g2" },
    { pkg: "pkg.b", source_id_order: "2".padStart(128, "0"), yes_votes: 0, no_votes: 3, unknown_votes: 0, total_votes: 3, snapshot_generation: "g2" },
    { pkg: "pkg.c", source_id_order: "1".padStart(128, "0"), yes_votes: 1, no_votes: 0, unknown_votes: 0, total_votes: 1, snapshot_generation: "g2" },
  ],
  description_fixes_snapshot: [
    { id: "30", source_id_order: "3".padStart(128, "0"), pkg: "pkg.a", body: "fixed body", note: "", author: "A", author_id: "10003", applied: 1, agrees: 4, disagrees: 1, created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", snapshot_generation: "g2" },
    { id: "20", source_id_order: "2".padStart(128, "0"), pkg: "pkg.b", body: "second body", note: "why", author: "B", author_id: "10004", applied: 0, agrees: 0, disagrees: 0, created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", snapshot_generation: "g2" },
    { id: "10", source_id_order: "1".padStart(128, "0"), pkg: "pkg.a", body: "third body", note: "", author: "C", author_id: "10005", applied: 0, agrees: 2, disagrees: 0, created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", snapshot_generation: "g2" },
  ],
  level_fixes_snapshot: [
    { id: "75", source_id_order: "3".padStart(128, "0"), pkg: "pkg.a", removal: "Advanced", impact: "", system_app: 1, notes_json: '{"en":"note a","zh":"说明"}', author: "A", author_id: "10003", applied: 0, applied_at: null, superseded_at: null, created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", agrees: 2, disagrees: 0, snapshot_generation: "g2" },
    { id: "70", source_id_order: "2".padStart(128, "0"), pkg: "pkg.b", removal: "Unsafe", impact: "bootloop", system_app: 0, notes_json: '{}', author: "B", author_id: "10004", applied: 1, applied_at: "2026-12-15T00:00:00.000000Z", superseded_at: null, created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", agrees: 1, disagrees: 0, snapshot_generation: "g2" },
    { id: "35", source_id_order: "1".padStart(128, "0"), pkg: "pkg.a", removal: "Recommended", impact: "", system_app: null, notes_json: '{}', author: "C", author_id: "10005", applied: 0, applied_at: null, superseded_at: null, created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", agrees: 1, disagrees: 0, snapshot_generation: "g2" },
  ],
  level_fix_ballots_snapshot: [
    { pkg: "pkg.a", dimension: "level", choice: "Recommended", votes: 5, source_id_order: "3".padStart(128, "0"), snapshot_generation: "g2" },
    { pkg: "pkg.a", dimension: "system", choice: "yes", votes: 4, source_id_order: "2".padStart(128, "0"), snapshot_generation: "g2" },
    { pkg: "pkg.b", dimension: "impact", choice: "bootloop", votes: 2, source_id_order: "1".padStart(128, "0"), snapshot_generation: "g2" },
  ],
  posts_snapshot: [
    { id: "30", source_id_order: "30".padStart(128, "0"), title: "post thirty", body: "x".repeat(260), excerpt: "x".repeat(200), author: "A", author_id: "10003", pinned: 1, locked: 0, category: "闲聊", tags_json: '["tag1","tag2"]', created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", comments: 2, likes: 9, snapshot_generation: "g3" },
    { id: "20", source_id_order: "20".padStart(128, "0"), title: "post twenty", body: "short body", excerpt: "short body", author: "B", author_id: "10004", pinned: 0, locked: 1, category: "求助", tags_json: "[]", created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", comments: 1, likes: 0, snapshot_generation: "g3" },
    { id: "10", source_id_order: "10".padStart(128, "0"), title: "post ten", body: "third body", excerpt: "third body", author: "C", author_id: "10005", pinned: 0, locked: 0, category: "闲聊", tags_json: "[]", created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", comments: 0, likes: 1, snapshot_generation: "g3" },
  ],
  post_comments_snapshot: [
    { id: "9", source_id_order: "9".padStart(128, "0"), post_id: "30", body: "top level reply", author: "B", author_id: "10004", reply_to_id: null, reply_to_author: "", created_at: "2026-12-15T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "8", source_id_order: "8".padStart(128, "0"), post_id: "30", body: "nested reply", author: "C", author_id: "10005", reply_to_id: "9", reply_to_author: "B", created_at: "2026-12-15T01:00:00.000000Z", snapshot_generation: "g3" },
    { id: "7", source_id_order: "7".padStart(128, "0"), post_id: "20", body: "other thread", author: "A", author_id: "10003", reply_to_id: null, reply_to_author: "", created_at: "2026-12-14T00:00:00.000000Z", snapshot_generation: "g3" },
  ],
  post_boosts_snapshot: [
    { id: "4", source_id_order: "4".padStart(128, "0"), post_id: "15", body: "顶一下", author: "A", author_id: "10003", created_at: "2026-12-15T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "3", source_id_order: "3".padStart(128, "0"), post_id: "30", body: "cc", author: "B", author_id: "10004", created_at: "2026-12-14T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "2", source_id_order: "2".padStart(128, "0"), post_id: "20", body: "up", author: "C", author_id: "10005", created_at: "2026-12-13T00:00:00.000000Z", snapshot_generation: "g3" },
  ],
  sponsor_entries_snapshot: [
    { id: "34", source_id_order: "34".padStart(128, "0"), owner: "10003", name: "Alice", amount_yuan: 10, amount_exact: 10.8, token_count: 0, kind: "money", anonymous: 0, created_at: "2026-12-15T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "33", source_id_order: "33".padStart(128, "0"), owner: "10004", name: "", amount_yuan: 0, amount_exact: 0, token_count: 6000, kind: "ai", anonymous: 1, created_at: "2026-12-14T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "32", source_id_order: "32".padStart(128, "0"), owner: "10005", name: "#10005", amount_yuan: 6, amount_exact: 6.66, token_count: 0, kind: "money", anonymous: 0, created_at: "2026-12-13T00:00:00.000000Z", snapshot_generation: "g3" },
  ],
  package_additions_snapshot: [
    { id: "57", source_id_order: "57".padStart(128, "0"), pkg: "pkg.new", name: "New App", removal: "Recommended", notes: "why it should be listed", author: "A", author_id: "10003", applied: 1, published: 0, applied_at: "2026-12-15T00:00:00.000000Z", published_at: null, agrees: 3, disagrees: 0, created_at: "2026-12-15T00:00:00.000000Z", updated_at: "2026-12-15T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "56", source_id_order: "56".padStart(128, "0"), pkg: "pkg.old", name: "Old App", removal: "Advanced", notes: "another report", author: "B", author_id: "10004", applied: 1, published: 1, applied_at: "2026-12-14T00:00:00.000000Z", published_at: "2026-12-14T00:00:00.000000Z", agrees: 2, disagrees: 1, created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z", snapshot_generation: "g3" },
    { id: "55", source_id_order: "55".padStart(128, "0"), pkg: "pkg.unsafe", name: "Risky App", removal: "Unsafe", notes: "bootloop on boot", author: "C", author_id: "10005", applied: 1, published: 0, applied_at: "2026-12-13T00:00:00.000000Z", published_at: null, agrees: 1, disagrees: 0, created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z", snapshot_generation: "g3" },
  ],
};

const TABLE_NAMES = Object.keys(rowsByTable);

// 0015 的并集视图 → 它 union 的那张投影表。数据查询走视图（投影 ∪ 本地写行），清单校验仍走投影表 ——
// 所以这个 FakeD1 必须能分清「查视图」和「查投影表」，否则「视图多出行、清单仍 ready」这条根本测不出来。
const VIEWS = {
  plans_visible: "plans_snapshot",
  package_additions_visible: "package_additions_snapshot",
  posts_visible: "posts_snapshot",
  post_comments_visible: "post_comments_snapshot",
  post_boosts_visible: "post_boosts_snapshot",
  sponsor_entries_visible: "sponsor_entries_snapshot",
  // 0016：机场域也能写了（加条目 / 投票 / 评分 / 订阅），所以它也走并集视图。
  airport_entries_visible: "airport_entries_snapshot",
  crowd_airports_visible: "crowd_airports_snapshot",
  // 0023：推荐的**提交**与描述修正的**提交**也搬到 D1 了，这两条读路由同样走并集视图。
  recommendations_visible: "recommendations_snapshot",
  description_fixes_visible: "description_fixes_snapshot",
  // 0033：投票域（包投票 / 级别修正行 / 三维选票）写在本机、读也必须看得见本机那一票。
  package_votes_visible: "package_votes_snapshot",
  level_fixes_visible: "level_fixes_snapshot",
  level_fix_ballots_visible: "level_fix_ballots_snapshot",
};

class FakeD1 {
  constructor({
    rows = rowsByTable,
    rowCountMismatch = false,
    emptyTables = [],
    localRows = {},
    userId = null,
    myChoice = undefined,
    commentBoosts = [],
    commentBoostPosts = [],
    commentBoostComments = [],
  } = {}) {
    this.rows = rows;
    this.rowCountMismatch = rowCountMismatch;
    this.emptyTables = new Set(emptyTables);
    this.localRows = localRows;
    this.userId = userId;
    this.myChoice = myChoice;
    this.commentBoosts = commentBoosts;
    this.commentBoostPosts = commentBoostPosts;
    this.commentBoostComments = commentBoostComments;
    this.calls = [];
  }

  /**
   * `identity.js` 的 `hasD1` 也看 `batch`：读侧一条批处理都不发，但替身得像个 D1，
   * 否则 `resolveIdentity` 直接答 null（「不是 D1」），`my_choice` 那一条永远测不到。
   */
  async batch() { return []; }
  tableForDomain(domain) {
    return ({
      plans: "plans_snapshot",
      recommendations: "recommendations_snapshot",
      airport_entries: "airport_entries_snapshot",
      crowd_airports: "crowd_airports_snapshot",
      package_votes: "package_votes_snapshot",
      description_fixes: "description_fixes_snapshot",
      level_fixes: "level_fixes_snapshot",
      level_fix_ballots: "level_fix_ballots_snapshot",
      posts: "posts_snapshot",
      post_comments: "post_comments_snapshot",
      post_boosts: "post_boosts_snapshot",
      sponsor_entries: "sponsor_entries_snapshot",
      package_additions: "package_additions_snapshot",
    })[domain];
  }
  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("snapshot_metadata")) {
          const table = db.tableForDomain(args[0]);
          const count = db.emptyTables.has(table) ? 0 : (db.rows[table]?.length ?? 0);
          return { generation: "g1", row_count: db.rowCountMismatch ? count + 1 : count, loaded_at: "2026-12-15T08:00:00.000000Z" };
        }
        if (sql.includes("count(*) AS n")) {
          const table = TABLE_NAMES.find((name) => sql.includes(name));
          const count = db.emptyTables.has(table) ? 0 : (db.rows[table]?.length ?? 0);
          return { n: db.rowCountMismatch ? count - 1 : count };
        }
        // 身份解析（`identity.js` 的 `RESOLVE_SQL`）：只有这个用例需要「带 token 认出了谁」。
        if (sql.includes("FROM identity_credential_fingerprint")) {
          return db.userId === null ? null : { user_id: db.userId, display_name: "" };
        }
        // 「我投过哪一档」：`snapshot-read.js` 的 `MY_CHOICE_SQL`。
        // `myChoice` 为 undefined = 票表里没有这一行（没投过）；null = 那一行存在但 `can_remove IS NULL`。
        if (sql.includes("can_remove FROM package_votes")) {
          return db.myChoice === undefined ? null : { can_remove: db.myChoice };
        }
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        if (sql.includes("FROM post_comment_boosts b")) {
          const [post, maxId, visiblePostId, limit] = args;
          const postVisible = db.commentBoostPosts.some((row) =>
            String(row.id) === String(visiblePostId) && row.deleted_at == null);
          const visibleComments = new Map(
            db.commentBoostComments
              .filter((row) => row.deleted_at == null)
              .map((row) => [`${String(row.id)}\u0000${String(row.post_id)}`, row]),
          );
          const results = db.commentBoosts
            .filter((boost) =>
              String(boost.post_id) === String(post)
              && BigInt(boost.id) <= BigInt(maxId)
              && postVisible
              && visibleComments.has(`${String(boost.comment_id)}\u0000${String(boost.post_id)}`),
            )
            .sort((left, right) => {
              const leftId = BigInt(left.id);
              const rightId = BigInt(right.id);
              if (leftId === rightId) return 0;
              return leftId > rightId ? -1 : 1;
            })
            .slice(0, Number(limit))
            .map((boost) => ({
              id: String(boost.id),
              post_id: String(boost.post_id),
              comment_id: String(boost.comment_id),
              body: boost.body,
              author: boost.author,
              author_id: boost.author_id,
              created_at: boost.created_at,
            }));
          return { results };
        }
        // 视图名先认：`FROM plans_visible` 里不含任何投影表名，认不出来就会被当成「空表」。
        // `plans_order_keys` 是触发器维护的可见方案排序键表，替身按视图同口径投影。
        const keyView = sql.includes("plans_order_keys") ? "plans_visible" : null;
        const viewName = keyView ?? Object.keys(VIEWS).find((name) => sql.includes(name));
        const table = viewName ? VIEWS[viewName] : TABLE_NAMES.find((name) => sql.includes(name));
        const projected = db.emptyTables.has(table) ? [] : [...(db.rows[table] ?? [])];
        // 视图 = 投影行 + 本地写行；`localRows` 里的行是「视图已经合成好的形状」（含 source_id_order）。
        let rows = viewName ? [...projected, ...(db.localRows[viewName] ?? [])] : projected;
        let argIndex = 0;
        // Take the bound value once per filter, never inside the predicate: reading args[argIndex++]
        // in the callback advances the cursor for every candidate row, so a multi-row table would
        // compare row 2 against the LIMIT bind and silently filter everything out.
        const takeArg = () => args[argIndex++];
        // 主键 IN 条件可能同时出现在回表列表与路由过滤器中：按 SQL 顺序消费每组 bind。
        const inMatches = [...sql.matchAll(/\b(?:WHERE|AND) (\w+) IN \(([?, ]+)\)/g)];
        for (const inMatch of inMatches) {
          const field = inMatch[1];
          const n = (inMatch[2].match(/\?/g) ?? []).length;
          const wanted = args.slice(argIndex, argIndex + n);
          argIndex += n;
          rows = rows.filter((row) => wanted.includes(row[field]));
        }
        // 顺序照 `snapshot-read.js` 里 push 过滤条件的顺序：帖子域的 `filters` 是
        // `{category, author}`（→ `category = ?` 然后 `author_id = ?`），这里必须按同一次序取绑定值。
        for (const field of ["category", "brand", "model", "rom", "pkg", "post_id", "author_id"]) {
          if (sql.includes(`${field} = ?`)) {
            const wanted = takeArg();
            rows = rows.filter((row) => row[field] === wanted);
          }
        }
        if (sql.includes("rom_version = ?")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.rom_version === wanted);
        }
        if (sql.includes("instr(packages_json, ?)")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.packages_json.includes(wanted));
        }
        // `?owner=`（方案域）：位置必须排在 `instr(...)` 之后、`source_id_order < ?` 之前 ——
        // 与 `snapshot-read.js` 里 push 过滤条件的顺序逐条对齐，否则绑定值会错位一格。
        if (sql.includes("owner = ?")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.owner === wanted);
        }
        // `?id=`（方案域单条读）：判定用 `" id = ?"` 而不是 `"id = ?"` —— 后者的子串也会命中
        // `post_id = ?` / `author_id = ?`，那会让绑定值错位一格。过滤位置与 `snapshot-read.js`
        // 里 push 的顺序一致（owner 之后、`source_id_order < ?` 之前）。
        if (sql.includes("WHERE id = ?") || sql.includes(" id = ?")) {
          const wanted = takeArg();
          rows = rows.filter((row) => row.id === wanted);
        }
        if (sql.includes("source_id_order < ?")) {
          const before = takeArg();
          rows = rows.filter((row) => row.source_id_order < before);
        }
        const limit = args[argIndex];
        rows.sort((a, b) => b.source_id_order.localeCompare(a.source_id_order));
        return { results: Number.isInteger(limit) ? rows.slice(0, limit) : rows };
      },
    };
  }
}

function request(path, method = "GET", db = new FakeD1()) {
  return worker.fetch(new Request(`https://edge.test${path}`, { method }), { DB: db });
}

describe("public snapshot read routes", () => {
  it.each([
    ["plans", "/api/v1/plans", { id: "10", packages: ["pkg.a"], votes: 3, comments: 1 }],
    ["recommendations", "/api/v1/recommendations", { id: "58", name: "rec58", agrees: 1, disagrees: 0 }],
    ["airport entries", "/api/v1/airport-entries", { id: "72", name: "airport72", detail: { traffic: "100G" }, approved: true, hasSubscription: true }],
    ["crowd airports", "/api/v1/crowd-airports", { id: "3", name: "crowd3", target: 5 }],
    ["package votes", "/api/v1/package-votes", { pkg: "pkg.a", yes_votes: 5, no_votes: 2, unknown_votes: 1, total_votes: 8 }],
    ["description fixes", "/api/v1/description-fixes", { id: "30", pkg: "pkg.a", body: "fixed body", applied: true, agrees: 4 }],
    ["level fixes", "/api/v1/level-fixes", { id: "75", pkg: "pkg.a", removal: "Advanced", notes: { en: "note a", zh: "说明" } }],
    ["level fix ballots", "/api/v1/level-fix-ballots", { pkg: "pkg.a", dimension: "level", choice: "Recommended", votes: 5 }],
    ["community posts", "/api/v1/posts", { id: "30", title: "post thirty", pinned: true, locked: false, tags: ["tag1", "tag2"], comments: 2, likes: 9 }],
    ["post replies", "/api/v1/post-comments", { id: "9", post_id: "30", body: "top level reply", reply_to_id: null }],
    ["post boosts", "/api/v1/post-boosts", { id: "4", post_id: "15", body: "顶一下" }],
    ["sponsor wall", "/api/v1/sponsor-entries", { id: "34", name: "Alice", amount_yuan: 10, amount_exact: 10.8, anonymous: false }],
    ["package additions", "/api/v1/package-additions", { id: "57", pkg: "pkg.new", removal: "Recommended", applied: true, published: false, agrees: 3 }],
  ])("serves a D1-bound %s projection", async (_label, path, expected) => {
    const db = new FakeD1();
    const response = await request(`${path}?limit=2`, "GET", db);
    expect(response.status).toBe(200);
    if (path === "/api/v1/sponsor-entries" || path === "/api/v1/airport-entries" || path === "/api/v1/recommendations" || path === "/api/v1/crowd-airports") {
      expect(response.headers.get("Cache-Control")).toBe("no-store");
    } else {
      expect(response.headers.get("Cache-Control")).toContain("max-age=60");
    }
    const body = await response.json();
    expect(body.items[0]).toMatchObject(expected);
    expect(body.nextBefore).toBeTruthy();
    expect(db.calls.some((call) => call.sql.includes("snapshot_metadata") && call.args.length === 1)).toBe(true);
    expect(db.calls.some((call) => call.sql.includes("LIMIT ?"))).toBe(true);
    // `token_count` is a public number on the sponsor wall (the wall prints "6000 token"), so that one
    // route is probed for credentials only; every other route must not even contain the word.
    const forbidden = path === "/api/v1/sponsor-entries" ? /device_key|voter|"token"/i : /token|device_key|voter/i;
    expect(JSON.stringify(body)).not.toMatch(forbidden);
    // Live no-store unions do not expose the old projection timestamp as response freshness.
    if (path === "/api/v1/sponsor-entries" || path === "/api/v1/airport-entries" || path === "/api/v1/recommendations" || path === "/api/v1/crowd-airports") {
      expect(response.headers.get("X-Snapshot-Generated-At")).toBeNull();
      expect(response.headers.get("X-Snapshot-Age-Seconds")).toBeNull();
    } else {
      expect(response.headers.get("X-Snapshot-Generated-At")).toBe("2026-12-15T08:00:00.000000Z");
      const age = Number(response.headers.get("X-Snapshot-Age-Seconds"));
      expect(Number.isInteger(age)).toBe(true);
      expect(age).toBeGreaterThanOrEqual(0);
    }
    expect(body).not.toHaveProperty("generatedAt");
  });

  it.each([
    ["plans", "/api/v1/plans", ["10", "9", "8"]],
    ["recommendations", "/api/v1/recommendations", ["58", "57", "56"]],
    ["airport entries", "/api/v1/airport-entries", ["72", "71", "70"]],
    ["crowd airports", "/api/v1/crowd-airports", ["3", "2", "1"]],
    ["package votes", "/api/v1/package-votes", ["pkg.a", "pkg.b", "pkg.c"], (item) => item.pkg],
    ["description fixes", "/api/v1/description-fixes", ["30", "20", "10"]],
    ["level fixes", "/api/v1/level-fixes", ["75", "70", "35"]],
    [
      "level fix ballots",
      "/api/v1/level-fix-ballots",
      ["pkg.a/level/Recommended", "pkg.a/system/yes", "pkg.b/impact/bootloop"],
      (item) => `${item.pkg}/${item.dimension}/${item.choice}`,
    ],
    ["community posts", "/api/v1/posts", ["30", "20", "10"]],
    ["post replies", "/api/v1/post-comments", ["9", "8", "7"]],
    ["post boosts", "/api/v1/post-boosts", ["4", "3", "2"]],
    ["sponsor wall", "/api/v1/sponsor-entries", ["34", "33", "32"]],
    ["package additions", "/api/v1/package-additions", ["57", "56", "55"]],
  ])("paginates every %s row exactly once", async (_label, path, expectedIds, keyOf = (item) => item.id) => {
    const db = new FakeD1();
    let cursor = null;
    const seen = [];
    for (let page = 0; page < 10; page += 1) {
      const suffix = cursor ? `&before=${encodeURIComponent(cursor)}` : "";
      const body = await (await request(`${path}?limit=2${suffix}`, "GET", db)).json();
      seen.push(...body.items.map(keyOf));
      cursor = body.nextBefore;
      if (cursor === null) break;
    }
    expect(seen).toEqual(expectedIds);
  });

  it("never caches the sponsor wall so an approved entry shows up immediately", async () => {
    const store = new Map();
    const puts = [];
    let matches = 0;
    globalThis.caches = {
      default: {
        async match(req) {
          if (!String(req.url).includes("/snapshot-manifest/")) matches += 1;
          return store.get(String(req.url));
        },
        async put(req, res) {
          puts.push(String(req.url));
          store.set(String(req.url), res);
        },
      },
    };
    try {
      const first = await request("/api/v1/sponsor-entries?limit=2", "GET", new FakeD1());
      expect(first.status).toBe(200);
      expect(first.headers.get("Cache-Control")).toBe("no-store");
      expect(first.headers.get("X-Snapshot-Stale")).toBeNull();

      const second = await request("/api/v1/sponsor-entries?limit=2", "GET", new FakeD1());
      expect(second.status).toBe(200);
      expect(matches).toBe(0);
      expect(puts.filter((url) => !url.includes("/snapshot-manifest/"))).toEqual([]);
    } finally {
      delete globalThis.caches;
    }
  });

  it("reuses the manifest cache across isolates so a request does not rescan count(*)", async () => {
    const store = new Map();
    globalThis.caches = {
      default: {
        async match(req) { return store.get(String(req.url)) ?? undefined; },
        async put(req, res) { store.set(String(req.url), res); },
      },
    };
    try {
      const firstDb = new FakeD1();
      const first = await request("/api/v1/plans?limit=2", "GET", firstDb);
      expect(first.status).toBe(200);
      expect(firstDb.calls.some((call) => call.sql.includes("snapshot_metadata"))).toBe(true);

      const secondDb = new FakeD1();
      const second = await request("/api/v1/plans?limit=3", "GET", secondDb);
      expect(second.status).toBe(200);
      expect(secondDb.calls.some((call) => call.sql.includes("snapshot_metadata"))).toBe(false);
    } finally {
      delete globalThis.caches;
    }
  });

  it("allows an exact empty snapshot and fails closed on missing/mismatched metadata", async () => {
    const emptyRows = { ...rowsByTable, plans_snapshot: [] };
    const empty = await request("/api/v1/plans", "GET", new FakeD1({ rows: emptyRows }));
    expect(empty.status).toBe(200);
    expect(await empty.json()).toEqual({ items: [], nextBefore: null });

    const mismatch = await request("/api/v1/plans", "GET", new FakeD1({ rowCountMismatch: true }));
    expect(mismatch.status).toBe(503);
    expect(await mismatch.json()).toEqual({ error: "not_ready" });

    const missingManifest = new FakeD1();
    const originalPrepare = missingManifest.prepare.bind(missingManifest);
    missingManifest.prepare = (sql) => {
      const statement = originalPrepare(sql);
      if (!sql.includes("snapshot_metadata")) return statement;
      return { ...statement, async first() { return null; } };
    };
    expect((await request("/api/v1/plans", "GET", missingManifest)).status).toBe(503);
  });


  it("fails closed instead of returning an unfiltered crowd snapshot when its merge view is unavailable", async () => {
    const db = new FakeD1();
    const originalPrepare = db.prepare.bind(db);
    db.prepare = (sql) => {
      if (sql.includes("crowd_airports_visible")) throw new Error("view unavailable");
      return originalPrepare(sql);
    };
    const response = await request("/api/v1/crowd-airports", "GET", db);
    expect(response.status).toBe(503);
    expect(await response.json()).toMatchObject({ error: "not_ready" });
  });

  it.each([
    ["plans", "/api/v1/plans"],
    ["recommendations", "/api/v1/recommendations"],
    ["airport entries", "/api/v1/airport-entries"],
    ["crowd airports", "/api/v1/crowd-airports"],
    ["package votes", "/api/v1/package-votes"],
    ["description fixes", "/api/v1/description-fixes"],
    ["level fixes", "/api/v1/level-fixes"],
    ["level fix ballots", "/api/v1/level-fix-ballots"],
    ["community posts", "/api/v1/posts"],
    ["post replies", "/api/v1/post-comments"],
    ["post boosts", "/api/v1/post-boosts"],
    ["sponsor wall", "/api/v1/sponsor-entries"],
    ["package additions", "/api/v1/package-additions"],
  ])("returns an empty legal %s snapshot as an empty list", async (_name, path) => {
    const tableByPath = {
      "/api/v1/plans": "plans_snapshot",
      "/api/v1/recommendations": "recommendations_snapshot",
      "/api/v1/airport-entries": "airport_entries_snapshot",
      "/api/v1/crowd-airports": "crowd_airports_snapshot",
      "/api/v1/package-votes": "package_votes_snapshot",
      "/api/v1/description-fixes": "description_fixes_snapshot",
      "/api/v1/level-fixes": "level_fixes_snapshot",
      "/api/v1/level-fix-ballots": "level_fix_ballots_snapshot",
      "/api/v1/posts": "posts_snapshot",
      "/api/v1/post-comments": "post_comments_snapshot",
      "/api/v1/post-boosts": "post_boosts_snapshot",
      "/api/v1/sponsor-entries": "sponsor_entries_snapshot",
      "/api/v1/package-additions": "package_additions_snapshot",
    };
    const rows = { ...rowsByTable, [tableByPath[path]]: [] };
    const response = await request(path, "GET", new FakeD1({ rows }));
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ items: [], nextBefore: null });
  });

  it("applies category/model/ROM/package filters in D1 bind order", async () => {
    const db = new FakeD1();
    const rec = await (await request("/api/v1/recommendations?category=video", "GET", db)).json();
    expect(rec.items).toHaveLength(1);
    expect(rec.items.every((row) => row.category === "video")).toBe(true);
    const plans = await (await request("/api/v1/plans?brand=X&model=M&rom=hyperos&romVersion=4&package=pkg.a", "GET", db)).json();
    expect(plans.items).toHaveLength(2);
    expect(plans.items.every((row) => row.model === "M" && row.brand === "X")).toBe(true);
  });

  it("omits the stale projection age header on live no-store routes", async () => {
    const recommendations = await request("/api/v1/recommendations?limit=10", "GET", new FakeD1());
    expect(recommendations.status).toBe(200);
    expect(recommendations.headers.get("X-Snapshot-Age-Seconds")).toBeNull();
    const plans = await request("/api/v1/plans?limit=10", "GET", new FakeD1());
    expect(plans.status).toBe(200);
    expect(Number(plans.headers.get("X-Snapshot-Age-Seconds"))).toBeGreaterThanOrEqual(0);
  });

  it("keeps owner plan reads live and out of the shared cache", async () => {
    let responseMatches = 0;
    let responsePuts = 0;
    globalThis.caches = {
      default: {
        async match(req) {
          if (!String(req.url).includes("/snapshot-manifest/")) {
            responseMatches += 1;
            return new Response(JSON.stringify({ items: [], nextBefore: null }));
          }
          return undefined;
        },
        async put(req) {
          if (!String(req.url).includes("/snapshot-manifest/")) responsePuts += 1;
        },
      },
    };
    try {
      const response = await request("/api/v1/plans?owner=10003&limit=100", "GET", new FakeD1());
      expect(response.status).toBe(200);
      expect(response.headers.get("Cache-Control")).toBe("no-store");
      expect(response.headers.get("X-Snapshot-Generated-At")).toBeNull();
      expect(response.headers.get("X-Snapshot-Age-Seconds")).toBeNull();
      expect((await response.json()).items.map((item) => item.id)).toEqual(["10"]);
      expect(responseMatches).toBe(0);
      expect(responsePuts).toBe(0);
    } finally {
      delete globalThis.caches;
    }
  });

  it.each([
    ["owner plans", "/api/v1/plans?owner=10003&limit=2", "plans_visible"],
    ["recommendations", "/api/v1/recommendations?limit=2", "recommendations_visible"],
    ["airport entries", "/api/v1/airport-entries?limit=2", "airport_entries_visible"],
    ["sponsor entries", "/api/v1/sponsor-entries?limit=2", "sponsor_entries_visible"],
  ])("restores projection age when %s falls back from its live view", async (_name, path, view) => {
    const db = new FakeD1();
    const originalPrepare = db.prepare.bind(db);
    db.prepare = (sql) => {
      if (sql.includes("FROM " + view)) throw new Error("missing " + view);
      return originalPrepare(sql);
    };
    const response = await request(path, "GET", db);
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(response.headers.get("X-Snapshot-Generated-At")).toBe("2026-12-15T08:00:00.000000Z");
    const age = Number(response.headers.get("X-Snapshot-Age-Seconds"));
    expect(Number.isInteger(age)).toBe(true);
    expect(age).toBeGreaterThanOrEqual(0);
    expect((await response.json()).items.length).toBeGreaterThan(0);
  });

  // 「我的方案」直读（`?owner=`）。Supabase 402 时 `plans_by_owner` 整条不通，页面只剩
  // 「后端没有返回列表」；这条过滤让**已经存在的**这份投影答出「某个人上传了哪些」，不新开路径。
  it("filters plans by owner and keeps the page shape identical", async () => {
    const db = new FakeD1();
    const response = await request("/api/v1/plans?owner=10003&limit=100", "GET", db);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.map((row) => row.id)).toEqual(["10"]);
    expect(body.items[0]).toMatchObject({ owner: "10003", packages: ["pkg.a"], votes: 3, isTest: false });
    expect(body.nextBefore).toBeNull();
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(response.headers.get("X-Snapshot-Generated-At")).toBeNull();
    expect(response.headers.get("X-Snapshot-Age-Seconds")).toBeNull();
    // 数据查询走并集视图，`WHERE owner = ?` 真的进了 SQL，绑定值是那个十进制 id，不多一格。
    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data).toHaveLength(1);
    expect(data[0].sql).toContain("FROM plans_visible");
    expect(data[0].sql).toContain("WHERE owner = ?");
    // 第二个绑定是 `limit + 1`：多要一行只为判断「后面还有没有」。
    expect(data[0].args).toEqual(["10003", 101]);
    // 同一条路由不带 owner 时一行都不少：加参数没有改变原来的默认行为。
    const all = await (await request("/api/v1/plans?limit=10", "GET", new FakeD1())).json();
    expect(all.items.map((row) => row.id)).toEqual(["10", "9", "8"]);
  });

  it("answers an owner with no rows as an empty list, not as an error", async () => {
    // 「这个人还没传过方案」≠「读不到」：空列表 + nextBefore null，客户端据此才敢显示「还没有」。
    const body = await (await request("/api/v1/plans?owner=99999", "GET", new FakeD1())).json();
    expect(body).toEqual({ items: [], nextBefore: null });
  });

  it("rejects a malformed owner and keeps every other route's whitelist tight", async () => {
    for (const bad of ["owner=0", "owner=abc", "owner=-1", "owner=", "owner=10003abc", "owner=123456789012345678901"]) {
      const response = await request(`/api/v1/plans?${bad}`, "GET");
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_query" });
    }
    // 白名单是逐路由的：`?owner=` 只在方案那条路上有意义，别处必须 400 ——
    // 「接受却忽略」会让调用方把一张没过滤的表读成过滤过的结果。
    expect((await request("/api/v1/recommendations?owner=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/airport-entries?owner=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/crowd-airports?owner=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/plans?owner=10003", "GET")).status).toBe(200);
  });

  // 单条方案读（`?id=`）：从评论 / 通知点进方案详情时，那条方案可能不在本机这份列表里，
  // 以前只能靠 12 小时前那份离线快照。这条过滤让投影直接答那一行（= Supabase 的 `plan_get`）。
  it("answers one plan by id with the same row shape as the list", async () => {
    const db = new FakeD1();
    const response = await request("/api/v1/plans?id=9&limit=100", "GET", db);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.map((row) => row.id)).toEqual(["9"]);
    // 与列表同一份行形状：`packages` 是数组、`isTest` 是布尔、`nextBefore` 为 null（单条没有下一页）。
    expect(body.items[0]).toMatchObject({ id: "9", title: "nine", packages: ["pkg.a"], votes: 2, isTest: false });
    expect(body.nextBefore).toBeNull();
    expect(Number(response.headers.get("X-Snapshot-Age-Seconds"))).toBeGreaterThanOrEqual(0);

    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data).toHaveLength(1);
    expect(data[0].sql).toContain("FROM plans_visible");
    expect(data[0].sql).toContain("WHERE id = ?");
    // 绑定值：十进制 id 原样（`plans_visible.id` 是文本），第二个是 `limit + 1`。
    expect(data[0].args).toEqual(["9", 101]);
  });

  it("filters airport entries to only the requested IDs", async () => {
    const db = new FakeD1();
    const response = await request("/api/v1/airport-entries?ids=72,70&limit=57", "GET", db);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.map((row) => row.id)).toEqual(["72", "70"]);
    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data).toHaveLength(1);
    expect(data[0].sql).toContain("id IN (?,?)");
    expect(data[0].args).toEqual(["72", "70", 58]);
    expect((await (await request("/api/v1/airport-entries?ids=999", "GET", new FakeD1())).json()).items).toEqual([]);
  });

  it("caps airport ID lookups within D1's binding budget", async () => {
    const ids = Array.from({ length: 40 }, (_, i) => String(i + 1)).join(",");
    const db = new FakeD1();
    const response = await request(`/api/v1/airport-entries?ids=${ids}&limit=100`, "GET", db);
    expect(response.status).toBe(200);
    const firstStage = db.calls.find((call) => call.sql.includes("LIMIT ?"));
    expect(firstStage.args).toHaveLength(41);
    expect(firstStage.args.at(-1)).toBe(60);
  });

  it("rejects malformed and oversized airport ID filters", async () => {
    for (const query of ["ids=", "ids=0", "ids=abc", "ids=1,,2", `ids=${Array.from({ length: 41 }, (_, i) => i + 1).join(",")}`]) {
      const response = await request(`/api/v1/airport-entries?${query}`, "GET");
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_query" });
    }
    expect((await request("/api/v1/recommendations?ids=72", "GET")).status).toBe(400);
    for (const key of ["category", "brand", "model", "rom", "romVersion", "package"]) {
      expect((await request(`/api/v1/airport-entries?${key}=ignored`, "GET")).status).toBe(400);
    }
  });

  it("answers an id that is not here as an empty list, and stacks with owner", async () => {
    expect(await (await request("/api/v1/plans?id=99999", "GET", new FakeD1())).json())
      .toEqual({ items: [], nextBefore: null });
    // 叠加是 AND：id 存在但主人不是这个人 → 空。两格都进 SQL、都绑定，顺序 id 在 owner 之后。
    const db = new FakeD1();
    expect(await (await request("/api/v1/plans?id=10&owner=10004", "GET", db)).json())
      .toEqual({ items: [], nextBefore: null });
    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data[0].sql).toContain("WHERE owner = ? AND id = ?");
    expect(data[0].args).toEqual(["10004", "10", 31]);
    expect((await (await request("/api/v1/plans?id=10&owner=10003", "GET", new FakeD1())).json())
      .items.map((row) => row.id)).toEqual(["10"]);
  });

  it("rejects a malformed plan id and keeps the other routes' whitelists tight", async () => {
    for (const bad of ["id=0", "id=abc", "id=-1", "id=", "id=10abc", "id=0123", "id=123456789012345678901"]) {
      const response = await request(`/api/v1/plans?${bad}`, "GET");
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_query" });
    }
    // `?id=` 只挂在方案这一条路由上：别的投影表没有这一列，必须 400 而不是「接受却忽略」。
    for (const path of ["/api/v1/recommendations", "/api/v1/airport-entries", "/api/v1/crowd-airports",
      "/api/v1/posts", "/api/v1/post-comments", "/api/v1/sponsor-entries"]) {
      expect((await request(`${path}?id=10`, "GET")).status).toBe(400);
    }
  });

  it("applies the package filter to the aggregate and fix routes, and only that", async () => {
    const db = new FakeD1();
    const votes = await (await request("/api/v1/package-votes?package=pkg.a", "GET", db)).json();
    expect(votes.items).toHaveLength(1);
    expect(votes.items[0].pkg).toBe("pkg.a");
    expect(votes.items[0].unknown_votes).toBe(1);

    const fixes = await (await request("/api/v1/description-fixes?package=pkg.a", "GET", db)).json();
    expect(fixes.items.map((row) => row.id)).toEqual(["30", "10"]);

    const levels = await (await request("/api/v1/level-fixes?package=pkg.a", "GET", db)).json();
    expect(levels.items.map((row) => row.id)).toEqual(["75", "35"]);

    const ballots = await (await request("/api/v1/level-fix-ballots?package=pkg.a", "GET", db)).json();
    expect(ballots.items.map((row) => `${row.dimension}/${row.choice}`)).toEqual(["level/Recommended", "system/yes"]);
  });

  it("keeps each route's parameter whitelist tight", async () => {
    // The aggregate routes understand `package` only; a plan-shaped filter must not be accepted and
    // silently ignored, because an ignored filter looks like "no rows" to the caller.
    for (const path of ["/api/v1/package-votes", "/api/v1/description-fixes", "/api/v1/level-fixes", "/api/v1/level-fix-ballots"]) {
      expect((await request(`${path}?brand=X`, "GET")).status).toBe(400);
      expect((await request(`${path}?romVersion=4`, "GET")).status).toBe(400);
      expect((await request(`${path}?voter=abc`, "GET")).status).toBe(400);
      expect((await request(`${path}?package=pkg.a&limit=1`, "GET")).status).toBe(200);
    }
    // ...and the older routes keep the set they shipped with.
    expect((await request("/api/v1/plans?brand=X", "GET")).status).toBe(200);
    expect((await request("/api/v1/recommendations?category=video", "GET")).status).toBe(200);
  });

  it("keeps system_app tri-state and parses level-fix notes server-side", async () => {
    const body = await (await request("/api/v1/level-fixes", "GET")).json();
    const byId = new Map(body.items.map((row) => [row.id, row]));
    expect(byId.get("75").system_app).toBe(true);
    expect(byId.get("70").system_app).toBe(false);
    // "nobody judged it yet" must survive as null instead of collapsing into false.
    expect(byId.get("35").system_app).toBeNull();
    expect(byId.get("75").notes).toEqual({ en: "note a", zh: "说明" });
    expect(byId.get("70").notes).toEqual({});
    expect(byId.get("70").applied).toBe(true);
    expect(byId.get("75").applied).toBe(false);
    expect(byId.get("75")).not.toHaveProperty("notes_json");
    expect(JSON.stringify(body)).not.toMatch(/token|device_key|voter/i);
  });

  it("publishes the airport subscription flag as a boolean, never as the projection column", async () => {
    // The detail screen gates its whole 「获取订阅」 block on `hasSubscription`, and its rows come from
    // this route. D1 stores 0/1 (SQLite has no boolean); the wire format has to answer true/false, or
    // the block silently disappears for every airport once the list reads the projection.
    const body = await (await request("/api/v1/airport-entries", "GET")).json();
    const byId = new Map(body.items.map((row) => [row.id, row]));
    expect(byId.get("72").hasSubscription).toBe(true);
    expect(byId.get("71").hasSubscription).toBe(false);
    expect(byId.get("70").hasSubscription).toBe(false);
    for (const row of body.items) {
      expect(typeof row.hasSubscription).toBe("boolean");
      expect(Object.prototype.hasOwnProperty.call(row, "has_subscription")).toBe(false);
    }
    // The snake_case column must not survive anywhere in the body, not merely be shadowed per row.
    expect(JSON.stringify(body)).not.toContain("has_subscription");
  });

  it("derives the page cursor from the page key, not from an entity id", async () => {
    // These tables page on `source_id_order`, so the cursor has to come from that same column:
    // returning `id` here (30/20/10) would ask D1 for rows below 30 padded, i.e. an empty page.
    const body = await (await request("/api/v1/description-fixes?limit=2", "GET")).json();
    expect(body.items.map((row) => row.id)).toEqual(["30", "20"]);
    expect(body.nextBefore).toBe("2");
    const next = await (await request("/api/v1/description-fixes?limit=2&before=2", "GET")).json();
    expect(next.items.map((row) => row.id)).toEqual(["10"]);
    expect(next.nextBefore).toBeNull();
  });

  it("keeps the 0006 routes honest: parsed tags, a null reply target, and tight whitelists", async () => {
    const db = new FakeD1();

    // Posts: `tags_json` never leaves as a column, `pinned`/`locked` are JSON booleans, and the card
    // excerpt is derived server-side next to the full body.
    const posts = await (await request("/api/v1/posts", "GET", db)).json();
    const byPost = new Map(posts.items.map((row) => [row.id, row]));
    expect(byPost.get("30").tags).toEqual(["tag1", "tag2"]);
    expect(byPost.get("20").tags).toEqual([]);
    expect(byPost.get("30").pinned).toBe(true);
    expect(byPost.get("20").locked).toBe(true);
    expect(byPost.get("30").excerpt).toHaveLength(200);
    expect(db.calls.some((call) => call.sql.includes("substr(body,1,200) AS excerpt"))).toBe(true);
    expect(byPost.get("30").body).toHaveLength(260);
    expect(byPost.get("30")).not.toHaveProperty("tags_json");
    expect(JSON.stringify(posts)).not.toMatch(/token|device_key|voter|actor/i);

    // Replies: `?post=` scopes one thread, and "answers the post itself" survives as null.
    const boosts = await (await request("/api/v1/post-boosts?post=30", "GET", db)).json();
    expect(boosts.items.map((row) => row.id)).toEqual(["3"]);
    expect(boosts.items[0].body).toBe("cc");

    const replies = await (await request("/api/v1/post-comments?post=30", "GET", db)).json();
    expect(replies.items.map((row) => row.id)).toEqual(["9", "8"]);
    const replyById = new Map(replies.items.map((row) => [row.id, row]));
    expect(replyById.get("9").reply_to_id).toBeNull();
    expect(replyById.get("8").reply_to_id).toBe("9");
    expect(replyById.get("8").reply_to_author).toBe("B");

    // Sponsor wall: the anonymous row's name is already blank, and the note never came across.
    const wall = await (await request("/api/v1/sponsor-entries", "GET", db)).json();
    const byId = new Map(wall.items.map((row) => [row.id, row]));
    expect(byId.get("33").name).toBe("");
    expect(byId.get("33").anonymous).toBe(true);
    expect(byId.get("34").anonymous).toBe(false);
    expect(byId.get("34").amount_exact).toBe(10.8);
    expect(byId.get("34").amount_yuan).toBe(10);
    for (const row of wall.items) {
      expect(typeof row.anonymous).toBe("boolean");
      expect(row).not.toHaveProperty("note");
      expect(row).not.toHaveProperty("hidden");
    }

    // Package additions: the applied/published pair is boolean on the wire, and the submitter's
    // free-text device note is not part of the projection at all.
    const additions = await (await request("/api/v1/package-additions", "GET", db)).json();
    const byAddition = new Map(additions.items.map((row) => [row.id, row]));
    expect(byAddition.get("57").applied).toBe(true);
    expect(byAddition.get("57").published).toBe(false);
    expect(byAddition.get("56").published).toBe(true);
    expect(byAddition.get("57").agrees).toBe(3);
    for (const row of additions.items) {
      expect(row).not.toHaveProperty("device");
      expect(typeof row.applied).toBe("boolean");
      expect(typeof row.published).toBe("boolean");
    }
    const filtered = await (await request("/api/v1/package-additions?package=pkg.new", "GET", db)).json();
    expect(filtered.items.map((row) => row.id)).toEqual(["57"]);
  });

  it("keeps the 0006 parameter whitelists per route", async () => {
    // Each new route accepts exactly the filters its table can answer. An accepted-but-ignored filter
    // would look like "no rows" to the caller, so everything else is a 400.
    expect((await request("/api/v1/posts?category=闲聊", "GET")).status).toBe(200);
    expect((await request("/api/v1/posts?post=30", "GET")).status).toBe(400);
    expect((await request("/api/v1/posts?package=pkg.a", "GET")).status).toBe(400);

    expect((await request("/api/v1/post-comments?post=30", "GET")).status).toBe(200);
    expect((await request("/api/v1/post-comments?category=闲聊", "GET")).status).toBe(400);
    expect((await request("/api/v1/post-boosts?post=15", "GET")).status).toBe(200);
    expect((await request("/api/v1/post-boosts?category=闲聊", "GET")).status).toBe(400);
    expect((await request("/api/v1/post-comments?post=abc", "GET")).status).toBe(400);

    expect((await request("/api/v1/sponsor-entries?package=pkg.a", "GET")).status).toBe(400);
    expect((await request("/api/v1/sponsor-entries?post=1", "GET")).status).toBe(400);
    expect((await request("/api/v1/sponsor-entries?limit=2", "GET")).status).toBe(200);

    expect((await request("/api/v1/package-additions?package=pkg.new", "GET")).status).toBe(200);
    expect((await request("/api/v1/package-additions?author=10003", "GET")).status).toBe(400);
  });

  // ---------------------------------------------------------------- 0034 之前的那条缝
  // 「我的发布」原来是客户端把列表第一页拿回来按 `post.authorId` 本机筛：帖子一多，自己的帖子滑出
  // 第一页就在界面上永远消失了（不是没写进去，是根本没读到）。`?author=` 把这道筛子挪到 SQL 里。
  it("filters posts by author and keeps the page shape identical", async () => {
    const db = new FakeD1();
    const response = await request("/api/v1/posts?author=10003&limit=100", "GET", db);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.map((row) => row.id)).toEqual(["30"]);
    expect(body.items[0]).toMatchObject({ author_id: "10003", author: "A", pinned: true });
    expect(body.nextBefore).toBeNull();
    expect(Number(response.headers.get("X-Snapshot-Age-Seconds"))).toBeGreaterThanOrEqual(0);

    // 数据查询走并集视图，`WHERE author_id = ?` 真的进了 SQL；绑定值是那个十进制 id + `limit + 1`。
    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data).toHaveLength(1);
    expect(data[0].sql).toContain("FROM posts_visible");
    expect(data[0].sql).toContain("WHERE author_id = ?");
    expect(data[0].args).toEqual(["10003", 101]);

    // 不带这个参数时一行都不少：加过滤没有改变原来的默认行为。
    const all = await (await request("/api/v1/posts?limit=10", "GET", new FakeD1())).json();
    expect(all.items.map((row) => row.id)).toEqual(["30", "20", "10"]);
  });

  it("answers an author with no posts as an empty list, not as an error", async () => {
    // 「这个人还没发过帖」≠「读不到」：空列表 + `nextBefore: null`，客户端据此才敢说「你还没发过」。
    const body = await (await request("/api/v1/posts?author=99999", "GET", new FakeD1())).json();
    expect(body).toEqual({ items: [], nextBefore: null });
  });

  it("combines ?author= with ?category= and stays inside the union view", async () => {
    // 两个过滤都写进同一条 `WHERE`，绑定顺序与 `POSTS_PARAMS` / `filters` 的声明顺序一致。
    const db = new FakeD1({ localRows });
    const body = await (await request(`/api/v1/posts?author=10007&category=${encodeURIComponent("求助")}`, "GET", db)).json();
    // 本机写的那两条同属一个身份（10007），其中按分类只剩「求助」那一条。
    expect(body.items.map((row) => row.id)).toEqual([LOCAL_POST_A]);
    const data = db.calls.filter((call) => call.sql.includes("LIMIT ?"));
    expect(data).toHaveLength(1);
    expect(data[0].sql).toContain("category = ?");
    expect(data[0].sql).toContain("author_id = ?");
    expect(data[0].args).toEqual(["求助", "10007", 31]);

    // 投影行同样按身份筛得动：10003 只有 30 这一条。
    const projected = await (await request("/api/v1/posts?author=10003", "GET", db)).json();
    expect(projected.items.map((row) => row.id)).toEqual(["30"]);
  });

  it("rejects a malformed author and keeps every other route's whitelist tight", async () => {
    for (const bad of ["author=0", "author=abc", "author=-1", "author=", "author=10003abc", "author=123456789012345678901"]) {
      const response = await request(`/api/v1/posts?${bad}`, "GET");
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_query" });
    }
    // 白名单是逐路由的：`?author=` 只在帖子列表上有意义，别处必须 400 ——
    // 「接受却忽略」会让调用方把一张没过滤的表读成「这个人没发过」。
    expect((await request("/api/v1/post-comments?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/post-boosts?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/sponsor-entries?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/package-additions?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/plans?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/recommendations?author=10003", "GET")).status).toBe(400);
    expect((await request("/api/v1/posts?author=10003", "GET")).status).toBe(200);
  });

  it("fails closed on every new kind when the manifest is missing or disagrees", async () => {
    for (const path of ["/api/v1/package-votes", "/api/v1/description-fixes", "/api/v1/level-fixes", "/api/v1/level-fix-ballots",
      "/api/v1/posts", "/api/v1/post-comments", "/api/v1/post-boosts", "/api/v1/sponsor-entries",
      "/api/v1/package-additions"]) {
      const mismatch = await request(path, "GET", new FakeD1({ rowCountMismatch: true }));
      expect(mismatch.status).toBe(503);
      expect(await mismatch.json()).toEqual({ error: "not_ready" });

      const missingManifest = new FakeD1();
      const originalPrepare = missingManifest.prepare.bind(missingManifest);
      missingManifest.prepare = (sql) => {
        const statement = originalPrepare(sql);
        if (!sql.includes("snapshot_metadata")) return statement;
        return { ...statement, async first() { return null; } };
      };
      expect((await request(path, "GET", missingManifest)).status).toBe(503);
    }
  });

  it("rejects unknown fields/keys, invalid cursors and oversized pages", async () => {
    expect((await request("/api/v1/plans?token=secret")).status).toBe(400);
    expect((await request("/api/v1/recommendations?limit=101")).status).toBe(400);
    expect((await request("/api/v1/plans?before=bad")).status).toBe(400);
  });

  it("fails closed when manifest count does not match the table", async () => {
    const response = await request("/api/v1/plans", "GET", new FakeD1({ rowCountMismatch: true }));
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "not_ready" });
  });

  it("rejects writes", async () => {
    // `/api/v1/package-votes`（0010 投票）、`/api/v1/posts`、`/api/v1/post-comments`、
    // `/api/v1/post-boosts`、`/api/v1/sponsor-entries`（0011 帖子域）、`/api/v1/airport-entries`、
    // `/api/v1/crowd-airports`（0016 机场域）都不在这张表里：它们的 POST 由各自的写模块接管。
    // 这里要证明的是「纯读的快照路由不接写」。
    // 0023 之后 `recommendations` / `description-fixes` 的 POST 由 `submit-write.js` 接管，
    // 0033 之后 `level-fixes` 的 POST 由 `levelfix-write.js` 接管（提一条提案），
    // 所以它们都不在这张表里（写语义在各自的写侧套件里）。
    for (const path of ["/api/v1/plans"]) {
      expect((await request(path, "POST")).status).toBe(405);
    }
  });
});

// ---------------------------------------------------------------------------------------------
// 0015：读回并集。视图 = 投影 ∪ D1 直写行；数据查询走视图，清单校验走投影表。
// 本地 id 是「毫秒 ×1000 + 三位随机数」（16 位十进制），所以本地行天然排在最前 —— 与写侧一致。
// ---------------------------------------------------------------------------------------------
const LOCAL_PLAN_ID = "1760000000000001";
const LOCAL_POST_A = "1760000000000010";
const LOCAL_POST_B = "1760000000000011";
const LOCAL_REPLY = "1760000000000020";
const LOCAL_BOOST = "1760000000000030";
const LOCAL_SPONSOR = "1760000000000040";
const LOCAL_ADDITION = "1760000000000050";
const ORDER = (id) => id.padStart(128, "0");

const localRows = {
  plans_visible: [
    {
      id: LOCAL_PLAN_ID, source_id_order: ORDER(LOCAL_PLAN_ID), title: "本机方案", note: "",
      brand: "LocalBrand", model: "LocalModel", codename: "lc", rom: "hyperos", rom_version: 3,
      rom_build: "lb", sdk: 36, market_name: "Local Phone", packages_json: '["pkg.local"]',
      owner: "10007", owner_name: "本机用户", created_at: "2026-12-16T00:00:00.000000Z",
      rebooted_at: "2026-12-16T00:00:00.000000Z", is_test: 0, votes: 1, comments: 2,
      snapshot_generation: "local",
    },
  ],
  package_additions_visible: [
    {
      id: LOCAL_ADDITION, source_id_order: ORDER(LOCAL_ADDITION), pkg: "pkg.local", name: "本机上报",
      removal: "Advanced", notes: "本机上报的缺包", author: "我", author_id: "10007", applied: 0,
      published: 0, applied_at: null, published_at: null, agrees: 1, disagrees: 0,
      created_at: "2026-12-16T00:00:00.000000Z", updated_at: "2026-12-16T00:00:00.000000Z",
      snapshot_generation: "local",
    },
  ],
  posts_visible: [
    {
      id: LOCAL_POST_B, source_id_order: ORDER(LOCAL_POST_B), title: "本机帖 B", body: "b".repeat(120),
      excerpt: "b".repeat(120), author: "我", author_id: "10007", pinned: 0, locked: 0, category: "闲聊",
      tags_json: '["local"]', created_at: "2026-12-16T00:00:01.000000Z",
      updated_at: "2026-12-16T00:00:01.000000Z", comments: 1, likes: 0, snapshot_generation: "local",
    },
    {
      id: LOCAL_POST_A, source_id_order: ORDER(LOCAL_POST_A), title: "本机帖 A", body: "a".repeat(120),
      excerpt: "a".repeat(120), author: "我", author_id: "10007", pinned: 0, locked: 0, category: "求助",
      tags_json: "[]", created_at: "2026-12-16T00:00:00.000000Z",
      updated_at: "2026-12-16T00:00:00.000000Z", comments: 0, likes: 0, snapshot_generation: "local",
    },
  ],
  post_comments_visible: [
    {
      id: LOCAL_REPLY, source_id_order: ORDER(LOCAL_REPLY), post_id: "30", body: "本机回帖",
      author: "我", author_id: "10007", reply_to_id: null, reply_to_author: "",
      created_at: "2026-12-16T00:00:00.000000Z", snapshot_generation: "local",
    },
  ],
  post_boosts_visible: [
    {
      id: LOCAL_BOOST, source_id_order: ORDER(LOCAL_BOOST), post_id: "30", body: "顶",
      author: "我", author_id: "10007", created_at: "2026-12-16T00:00:00.000000Z",
      snapshot_generation: "local",
    },
  ],
  sponsor_entries_visible: [
    {
      id: LOCAL_SPONSOR, source_id_order: ORDER(LOCAL_SPONSOR), owner: "10007", name: "",
      amount_yuan: 20, amount_exact: 20.8, token_count: 0, kind: "money", anonymous: 1,
      created_at: "2026-12-16T00:00:00.000000Z", snapshot_generation: "local",
    },
  ],
};

describe("write-readback union (0015)", () => {
  it.each([
    ["plans", "/api/v1/plans", ["10", "9", "8"]],
    ["package additions", "/api/v1/package-additions", ["57", "56", "55"]],
    ["community posts", "/api/v1/posts", ["30", "20", "10"]],
    ["post replies", "/api/v1/post-comments", ["9", "8", "7"]],
    ["post boosts", "/api/v1/post-boosts", ["4", "3", "2"]],
    ["sponsor wall", "/api/v1/sponsor-entries", ["34", "33", "32"]],
  ])("serves the %s view as the old projection when nothing was written locally", async (_label, path, ids) => {
    const db = new FakeD1();
    const body = await (await request(`${path}?limit=10`, "GET", db)).json();
    // 回归：本地表空时，视图与投影逐行、逐序一致。
    expect(body.items.map((row) => row.id)).toEqual(ids);
    expect(body.nextBefore).toBeNull();
    // 数据查询走视图，清单的 count(*) 仍然只对投影表跑。
    const dataSql = db.calls.filter((call) => call.sql.includes("LIMIT ?")).map((call) => call.sql);
    expect(dataSql).toHaveLength(1);
    if (path === "/api/v1/plans") {
      // 无筛选的方案列表第一段走 plans_order_keys 快表；回表仍走并集视图。
      expect(dataSql[0]).toContain("plans_order_keys");
      expect(db.calls.some((call) => call.sql.includes("FROM plans_visible") && call.sql.includes(" IN ("))).toBe(true);
    } else {
      expect(dataSql[0]).toMatch(/_visible/);
      expect(dataSql[0]).not.toMatch(/_snapshot/);
    }
    const counts = db.calls.filter((call) => call.sql.includes("count(*) AS n"));
    expect(counts).toHaveLength(1);
    expect(counts[0].sql).toMatch(/_snapshot/);
    expect(counts[0].sql).not.toMatch(/_visible/);
  });

  it("puts a locally written row at the top and keeps the response shape identical", async () => {
    const db = new FakeD1({ localRows });
    const body = await (await request("/api/v1/posts?limit=10", "GET", db)).json();
    expect(body.items.map((row) => row.id)).toEqual([LOCAL_POST_B, LOCAL_POST_A, "30", "20", "10"]);

    const localItem = body.items[0];
    const projectedItem = body.items.at(-1);
    // 两种来源给客户端的字段形状必须一致，否则客户端要按来源分叉。
    expect(Object.keys(localItem).sort()).toEqual(Object.keys(projectedItem).sort());
    expect(localItem.tags).toEqual(["local"]);
    expect(typeof localItem.pinned).toBe("boolean");
    expect(localItem).not.toHaveProperty("tags_json");

    const plans = await (await request("/api/v1/plans?limit=10", "GET", new FakeD1({ localRows }))).json();
    expect(plans.items.map((row) => row.id)).toEqual([LOCAL_PLAN_ID, "10", "9", "8"]);
    expect(plans.items[0]).toMatchObject({ packages: ["pkg.local"], isTest: false, votes: 1, comments: 2, owner_name: "本机用户" });
  });

  it("pages across both sources without skipping or repeating a row", async () => {
    // limit=1：每一页都跨在「本地行 → 投影行」的缝上，游标必须真的接着上一页的 order 往下走。
    for (const [path, expected] of [
      ["/api/v1/plans", [LOCAL_PLAN_ID, "10", "9", "8"]],
      ["/api/v1/posts", [LOCAL_POST_B, LOCAL_POST_A, "30", "20", "10"]],
      ["/api/v1/post-comments", [LOCAL_REPLY, "9", "8", "7"]],
      ["/api/v1/package-additions", [LOCAL_ADDITION, "57", "56", "55"]],
    ]) {
      let cursor = null;
      const seen = [];
      for (let page = 0; page < 12; page += 1) {
        const suffix = cursor ? `&before=${encodeURIComponent(cursor)}` : "";
        const body = await (await request(`${path}?limit=1${suffix}`, "GET", new FakeD1({ localRows }))).json();
        seen.push(...body.items.map((row) => row.id));
        cursor = body.nextBefore;
        if (cursor === null) break;
      }
      expect(seen).toEqual(expected);
      expect(new Set(seen).size).toBe(seen.length);
    }
  });

  it("applies the filters over the union, not just over the projection", async () => {
    const db = new FakeD1({ localRows });
    const chat = await (await request("/api/v1/posts?category=闲聊", "GET", db)).json();
    expect(chat.items.map((row) => row.id)).toEqual([LOCAL_POST_B, "30", "10"]);
    const help = await (await request(`/api/v1/posts?category=${encodeURIComponent("求助")}`, "GET", db)).json();
    expect(help.items.map((row) => row.id)).toEqual([LOCAL_POST_A, "20"]);

    const thread = await (await request("/api/v1/post-comments?post=30", "GET", db)).json();
    expect(thread.items.map((row) => row.id)).toEqual([LOCAL_REPLY, "9", "8"]);
    // 别的楼的本地回帖不能漏进来。
    const other = await (await request("/api/v1/post-comments?post=20", "GET", db)).json();
    expect(other.items.map((row) => row.id)).toEqual(["7"]);

    const boosts = await (await request("/api/v1/post-boosts?post=30", "GET", db)).json();
    expect(boosts.items.map((row) => row.id)).toEqual([LOCAL_BOOST, "3"]);

    const byPkg = await (await request("/api/v1/package-additions?package=pkg.local", "GET", db)).json();
    expect(byPkg.items.map((row) => row.id)).toEqual([LOCAL_ADDITION]);
    expect(byPkg.items[0]).toMatchObject({ applied: false, published: false, agrees: 1, disagrees: 0 });

    // `?owner=` 也走并集：刚在本机写下的那条方案（`plans` 表）必须跟着出现，
    // 否则「我的方案」在 Supabase 不通时又只剩投影里那几条。
    const mine = await (await request("/api/v1/plans?owner=10007", "GET", db)).json();
    expect(mine.items.map((row) => row.id)).toEqual([LOCAL_PLAN_ID]);
    // 别人（投影里的 10003）不能混进来。
    const somebodyElse = await (await request("/api/v1/plans?owner=10003", "GET", db)).json();
    expect(somebodyElse.items.map((row) => row.id)).toEqual(["10"]);
  });

  it("keeps the local sponsor row anonymous and never widens it", async () => {
    const wall = await (await request("/api/v1/sponsor-entries?limit=10", "GET", new FakeD1({ localRows }))).json();
    expect(wall.items.map((row) => row.id)).toEqual([LOCAL_SPONSOR, "34", "33", "32"]);
    expect(wall.items[0]).toMatchObject({ name: "", anonymous: true, amount_yuan: 20, amount_exact: 20.8, token_count: 0 });
    expect(wall.items[0]).not.toHaveProperty("note");
    expect(wall.items[0]).not.toHaveProperty("hidden");
  });

  it("stays ready while the view has more rows than the manifest, and still fails closed on a real mismatch", async () => {
    // 投影 3 行 = row_count 3，视图 4 行：清单只核投影表，所以整域仍然 ready。
    const db = new FakeD1({ localRows });
    const ok = await request("/api/v1/plans?limit=10", "GET", db);
    expect(ok.status).toBe(200);
    const counts = db.calls.filter((call) => call.sql.includes("count(*) AS n"));
    expect(counts).toHaveLength(1);
    expect(counts[0].sql).toContain("FROM plans_snapshot");
    // 反过来：投影真对不上时，本地行不能把闸门顶开。
    for (const path of ["/api/v1/plans", "/api/v1/posts", "/api/v1/post-comments", "/api/v1/post-boosts", "/api/v1/sponsor-entries", "/api/v1/package-additions"]) {
      const broken = await request(path, "GET", new FakeD1({ localRows, rowCountMismatch: true }));
      expect(broken.status).toBe(503);
      expect(await broken.json()).toEqual({ error: "not_ready" });
    }
  });

  it("routes every writable domain through its union view and the rest through the projection", async () => {
    // 有视图的一批（0015 六条、0016 两条、0023 两条、0025 的三条重定义、0033 的三条投票域）：
    // 数据查询走视图，清单校验仍走投影。
    for (const path of ["/api/v1/recommendations", "/api/v1/description-fixes",
      "/api/v1/plans", "/api/v1/posts", "/api/v1/airport-entries",
      // 0033：这三条以前是纯投影（本机票看不见），现在写侧落在 D1，读侧必须跟着走视图。
      "/api/v1/package-votes", "/api/v1/level-fixes", "/api/v1/level-fix-ballots"]) {
      const db = new FakeD1();
      expect((await request(path, "GET", db)).status).toBe(200);
      const dataSql = db.calls.filter((call) => call.sql.includes("LIMIT ?")).map((call) => call.sql);
      expect(dataSql).toHaveLength(1);
      if (path === "/api/v1/plans") {
        expect(dataSql[0]).toContain("plans_order_keys");
        expect(db.calls.some((call) => call.sql.includes("FROM plans_visible") && call.sql.includes(" IN ("))).toBe(true);
      } else {
        expect(dataSql[0]).toMatch(/_visible/);
      }
      // 清单的 count(*) 仍然只对投影表跑：拿视图去核 row_count 会让整域 fail-closed。
      const counts = db.calls.filter((call) => call.sql.includes("count(*) AS n")).map((call) => call.sql);
      expect(counts).toHaveLength(1);
      expect(counts[0]).toMatch(/_snapshot/);
      expect(counts[0]).not.toMatch(/_visible/);
    }
  });
});

describe("post comment boosts read route", () => {
  const boost = (id, { postId = "7", commentId = "70", body = `boost ${id}` } = {}) => ({
    id,
    post_id: postId,
    comment_id: commentId,
    body,
    author: "Author",
    author_id: "10003",
    created_at: "2026-12-15T08:00:00.000000Z",
  });

  it("returns only boosts for the requested post and a matching comment", async () => {
    const db = new FakeD1({
      commentBoosts: [
        boost("1", { postId: "7", commentId: "70", body: "visible" }),
        boost("2", { postId: "7", commentId: "80", body: "cross-post comment" }),
        boost("3", { postId: "8", commentId: "80", body: "other post" }),
      ],
      commentBoostPosts: [{ id: "7" }, { id: "8" }],
      commentBoostComments: [{ id: "70", post_id: "7" }, { id: "80", post_id: "8" }],
    });

    const response = await request("/api/v1/post-comment-boosts?post=7", "GET", db);
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(await response.json()).toEqual({
      items: [{
        id: "1",
        post_id: "7",
        comment_id: "70",
        body: "visible",
        author: "Author",
        author_id: "10003",
        created_at: "2026-12-15T08:00:00.000000Z",
      }],
      nextBefore: null,
    });
  });

  it("hides boosts when either the post or the comment has a tombstone", async () => {
    const db = new FakeD1({
      commentBoosts: [
        boost("1", { postId: "7", commentId: "70", body: "deleted post" }),
        boost("2", { postId: "9", commentId: "90", body: "deleted comment" }),
        boost("3", { postId: "8", commentId: "80", body: "visible" }),
      ],
      commentBoostPosts: [
        { id: "7", deleted_at: "2026-12-15T09:00:00.000000Z" },
        { id: "9" },
        { id: "8" },
      ],
      commentBoostComments: [
        { id: "70", post_id: "7" },
        { id: "90", post_id: "9", deleted_at: "2026-12-15T09:00:00.000000Z" },
        { id: "80", post_id: "8" },
      ],
    });

    const deletedPost = await (await request("/api/v1/post-comment-boosts?post=7", "GET", db)).json();
    expect(deletedPost).toEqual({ items: [], nextBefore: null });

    const deletedComment = await (await request("/api/v1/post-comment-boosts?post=9", "GET", db)).json();
    expect(deletedComment).toEqual({ items: [], nextBefore: null });

    const visible = await (await request("/api/v1/post-comment-boosts?post=8", "GET", db)).json();
    expect(visible.items.map((item) => item.id)).toEqual(["3"]);
  });

  it("orders numeric ids descending and returns string ids with a bounded page", async () => {
    const db = new FakeD1({
      commentBoosts: [
        boost("2", { commentId: "72" }),
        boost("10", { commentId: "710" }),
        boost("9", { commentId: "79" }),
      ],
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: [
        { id: "72", post_id: "7" },
        { id: "710", post_id: "7" },
        { id: "79", post_id: "7" },
      ],
    });

    const response = await request("/api/v1/post-comment-boosts?post=7&limit=2", "GET", db);
    const body = await response.json();
    expect(response.status).toBe(200);
    expect(body.items.map((item) => item.id)).toEqual(["10", "9"]);
    expect(body.items.every((item) => typeof item.id === "string")).toBe(true);
    expect(body.nextBefore).toBe("9");
    expect(db.calls[0].args[3]).toBe(3);
  });

  it("pages through comment boosts without duplicates or omissions", async () => {
    const ids = ["100", "11", "10", "9", "2"];
    const db = new FakeD1({
      commentBoosts: ids.map((id) => boost(id, { commentId: String(1000 + Number(id)) })),
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: ids.map((id) => ({ id: String(1000 + Number(id)), post_id: "7" })),
    });

    const seen = [];
    let cursor = null;
    let pages = 0;
    do {
      const suffix = cursor === null ? "" : `&before=${encodeURIComponent(cursor)}`;
      const body = await (await request(
        `/api/v1/post-comment-boosts?post=7&limit=2${suffix}`,
        "GET",
        db,
      )).json();
      seen.push(...body.items.map((item) => item.id));
      cursor = body.nextBefore;
      pages += 1;
    } while (cursor !== null && pages < 10);

    expect(seen).toEqual(ids);
    expect(new Set(seen).size).toBe(seen.length);
    expect(pages).toBe(3);
  });

  it("accepts a 20-digit post id on comment and boost routes without converting it to a number and rejects 21 digits", async () => {
    const postId = "12345678901234567890";
    const db = new FakeD1({
      commentBoosts: [boost("5", { postId, commentId: "42" })],
      commentBoostPosts: [{ id: postId }],
      commentBoostComments: [{ id: "42", post_id: postId }],
    });

    const response = await request(`/api/v1/post-comment-boosts?post=${postId}`, "GET", db);
    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({
      items: [{ id: "5", post_id: postId, comment_id: "42" }],
      nextBefore: null,
    });
    expect(db.calls[0].args[0]).toBe(postId);
    expect(typeof db.calls[0].args[0]).toBe("string");
    expect(db.calls[0].args[2]).toBe(postId);
    expect(typeof db.calls[0].args[2]).toBe("string");

    const commentsDb = new FakeD1({
      rows: {
        ...rowsByTable,
        post_comments_snapshot: [{
          id: "43",
          source_id_order: "43".padStart(128, "0"),
          post_id: postId,
          body: "twenty-digit thread",
          author: "A",
          author_id: "10003",
          reply_to_id: null,
          reply_to_author: "",
          created_at: "2026-12-15T02:00:00.000000Z",
          snapshot_generation: "g3",
        }],
      },
    });
    const comments = await request(`/api/v1/post-comments?post=${postId}`, "GET", commentsDb);
    expect(comments.status).toBe(200);
    expect(await comments.json()).toMatchObject({
      items: [{ id: "43", post_id: postId }],
      nextBefore: null,
    });
    const commentFilterCalls = commentsDb.calls.filter((call) => call.sql.includes("post_id = ?"));
    expect(commentFilterCalls.map((call) => call.args)).toEqual([[postId, 31], ["43", postId]]);

    for (const path of ["/api/v1/post-comments", "/api/v1/post-comment-boosts"]) {
      const rejectedDb = new FakeD1();
      const rejected = await request(`${path}?post=${postId}1`, "GET", rejectedDb);
      expect(rejected.status).toBe(400);
      expect(await rejected.json()).toEqual({ error: "invalid_query" });
      expect(rejectedDb.calls).toEqual([]);
    }
  });

  it("accepts the largest safe cursor and rejects the first unsafe one", async () => {
    const db = new FakeD1({
      commentBoosts: [boost("10")],
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: [{ id: "70", post_id: "7" }],
    });

    const response = await request(
      "/api/v1/post-comment-boosts?post=7&before=9007199254740991",
      "GET",
      db,
    );
    expect(response.status).toBe(200);
    expect((await response.json()).items.map((item) => item.id)).toEqual(["10"]);
    expect(db.calls[0].args[1]).toBe(9007199254740990);

    const rejectedDb = new FakeD1();
    const rejected = await request(
      "/api/v1/post-comment-boosts?post=7&before=9007199254740992",
      "GET",
      rejectedDb,
    );
    expect(rejected.status).toBe(400);
    expect(await rejected.json()).toEqual({ error: "invalid_query" });
    expect(rejectedDb.calls).toEqual([]);
  });

  it("rejects every malformed or unsupported query before touching D1", async () => {
    const db = new FakeD1();
    const queries = [
      "",
      "post=",
      "post=0",
      "post=123456789012345678901",
      "post=7&post=7",
      "post=7&extra=1",
      "post=7&limit=0",
      "post=7&limit=101",
      "post=7&before=0",
      "post=7&before=abc",
      "post=7&before=9007199254740992",
    ];

    for (const query of queries) {
      const suffix = query === "" ? "" : `?${query}`;
      const response = await request(`/api/v1/post-comment-boosts${suffix}`, "GET", db);
      expect(response.status).toBe(400);
      expect(response.headers.get("Cache-Control")).toBe("no-store");
      expect(await response.text()).toBe('{"error":"invalid_query"}');
    }
    expect(db.calls).toEqual([]);
  });

  it("answers GET with limit plus one and HEAD with LIMIT 0, both no-store", async () => {
    const getDb = new FakeD1({
      commentBoosts: [boost("10"), boost("9", { commentId: "79" })],
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: [{ id: "70", post_id: "7" }, { id: "79", post_id: "7" }],
    });
    const get = await request("/api/v1/post-comment-boosts?post=7&limit=1", "GET", getDb);
    expect(get.status).toBe(200);
    expect(get.headers.get("Cache-Control")).toBe("no-store");
    expect(await get.json()).toMatchObject({ items: [{ id: "10" }], nextBefore: "10" });
    expect(getDb.calls[0].args).toEqual(["7", Number.MAX_SAFE_INTEGER, "7", 2]);

    const headDb = new FakeD1({
      commentBoosts: [boost("10")],
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: [{ id: "70", post_id: "7" }],
    });
    const head = await request("/api/v1/post-comment-boosts?post=7&limit=1", "HEAD", headDb);
    expect(head.status).toBe(200);
    expect(head.headers.get("Cache-Control")).toBe("no-store");
    expect(await head.text()).toBe("");
    expect(headDb.calls[0].args).toEqual(["7", Number.MAX_SAFE_INTEGER, "7", 0]);
  });

  it("issues one direct authoritative query and bypasses manifests, counts, and old boost tables", async () => {
    const db = new FakeD1({
      commentBoosts: [boost("10")],
      commentBoostPosts: [{ id: "7" }],
      commentBoostComments: [{ id: "70", post_id: "7" }],
    });

    const response = await request("/api/v1/post-comment-boosts?post=7", "GET", db);
    expect(response.status).toBe(200);
    expect(db.calls).toHaveLength(1);
    const [{ sql, args }] = db.calls;
    expect(args).toEqual(["7", Number.MAX_SAFE_INTEGER, "7", 31]);
    expect(sql).toContain("FROM post_comment_boosts b");
    expect(sql).toContain("FROM posts_visible p");
    expect(sql).toContain("FROM post_comments_visible c");
    expect(sql).toContain("ORDER BY b.id DESC");
    expect(sql).not.toContain("snapshot_metadata");
    expect(sql).not.toContain("count(*)");
    expect(sql).not.toContain("post_boosts_visible");
    expect(sql).not.toContain("post_boosts_snapshot");
  });

  it("never reads or writes the shared edge cache", async () => {
    let matches = 0;
    let puts = 0;
    globalThis.caches = {
      default: {
        async match() {
          matches += 1;
          return null;
        },
        async put() {
          puts += 1;
        },
      },
    };
    try {
      const db = new FakeD1({
        commentBoosts: [boost("10")],
        commentBoostPosts: [{ id: "7" }],
        commentBoostComments: [{ id: "70", post_id: "7" }],
      });
      expect((await request("/api/v1/post-comment-boosts?post=7", "GET", db)).status).toBe(200);
      expect((await request("/api/v1/post-comment-boosts?post=7", "HEAD", db)).status).toBe(200);
      expect(matches).toBe(0);
      expect(puts).toBe(0);
    } finally {
      delete globalThis.caches;
    }
  });

  it("fails closed with no-store when D1 throws or returns anything other than an array", async () => {
    const failures = [
      { throws: true },
      { result: null },
      { result: { success: true, results: null } },
      { result: { success: true, results: {} } },
    ];
    for (const failure of failures) {
      const db = {
        prepare() {
          return {
            bind() {
              return this;
            },
            async all() {
              if (failure.throws) throw new Error("fixture D1 failure");
              return failure.result;
            },
          };
        },
      };
      const response = await request("/api/v1/post-comment-boosts?post=7", "GET", db);
      expect(response.status).toBe(503);
      expect(response.headers.get("Cache-Control")).toBe("no-store");
      expect(response.headers.get("X-Snapshot-Stale")).toBeNull();
      expect(await response.json()).toEqual({ error: "not_ready" });
    }
  });
});

// 0033 之后的「我投过哪一档」：只有**带 token** 的那一次读才多出 `my_choice` 一格，
// 而且这一份不进任何公共缓存（缓存按 URL 存，带身份的那份进去就等于把别人的票发光）。
describe("package votes: my_choice on a token-bearing read", () => {
  const SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
  const TOKEN = "probe0123456789abcdef0123456789abcdef";

  function tokenRequest(path, db) {
    return worker.fetch(new Request(`https://edge.test${path}`, {
      headers: { Authorization: `Bearer ${TOKEN}`, "X-Canta-Token": TOKEN },
    }), { DB: db, IDENTITY_HMAC_SECRET: SECRET });
  }

  it("attaches my_choice per row and keeps the answer out of the shared cache", async () => {
    const response = await tokenRequest("/api/v1/package-votes?package=pkg.a", new FakeD1({ userId: "10007", myChoice: 1 }));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items).toHaveLength(1);
    expect(body.items[0].my_choice).toBe("yes");
    expect(body.items[0].yes_votes).toBe(5);
    // `public, max-age=…` 在这里是错的：同一 URL 下别人的答案会被当成他的。
    expect(response.headers.get("Cache-Control")).toBe("private, no-store");
  });

  it("keeps the anonymous shape byte-for-byte: no my_choice, still publicly cacheable", async () => {
    const response = await request("/api/v1/package-votes?package=pkg.a", "GET", new FakeD1({ userId: "10007", myChoice: 1 }));
    const body = await response.json();
    expect(body.items[0]).not.toHaveProperty("my_choice");
    expect(response.headers.get("Cache-Control")).toMatch(/^public/);
  });

  it("distinguishes 不知道 from 没投过", async () => {
    // 票表里有那一行、但 `can_remove` 是 NULL（投了「不知道」）。
    const undecided = await (await tokenRequest("/api/v1/package-votes?package=pkg.a", new FakeD1({ userId: "10007", myChoice: null }))).json();
    expect(undecided.items[0].my_choice).toBe("unknown");
    // 票表里没有这一行：`null`，与「投了不知道」是两件事。
    const never = await (await tokenRequest("/api/v1/package-votes?package=pkg.a", new FakeD1({ userId: "10007" }))).json();
    expect(never.items[0].my_choice).toBeNull();
  });

  it("leaves the field out entirely when the token is unknown or the secret is missing", async () => {
    // 认不出的 token：解析回 null，这一趟照常答 200，只是没有 `my_choice`（客户端会退回 RPC）。
    const unknownToken = await (await tokenRequest("/api/v1/package-votes?package=pkg.a", new FakeD1({ userId: null, myChoice: 1 }))).json();
    expect(unknownToken.items[0]).not.toHaveProperty("my_choice");
    // 没配身份密钥的 Worker：不能因为一条只影响「我投过没」的分支把整页读成 503。
    const unconfigured = await worker.fetch(
      new Request("https://edge.test/api/v1/package-votes?package=pkg.a", { headers: { Authorization: `Bearer ${TOKEN}` } }),
      { DB: new FakeD1({ userId: "10007", myChoice: 1 }) },
    );
    expect(unconfigured.status).toBe(200);
    expect((await unconfigured.json()).items[0]).not.toHaveProperty("my_choice");
  });
});

// D1 读不出来时（额度烧穿 / 故障 / 迁移没跑）不该把整条读路径变成 503：
// 边缘缓存里那份几分钟前的完整响应还能用。见 `snapshot-read.js` 的 `unavailable`。
describe("stale fallback when D1 is unreadable", () => {
  // 只让 `first()`（读 snapshot_metadata）就炸：这正是「额度用尽」在 D1 上的表现。
  class UnreadableD1 {
    prepare() {
      const self = {
        bind() { return self; },
        async first() { throw new Error("exceeded daily row read limit"); },
        async all() { throw new Error("exceeded daily row read limit"); },
      };
      return self;
    }
  }

  class InvalidResultsD1 extends FakeD1 {
    constructor(result = { success: false, results: [] }, { hydrationOnly = false } = {}) {
      super();
      this.invalidResult = result;
      this.hydrationOnly = hydrationOnly;
    }
    prepare(sql) {
      const statement = super.prepare(sql);
      if (this.hydrationOnly && !sql.includes(" IN (")) return statement;
      const result = this.invalidResult;
      return { ...statement, async all() { return result; } };
    }
  }

  function installCache() {
    const store = new Map();
    const puts = [];
    const matches = [];
    globalThis.caches = {
      default: {
        async match(req) { matches.push(String(req.url)); return store.get(String(req.url)) ?? undefined; },
        async put(req, res) { puts.push(String(req.url)); store.set(String(req.url), res); },
      },
    };
    return { store, puts, matches };
  }

  it.each([
    ["owner plans", "/api/v1/plans?owner=10003&limit=2"],
    ["recommendations", "/api/v1/recommendations?limit=2"],
    ["airport entries", "/api/v1/airport-entries?limit=2"],
    ["sponsor entries", "/api/v1/sponsor-entries?limit=2"],
  ])("never uses a shared or stale %s response when D1 is unavailable", async (_name, path) => {
    const cache = installCache();
    try {
      const url = "https://edge.test" + path;
      for (const suffix of ["", "&__stale=1"]) {
        cache.store.set(url + suffix, new Response(JSON.stringify({ items: [], nextBefore: null }), {
          headers: { "X-Snapshot-Generated-At": "2026-12-15T08:00:00.000000Z" },
        }));
      }
      for (const db of [null, new UnreadableD1(), new InvalidResultsD1()]) {
        const response = await request(path, "GET", db);
        expect(response.status).toBe(503);
        expect(response.headers.get("Cache-Control")).toBe("no-store");
        expect(response.headers.get("X-Snapshot-Stale")).toBeNull();
        expect(await response.json()).toEqual({ error: "not_ready" });
      }
      expect(cache.matches.filter((url) => !url.includes("/snapshot-manifest/"))).toEqual([]);
      expect(cache.puts.filter((url) => !url.includes("/snapshot-manifest/"))).toEqual([]);
    } finally {
      delete globalThis.caches;
    }
  });

  it.each([
    ["null", null],
    ["missing results", {}],
    ["null results", { success: true, results: null }],
    ["non-array results", { success: true, results: {} }],
    ["failed results", { success: false, results: [] }],
  ])("rejects %s from D1 instead of returning an empty owner list", async (_name, result) => {
    for (const hydrationOnly of [false, true]) {
      const response = await request(
        "/api/v1/plans?owner=10003&limit=2",
        "GET",
        new InvalidResultsD1(result, { hydrationOnly }),
      );
      expect(response.status).toBe(503);
      expect(response.headers.get("Cache-Control")).toBe("no-store");
      expect(await response.json()).toEqual({ error: "not_ready" });
    }
  });

  it("answers from the stashed copy instead of 503 when the metadata read throws", async () => {
    const cache = installCache();
    try {
      // 先用好的 DB 读一次，让这一层把结果留一份。
      const good = await request("/api/v1/plans?limit=2", "GET", new FakeD1());
      expect(good.status).toBe(200);
      expect(cache.puts.some((url) => url.includes("__stale=1"))).toBe(true);

      // 清掉边缘缓存那份（正常 5 分钟就过期）：这里验的是它过期之后、D1 也读不出来时，
      // 还能不能退回留底那一份。
      for (const url of [...cache.store.keys()]) if (!url.includes("__stale=1")) cache.store.delete(url);

      // 同一个路径再来一次，这次 D1 读不出来。
      const stale = await request("/api/v1/plans?limit=2", "GET", new UnreadableD1());
      expect(stale.status).toBe(200);
      expect(stale.headers.get("X-Snapshot-Stale")).toBe("1");
      // 年龄要按存下来的绝对时间现算，不能沿用存的时候那个数字。
      expect(stale.headers.get("X-Snapshot-Age-Seconds")).not.toBeNull();
      const body = await stale.json();
      expect(body.items).toHaveLength(2);
      expect(body.items[0].id).toBe("10");
    } finally {
      delete globalThis.caches;
    }
  });

  it("answers a repeat from the colo cache without touching D1", async () => {
    installCache();
    try {
      const first = await request("/api/v1/plans?limit=2", "GET", new FakeD1());
      expect(first.status).toBe(200);
      const firstIds = (await first.json()).items.map((item) => item.id);

      // 第二份 DB 拿不到任何一行（一碰就抛）：命中缓存时连 count(*) 都不该跑。
      const second = await request("/api/v1/plans?limit=2", "GET", new UnreadableD1());
      expect(second.status).toBe(200);
      expect(second.headers.get("X-Snapshot-Stale")).toBeNull();
      expect((await second.json()).items.map((item) => item.id)).toEqual(firstIds);
    } finally {
      delete globalThis.caches;
    }
  });

  it("still fails closed when nothing was stashed", async () => {
    installCache();
    try {
      const response = await request("/api/v1/plans?limit=2", "GET", new UnreadableD1());
      expect(response.status).toBe(503);
      expect((await response.json()).error).toBe("not_ready");
    } finally {
      delete globalThis.caches;
    }
  });

  it("does not let a stashed copy outlive the client's freshness budget", async () => {
    const cache = installCache();
    try {
      await request("/api/v1/plans?limit=2", "GET", new FakeD1());
      // 同上：把正常那份边缘缓存清掉，只留 6 小时那份留底。
      for (const url of [...cache.store.keys()]) if (!url.includes("__stale=1")) cache.store.delete(url);
      // 把存下来的那份改成 13 小时前生成的：客户端预算是 12 小时，它会自己拒绝。
      const key = [...cache.store.keys()].find((url) => url.includes("__stale=1"));
      const stored = cache.store.get(key);
      const oldAt = new Date(Date.now() - 13 * 60 * 60 * 1000).toISOString();
      cache.store.set(key, new Response(await stored.text(), {
        status: 200,
        headers: {
          "Content-Type": "application/json; charset=utf-8",
          "X-Snapshot-Generated-At": oldAt,
        },
      }));

      const stale = await request("/api/v1/plans?limit=2", "GET", new UnreadableD1());
      expect(stale.status).toBe(200);
      expect(Number(stale.headers.get("X-Snapshot-Age-Seconds"))).toBeGreaterThan(12 * 60 * 60);
    } finally {
      delete globalThis.caches;
    }
  });
});

describe("credentialed reads never reuse the shared colo cache", () => {
  it("bypasses a cached anonymous response and is itself private/no-store", async () => {
    const store = new Map();
    globalThis.caches = {
      default: {
        async match(req) { return store.get(String(req.url)) ?? undefined; },
        async put(req, res) { store.set(String(req.url), res); },
      },
    };
    try {
      // 先以匿名身份把这份列表缓存起来（上传 / 改之前的旧内容）。
      const anonymous = await request("/api/v1/plans?limit=2", "GET", new FakeD1());
      expect(anonymous.status).toBe(200);
      expect(anonymous.headers.get("Cache-Control")).toMatch(/^public/);

      // 带凭据的读：哪怕 token 没认出来（此处的 env 没有身份密钥），也必须绕过公共缓存、
      // 并且这份响应不能被写回公共缓存。
      const before = store.size;
      const db = new FakeD1();
      const credentialed = await worker.fetch(
        new Request("https://edge.test/api/v1/plans?limit=2", {
          headers: { Authorization: "Bearer probe-token" },
        }),
        { DB: db },
      );
      expect(credentialed.status).toBe(200);
      expect(credentialed.headers.get("Cache-Control")).toBe("private, no-store");
      expect(store.size).toBe(before);
    } finally {
      delete globalThis.caches;
    }
  });
});

