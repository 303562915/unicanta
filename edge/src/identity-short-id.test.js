import { DatabaseSync } from "node:sqlite";
import { describe, expect, it } from "vitest";

import { allocateUserId, deriveUserId } from "./identity.js";

class SqliteD1 {
  constructor(rows = true) {
    this.db = new DatabaseSync(":memory:");
    if (rows) {
      this.db.exec(`
        CREATE TABLE identity_id_seq (
          singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
          next_value INTEGER NOT NULL CHECK (next_value >= 10000)
        );
        INSERT INTO identity_id_seq (singleton, next_value) VALUES (1, 25270);
      `);
    }
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    return {
      bind(...values) {
        bound = values;
        return this;
      },
      async first() {
        return db.prepare(sql).get(...bound) ?? null;
      },
      async all() {
        return { results: db.prepare(sql).all(...bound) };
      },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
  }

  async batch() {
    return [];
  }
}

describe("allocateUserId", () => {
  it("hands out sequential short ids and advances the counter", async () => {
    const db = new SqliteD1();
    const env = { DB: db };

    expect(await allocateUserId(env)).toBe("25270");
    expect(await allocateUserId(env)).toBe("25271");
    expect(db.db.prepare("SELECT next_value FROM identity_id_seq WHERE singleton = 1").get().next_value)
      .toBe(25272);
  });

  it("falls back to the derived id when the sequence table is not applied", async () => {
    const fingerprint = "a".repeat(64);
    expect(await allocateUserId({ DB: new SqliteD1(false) }, fingerprint)).toBe(deriveUserId(fingerprint));
  });
});
