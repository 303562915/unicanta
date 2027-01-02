import { describe, expect, it } from "vitest";
import { readComments } from "./comment-read.js";
import { hmacFingerprint } from "./identity.js";

// 视图 `comments_visible`（迁移 0009）把「Supabase 影子」与「CF 直写的 comments」拼成一条时间线。
// 这个 fake 只验证读侧的筛选、游标、行校验与字段形状，不证明视图 SQL 本身 ——
// 视图与真实 SQL 的验证在 session-tasks/verify-comments-visible.mjs（node:sqlite 跑原文 SQL）。
const pad = (id) => String(id).padStart(128, "0");

function row(sourceSystem, id, createdAt, overrides = {}) {
  return {
    source_system: sourceSystem,
    source_id: String(id),
    source_id_order: pad(id),
    parent_source_id: null,
    kind: "plan",
    target: "42",
    author: `${sourceSystem}-author`,
    device_model: "fixture-model",
    system_name: "fixture-system",
    body: `${sourceSystem}-${id}`,
    created_at: createdAt,
    created_at_order: createdAt,
    deleted_at: null,
    ...overrides,
  };
}

const fixedSixDigitUtcNow = () => {
  const iso = new Date().toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
};

const readyMetadata = () => ({
  snapshot_generation: "baseline-1",
  baseline_complete: 1,
  outbox_caught_up: 1,
  outbox_lag_seconds: 0,
  last_reconciled_at: fixedSixDigitUtcNow(),
  unexplained_diffs: 0,
});

class FakeViewD1 {
  constructor(rows, readiness = readyMetadata(), extra = {}) {
    this.rows = rows;
    this.readiness = readiness;
    this.authors = extra.authors ?? {};
    this.localAuthors = extra.localAuthors ?? {};
    this.plans = extra.plans ?? {};
    this.deletions = extra.deletions ?? {};
    this.likes = extra.likes ?? [];
    this.tokens = extra.tokens ?? {};
    this.failExtras = extra.failExtras ?? false;
    this.calls = [];
  }

  /** `identity.js` 的 `hasD1` 也看 `batch`：没有它，`resolveIdentity` 一律答 null。 */
  async batch() {
    return [];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("comment_readiness_metadata")) return db.readiness;
        if (sql.includes("identity_credential_fingerprint")) {
          const row = db.tokens[args[0]];
          return row ? { user_id: row.userId, display_name: row.displayName } : null;
        }
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        if (sql.includes("FROM comments_visible")) {
          const enriched = sql.includes("AS replies") && sql.includes("AS liked");
          if (enriched && db.failExtras) throw new Error("no such column: liked");
          let pos = 0;
          const replyViewer = enriched ? args[pos++] : null;
          const voter = enriched ? args[pos++] : null;
          const kind = args[pos++];
          const target = args[pos++];
          const remaining = args.length - pos;
          const hasCursor = remaining === 5 || remaining === 3;
          const cursor = hasCursor ? { at: args[pos], atAgain: args[pos + 1], id: args[pos + 2] } : null;
          if (cursor) pos += 3;
          const visibilityViewer = args[pos++];
          const limit = args[pos];
          // 视图已经滤掉墓碑；这里只做「kind/target + 游标 + 倒序」三段，与真实 SQL 等价。
          const page = db.rows.filter((entry) => entry.kind === kind && entry.target === target && entry.deleted_at === null &&
            (!cursor || entry.created_at_order < cursor.at ||
              (entry.created_at_order === cursor.atAgain && entry.source_id_order < cursor.id)));
          // 定宽数字串与规范 UTC 微秒串的文本序就是时间序，和 SQL 的 ORDER BY 同义。
          page.sort((a, b) => (a.created_at_order < b.created_at_order ? 1 : a.created_at_order > b.created_at_order ? -1 : 0) ||
            (a.source_id_order < b.source_id_order ? 1 : a.source_id_order > b.source_id_order ? -1 : 0));
          return {
            results: page.slice(0, limit).map((entry) => {
              const row = {
                ...entry,
                likes: db.likes.filter((like) => String(like.comment_id) === String(entry.source_id)).length,
              };
              if (!enriched) return row;
              return {
                ...row,
                // 与客户端展示一致：同一条线程（kind + target）里 parent id 相等就算回复，
                // 不限来源；墓碑（deleted_at 非空）与别的 kind/target 不算。
                replies: db.rows.filter((child) => child.deleted_at === null &&
                  child.kind === entry.kind &&
                  child.target === entry.target &&
                  child.parent_source_id === entry.source_id).length,
                liked: voter !== null && db.likes.some((like) =>
                  String(like.comment_id) === String(entry.source_id) && String(like.voter) === String(voter)) ? 1 : 0,
              };
            }),
          };
        }
        if (sql.includes("SELECT source_id, author_id FROM community_comments_shadow")) {
          return { results: args.filter((id) => id in db.authors).map((id) => ({ source_id: id, author_id: db.authors[id] })) };
        }
        if (sql.includes("SELECT id, author_id FROM comments")) {
          return { results: args.filter((id) => id in db.localAuthors).map((id) => ({ id, author_id: db.localAuthors[id] })) };
        }
        if (sql.includes("FROM plans_visible")) {
          return { results: args.filter((owner) => owner in db.plans).map((owner) => ({ owner, packages_json: JSON.stringify(db.plans[owner]) })) };
        }
        if (sql.includes("FROM deletion_records")) {
          return { results: args.filter((owner) => owner in db.deletions).map((owner) => ({ owner, uninstall_json: JSON.stringify(db.deletions[owner]) })) };
        }
        return { results: [] };
      },
    };
  }
}

const COMMENT_PATH = "/api/v1/comments?kind=plan&target=42";

async function read(db, query = "", headers = {}, envExtra = {}) {
  const response = await readComments(
    new Request(`https://edge.test${COMMENT_PATH}${query}`, { headers }),
    { DB: db, ...envExtra },
  );
  return { status: response.status, body: await response.json(), headers: response.headers };
}

// 一笔影子行（Supabase 同步）+ 一笔本地权威行（0007 的 comments → 视图报 'edge'）。
const mixedRows = () => [
  row("supabase", "11", "2026-12-14T12:00:00.000003Z"),
  row("edge", "1755300000000001", "2026-12-14T12:00:00.000004Z"),
  row("supabase", "10", "2026-12-14T12:00:00.000002Z"),
  row("edge", "1755300000000002", "2026-12-14T12:00:00.000002Z"),
  row("supabase", "7", "2026-12-14T12:00:00.000000Z", { deleted_at: "2026-12-14T12:30:00.000000Z" }),
];

describe("comment read over comments_visible", () => {
  it("reads the union view instead of the shadow table alone", async () => {
    const db = new FakeViewD1(mixedRows());
    await read(db);
    const pageSql = db.calls.find((call) => call.sql.includes("ORDER BY"))?.sql;
    expect(pageSql).toContain("FROM comments_visible");
    // 再按来源过滤一次就等于把本地写入又藏起来 —— 那正是要修的 bug。
    expect(pageSql).not.toContain("community_comments_shadow");
    expect(pageSql).not.toContain("source_system = 'supabase'");
  });

  it("returns identical client shapes for supabase and edge rows", async () => {
    const { status, body } = await read(new FakeViewD1([
      row("supabase", "11", "2026-12-14T12:00:00.000003Z"),
      row("edge", "1755300000000001", "2026-12-14T12:00:00.000002Z"),
    ]));

    expect(status).toBe(200);
    expect(body.items.map((item) => item.id)).toEqual(["11", "1755300000000001"]);
    const shapes = new Set(body.items.map((item) => Object.keys(item).sort().join(",")));
    expect(shapes.size).toBe(1);
    expect([...shapes][0]).toBe("author,authorId,authorRemoved,body,createdAt,deviceModel,id,kind,liked,likes,parentId,replies,systemName,target");
    expect(body.items[1]).toEqual({
      id: "1755300000000001",
      parentId: null,
      kind: "plan",
      target: "42",
      author: "edge-author",
      authorId: "",
      deviceModel: "fixture-model",
      systemName: "fixture-system",
      body: "edge-1755300000000001",
      createdAt: "2026-12-14T12:00:00.000002Z",
      likes: 0,
      replies: 0,
      liked: false,
      authorRemoved: null,
    });
  });

  it("keeps one timeline across sources: microsecond desc, then padded id desc", async () => {
    const db = new FakeViewD1(mixedRows());
    const ids = [];
    let cursor = null;
    for (let page = 0; page < 5; page += 1) {
      const { status, body } = await read(db, `&limit=2${cursor ? `&before=${encodeURIComponent(cursor)}` : ""}`);
      expect(status).toBe(200);
      ids.push(...body.items.map((item) => item.id));
      cursor = body.nextBefore;
      if (!cursor) break;
    }

    // .000004 edge → .000003 supabase → .000002 同微秒按 source_id_order 降序（边缘 id 是 16 位，
    // 补零后远大于 "10"/"9"）→ 最后 .000000 是墓碑，不可见。
    expect(ids).toEqual(["1755300000000001", "11", "1755300000000002", "10"]);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it("does not skip or duplicate rows when a page boundary splits a same-microsecond tie", async () => {
    // 三条同微秒：edge 与两笔 supabase 全落在同一时间键上，limit=2 会把这条并列切开。
    const rows = [
      row("edge", "1755300000000002", "2026-12-14T12:00:00.000002Z"),
      row("supabase", "10", "2026-12-14T12:00:00.000002Z"),
      row("supabase", "9", "2026-12-14T12:00:00.000002Z"),
    ];
    const db = new FakeViewD1(rows);
    const first = await read(db, "&limit=2");
    const second = await read(db, `&limit=2&before=${encodeURIComponent(first.body.nextBefore)}`);

    expect(first.body.items.map((item) => item.id)).toEqual(["1755300000000002", "10"]);
    expect(second.body.items.map((item) => item.id)).toEqual(["9"]);
    expect(second.body.nextBefore).toBeNull();
  });

  it.each([
    ["unknown source", { source_system: "rebuild" }],
    ["unpadded source_id_order", { source_id_order: "1".repeat(128) }],
    ["created_at_order mismatch", { created_at_order: "2026-12-14T12:00:00.000000Z" }],
    ["non-canonical created_at", { created_at: "2026-12-14T12:00:00.000Z", created_at_order: "2026-12-14T12:00:00.000Z" }],
  ])("still fails closed on a bad row (%s)", async (_name, overrides) => {
    const db = new FakeViewD1([row("edge", "1755300000000001", "2026-12-14T12:00:00.000004Z", overrides)]);
    const { status, body, headers } = await read(db);

    expect(status).toBe(503);
    expect(body).toEqual({ error: "read_failed" });
    expect(headers.get("Cache-Control")).toBe("private, no-store");
  });

  it("never surfaces a tombstone or another kind, even across sources", async () => {
    // 墓碑与别的 kind 由视图 / WHERE 过滤掉，不该靠行校验去兜。
    const db = new FakeViewD1([
      row("edge", "1755300000000003", "2026-12-14T12:00:00.000009Z", { deleted_at: "2026-12-14T12:40:00.000000Z" }),
      row("edge", "1755300000000004", "2026-12-14T12:00:00.000008Z", { kind: "app" }),
      row("supabase", "7", "2026-12-14T12:00:00.000000Z", { deleted_at: "2026-12-14T12:30:00.000000Z" }),
      row("supabase", "12", "2026-12-14T12:00:00.000007Z", { kind: "airport" }),
    ]);
    const { status, body } = await read(db);

    expect(status).toBe(200);
    expect(body).toEqual({ items: [], nextBefore: null });
  });

  it("serves D1 comments even when the legacy readiness metadata is absent or unsafe", async () => {
    for (const readiness of [null, { ...readyMetadata(), outbox_caught_up: 0 }, { ...readyMetadata(), unexplained_diffs: 1 }]) {
      const db = new FakeViewD1(mixedRows(), readiness);
      const { status, body } = await read(db);
      expect(status).toBe(200);
      expect(body.items.length).toBeGreaterThan(0);
      expect(body.nextBefore).toBeNull();
      expect(db.calls.some((call) => call.sql.includes("ORDER BY"))).toBe(true);
      // D1 是评论的写入权威，读口不再查「Supabase 影子追平没有」的就绪行。
      expect(db.calls.some((call) => call.sql.includes("comment_readiness_metadata"))).toBe(false);
    }
  });
});

// ---------------------------------------------------------------- 「我的评论」/「回复我的」
//
// 这两个模式顶替 Supabase 的 `comments_by_author` / `comments_replies_to`（原函数见
// server/supabase/migrations/20261203040000 / 20261203050000）。这里的 fake 是**协议替身**：
// 它按那两条 SQL 的**同一套口径**在 JS 里筛（id 认人 / 名字兜底 / 别人回我 / 我自己回的不算），
// 证明的是路由的参数白名单、互斥、游标、形状与 readiness 闸门；SQL 本身由
// `session-tasks/comment-identity-probe.mjs` 拿原文打到线上 D1 验（2026-12-16 实测通过）。

const ME = "10003";
const MY_NAME = "elias";
const OTHER = "10009";
const ID_TOKEN = "fixture-token-identity-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";

/** 一条评论：`owner` 是它的作者身份号（`''` = 影子里的老行，只有名字），`parent` 是父行。 */
function identityRow({
  id, owner = ME, author = MY_NAME, kind = "plan", target = "42", body = "body",
  createdAt = "2026-12-14T12:00:00.000000Z", parent = null,
} = {}) {
  return {
    id: String(id),
    kind,
    target,
    author,
    author_id: owner,
    body,
    created_at: createdAt,
    created_at_order: createdAt,
    source_id_order: String(id).padStart(128, "0"),
    parent,
  };
}

const TITLES = { "plan:42": "plan forty-two", "airport:72": "airport-72", "recommend:https://example.test/r": "rec-row" };

const planTitle = (kind, target) => TITLES[`${kind}:${target}`] ?? "";
const refOf = (kind, target) => {
  if (kind === "plan" || kind === "airport") return Number(target);
  if (kind === "recommend") return target === "https://example.test/r" ? 58 : 0;
  return 0;
};

class FakeIdentityD1 {
  constructor(rows = [], { readiness = readyMetadata(), tokens = {} } = {}) {
    this.rows = rows;
    this.readiness = readiness;
    this.tokens = tokens;
    this.calls = [];
  }

  /** `identity.js` 的 `hasD1` 也看 `batch`：没有它，`resolveIdentity` 一律答 null，名字兜底测不到。 */
  async batch() {
    return [];
  }

  /** 原函数「这条评论是不是我写的」：id 等值；老行（`author_id = ''`）按显示名等值。 */
  mine(row, who, name) {
    if (row.author_id === who) return true;
    return name !== "" && row.author_id === "" && row.author === name;
  }

  page(rows, args) {
    // 绑定顺序：`who`、`name`、[游标三格]、`limit + 1`。
    const [, , ...rest] = args;
    const cursor = rest.length === 4 ? { at: rest[0], id: rest[2] } : null;
    const limit = args.at(-1);
    const sorted = [...rows].sort((left, right) =>
      (left.created_at_order < right.created_at_order ? 1 : left.created_at_order > right.created_at_order ? -1 : 0) ||
      (left.source_id_order < right.source_id_order ? 1 : left.source_id_order > right.source_id_order ? -1 : 0));
    const windowed = cursor
      ? sorted.filter((row) => row.created_at_order < cursor.at ||
        (row.created_at_order === cursor.at && row.source_id_order < cursor.id))
      : sorted;
    return windowed.slice(0, limit);
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("comment_readiness_metadata")) return db.readiness;
        if (sql.includes("identity_credential_fingerprint")) {
          const row = db.tokens[args[0]];
          return row ? { user_id: row.userId, display_name: row.displayName } : null;
        }
        throw new Error(`unexpected first(): ${sql.slice(0, 80)}`);
      },
      async all() {
        db.calls.push({ sql, args });
        const [who, name] = args;
        if (sql.includes("parents(id, body)")) {
          const mine = new Set(db.rows.filter((row) => db.mine(row, who, name)).map((row) => row.id));
          // 排除我自己回自己的那几条：id 认得出按 id；影子老行（`author_id = ''`）按显示名排（见 SQL 里
          // 的 `SHADOW_NOT_MINE_PREDICATE`）。
          const kids = db.rows.filter((row) => row.parent !== null && mine.has(String(row.parent)) &&
            !db.mine(row, who, name) && row.author_id !== who);
          return {
            results: db.page(kids, args).map((row) => ({
              id: row.id,
              parent_id: row.parent,
              kind: row.kind,
              target: row.target,
              title: planTitle(row.kind, row.target),
              author: row.author,
              body: row.body,
              created_at: row.created_at,
              parent_body: db.rows.find((parent) => parent.id === String(row.parent))?.body ?? "",
              ref: refOf(row.kind, row.target),
              created_at_order: row.created_at_order,
              source_id_order: row.source_id_order,
            })),
          };
        }
        if (sql.includes("me(who, nm) AS (VALUES (?, ?))")) {
          const mine = db.rows.filter((row) => db.mine(row, who, name));
          return {
            results: db.page(mine, args).map((row) => ({
              id: row.id,
              kind: row.kind,
              target: row.target,
              title: planTitle(row.kind, row.target),
              body: row.body,
              created_at: row.created_at,
              replies: db.rows.filter((child) => child.parent !== null && String(child.parent) === row.id).length,
              likes: 0,
              ref: refOf(row.kind, row.target),
              created_at_order: row.created_at_order,
              source_id_order: row.source_id_order,
            })),
          };
        }
        throw new Error(`unexpected all(): ${sql.slice(0, 80)}`);
      },
    };
  }
}

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";

async function identityDb(rows, { token, userId = ME, displayName = MY_NAME, readiness } = {}) {
  const tokens = {};
  if (token) tokens[await hmacFingerprint(SECRET, "token", token)] = { userId, displayName };
  return new FakeIdentityD1(rows, { readiness, tokens });
}

async function callIdentity(db, query, { token } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  const response = await readComments(
    new Request(`https://edge.test/api/v1/comments?${query}`, { headers }),
    { DB: db, IDENTITY_HMAC_SECRET: SECRET },
  );
  return { status: response.status, body: await response.json() };
}

// 三行我写的（一支本机、一支影子按 id 认、一支影子里 author_id 为空的老行）+ 一条别人回我的
// + 一条我自己回自己的（原函数 `r.author_id <> c.author_id` 要把它排除）。
const identityFixture = () => {
  const parent = identityRow({ id: 9001, owner: ME, body: "我写的评论", createdAt: "2026-12-14T12:00:00.000001Z" });
  return [
    identityRow({ id: 1797000000000001, owner: ME, body: "本机那一条", createdAt: "2026-12-14T12:00:00.000003Z" }),
    identityRow({ id: 9002, owner: ME, target: "72", kind: "airport", body: "机场那一条", createdAt: "2026-12-14T12:00:00.000002Z" }),
    identityRow({ id: 9003, owner: "", author: MY_NAME, body: "老行只有名字", createdAt: "2026-12-13T12:00:00.000000Z" }),
    parent,
    identityRow({ id: 9004, owner: OTHER, author: "bob", body: "别人回我", parent: 9001, createdAt: "2026-12-15T12:00:00.000000Z" }),
    identityRow({ id: 9005, owner: ME, body: "我自己回的", parent: 9001, createdAt: "2026-12-15T13:00:00.000000Z" }),
  ];
};

describe("comments?author= —— 「我的评论」", () => {
  it("answers the columns `comments_by_author` returns", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    const { status, body } = await callIdentity(db, `author=${ME}&limit=10`, { token: ID_TOKEN });

    expect(status).toBe(200);
    expect(body.nextBefore).toBeNull();
    expect(body.items.map((row) => row.id)).toEqual(["9005", "1797000000000001", "9002", "9001", "9003"]);
    // 列名与列序照原函数：`id, kind, target, title, body, created_at, replies, likes, ref`。
    expect(Object.keys(body.items[0]).sort()).toEqual(
      ["body", "created_at", "id", "kind", "likes", "ref", "replies", "target", "title"]);
    expect(body.items[2]).toMatchObject({ kind: "airport", target: "72", title: "airport-72", ref: 72, replies: 0 });
    expect(body.items[3]).toMatchObject({ body: "我写的评论", replies: 2 });
    expect(body.items[4]).toMatchObject({ body: "老行只有名字", title: "plan forty-two", ref: 42 });
    // 自己回自己的那条也在「我写的」里（原函数不筛 parent_id），但别人回我的不在。
    expect(body.items.map((row) => row.body)).not.toContain("别人回我");
  });

  it("walks the cursor exactly once per row", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    const ids = [];
    let cursor = null;
    for (let page = 0; page < 5; page += 1) {
      const suffix = cursor ? `&before=${encodeURIComponent(cursor)}` : "";
      const { status, body } = await callIdentity(db, `author=${ME}&limit=2${suffix}`, { token: ID_TOKEN });
      expect(status).toBe(200);
      ids.push(...body.items.map((row) => row.id));
      cursor = body.nextBefore;
      if (!cursor) break;
    }
    expect(ids).toEqual(["9005", "1797000000000001", "9002", "9001", "9003"]);
  });

  it("rejects a malformed identity id", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    for (const bad of ["0", "-1", "", "abc", "0123", "1e3", "123456789012345678901"]) {
      const { status, body } = await callIdentity(db, `author=${encodeURIComponent(bad)}`, { token: ID_TOKEN });
      expect(status).toBe(400);
      expect(body).toEqual({ error: "invalid_query" });
    }
    expect(db.calls.some((call) => call.sql.includes("me(who, nm)"))).toBe(false);
  });

  it("is exclusive with kind/target and with repliesTo", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    for (const query of [
      `author=${ME}&kind=plan&target=42`,
      `author=${ME}&kind=plan`,
      `author=${ME}&target=42`,
      `author=${ME}&repliesTo=${ME}`,
      `repliesTo=${ME}&kind=plan&target=42`,
    ]) {
      const { status, body } = await callIdentity(db, query, { token: ID_TOKEN });
      expect(status).toBe(400);
      expect(body).toEqual({ error: "invalid_query" });
    }
    // 线程读照旧（用能跑 `comments_visible` 的那个替身）：身份参数的互斥没有动它一个字。
    expect((await read(new FakeViewD1(mixedRows()))).status).toBe(200);
  });

  it("only falls back to the display name when the token is that same identity", async () => {
    const legacy = () => identityFixture().filter((row) => row.id === "9003");
    // 同一个人：id 一支 + 名字兜底 → 老行读得到。
    const mine = await callIdentity(await identityDb(legacy(), { token: ID_TOKEN }), `author=${ME}`, { token: ID_TOKEN });
    expect(mine.body.items.map((row) => row.id)).toEqual(["9003"]);
    // 没有 token：只认 author_id，老行读不到（影子表线上 1082 行 author_id 全是空串，这正是兜底存在的理由）。
    const anonymous = await identityDb(legacy());
    expect((await callIdentity(anonymous, `author=${ME}`)).body).toEqual({ items: [], nextBefore: null });
    // 名字那一支整段不拼：少一条索引的代价（`SHADOW_VISIBLE_PREDICATE` 里的 overlay 谓词仍在）。
    const anonymousSql = anonymous.calls.find((call) => call.sql.includes("me(who, nm)"))?.sql ?? "";
    expect(anonymousSql).not.toContain("(SELECT nm FROM me)");
    expect(anonymousSql).toContain("comment_hidden_overlay");
    // 带 token 且认出来的那一趟才多出这一支。
    const namedDb = await identityDb(legacy(), { token: ID_TOKEN });
    await callIdentity(namedDb, `author=${ME}`, { token: ID_TOKEN });
    const namedSql = namedDb.calls.find((call) => call.sql.includes("me(who, nm)"))?.sql ?? "";
    expect(namedSql).toContain("s.author_id = '' AND s.author = (SELECT nm FROM me)");
    expect(namedSql.split("UNION ALL").length).toBeGreaterThan(anonymousSql.split("UNION ALL").length);
    // token 认得出来但不是这个人：名字一格不填，别把别人的老评论读成他的。
    const other = await identityDb(legacy(), { token: OTHER_TOKEN, userId: OTHER, displayName: MY_NAME });
    expect((await callIdentity(other, `author=${ME}`, { token: OTHER_TOKEN })).body)
      .toEqual({ items: [], nextBefore: null });
  });

  it("serves identity reads regardless of the legacy readiness metadata", async () => {
    for (const readiness of [null, { ...readyMetadata(), outbox_caught_up: 0 }, { ...readyMetadata(), unexplained_diffs: 1 }]) {
      const db = await identityDb(identityFixture(), { token: ID_TOKEN, readiness });
      const { status, body } = await callIdentity(db, `author=${ME}`, { token: ID_TOKEN });
      expect(status).toBe(200);
      expect(Array.isArray(body.items)).toBe(true);
      expect(db.calls.some((call) => call.sql.includes("me(who, nm)"))).toBe(true);
      expect(db.calls.some((call) => call.sql.includes("comment_readiness_metadata"))).toBe(false);
    }
    // 同样的未就绪对 `repliesTo` 也一视同仁。
    const db = await identityDb(identityFixture(), { token: ID_TOKEN, readiness: null });
    expect((await callIdentity(db, `repliesTo=${ME}`, { token: ID_TOKEN })).status).toBe(200);
  });
});

describe("comments?repliesTo= —— 「回复我的」", () => {
  it("answers the columns `comments_replies_to` returns, without my own replies", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    const { status, body } = await callIdentity(db, `repliesTo=${ME}&limit=10`, { token: ID_TOKEN });

    expect(status).toBe(200);
    expect(body.nextBefore).toBeNull();
    expect(body.items.map((row) => row.id)).toEqual(["9004"]);
    expect(Object.keys(body.items[0]).sort()).toEqual(
      ["author", "body", "created_at", "id", "kind", "parent_body", "parent_id", "ref", "target", "title"]);
    expect(body.items[0]).toMatchObject({
      parent_id: "9001",
      parent_body: "我写的评论",
      author: "bob",
      title: "plan forty-two",
      ref: 42,
    });
  });

  it("does not answer for someone else's comments", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    expect((await callIdentity(db, `repliesTo=${OTHER}&limit=10`, { token: ID_TOKEN })).body.items)
      .toEqual([]);
  });

  it("把影子老行里「我自己回的」也排除掉（author_id 为空时按显示名认）", async () => {
    // 线上影子表的 author_id 全是空串，只比 id 的话我自己的回复会出现在「回复我的」里。
    const parent = identityRow({ id: 9101, owner: "", author: MY_NAME, body: "我的老评论" });
    const rows = [
      parent,
      identityRow({ id: 9102, owner: "", author: MY_NAME, body: "我自己回自己", parent: 9101 }),
      identityRow({ id: 9103, owner: OTHER, author: "bob", body: "别人回我", parent: 9101 }),
    ];
    const withToken = await callIdentity(
      await identityDb(rows, { token: ID_TOKEN }), `repliesTo=${ME}&limit=10`, { token: ID_TOKEN });
    expect(withToken.body.items.map((row) => row.id)).toEqual(["9103"]);
    // 没有 token 时认不出名字，那一行留在这里 —— 与 Supabase 的口径一致（那边 author_id 永远填好）。
    const anonymous = await callIdentity(await identityDb(rows), `repliesTo=${ME}&limit=10`);
    expect(anonymous.body.items).toEqual([]);
  });

  it("rejects a malformed identity id and unknown keys", async () => {
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    for (const query of [`repliesTo=0`, `repliesTo=abc`, `repliesTo=${ME}&owner=10003`, `repliesTo=${ME}&id=10`]) {
      const { status, body } = await callIdentity(db, query, { token: ID_TOKEN });
      expect(status).toBe(400);
      expect(body).toEqual({ error: "invalid_query" });
    }
  });

  it("keeps the thread read's own whitelist closed", async () => {
    // 线程读不接受身份参数之外的键；`?author=` / `?id=` 只在各自那条路上有意义（别的读口各有一份白名单）。
    const db = await identityDb(identityFixture(), { token: ID_TOKEN });
    for (const query of ["kind=plan&target=42&author=10003", "kind=plan&target=42&owner=10003", "kind=plan&target=42&id=10"]) {
      expect((await callIdentity(db, query, { token: ID_TOKEN })).status).toBe(400);
    }
    expect((await read(new FakeViewD1(mixedRows()))).status).toBe(200);
  });
});

describe("app 评论作者名后的「删 / 未删」—— author_removed 三态", () => {
  const appUrl = "/api/v1/comments?kind=app&target=com.example.app";
  const appRows = () => [
    row("supabase", "101", "2026-12-14T12:00:00.000003Z", { kind: "app", target: "com.example.app" }),
    row("edge", "1755300000000101", "2026-12-14T12:00:00.000002Z", { kind: "app", target: "com.example.app" }),
  ];

  async function call(db) {
    const response = await readComments(new Request(`https://edge.test${appUrl}`), { DB: db });
    return { status: response.status, body: await response.json() };
  }

  it("方案里有这个包 → true；本机评论的作者 id 也能取到", async () => {
    const db = new FakeViewD1(appRows(), readyMetadata(), {
      authors: { "101": "10003" },
      localAuthors: { "1755300000000101": "10004" },
      plans: { "10003": ["com.example.app"], "10004": ["com.other"] },
    });
    const { status, body } = await call(db);
    expect(status).toBe(200);
    expect(body.items.map((item) => item.authorRemoved)).toEqual([true, false]);
    expect(body.items.map((item) => item.authorId)).toEqual(["10003", "10004"]);
  });

  it("只看卸载记录也能判 true（不需要方案）", async () => {
    const db = new FakeViewD1(appRows(), readyMetadata(), {
      authors: { "101": "10003" },
      localAuthors: { "1755300000000101": "10004" },
      deletions: { "10003": ["com.example.app"] },
    });
    const { body } = await call(db);
    expect(body.items.map((item) => item.authorRemoved)).toEqual([true, null]);
  });

  it("有方案/记录但都没这个包 → false；什么清单都没有、认不出作者 → null", async () => {
    const db = new FakeViewD1(appRows(), readyMetadata(), {
      authors: { "101": "10003" },
      plans: { "10003": ["com.other"] },
    });
    const { body } = await call(db);
    expect(body.items.map((item) => item.authorRemoved)).toEqual([false, null]);
  });

  it("只有 kind=app 才给三态；其它 kind 恒为 null", async () => {
    const db = new FakeViewD1([row("supabase", "101", "2026-12-14T12:00:00.000003Z")], readyMetadata(), {
      authors: { "101": "10003" },
      plans: { "10003": ["com.example.app", "com.other"] },
    });
    const plan = await read(new FakeViewD1([row("supabase", "101", "2026-12-14T12:00:00.000003Z")], readyMetadata(), {
      authors: { "101": "10003" },
      plans: { "10003": ["com.other"] },
    }));
    expect(plan.body.items[0].authorRemoved).toBeNull();
    expect(db.rows[0].kind).toBe("plan");
  });
});

describe("thread read replies / liked（当前查看者）", () => {
  // 父 11（supabase）下面：supabase 12 是同源回复、supabase 13 是墓碑、edge 1755300000000001 是
  // 跨源回复（新回复挂在旧评论父级下，客户端会按 parentId 展示它）。父 1755300000000002（edge）
  // 下面：edge 1755300000000003 是同源回复、supabase 14 是跨源回复。另有一条别的 kind 的回复，
  // 客户端这条线程里看不到，计数也不该把它算进来。
  const likeRows = () => [
    row("supabase", "11", "2026-12-14T12:00:00.000005Z"),
    row("supabase", "12", "2026-12-14T12:00:00.000004Z", { parent_source_id: "11" }),
    row("supabase", "13", "2026-12-14T12:00:00.000003Z", { parent_source_id: "11", deleted_at: "2026-12-14T12:30:00.000000Z" }),
    row("edge", "1755300000000001", "2026-12-14T12:00:00.000002Z", { parent_source_id: "11" }),
    row("edge", "1755300000000002", "2026-12-14T12:00:00.000001Z"),
    row("edge", "1755300000000003", "2026-12-14T12:00:00.000000Z", { parent_source_id: "1755300000000002" }),
    row("supabase", "14", "2026-12-14T11:59:59.000000Z", { parent_source_id: "1755300000000002" }),
    row("edge", "1755300000000004", "2026-12-14T12:00:00.000006Z", { kind: "app", parent_source_id: "11" }),
    row("edge", "1755300000000005", "2026-12-14T12:00:00.000007Z", { target: "43", parent_source_id: "11" }),
  ];

  it("counts replies across sources within the thread and skips tombstones", async () => {
    const db = new FakeViewD1(likeRows());
    const { status, body } = await read(db);
    expect(status).toBe(200);
    const byId = new Map(body.items.map((item) => [item.id, item]));
    expect(byId.get("11").replies).toBe(2);
    expect(byId.get("12").replies).toBe(0);
    expect(byId.get("1755300000000001").replies).toBe(0);
    expect(byId.get("1755300000000002").replies).toBe(2);
    expect(byId.get("1755300000000003").replies).toBe(0);
    expect(byId.get("14").replies).toBe(0);
    expect(body.items.every((item) => item.authorId === "")).toBe(true);
    const pageSql = db.calls.find((call) => call.sql.includes("AS replies") && call.sql.includes("ORDER BY"))?.sql;
    expect(pageSql).toContain("r.deleted_at IS NULL");
    expect(pageSql).not.toContain("r.source_system = comments_visible.source_system");
  });

  it("reports liked only for the viewer named by the request token", async () => {
    const tokens = {
      [await hmacFingerprint(SECRET, "token", ID_TOKEN)]: { userId: ME, displayName: MY_NAME },
      [await hmacFingerprint(SECRET, "token", OTHER_TOKEN)]: { userId: OTHER, displayName: "bob" },
    };
    const db = new FakeViewD1(likeRows().slice(0, 2), readyMetadata(), {
      likes: [{ comment_id: "11", voter: ME }],
      tokens,
    });
    const env = { IDENTITY_HMAC_SECRET: SECRET };

    const mine = await read(db, "", { Authorization: `Bearer ${ID_TOKEN}` }, env);
    expect(mine.status).toBe(200);
    expect(mine.body.items[0]).toMatchObject({ id: "11", likes: 1, replies: 1, liked: true });
    expect(mine.body.items[1]).toMatchObject({ id: "12", likes: 0, liked: false });

    const anon = await read(db);
    expect(anon.body.items.map((item) => item.liked)).toEqual([false, false]);

    const unknown = await read(db, "", { "X-Canta-Token": "unknown-token-0123456789" }, env);
    expect(unknown.body.items.map((item) => item.liked)).toEqual([false, false]);
  });

  it("keeps the read working with neutral replies/liked when the extra columns cannot be read", async () => {
    const db = new FakeViewD1(likeRows().slice(0, 2), readyMetadata(), {
      likes: [{ comment_id: "11", voter: ME }],
      failExtras: true,
    });
    const { status, body } = await read(db);
    expect(status).toBe(200);
    expect(body.items.map((item) => item.id)).toEqual(["11", "12"]);
    expect(body.items[0].likes).toBe(1);
    expect(body.items.map((item) => [item.replies, item.liked])).toEqual([[0, false], [0, false]]);
  });
});
