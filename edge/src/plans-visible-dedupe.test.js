// 0073：`plans_visible` 的快照分支与本地分支按 id 互斥。
//
// 真实 SQLite（Node 内置 node:sqlite，与 D1 同引擎）跑全量迁移，核对：
//   * 同一个 id 同时出现在 `plans_snapshot` 与 `plans` 时，视图只出一行（本地分支优先）；
//   * 只在快照 / 只在本地 / 被墓碑删掉的行，行为与 0058 一致；
//   * 0073 可重复执行（幂等）。
import { describe, expect, it } from "vitest";
import { DatabaseSync } from "node:sqlite";
import { readFileSync, readdirSync } from "node:fs";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { splitStatements } from "../scripts/sql-statements.mjs";

const MIGRATIONS = resolve(fileURLToPath(new URL("../migrations", import.meta.url)));
const MIGRATION_0073 = "0073_plans_visible_dedupe.sql";

function applyFile(db, name) {
  for (const s of splitStatements(readFileSync(resolve(MIGRATIONS, name), "utf8"))) db.exec(s);
}

function makeDb() {
  const db = new DatabaseSync(":memory:");
  for (const name of readdirSync(MIGRATIONS).filter((n) => n.endsWith(".sql")).sort()) {
    applyFile(db, name);
  }
  applyFile(db, MIGRATION_0073);
  return db;
}

const TS27 = "2026-12-16T00:00:00.000000Z";

function addSnapshotPlan(db, row) {
  db.prepare(
    `INSERT INTO plans_snapshot (
       id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build,
       sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at, is_test,
       votes, comments, snapshot_generation
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    row.id, row.id.padStart(128, "0"), row.title ?? `快照${row.id}`, "", "Xiaomi", "M", "c", "hyperos",
    1, "b", 34, "", '["pkg.a"]', row.owner, "", TS27, TS27, 0,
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
    row.id, "Xiaomi", "M", "hyperos", row.title ?? `本地${row.id}`, "", '["pkg.b"]', TS27,
    "", row.owner, 0, TS27, TS27,
  );
}

function addVote(db, planId, voter, active, baselinePresent) {
  db.prepare(
    "INSERT INTO plan_votes (plan_id, voter, created_at, baseline_present, active) VALUES (?, ?, ?, ?, ?)",
  ).run(planId, voter, TS27, baselinePresent, active);
}

function rowsFor(db, id) {
  return db.prepare("SELECT id, title, votes FROM plans_visible WHERE id = ? ORDER BY title").all(id);
}

describe("plans_visible 去重（0073）", () => {
  function seeded() {
    const db = makeDb();
    // 同一个 id 两边都有：本地是权威行，票只按本地 active=1 数，不叠加快照基线。
    addSnapshotPlan(db, { id: "1797400042518405", owner: "10003", title: "快照标题", votes: 1 });
    addLocalPlan(db, { id: "1797400042518405", owner: "10003", title: "本地标题" });
    addVote(db, "1797400042518405", "10003", 1, 0);
    // 只在快照。
    addSnapshotPlan(db, { id: "900001", owner: "9001", votes: 5 });
    // 只在本地。
    addLocalPlan(db, { id: "900101", owner: "9004" });
    addVote(db, "900101", "v1", 1, 0);
    addVote(db, "900101", "v2", 0, 0);
    // 被墓碑删掉的本地行，即使快照里也有同一 id，也不出现。
    addSnapshotPlan(db, { id: "900004", owner: "9001" });
    addLocalPlan(db, { id: "900004", owner: "9001" });
    db.prepare("INSERT INTO content_deletions (kind, id, author_id, created_at) VALUES (?, ?, ?, ?)")
      .run("plan", "900004", "9001", TS27);
    return db;
  }

  it("两边都有的 id 只出一行，且走本地分支", () => {
    const db = seeded();
    expect(rowsFor(db, "1797400042518405")).toEqual([
      { id: "1797400042518405", title: "本地标题", votes: 1 },
    ]);
  });

  it("只在快照 / 只在本地 / 墓碑行保持 0058 口径", () => {
    const db = seeded();
    expect(rowsFor(db, "900001")).toHaveLength(1);
    expect(rowsFor(db, "900101")).toEqual([{ id: "900101", title: "本地900101", votes: 1 }]);
    expect(rowsFor(db, "900004")).toEqual([]);
  });

  it("视图列名与列序不变，且 0073 可重复执行", () => {
    const db = seeded();
    const cols = db.prepare("SELECT name FROM pragma_table_info('plans_visible') ORDER BY cid").all()
      .map((r) => r.name);
    expect(cols).toEqual([
      "id", "source_id_order", "title", "note", "brand", "model", "codename", "rom",
      "rom_version", "rom_build", "sdk", "market_name", "packages_json", "owner", "owner_name",
      "created_at", "rebooted_at", "is_test", "votes", "comments", "snapshot_generation",
    ]);
    const before = db.prepare("SELECT id, title, votes FROM plans_visible ORDER BY id").all();
    applyFile(db, MIGRATION_0073);
    const after = db.prepare("SELECT id, title, votes FROM plans_visible ORDER BY id").all();
    expect(after).toEqual(before);
  });
});
