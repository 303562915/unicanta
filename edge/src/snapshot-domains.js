// 公开快照的域规格 + 语句生成：Worker 侧的 `snapshot-refresh.js` 与 Node 侧的
// `edge/scripts/refresh-snapshots.mjs` 共用这一份，不许复制第二份。
//
// 为什么单独成文件：CI 里的定时脚本要跟 Worker 里的 cron 写同一批表。域定义（源 SQL、列清单、
// 行映射、metadata 键）一旦分叉，两边就会悄悄写出形状不同的投影，而消费端只按 `row_count` 判断
// "这份快照可信"，看不出来。
//
// 这里只用 ESM 与 Web 标准 API（TextEncoder），不 import `node:` 内置模块、不读 `process.env`，
// 所以 Worker 打包能过、Node 直接跑也无依赖。

// 实测（见脚本头注释）：`select ?` 100 个参数通过、101 个报 too many SQL variables；
// 带 params 的多语句请求被直接拒绝，所以一条请求 = 一条语句。
export const MAX_BOUND_PARAMS = 100;
export const MAX_ROWS_PER_STATEMENT = 50;
export const MAX_STATEMENT_BYTES = 100_000;

// 源时间戳在 SQL 里格式化，两边才能逐字节比较，并且保持快照已有的线上格式（微秒 + `Z`）。
export function utc(expr) {
  return `to_char(${expr} at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')`;
}

// ---------------------------------------------------------------------------------------------
// 取值整形
// ---------------------------------------------------------------------------------------------

function int(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) throw new Error(`expected a number, got ${JSON.stringify(value)}`);
  return Math.trunc(n);
}

function text(value) {
  return value === null || value === undefined ? "" : String(value);
}

function optText(value) {
  return value === null || value === undefined ? null : String(value);
}

function bit(value) {
  return value ? 1 : 0;
}

function num(value) {
  if (value === null || value === undefined) return null;
  const n = Number(value);
  if (!Number.isFinite(n)) throw new Error(`expected a number, got ${JSON.stringify(value)}`);
  return n;
}

/** 128 位补零分页键（上游有数字 id 的行）。 */
function idOrder(value) {
  const id = String(value);
  if (!/^[1-9][0-9]*$/.test(id)) throw new Error(`not a positive integer id: ${JSON.stringify(value)}`);
  return id.padStart(128, "0");
}

// ---------------------------------------------------------------------------------------------
// SHA-256（纯 JS）
// ---------------------------------------------------------------------------------------------
//
// 无上游 id 的汇总行（包投票、级别修正、票型统计）用行身份的 sha256 当分页键。这里必须自己实现：
// `node:crypto` 在 Worker 里不存在，而 `crypto.subtle.digest` 是异步的，会把同步的 `map` 变成
// await 链。算法是标准 SHA-256，输入 UTF-8 编码后的字节，输出与 `createHash("sha256")` 一致
// （Node 侧历史上写进 D1 的键因此不用重算，见 `session-tasks/edge-snapshot-refresh-cron.md`）。

const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

const SHA256_H0 = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
const UTF8 = new TextEncoder();

function rotr(value, bits) {
  return ((value >>> bits) | (value << (32 - bits))) >>> 0;
}

/** 128 位十六进制散列的十进制、补零到 128 位的字符串。 */
export function hashOrder(seed) {
  const bytes = UTF8.encode(seed);
  const paddedLength = Math.ceil((bytes.length + 9) / 64) * 64;
  const padded = new Uint8Array(paddedLength);
  padded.set(bytes);
  padded[bytes.length] = 0x80;
  const bits = bytes.length * 8;
  const view = new DataView(padded.buffer);
  view.setUint32(paddedLength - 8, Math.floor(bits / 0x100000000));
  view.setUint32(paddedLength - 4, bits >>> 0);

  const h = Uint32Array.from(SHA256_H0);
  const w = new Uint32Array(64);
  for (let offset = 0; offset < paddedLength; offset += 64) {
    for (let i = 0; i < 16; i += 1) w[i] = view.getUint32(offset + i * 4);
    for (let i = 16; i < 64; i += 1) {
      const x = w[i - 15];
      const y = w[i - 2];
      const s0 = (rotr(x, 7) ^ rotr(x, 18) ^ (x >>> 3)) >>> 0;
      const s1 = (rotr(y, 17) ^ rotr(y, 19) ^ (y >>> 10)) >>> 0;
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }
    let a = h[0];
    let b = h[1];
    let c = h[2];
    let d = h[3];
    let e = h[4];
    let f = h[5];
    let g = h[6];
    let hh = h[7];
    for (let i = 0; i < 64; i += 1) {
      const s1 = (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) >>> 0;
      const ch = ((e & f) ^ (~e & g)) >>> 0;
      const t1 = (hh + s1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const s0 = (rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) >>> 0;
      const maj = ((a & b) ^ (a & c) ^ (b & c)) >>> 0;
      const t2 = (s0 + maj) >>> 0;
      hh = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h[0] = (h[0] + a) >>> 0;
    h[1] = (h[1] + b) >>> 0;
    h[2] = (h[2] + c) >>> 0;
    h[3] = (h[3] + d) >>> 0;
    h[4] = (h[4] + e) >>> 0;
    h[5] = (h[5] + f) >>> 0;
    h[6] = (h[6] + g) >>> 0;
    h[7] = (h[7] + hh) >>> 0;
  }

  let digest = "";
  for (let i = 0; i < 8; i += 1) digest += h[i].toString(16).padStart(8, "0");
  return BigInt(`0x${digest}`).toString().padStart(128, "0");
}

// ---------------------------------------------------------------------------------------------
// 域
// ---------------------------------------------------------------------------------------------
//
// 每个投影一条。`columns` 是 D1 的列清单，按迁移里声明的顺序手写；`map` 把一条源行变回这些列。
// 生成号排除在变更比较之外（每轮都变，比较它等于每轮重写所有行、计数器变噪音）；真变了的行在
// update 里一并打上新生成号。

export const DOMAINS = [
  {
    domain: "plans",
    table: "plans_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "title", "note", "brand", "model", "codename", "rom", "rom_version",
      "rom_build", "sdk", "market_name", "packages_json", "owner", "owner_name", "created_at",
      "rebooted_at", "is_test", "votes", "comments", "snapshot_generation",
    ],
    // `plans_all` 是 App 自己读的那个 security-definer 投影：`owner_name` 与票/评论计数从这里来，
    // 也让 `canta_users`（身份表）完全不进这条 SQL。它不带 `codename`，于是唯一的公开内容列按 id
    // 从 `public.plans` 补回来。上限与 `plans_all` 函数的 2000 对齐，达到上限即硬错误，不会悄悄截断。
    sourceLimit: 2000,
    sourceSql: `
      select f.id, f.title, f.note, f.brand, f.model, p.codename, f.rom, f.rom_version,
             coalesce(f.rom_build, '') as rom_build, f.sdk,
             coalesce(f.market_name, '') as market_name, f.packages,
             coalesce(f.owner, '') as owner, coalesce(f.owner_name, '') as owner_name,
             f.is_test, f.votes, f.comments,
             ${utc("f.created_at")} as created_at,
             coalesce(${utc("f.rebooted_at")}, '') as rebooted_at
        from public.plans_all(2000) f
        join public.plans p on p.id = f.id
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      title: text(r.title),
      note: text(r.note),
      brand: text(r.brand),
      model: text(r.model),
      codename: text(r.codename),
      rom: text(r.rom),
      rom_version: int(r.rom_version),
      rom_build: text(r.rom_build),
      sdk: int(r.sdk),
      market_name: text(r.market_name),
      packages_json: JSON.stringify(Array.isArray(r.packages) ? r.packages : []),
      owner: text(r.owner),
      owner_name: text(r.owner_name),
      created_at: text(r.created_at),
      rebooted_at: text(r.rebooted_at),
      is_test: bit(r.is_test),
      votes: int(r.votes),
      comments: int(r.comments),
    }),
  },
  {
    domain: "recommendations",
    table: "recommendations_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "category", "summary", "license", "author",
      "author_id", "icon", "applied", "created_at", "updated_at", "agrees", "disagrees",
      "snapshot_generation",
    ],
    // 票只计数、不列出：`recommend_suggestion_votes.voter` 留在 Supabase。
    sourceSql: `
      select s.id, s.name, s.url, s.category, s.summary, s.license, s.author, s.author_id, s.icon,
             s.applied,
             ${utc("s.created_at")} as created_at,
             ${utc("s.updated_at")} as updated_at,
             (select count(*) from public.recommend_suggestion_votes v
               where v.suggestion_id = s.id and v.agree) as agrees,
             (select count(*) from public.recommend_suggestion_votes v
               where v.suggestion_id = s.id and not v.agree) as disagrees
        from public.recommend_suggestions s
       order by s.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      category: text(r.category),
      summary: text(r.summary),
      license: text(r.license),
      author: text(r.author),
      author_id: text(r.author_id),
      icon: text(r.icon),
      applied: bit(r.applied),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
    }),
  },
  {
    domain: "airport_entries",
    table: "airport_entries_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "summary", "kind", "author", "author_id",
      "created_at", "approved", "agrees", "disagrees", "stars", "rating_count", "detail_json",
      "snapshot_generation", "has_subscription",
    ],
    // `has_subscription` 就是 `(btrim(subscribe_url) <> '')` —— 与列表 RPC 返回的同一个表达式，
    // 也是详情页「获取订阅」区块唯一的开关。订阅地址本身永不进投影。
    sourceSql: `
      select e.id, e.name, e.url, e.summary, e.kind, e.author, e.author_id,
             ${utc("e.created_at")} as created_at,
             e.approved,
             (select count(*) from public.airport_votes v
               where v.entry_id = e.id and v.agree) as agrees,
             (select count(*) from public.airport_votes v
               where v.entry_id = e.id and not v.agree) as disagrees,
             coalesce((select round(avg(rr.stars)::numeric, 2)
                         from public.airport_ratings rr where rr.entry_id = e.id), 0)::float8 as stars,
             (select count(*) from public.airport_ratings rr where rr.entry_id = e.id) as rating_count,
             json_build_object(
               'price', e.detail_price, 'traffic', e.detail_traffic, 'speed', e.detail_speed,
               'devices', e.detail_devices, 'protocols', e.detail_protocols, 'note', e.detail_note
             )::text as detail_json,
             (btrim(e.subscribe_url) <> '')::int as has_subscription
        from public.airport_entries e
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      summary: text(r.summary),
      kind: text(r.kind),
      author: text(r.author),
      author_id: text(r.author_id),
      created_at: text(r.created_at),
      approved: bit(r.approved),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      stars: num(r.stars) ?? 0,
      rating_count: int(r.rating_count),
      detail_json: text(r.detail_json),
      has_subscription: bit(r.has_subscription),
    }),
  },
  {
    domain: "crowd_airports",
    table: "crowd_airports_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "summary", "share", "author", "author_id",
      "target", "status", "created_at", "updated_at", "period", "total_price", "details",
      "group_id", "joined", "snapshot_generation",
    ],
    // `joined` 是认筹笔数；认筹人（一行一个身份）留在 Supabase。
    sourceSql: `
      select e.id, e.name, e.url, e.summary, e.share, e.author, e.author_id, e.target, e.status,
             ${utc("e.created_at")} as created_at,
             ${utc("e.updated_at")} as updated_at,
             e.period, e.total_price::float8 as total_price, e.details, e.group_id::text as group_id,
             (select count(*) from public.crowd_airport_pledges pp where pp.crowd_id = e.id) as joined
        from public.crowd_airports e
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      summary: text(r.summary),
      share: text(r.share),
      author: text(r.author),
      author_id: text(r.author_id),
      target: int(r.target),
      status: text(r.status),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      period: text(r.period),
      total_price: num(r.total_price),
      details: text(r.details),
      group_id: optText(r.group_id),
      joined: int(r.joined),
    }),
  },
  {
    domain: "package_votes",
    table: "package_votes_snapshot",
    key: ["pkg"],
    columns: [
      "pkg", "source_id_order", "yes_votes", "no_votes", "unknown_votes", "total_votes",
      "snapshot_generation",
    ],
    // 只要聚合：每包三个计数加总和。`can_remove` 上游是三态（true / false / null = 不知道），
    // 而「不知道」不进 yes/no 比例，所以它单独占一列。没有投票人、没有设备、没有单票时间。
    sourceSql: `
      select pkg,
             count(*) filter (where can_remove) as yes_votes,
             count(*) filter (where not can_remove) as no_votes,
             count(*) filter (where can_remove is null) as unknown_votes,
             count(*) as total_votes
        from public.package_votes
       group by pkg
       order by pkg`,
    map: (r) => ({
      pkg: text(r.pkg),
      source_id_order: hashOrder(`package_votes\u0000${text(r.pkg)}`),
      yes_votes: int(r.yes_votes),
      no_votes: int(r.no_votes),
      unknown_votes: int(r.unknown_votes),
      total_votes: int(r.total_votes),
    }),
  },
  {
    domain: "description_fixes",
    table: "description_fixes_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "body", "note", "author", "author_id", "applied",
      "agrees", "disagrees", "created_at", "updated_at", "snapshot_generation",
    ],
    sourceSql: `
      select f.id, f.pkg, f.body, f.note, f.author, f.author_id, f.applied,
             (select count(*) from public.description_fix_votes v
               where v.fix_id = f.id and v.agree) as agrees,
             (select count(*) from public.description_fix_votes v
               where v.fix_id = f.id and not v.agree) as disagrees,
             ${utc("f.created_at")} as created_at,
             ${utc("f.updated_at")} as updated_at
        from public.description_fixes f
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: hashOrder(`description_fixes\u0000${text(r.id)}`),
      pkg: text(r.pkg),
      body: text(r.body),
      note: text(r.note),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
    }),
  },
  {
    domain: "level_fixes",
    table: "level_fixes_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "removal", "impact", "system_app", "notes_json", "author",
      "author_id", "applied", "applied_at", "superseded_at", "created_at", "updated_at",
      "agrees", "disagrees", "snapshot_generation",
    ],
    // `system_app` 保持三态：null 是「没人判断过」，不等于 false。
    sourceSql: `
      select f.id, f.pkg, f.removal, coalesce(f.impact, '') as impact, f.system_app,
             f.notes::text as notes_json, f.author, f.author_id, f.applied,
             ${utc("f.applied_at")} as applied_at,
             ${utc("f.superseded_at")} as superseded_at,
             ${utc("f.created_at")} as created_at,
             ${utc("f.updated_at")} as updated_at,
             (select count(*) from public.level_fix_votes v
               where v.fix_id = f.id and v.agree) as agrees,
             (select count(*) from public.level_fix_votes v
               where v.fix_id = f.id and not v.agree) as disagrees
        from public.level_fixes f
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: hashOrder(`level_fixes\u0000${text(r.id)}`),
      pkg: text(r.pkg),
      removal: text(r.removal),
      impact: text(r.impact),
      system_app: r.system_app === null || r.system_app === undefined ? null : bit(r.system_app),
      notes_json: text(r.notes_json),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      applied_at: optText(r.applied_at),
      superseded_at: optText(r.superseded_at),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
    }),
  },
  {
    domain: "level_fix_ballots",
    table: "level_fix_ballots_snapshot",
    key: ["pkg", "dimension", "choice"],
    columns: ["pkg", "dimension", "choice", "votes", "source_id_order", "snapshot_generation"],
    // 只统计：`(pkg, dimension, choice) → count`。上游还有 `voter`、`voter_name`、`note` 与
    // 逐票时间戳，这里一个都不选。
    sourceSql: `
      select pkg, dimension, choice, count(*) as votes
        from public.level_fix_ballots
       group by pkg, dimension, choice
       order by pkg, dimension, choice`,
    map: (r) => ({
      pkg: text(r.pkg),
      dimension: text(r.dimension),
      choice: text(r.choice),
      votes: int(r.votes),
      source_id_order: hashOrder(
        `level_fix_ballots\u0000${text(r.pkg)}\u0000${text(r.dimension)}\u0000${text(r.choice)}`,
      ),
    }),
  },
  {
    domain: "comment_likes",
    table: "comment_likes_snapshot",
    key: ["comment_id", "voter"],
    columns: ["comment_id", "voter", "created_at", "source_id_order", "snapshot_generation"],
    sourceLimit: 50_000,
    // The identity number is public at this same community interface (reply.actor); this projection
    // enables fresh inbox reads from CF D1 while omitting display names and all credentials.
    sourceSql: `
      select l.comment_id::text as comment_id, l.voter::text as voter,
             ${utc("l.created_at")} as created_at
        from public.comment_likes l
       order by l.comment_id, l.voter`,
    map: (r) => ({
      comment_id: text(r.comment_id),
      voter: text(r.voter),
      created_at: text(r.created_at),
      source_id_order: hashOrder(`comment_likes\u0000${text(r.comment_id)}\u0000${text(r.voter)}`),
    }),
  },
  {
    domain: "plan_votes",
    table: "plan_votes_snapshot",
    key: ["plan_id", "voter"],
    columns: ["plan_id", "voter", "created_at", "source_id_order", "snapshot_generation"],
    sourceLimit: 50_000,
    // Votes written by older clients land in Supabase; this baseline lets the CF-only inbox see
    // them. Local plan_votes rows override the same voter key, and inactive local rows suppress it.
    sourceSql: `
      select v.plan_id::text as plan_id, v.voter::text as voter,
             ${utc("v.created_at")} as created_at
        from public.plan_votes v
       order by v.plan_id, v.voter`,
    map: (r) => ({
      plan_id: text(r.plan_id),
      voter: text(r.voter),
      created_at: text(r.created_at),
      source_id_order: hashOrder(`plan_votes\u0000${text(r.plan_id)}\u0000${text(r.voter)}`),
    }),
  },
  {
    domain: "follows",
    table: "follows_snapshot",
    key: ["follower", "followee"],
    columns: ["follower", "followee", "created_at", "source_id_order", "snapshot_generation"],
    sourceLimit: 50_000,
    // Follows written by older clients land in Supabase; CF-only follower reads union this
    // snapshot with the local identity_follow table and its unfollow tombstones.
    sourceSql: `
      select f.follower::text as follower, f.followee::text as followee,
             ${utc("f.created_at")} as created_at
        from public.follows f
       order by f.follower, f.followee`,
    map: (r) => ({
      follower: text(r.follower),
      followee: text(r.followee),
      created_at: text(r.created_at),
      source_id_order: hashOrder(`follows\u0000${text(r.follower)}\u0000${text(r.followee)}`),
    }),
  },
  {
    domain: "posts",
    table: "posts_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "title", "body", "author", "author_id", "pinned", "locked",
      "category", "tags_json", "created_at", "updated_at", "comments", "likes",
      "snapshot_generation",
    ],
    // `post_likes` / `post_comments` 只贡献两个计数：点赞的 `actor` 与回帖的设备列都不选，
    // 回帖正文另有自己的域。
    sourceSql: `
      select p.id, p.title, p.body, coalesce(p.author, '') as author,
             coalesce(p.author_id, '') as author_id, p.pinned, p.locked,
             coalesce(p.category, '') as category, to_jsonb(p.tags)::text as tags_json,
             ${utc("p.created_at")} as created_at,
             ${utc("p.updated_at")} as updated_at,
             (select count(*) from public.post_comments c where c.post_id = p.id) as comments,
             (select count(*) from public.post_likes l where l.post_id = p.id) as likes
        from public.community_posts p
       order by p.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      title: text(r.title),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      pinned: bit(r.pinned),
      locked: bit(r.locked),
      category: text(r.category),
      tags_json: text(r.tags_json),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      comments: int(r.comments),
      likes: int(r.likes),
    }),
  },
  {
    domain: "post_comments",
    table: "post_comments_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "post_id", "body", "author", "author_id", "reply_to_id",
      "reply_to_author", "created_at", "snapshot_generation",
    ],
    // `reply_to_id` 保持可空：顶层回帖回答的是帖子本身，不是另一条回帖。
    sourceSql: `
      select c.id, c.post_id, c.body, coalesce(c.author, '') as author,
             coalesce(c.author_id, '') as author_id, c.reply_to_id,
             coalesce(c.reply_to_author, '') as reply_to_author,
             ${utc("c.created_at")} as created_at
        from public.post_comments c
       order by c.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      post_id: text(r.post_id),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      reply_to_id: optText(r.reply_to_id),
      reply_to_author: text(r.reply_to_author),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "post_boosts",
    table: "post_boosts_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "post_id", "body", "author", "author_id", "created_at",
      "snapshot_generation",
    ],
    // 一条 (帖子, 身份) 一行公开短句 —— `post_boosts_for(post_id)` 就是对所有人给这几列，
    // 这里没有任何能指向设备或 token 的东西。
    sourceSql: `
      select b.id, b.post_id, b.body, coalesce(b.author, '') as author,
             coalesce(b.author_id, '') as author_id,
             ${utc("b.created_at")} as created_at
        from public.post_boosts b
       order by b.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      post_id: text(r.post_id),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "sponsor_entries",
    table: "sponsor_entries_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "owner", "name", "amount_yuan", "amount_exact", "token_count",
      "kind", "anonymous", "created_at", "snapshot_generation",
    ],
    // 对齐 `public.sponsor_wall()` 的公开行：金额一对（floor + 精确值）、token 数、以及赞助墙
    // 上画出来的那个名字 —— 匿名条目在这里是空串，没填名字的回退到公开显示名，再退到 `#<owner>`。
    // `private.social_name` 只读显示名（和 `plans.owner_name` 公开的是同一个），不碰 token、
    // 设备键或任何凭据列。隐藏行排除：撤回的赞助必须从投影里消失，而不是留着看不见。
    sourceSql: `
      select e.id, coalesce(e.owner, '') as owner,
             case
               when e.anonymous then ''
               when btrim(e.name) <> '' then btrim(e.name)
               when btrim(e.owner) <> '' then
                 coalesce(nullif(private.social_name(e.owner), ''), '#' || btrim(e.owner))
               else ''
             end as name,
             floor(e.amount_yuan)::bigint as amount_yuan,
             e.amount_yuan::float8 as amount_exact,
             e.token_count, e.kind, e.anonymous,
             ${utc("e.created_at")} as created_at
        from public.sponsor_entries e
       where not e.hidden
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      owner: text(r.owner),
      name: text(r.name),
      amount_yuan: int(r.amount_yuan),
      amount_exact: num(r.amount_exact) ?? 0,
      token_count: int(r.token_count),
      kind: text(r.kind),
      anonymous: bit(r.anonymous),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "package_additions",
    table: "package_additions_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "name", "removal", "notes", "author", "author_id",
      "applied", "published", "applied_at", "published_at", "agrees", "disagrees", "created_at",
      "updated_at", "snapshot_generation",
    ],
    // 只统计：`package_addition_votes.voter` 留在 Supabase。`device` 故意不在里面 —— 那是提交人
    // 自己敲的自由文本，自由文本可能带个人信息。
    sourceSql: `
      select a.id, a.pkg, a.name, a.removal, a.notes,
             coalesce(a.author, '') as author, coalesce(a.author_id, '') as author_id,
             a.applied, a.published,
             ${utc("a.applied_at")} as applied_at,
             ${utc("a.published_at")} as published_at,
             (select count(*) from public.package_addition_votes v
               where v.addition_id = a.id and v.agree) as agrees,
             (select count(*) from public.package_addition_votes v
               where v.addition_id = a.id and not v.agree) as disagrees,
             ${utc("a.created_at")} as created_at,
             ${utc("a.updated_at")} as updated_at
        from public.package_additions a
       order by a.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      pkg: text(r.pkg),
      name: text(r.name),
      removal: text(r.removal),
      notes: text(r.notes),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      published: bit(r.published),
      applied_at: optText(r.applied_at),
      published_at: optText(r.published_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
    }),
  },
  {
    // 全局包分数：口径与 Supabase `public.package_scores()` 一致（见
    // backups/db-local-only/functions-before-cache/package_scores.sql）——
    //   * uninstalls / survived / reinstalled / restored 按 kind 计数，small_batch_uninstalls 只算
    //     `batch_bucket <> '11+'` 的 uninstalled；
    //   * small_batch = small_batch_uninstalls * 2 >= uninstalls；
    //   * verdict 用 verdict_of() 的同一套阈值（u < 5 → INSUFFICIENT；rescue >= 15% 或
    //     back >= 30% → BOOTLOOP；back >= 10% → BREAKS；survived >= 50% 且 back <= 2% → SAFE；
    //     其余 UNCLEAR）；
    //   * main_rom 按「该 ROM 的 uninstalls 最多」取，平票时 rom 字典序小的赢；
    //   * updated_at = max(received_at)。
    //
    // 新遥测已只写 D1 `telemetry_events`，所以这个域的源不再是 Supabase，而是 D1 本地聚合
    // （`source: "d1"` + `localSql`；两个 runner 都直接对 D1 执行这条 SQL）。
    // 迁移期间 D1 的历史可能不完整，因此 SQL 最后与现有 `package_scores_snapshot` 做保留式合并：
    //   - 聚合里没有的基线包：原样保留，不删；
    //   - 聚合里 uninstalls 比基线小、或 updated_at 比基线旧的包：判定为历史不足，保留基线行；
    //   - 聚合 verdict 比基线 verdict 更“安全”（BOOTLOOP > BREAKS > UNCLEAR > 其他）时也保留基线，
    //     避免新口径/新窗口为了追新把历史风险降级；
    //   - 其余（新包，或聚合证据不比基线弱且风险不降级）：用聚合结果覆盖。
    // 基线的真实来源是 Supabase 2026-11-26 的 package_scores 缓存（旧口径的历史统计，D1 遥测从
    // 2026-12-06 才开始），二者不是同一时间窗，所以“聚合更小”时保留基线是必须的，不是 bug。
    // 这样 D1 事件为空时源行集 = 现有基线行集（整域 no-op），不会把已有评分清空，也不会让整轮
    // 刷新因「源 0 行」失败。
    domain: "package_scores",
    table: "package_scores_snapshot",
    key: ["pkg"],
    columns: [
      "pkg", "source_id_order", "uninstalls", "small_batch", "verdict", "updated_at",
      "main_rom", "snapshot_generation",
    ],
    source: "d1",
    localSql: `
      with agg as (
        select pkg,
               sum(case when kind = 'uninstalled' then 1 else 0 end) as uninstalls,
               sum(case when kind = 'survived_reboot' then 1 else 0 end) as survived,
               sum(case when kind = 'reinstalled' then 1 else 0 end) as reinstalled,
               sum(case when kind = 'restored' then 1 else 0 end) as restored,
               sum(case when kind = 'uninstalled' and batch_bucket <> '11+' then 1 else 0 end)
                 as small_batch_uninstalls,
               max(received_at) as updated_at
          from telemetry_events
         group by pkg
      ),
      rom_agg as (
        select pkg, rom,
               sum(case when kind = 'uninstalled' then 1 else 0 end) as rom_uninstalls
          from telemetry_events
         group by pkg, rom
      ),
      rom_rank as (
        select pkg, rom,
               row_number() over (partition by pkg order by rom_uninstalls desc, rom asc) as rn
          from rom_agg
      ),
      scored as (
        select a.pkg,
               a.uninstalls,
               case when a.small_batch_uninstalls * 2 >= a.uninstalls then 1 else 0 end as small_batch,
               case
                 when a.uninstalls < 5 then 'INSUFFICIENT'
                 when a.restored * 100 / a.uninstalls >= 15 then 'BOOTLOOP'
                 when (a.reinstalled + a.restored) * 100 / a.uninstalls >= 30 then 'BOOTLOOP'
                 when (a.reinstalled + a.restored) * 100 / a.uninstalls >= 10 then 'BREAKS'
                 when a.survived * 100 / a.uninstalls >= 50
                  and (a.reinstalled + a.restored) * 100 / a.uninstalls <= 2 then 'SAFE'
                 else 'UNCLEAR'
               end as verdict,
               a.updated_at,
               r.rom as main_rom
          from agg a
          left join rom_rank r on r.pkg = a.pkg and r.rn = 1
      ),
      ranked as (
        select s.*,
               case upper(s.verdict)
                 when 'BOOTLOOP' then 4
                 when 'BREAKS' then 3
                 when 'UNCLEAR' then 2
                 else 1
               end as risk_rank
          from scored s
      )
      select s.pkg, s.uninstalls, s.small_batch, s.verdict, s.updated_at, s.main_rom
        from ranked s
       where not exists (
         select 1
           from package_scores_snapshot b
          where b.pkg = s.pkg
            and (
              s.uninstalls < b.uninstalls
              or s.updated_at < b.updated_at
              -- 证据更多也不能把基线里更严重的风险直接降级（旧缓存与新口径可能不同）。
              or s.risk_rank < case upper(b.verdict)
                when 'BOOTLOOP' then 4
                when 'BREAKS' then 3
                when 'UNCLEAR' then 2
                else 1
              end
            )
       )
      union all
      select b.pkg, b.uninstalls, b.small_batch, b.verdict, b.updated_at, b.main_rom
        from package_scores_snapshot b
       where not exists (select 1 from ranked s where s.pkg = b.pkg)
          or exists (
            select 1
              from ranked s
             where s.pkg = b.pkg
               and (
                 s.uninstalls < b.uninstalls
                 or s.updated_at < b.updated_at
                 or s.risk_rank < case upper(b.verdict)
                   when 'BOOTLOOP' then 4
                   when 'BREAKS' then 3
                   when 'UNCLEAR' then 2
                   else 1
                 end
               )
          )
      order by pkg`,
    map: (r) => ({
      pkg: text(r.pkg),
      source_id_order: hashOrder(`package_scores\u0000${text(r.pkg)}`),
      uninstalls: int(r.uninstalls),
      small_batch: bit(r.small_batch),
      verdict: text(r.verdict),
      updated_at: text(r.updated_at),
      main_rom: optText(r.main_rom),
    }),
  },
  {
    // 旧 package_scores_for / site/db/package_scores.json 的按 ROM 维度：
    //   * 精确组 (rom, rom_version) 直接从 telemetry_events 聚合；
    //   * 家族组 (rom, -1) 由同 rom 的精确版本再汇总（-1 是旧客户端的“整个家族”约定）；
    //   * 与全局 package_scores 使用同一套 uninstalls / small_batch / verdict / updated_at 公式，
    //     所以全局 uninstalls 等于全部精确版本组之和，家族组等于该 rom 下精确版本之和；
    //   * 和全局域一样做基线保留合并：空事件或证据弱 / 风险降级时不覆盖已有行。
    // 输出仍由 d1-backup-export.py 组装成旧分组形状：[{rom, rom_version, scores:[...]}]。
    domain: "package_scores_rom",
    table: "package_scores_rom_snapshot",
    key: ["rom", "rom_version", "pkg"],
    columns: [
      "rom", "rom_version", "pkg", "source_id_order", "uninstalls", "small_batch", "verdict",
      "updated_at", "snapshot_generation",
    ],
    source: "d1",
    localSql: `
      with base as (
        select lower(rom) as rom,
               rom_version,
               pkg,
               sum(case when kind = 'uninstalled' then 1 else 0 end) as uninstalls,
               sum(case when kind = 'survived_reboot' then 1 else 0 end) as survived,
               sum(case when kind = 'reinstalled' then 1 else 0 end) as reinstalled,
               sum(case when kind = 'restored' then 1 else 0 end) as restored,
               sum(case when kind = 'uninstalled' and batch_bucket <> '11+' then 1 else 0 end)
                 as small_batch_uninstalls,
               max(received_at) as updated_at
          from telemetry_events
         group by lower(rom), rom_version, pkg
      ),
      scoped as (
        select pkg, rom, rom_version, uninstalls, survived, reinstalled, restored,
               small_batch_uninstalls, updated_at
          from base
        union all
        select pkg, rom, -1 as rom_version,
               sum(uninstalls) as uninstalls,
               sum(survived) as survived,
               sum(reinstalled) as reinstalled,
               sum(restored) as restored,
               sum(small_batch_uninstalls) as small_batch_uninstalls,
               max(updated_at) as updated_at
          from base
         where rom_version >= 0
         group by pkg, rom
      ),
      scored as (
        select pkg, rom, rom_version, uninstalls,
               case when small_batch_uninstalls * 2 >= uninstalls then 1 else 0 end as small_batch,
               case
                 when uninstalls < 5 then 'INSUFFICIENT'
                 when restored * 100 / uninstalls >= 15 then 'BOOTLOOP'
                 when (reinstalled + restored) * 100 / uninstalls >= 30 then 'BOOTLOOP'
                 when (reinstalled + restored) * 100 / uninstalls >= 10 then 'BREAKS'
                 when survived * 100 / uninstalls >= 50
                  and (reinstalled + restored) * 100 / uninstalls <= 2 then 'SAFE'
                 else 'UNCLEAR'
               end as verdict,
               updated_at
          from scoped
      ),
      ranked as (
        select s.*,
               case upper(s.verdict)
                 when 'BOOTLOOP' then 4
                 when 'BREAKS' then 3
                 when 'UNCLEAR' then 2
                 else 1
               end as risk_rank
          from scored s
      )
      select s.rom, s.rom_version, s.pkg, s.uninstalls, s.small_batch, s.verdict, s.updated_at
        from ranked s
       where not exists (
         select 1
           from package_scores_rom_snapshot b
          where b.rom = s.rom
            and b.rom_version = s.rom_version
            and b.pkg = s.pkg
            and (
              s.uninstalls < b.uninstalls
              or s.updated_at < b.updated_at
              or s.risk_rank < case upper(b.verdict)
                when 'BOOTLOOP' then 4
                when 'BREAKS' then 3
                when 'UNCLEAR' then 2
                else 1
              end
            )
       )
      union all
      select b.rom, b.rom_version, b.pkg, b.uninstalls, b.small_batch, b.verdict, b.updated_at
        from package_scores_rom_snapshot b
       where not exists (
         select 1 from ranked s
          where s.rom = b.rom and s.rom_version = b.rom_version and s.pkg = b.pkg
       )
          or exists (
            select 1 from ranked s
             where s.rom = b.rom
               and s.rom_version = b.rom_version
               and s.pkg = b.pkg
               and (
                 s.uninstalls < b.uninstalls
                 or s.updated_at < b.updated_at
                 or s.risk_rank < case upper(b.verdict)
                   when 'BOOTLOOP' then 4
                   when 'BREAKS' then 3
                   when 'UNCLEAR' then 2
                   else 1
                 end
               )
          )
      order by rom, rom_version, pkg`,
    map: (r) => ({
      rom: text(r.rom),
      rom_version: int(r.rom_version),
      pkg: text(r.pkg),
      source_id_order: hashOrder(
        `package_scores_rom\u0000${text(r.rom)}\u0000${int(r.rom_version)}\u0000${text(r.pkg)}`,
      ),
      uninstalls: int(r.uninstalls),
      small_batch: bit(r.small_batch),
      verdict: text(r.verdict),
      updated_at: text(r.updated_at),
    }),
  },
];

// ---------------------------------------------------------------------------------------------
// 通用刷新守卫（Worker cron 与 Node 定时脚本共用，保证两边语义不分叉）
// ---------------------------------------------------------------------------------------------
//
// * 冻结：SNAPSHOT_REFRESH_FREEZE=1 时整轮刷新直接跳过，不读源、不写 D1、不动 loaded_at；
// * 空源保护：源返回 0 行而 D1 该域仍有行时，整轮失败并保留现有投影（不删/不覆盖）。
//   合法清空必须显式配置 SNAPSHOT_REFRESH_ALLOW_EMPTY=<domain>[,<domain>...] 或 `*`/`all`。

const TRUE_FLAGS = new Set(["1", "true", "yes", "on"]);

export function truthyFlag(value) {
  return TRUE_FLAGS.has(String(value ?? "").trim().toLowerCase());
}

/** 冻结开关：显式 options.freeze 优先，否则读 env.SNAPSHOT_REFRESH_FREEZE。 */
export function isRefreshFrozen(env = {}, options = {}) {
  return typeof options.freeze === "boolean" ? options.freeze : truthyFlag(env.SNAPSHOT_REFRESH_FREEZE);
}

const FALSE_FLAGS = new Set(["0", "false", "no", "off"]);

/**
 * 源降级策略（Worker 与 Node 共用）：
 *
 * - `SNAPSHOT_SOURCE_MODE=local`：所有 Supabase 源域都不请求 Supabase，直接用 D1 现有快照行作为源
 *   （本地冻结；`package_scores*` 的 d1 源逻辑不变）。
 * - `SNAPSHOT_REFRESH_STALE_FALLBACK` 是三态开关：
 *     * 留空 / 未设置（默认）→ `on-failure`：源正常时照旧更新；某域 Supabase 请求失败（HTTP/网络/
 *       超时/额度）时，仅该域冻结到 D1 现有行；
 *     * `1`/`true`/`yes`/`on` → `force`：不请求 Supabase，所有远程域直接用 D1 现有行（等价 local）；
 *     * `0`/`false`/`no`/`off` → `off`：关闭降级，源失败整轮严格失败。
 * - 未知取值按默认 `on-failure` 处理。
 * - `options.sourceMode` / `options.staleFallback` 可覆盖 env（测试/调用方）。
 */
export function resolveRefreshPolicy(env = {}, options = {}) {
  const rawMode = options.sourceMode !== undefined ? options.sourceMode : env.SNAPSHOT_SOURCE_MODE;
  const rawFallback =
    options.staleFallback !== undefined ? options.staleFallback : env.SNAPSHOT_REFRESH_STALE_FALLBACK;
  const mode = String(rawMode ?? "").trim().toLowerCase();
  const fallback = String(rawFallback ?? "").trim().toLowerCase();
  let staleFallback = "on-failure";
  if (FALSE_FLAGS.has(fallback)) staleFallback = "off";
  else if (TRUE_FLAGS.has(fallback)) staleFallback = "force";
  const local = mode === "local" || staleFallback === "force";
  return {
    sourceMode: local ? "local" : "source",
    staleFallback,
    local,
    localReason: mode === "local" ? "source_mode=local" : staleFallback === "force" ? "stale_fallback=force" : null,
  };
}

/**
 * 本地冻结：把 D1 现有快照行当作源，行原样保留（不 upsert、不删行、不重写生成号）。
 * 调用方仍会回读行数并与 sourceCount 核对，然后把 loaded_at / generation 推进。
 */
export function frozenPlan(domain, liveRows) {
  let sourceUpdatedAt = "";
  for (const row of liveRows) {
    const at = row.updated_at || row.created_at || "";
    if (at > sourceUpdatedAt) sourceUpdatedAt = at;
  }
  return {
    domain,
    sourceCount: liveRows.length,
    d1CountBefore: liveRows.length,
    inserts: [],
    updates: [],
    deletions: [],
    unchanged: liveRows.length,
    sourceUpdatedAt,
    frozen: true,
    fallback: true,
    fallbackReason: null,
  };
}

/** 解析允许空源清空的域名单；接受逗号/空白分隔字符串或数组，返回小写 Set（保留 `*` / `all`）。 */
export function parseAllowEmpty(value) {
  const source = value instanceof Set ? [...value] : value;
  const parts = Array.isArray(source) ? source : String(source ?? "").split(/[,\s]+/);
  return new Set(parts.map((part) => String(part).trim().toLowerCase()).filter(Boolean));
}

/**
 * 空源守卫：源 0 行而 D1 非空且该域未被显式放行时返回错误文案，否则返回 null。
 * 放在规划阶段调用，未放行的域会让整轮在写入前失败，现有数据原样保留。
 */
export function emptySourceGuard(domainName, sourceCount, d1Count, allowEmpty) {
  if (sourceCount !== 0 || d1Count <= 0) return null;
  const key = String(domainName).toLowerCase();
  if (allowEmpty && (allowEmpty.has("*") || allowEmpty.has("all") || allowEmpty.has(key))) return null;
  return (
    `源返回 0 行而 D1 有 ${d1Count} 行；空源更像查询坏了，拒绝删掉投影` +
    `（如确为合法清空，配置 SNAPSHOT_REFRESH_ALLOW_EMPTY=${domainName} 或冻结 SNAPSHOT_REFRESH_FREEZE=1）`
  );
}

/** `snapshot_metadata` 的合法 domain 值（0006 的 CHECK 列表），顺序与 DOMAINS 一致。 */
export const METADATA_DOMAINS = DOMAINS.map((d) => d.domain);

/** 变更比较用的列：去掉每轮都变的生成号。 */
export const COMPARE = new Map(DOMAINS.map((d) => [d.domain, d.columns.filter((c) => c !== "snapshot_generation")]));

// ---------------------------------------------------------------------------------------------
// 语句生成
// ---------------------------------------------------------------------------------------------

export function estimateRowBytes(values) {
  let bytes = 0;
  for (const value of Object.values(values)) {
    bytes += value === null ? 4 : UTF8.encode(String(value)).length + 2;
  }
  return bytes;
}

export function buildUpsert(domain, rows, generation) {
  const columns = domain.columns;
  const updateColumns = columns.filter((c) => !domain.key.includes(c));
  const tuples = rows.map(() => `(${columns.map(() => "?").join(", ")})`).join(", ");
  const params = [];
  for (const row of rows) {
    for (const column of columns) params.push(column === "snapshot_generation" ? generation : row[column]);
  }
  const sql =
    `INSERT INTO ${domain.table} (${columns.join(", ")}) VALUES ${tuples} ` +
    `ON CONFLICT(${domain.key.join(", ")}) DO UPDATE SET ` +
    updateColumns.map((c) => `${c} = excluded.${c}`).join(", ");
  return { sql, params };
}

export function buildDelete(domain, rows) {
  const keyColumns = domain.key;
  const predicate =
    keyColumns.length === 1
      ? `${keyColumns[0]} IN (${rows.map(() => "?").join(", ")})`
      : rows.map(() => `(${keyColumns.map((c) => `${c} = ?`).join(" AND ")})`).join(" OR ");
  const params = [];
  for (const row of rows) for (const column of keyColumns) params.push(row[column]);
  return { sql: `DELETE FROM ${domain.table} WHERE ${predicate}`, params };
}

/** 把行按 100 参数上限、50 行规则和 100 KB 切成一条条语句。 */
export function chunkRows(rows, paramsPerRow) {
  const byParams = Math.max(1, Math.min(MAX_ROWS_PER_STATEMENT, Math.floor(MAX_BOUND_PARAMS / paramsPerRow)));
  const batches = [];
  let batch = [];
  let bytes = 0;
  for (const row of rows) {
    const rowBytes = estimateRowBytes(row.values);
    if (batch.length > 0 && (batch.length >= byParams || bytes + rowBytes > MAX_STATEMENT_BYTES)) {
      batches.push(batch);
      batch = [];
      bytes = 0;
    }
    batch.push(row);
    bytes += rowBytes;
  }
  if (batch.length > 0) batches.push(batch);
  return batches;
}

export function keyOf(domain, row) {
  return domain.key.map((c) => String(row[c])).join("\u0000");
}

export function canonical(domain, row) {
  return JSON.stringify(COMPARE.get(domain.domain).map((c) => (row[c] === undefined ? null : row[c])));
}
