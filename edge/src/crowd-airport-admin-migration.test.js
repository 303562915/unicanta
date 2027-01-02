import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { splitStatements } from "../scripts/sql-statements.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATIONS_DIR = resolve(HERE, "..", "migrations");

function migratedDatabase() {
  const db = new DatabaseSync(":memory:");
  const files = readdirSync(MIGRATIONS_DIR).filter((file) => file.endsWith(".sql")).sort();
  for (const name of files) {
    if (name === "0147_crowd_airport_admin_archive.sql") {
      db.prepare(`INSERT INTO crowd_airports_snapshot
        (id, source_id_order, name, url, summary, share, author, author_id, target, status,
         created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation)
        VALUES (?, ?, '__probe crowd', '', '', '', '', '40785', 5, 'open', ?, ?, 'month', 30, '', '138', 2, 'g1')`)
        .run("1798788737114236", "0".repeat(112) + "1798788737114236",
          "2027-01-01T07:32:17.114000Z", "2027-01-01T07:32:17.114000Z");
      db.prepare("INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at) VALUES (?, ?, ?)")
        .run("1798788737114236", "40785", "2027-01-01T07:32:17.114000Z");
      db.exec("CREATE VIEW crowd_airports_base_visible AS SELECT * FROM crowd_airports_visible");
      db.exec("DROP VIEW crowd_airports_visible");
      db.exec("CREATE VIEW crowd_airports_admin_visible AS SELECT * FROM crowd_airports_base_visible");
      db.exec("CREATE VIEW crowd_airports_visible AS SELECT * FROM crowd_airports_admin_visible");
      expect(() => db.prepare("SELECT * FROM crowd_airports_admin_visible").all()).toThrow("circular");
    }
    for (const statement of splitStatements(readFileSync(resolve(MIGRATIONS_DIR, name), "utf8"))) {
      try { db.exec(statement); } catch (error) { throw new Error(`${name}: ${error.message}`); }
    }
  }
  return db;
}

describe("crowd airport admin migration", () => {
  it("repairs circular views without changing existing projects and preserves archived history", () => {
    const db = migratedDatabase();
    const probe = db.prepare("SELECT id, archived, group_id FROM crowd_airports_admin_visible WHERE id = ?").get("1798788737114236");
    expect(probe).toMatchObject({ id: "1798788737114236", archived: 0, group_id: "138" });
    expect(db.prepare("SELECT id FROM crowd_airports_visible WHERE id = ?").get("1798788737114236")).toBeDefined();
    db.prepare(`INSERT INTO crowd_airport_admin_archive (crowd_id, archived, reason, actor, updated_at)
      VALUES ('1798788737114236', 1, 'fixture archive', 'admin', '2027-01-02T00:00:00.000000Z')`).run();
    expect(db.prepare("SELECT id FROM crowd_airports_visible WHERE id = ?").get("1798788737114236")).toBeUndefined();
    expect(db.prepare("SELECT group_id FROM crowd_airports_admin_visible WHERE id = ?").get("1798788737114236").group_id).toBe("138");
    expect(db.prepare("SELECT count(*) AS n FROM crowd_airport_pledges WHERE crowd_id = ?").get("1798788737114236").n).toBe(1);

    db.prepare(`INSERT INTO crowd_airports_snapshot
      (id, source_id_order, name, url, summary, share, author, author_id, target, status, created_at, updated_at,
       period, total_price, details, group_id, joined, snapshot_generation)
      VALUES (?, ?, ?, '', '', 'old share', '', '', 3, 'closed', ?, ?, 'month', 30, 'old details', NULL, 2, 'g1')`)
      .run("200", "0".repeat(125) + "200", "ABprobe legitimate", "2026-12-01T00:00:00.000000Z", "2026-12-01T00:00:00.000000Z");
    const probeLike = db.prepare("SELECT archived FROM crowd_airports_admin_visible WHERE id = '200'").get();
    expect(probeLike.archived).toBe(0);

    db.prepare(`INSERT INTO crowd_airport_admin_overrides
      (crowd_id, name, url, share, summary, target, status, period, total_price, details, updated_at)
      VALUES ('200', 'ABprobe legitimate', '', '', '', 10, 'open', '', NULL, '', '2027-01-02T00:00:00.000000Z')`).run();
    const edited = db.prepare("SELECT status, target, period, total_price, details, joined FROM crowd_airports_admin_visible WHERE id = '200'").get();
    expect(edited).toMatchObject({ status: "open", target: 10, period: "", total_price: null, details: "", joined: 2 });
    const renamed = db.prepare(`SELECT c.id FROM crowd_airports_admin_visible c
      WHERE c.author_id = '' AND lower(c.name) = lower('ABprobe legitimate') AND c.archived = 0
        AND NOT EXISTS (SELECT 1 FROM crowd_airports local WHERE local.id = c.id)
      ORDER BY c.created_at DESC LIMIT 1`).get();
    expect(renamed?.id).toBe("200");
    expect(db.prepare("SELECT status FROM crowd_airports_visible WHERE id = '200'").get().status).toBe("open");

    for (let index = 0; index < 8; index += 1) {
      db.prepare("INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at) VALUES ('200', ?, '2027-01-02T00:00:00.000000Z')")
        .run(`user-${index}`);
    }
    expect(db.prepare("SELECT status, joined FROM crowd_airports_admin_visible WHERE id = '200'").get())
      .toMatchObject({ status: "funded", joined: 10 });
    db.prepare("UPDATE crowd_airport_admin_overrides SET target = 20, status = 'open' WHERE crowd_id = '200'").run();
    expect(db.prepare("SELECT status, target FROM crowd_airports_admin_visible WHERE id = '200'").get())
      .toMatchObject({ status: "open", target: 20 });

    db.prepare("INSERT INTO crowd_airport_admin_archive (crowd_id, archived, reason, actor, updated_at) VALUES ('200', 1, 'test', 'admin', '2027-01-02T00:00:00.000Z')").run();
    expect(db.prepare("SELECT id FROM crowd_airports_visible WHERE id = '200'").get()).toBeUndefined();
    expect(db.prepare("SELECT group_id FROM crowd_airports_admin_visible WHERE id = '200'").get()).toMatchObject({ group_id: null });
  });
});
