// 0058：`plans_visible` 快照分支的 owner_name 跟随 D1 `identity_principal.display_name`。
//
// 真实 SQLite（Node 内置 node:sqlite，与 D1 同引擎）跑全量迁移，核对：
//   * 改名覆盖：principal.display_name 非空时覆盖快照里的旧名字；
//   * 回落：principal 缺失 / display_name 为空时仍用快照 s.owner_name；
//   * 本地分支保持 0050 的现有口径；
//   * 视图列名与列序不变；0050 的票数（基线 + active − baseline_present）与评论数口径不变；
//   * 改完名立刻生效；0058 可重复执行（幂等）。
import { describe, expect, it } from "vitest";
import { DatabaseSync } from "node:sqlite";
import { readFileSync, readdirSync } from "node:fs";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";

const MIGRATIONS = resolve(fileURLToPath(new URL("../migrations", import.meta.url)));
const MIGRATION_0058 = "0058_plans_visible_owner_name.sql";

function statements(sql) {
  return sql
    .split(/\r?\n/)
    .filter((line) => !/^\s*--/.test(line))
    .join("\n")
    .split(";")
    .map((s) => s.trim())
    .filter((s) => s.length > 0);
}

function applyFile(db, name) {
  for (const s of statements(readFileSync(resolve(MIGRATIONS, name), "utf8"))) db.exec(s);
}

function makeDb() {
  const db = new DatabaseSync(":memory:");
  for (const name of readdirSync(MIGRATIONS).filter((n) => n.endsWith(".sql")).sort()) {
    applyFile(db, name);
  }
  // 幂等：0058 再跑一遍。
  applyFile(db, MIGRATION_0058);
  return db;
}

const TS24 = "2026-12-16T00:00:00.000Z";
const TS27 = "2026-12-16T00:00:00.000000Z";

function addPrincipal(db, id, displayName) {
  db.prepare(
    "INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
  ).run(id, displayName, TS24, TS24);
}

function addSnapshotPlan(db, row) {
  db.prepare(
    `INSERT INTO plans_snapshot (
       id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build,
       sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at, is_test,
       votes, comments, snapshot_generation
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    row.id, row.id.padStart(128, "0"), `方案${row.id}`, row.note ?? "", "Xiaomi", "M", "c", "hyperos",
    1, "b", 34, "", '["pkg.a"]', row.owner, row.ownerName, TS27, TS27, 0,
    row.votes ?? 0, row.comments ?? 0, "g1",
  );
}

function addLocalPlan(db, row) {
  db.prepare(
    `INSERT INTO plans (
       id, brand, model, rom, title, note, packages_json, rebooted_at, reporter, owner,
       is_test, created_at, updated_at
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    row.id, "Xiaomi", "M", "hyperos", `本地方案${row.id}`, row.note ?? "", '["pkg.b"]', TS27,
    "", row.owner, 0, TS27, TS27,
  );
}

function addVote(db, planId, voter, active, baselinePresent) {
  db.prepare(
    "INSERT INTO plan_votes (plan_id, voter, created_at, baseline_present, active) VALUES (?, ?, ?, ?, ?)",
  ).run(planId, voter, TS27, baselinePresent, active);
}

function addComment(db, id, target, deleted, kind = "plan") {
  db.prepare(
    "INSERT INTO comments (id, kind, target, author, author_id, body, created_at, deleted_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
  ).run(id, kind, target, "someone", "9001", "body", TS27, deleted ? TS27 : null);
}

function addDeletion(db, kind, id) {
  db.prepare(
    "INSERT INTO content_deletions (kind, id, author_id, created_at) VALUES (?, ?, ?, ?)",
  ).run(kind, id, "9001", TS27);
}

function addEdit(db, kind, id, payload) {
  db.prepare(
    "INSERT INTO content_edits (kind, id, payload_json, author_id, updated_at) VALUES (?, ?, ?, ?, ?)",
  ).run(kind, id, JSON.stringify(payload), "9001", TS27);
}

function ownerName(db, id) {
  return db.prepare("SELECT owner_name FROM plans_visible WHERE id = ?").get(id)?.owner_name;
}

describe("plans_visible.owner_name（0058）", () => {
  function seeded() {
    const db = makeDb();
    addPrincipal(db, "9001", "新名字");
    addPrincipal(db, "9002", "");
    addPrincipal(db, "9004", "本机新名字");
    addSnapshotPlan(db, { id: "900001", owner: "9001", ownerName: "旧名字", votes: 5, comments: 3 });
    addSnapshotPlan(db, { id: "900002", owner: "9002", ownerName: "快照名" });
    addSnapshotPlan(db, { id: "900003", owner: "9999", ownerName: "无主名" });
    addSnapshotPlan(db, { id: "900004", owner: "9001", ownerName: "已删除" });
    addLocalPlan(db, { id: "900101", owner: "9004" });
    addLocalPlan(db, { id: "900102", owner: "9004" });
    addLocalPlan(db, { id: "900103", owner: "9999" });

    // 900001 票：基线有效(0) + 基线取消(-1) + 本机新票(+1)；评论：1 条有效 + 1 条已删 + 1 条别类。
    addVote(db, "900001", "v1", 1, 1);
    addVote(db, "900001", "v2", 0, 1);
    addVote(db, "900001", "v3", 1, 0);
    addComment(db, "700001", "900001", false);
    addComment(db, "700002", "900001", true);
    addComment(db, "700003", "900001", false, "app");
    addEdit(db, "plan", "900001", { note: "改过的说明" });

    // 本地 900101：有效票 1 条 + 已取消 1 条；有效评论 1 条。
    addVote(db, "900101", "v1", 1, 0);
    addVote(db, "900101", "v2", 0, 0);
    addComment(db, "700004", "900101", false);

    addDeletion(db, "plan", "900004");
    addDeletion(db, "plan", "900102");
    return db;
  }

  it("视图列名与列序保持 0050 的形状", () => {
    const db = seeded();
    const cols = db.prepare("SELECT name FROM pragma_table_info('plans_visible') ORDER BY cid").all()
      .map((r) => r.name);
    expect(cols).toEqual([
      "id", "source_id_order", "title", "note", "brand", "model", "codename", "rom",
      "rom_version", "rom_build", "sdk", "market_name", "packages_json", "owner", "owner_name",
      "created_at", "rebooted_at", "is_test", "votes", "comments", "snapshot_generation",
    ]);
  });

  it("快照分支：display_name 非空覆盖旧名；空串/无行回落 s.owner_name", () => {
    const db = seeded();
    expect(ownerName(db, "900001")).toBe("新名字");
    expect(ownerName(db, "900002")).toBe("快照名");
    expect(ownerName(db, "900003")).toBe("无主名");
  });

  it("本地分支保持现状：只取 identity_principal.display_name", () => {
    const db = seeded();
    expect(ownerName(db, "900101")).toBe("本机新名字");
    expect(ownerName(db, "900103")).toBe("");
  });

  it("改名立即反映到视图；再改一次仍跟随", () => {
    const db = seeded();
    db.prepare("UPDATE identity_principal SET display_name = ? WHERE user_id = ?").run("更名后", "9001");
    expect(ownerName(db, "900001")).toBe("更名后");
    db.prepare("UPDATE identity_principal SET display_name = '' WHERE user_id = ?").run("9001");
    expect(ownerName(db, "900001")).toBe("旧名字");
  });

  it("保留 0050 的票数/评论数口径与 0025 的说明覆盖、墓碑过滤", () => {
    const db = seeded();
    const snap = db.prepare("SELECT note, votes, comments FROM plans_visible WHERE id = '900001'").get();
    // 票：5 + (1-1) + (0-1) + (1-0) = 5；评论：3 + 1 条有效 plan 评论 = 4。
    expect(snap).toEqual({ note: "改过的说明", votes: 5, comments: 4 });

    const local = db.prepare("SELECT votes, comments FROM plans_visible WHERE id = '900101'").get();
    expect(local).toEqual({ votes: 1, comments: 1 });

    const ids = db.prepare("SELECT id FROM plans_visible WHERE id IN ('900004','900102')").all();
    expect(ids).toEqual([]);
  });

  it("0058 可重复执行（幂等）且结果不变", () => {
    const db = seeded();
    const before = db.prepare("SELECT id, owner_name, votes, comments FROM plans_visible ORDER BY id").all();
    applyFile(db, MIGRATION_0058);
    const after = db.prepare("SELECT id, owner_name, votes, comments FROM plans_visible ORDER BY id").all();
    expect(after).toEqual(before);
  });
});
