import { describe, expect, it } from "vitest";
import { cleanupExpiredCommentReports } from "./comment-reports.js";

class FakeD1 {
  statements = [];

  prepare(sql) {
    const statement = { sql, values: [] };
    return {
      bind(...values) {
        statement.values = values;
        return statement;
      },
    };
  }

  async batch(statements) {
    this.statements = statements;
    return [{ meta: { changes: 3 } }, { meta: { changes: 3 } }];
  }
}

describe("cleanupExpiredCommentReports", () => {
  it("removes votes and pending reports at the 48-hour cutoff", async () => {
    const db = new FakeD1();
    const now = Date.parse("2026-12-27T12:00:00.000Z");

    await expect(cleanupExpiredCommentReports({ DB: db }, now)).resolves.toEqual({ deleted: 3 });

    expect(db.statements).toHaveLength(2);
    expect(db.statements[0].sql).toContain("DELETE FROM comment_report_votes");
    expect(db.statements[0].sql).toContain("status = 'pending'");
    expect(db.statements[1].sql).toContain("DELETE FROM comment_reports WHERE status = 'pending'");
    expect(db.statements.map((statement) => statement.values)).toEqual([
      ["2026-12-25T12:00:00.000000Z"],
      ["2026-12-25T12:00:00.000000Z"],
    ]);
  });
});
