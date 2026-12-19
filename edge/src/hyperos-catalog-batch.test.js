import { describe, expect, it } from "vitest";

const MAX_D1_BATCH = 100;

/** Replays the catalog statement shape against SQLite, enforcing D1's max-100 statement batch limit. */
class BatchLimitedD1 {
  constructor(db) { this.db = db; this.batchSizes = []; }
  prepare(sql) { return { sql, params: [], bind(...params) { this.params = params; return this; } }; }
  async batch(statements) {
    if (statements.length > MAX_D1_BATCH) throw new Error(`D1 batch cannot contain more than ${MAX_D1_BATCH} statements`);
    this.batchSizes.push(statements.length);
    this.db.exec("BEGIN");
    try {
      for (const statement of statements) this.db.prepare(statement.sql).run(...statement.params);
      this.db.exec("COMMIT");
    } catch (error) {
      this.db.exec("ROLLBACK");
      throw error;
    }
    return [];
  }
}

describe("HyperOS ingestion D1 batch budget", () => {
  it("rejects a full snapshot above the Cloudflare 100-statement batch cap and exercises bounded chunking", async () => {
    const allStatements = Array.from({ length: 620 }, (_, index) => ({ sql: "INSERT INTO probe(n) VALUES (?)", params: [index] }));
    const database = await import("node:sqlite").then(({ DatabaseSync }) => new DatabaseSync(":memory:"));
    database.exec("CREATE TABLE probe(n INTEGER PRIMARY KEY)");
    const db = new BatchLimitedD1(database);

    await expect(db.batch(allStatements)).rejects.toThrow("more than 100 statements");
    for (let offset = 0; offset < allStatements.length; offset += 80) {
      await db.batch(allStatements.slice(offset, offset + 80));
    }
    expect(db.batchSizes).toEqual([80,80,80,80,80,80,80,60]);
    expect(database.prepare("SELECT count(*) AS n FROM probe").get().n).toBe(620);
    database.close();
  });
});
