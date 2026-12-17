// 0051 旧恢复码的 SQL 级测试（真实 SQLite / node:sqlite）。
//
// FakeD1 只能证明调用顺序与参数，证明不了 ON CONFLICT 的实际覆盖语义。这里直接跑 0026 + 0051
// 的迁移 SQL，并用生产代码导出的语句验证：
//   * 导入脚本的 upsert WHERE 守卫（相同值第二次 changes=0）；
//   * 设码 upsert 不覆盖 created_at；
//   * 旧码升级的守卫不会覆盖并发写入的新指纹；
//   * 新旧写入两种提交顺序，最终都由新码胜出。
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

import {
  CODE_TOUCH_SQL,
  CODE_UPSERT_SQL,
  LEGACY_CODE_UPGRADE_SQL,
  LEGACY_DELETE_USER_SQL,
} from "./identity-code.js";
import {
  LEGACY_IMPORT_UPSERT_SQL,
  LEGACY_RECOVERY_MAX_ROWS,
} from "./legacy-recovery-import.js";

const MIGRATIONS = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");
const readMigration = (name) => readFileSync(resolve(MIGRATIONS, name), "utf8");

function freshDb() {
  const db = new DatabaseSync(":memory:");
  db.exec(readMigration("0026_recovery_code.sql"));
  db.exec(readMigration("0051_legacy_recovery_code.sql"));
  db.exec(readMigration("0070_legacy_recovery_freeze.sql"));
  return db;
}

const USER = "10001";
const OLD_FP = "a".repeat(64);
const NEW_FP = "b".repeat(64);
const OLD_HASH = "$2a$06$" + "a".repeat(53);
const T0 = "2026-12-08T01:02:03.000000Z";
const T1 = "2026-12-08T01:02:04.000000Z";
const T2 = "2026-12-08T01:02:05.000000Z";
const T3 = "2026-12-08T01:02:06.000000Z";

const insertLegacy = (db, hash = OLD_HASH) =>
  db.prepare(
    "INSERT INTO identity_recovery_code_legacy (code_hash, user_id, created_at, last_used_at) VALUES (?, ?, ?, NULL)",
  ).run(hash, USER, T0);

const readCode = (db) =>
  db.prepare("SELECT code_fingerprint, created_at, updated_at, use_count FROM identity_recovery_code WHERE user_id = ?").get(USER);

describe("0051 SQL semantics (real SQLite)", () => {
  it("0070 冻结上限：满 96 行后拒绝新增，但允许更新已有行、删除后补回", () => {
    const db = freshDb();
    const insert = db.prepare(
      "INSERT INTO identity_recovery_code_legacy (code_hash, user_id, created_at, last_used_at) VALUES (?, ?, ?, NULL)",
    );
    const hashes = [];
    for (let index = 0; index < LEGACY_RECOVERY_MAX_ROWS; index += 1) {
      const hash = "$2a$06$" + String(index).padStart(53, "0");
      hashes.push(hash);
      insert.run(hash, USER, T0);
    }
    expect(db.prepare("SELECT count(*) AS n FROM identity_recovery_code_legacy").get().n).toBe(
      LEGACY_RECOVERY_MAX_ROWS,
    );

    // 第 97 个新 code_hash 被触发器拒绝。
    const extra = "$2a$06$" + "z".repeat(53);
    expect(() => insert.run(extra, USER, T0)).toThrow(/frozen|cap 96/);
    expect(db.prepare("SELECT count(*) AS n FROM identity_recovery_code_legacy").get().n).toBe(
      LEGACY_RECOVERY_MAX_ROWS,
    );

    // 已有行在满表时仍可 UPDATE（幂等导入 upsert / last_used_at 更新不被误伤）。
    expect(
      db.prepare("UPDATE identity_recovery_code_legacy SET last_used_at = ? WHERE code_hash = ?").run(T2, hashes[0])
        .changes,
    ).toBe(1);
    expect(
      db.prepare(LEGACY_IMPORT_UPSERT_SQL).run(hashes[0], USER, T0, T2).changes,
    ).toBe(0);

    // 删一行后可以补回一行，总数仍不超过上限。
    expect(db.prepare(LEGACY_DELETE_USER_SQL).run(USER).changes).toBe(LEGACY_RECOVERY_MAX_ROWS);
    expect(db.prepare("SELECT count(*) AS n FROM identity_recovery_code_legacy").get().n).toBe(0);
    expect(() => insert.run(extra, USER, T0)).not.toThrow();
  });

  it("0051 迁移可重放（IF NOT EXISTS）且表/索引存在", () => {
    const db = freshDb();
    expect(() => db.exec(readMigration("0051_legacy_recovery_code.sql"))).not.toThrow();
    const tables = db
      .prepare("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('identity_recovery_code','identity_recovery_code_legacy') ORDER BY name")
      .all()
      .map((row) => row.name);
    expect(tables).toEqual(["identity_recovery_code", "identity_recovery_code_legacy"]);
    expect(() => db.exec(readMigration("0070_legacy_recovery_freeze.sql"))).not.toThrow();
    const trigger = db
      .prepare("SELECT name FROM sqlite_master WHERE type='trigger' AND name='identity_recovery_code_legacy_cap'")
      .get();
    expect(trigger?.name).toBe("identity_recovery_code_legacy_cap");
    const idx = db
      .prepare("SELECT name FROM sqlite_master WHERE type='index' AND name='identity_recovery_code_legacy_user_idx'")
      .get();
    expect(idx?.name).toBe("identity_recovery_code_legacy_user_idx");
    // 非法形状被 CHECK 拒绝。
    expect(() =>
      db
        .prepare("INSERT INTO identity_recovery_code_legacy (code_hash, user_id, created_at, last_used_at) VALUES (?, ?, ?, NULL)")
        .run("not-a-bcrypt-hash", USER, T0),
    ).toThrow();
  });

  it("导入 upsert WHERE 守卫：相同值第二次 changes=0，有变化才更新", () => {
    const db = freshDb();
    const upsert = (lastUsedAt) =>
      db.prepare(LEGACY_IMPORT_UPSERT_SQL).run(OLD_HASH, USER, T0, lastUsedAt).changes;
    expect(upsert(null)).toBe(1);
    expect(upsert(null)).toBe(0);
    expect(upsert(T2)).toBe(1);
    expect(upsert(T2)).toBe(0);
    const row = db
      .prepare("SELECT user_id, created_at, last_used_at FROM identity_recovery_code_legacy WHERE code_hash = ?")
      .get(OLD_HASH);
    expect(row).toEqual({ user_id: USER, created_at: T0, last_used_at: T2 });
  });

  it("设码 upsert 不覆盖 created_at，但会换指纹并清计数", () => {
    const db = freshDb();
    db.prepare(CODE_UPSERT_SQL).run(USER, OLD_FP, T0, T0);
    db.prepare(CODE_UPSERT_SQL).run(USER, NEW_FP, T2, T2);
    const row = readCode(db);
    expect(row.code_fingerprint).toBe(NEW_FP);
    expect(row.created_at).toBe(T0);
    expect(row.updated_at).toBe(T2);
    expect(row.use_count).toBe(0);
  });

  it("旧码升级守卫：已有不同新指纹时 no-op；同指纹才刷新；touch 也只认同指纹", () => {
    const db = freshDb();
    // 并发中的新码已经写入。
    db.prepare(CODE_UPSERT_SQL).run(USER, NEW_FP, T0, T0);
    // 旧码恢复的 upsert 看到不同指纹 → 不改。
    const guarded = db.prepare(LEGACY_CODE_UPGRADE_SQL).run(USER, OLD_FP, T1, T2).changes;
    expect(guarded).toBe(0);
    let row = readCode(db);
    expect(row.code_fingerprint).toBe(NEW_FP);
    expect(row.updated_at).toBe(T0);
    // 给旧指纹记账也 0 行。
    expect(db.prepare(CODE_TOUCH_SQL).run(T2, USER, OLD_FP).changes).toBe(0);
    expect(readCode(db).use_count).toBe(0);

    // 同指纹再次升级只刷新 updated_at，然后 touch 正常计数。
    expect(db.prepare(LEGACY_CODE_UPGRADE_SQL).run(USER, NEW_FP, T1, T2).changes).toBe(1);
    row = readCode(db);
    expect(row.created_at).toBe(T0);
    expect(row.updated_at).toBe(T2);
    expect(row.use_count).toBe(0);
    expect(db.prepare(CODE_TOUCH_SQL).run(T3, USER, NEW_FP).changes).toBe(1);
    row = readCode(db);
    expect(row.use_count).toBe(1);
    expect(row.updated_at).toBe(T2);
  });

  it("旧码无新行时正常升级，并保留旧行 created_at", () => {
    const db = freshDb();
    expect(db.prepare(LEGACY_CODE_UPGRADE_SQL).run(USER, OLD_FP, T0, T1).changes).toBe(1);
    const row = readCode(db);
    expect(row.code_fingerprint).toBe(OLD_FP);
    expect(row.created_at).toBe(T0);
    expect(db.prepare(CODE_TOUCH_SQL).run(T1, USER, OLD_FP).changes).toBe(1);
    expect(readCode(db).use_count).toBe(1);
  });

  it("并发两种提交顺序最终都由新码胜出", () => {
    // 顺序 A：新码先提交（upsert + 删旧行），旧码恢复的 batch 后提交。
    {
      const db = freshDb();
      insertLegacy(db);
      db.prepare(CODE_UPSERT_SQL).run(USER, NEW_FP, T0, T0);
      db.prepare(LEGACY_DELETE_USER_SQL).run(USER);
      db.prepare(LEGACY_DELETE_USER_SQL).run(USER);
      db.prepare(LEGACY_CODE_UPGRADE_SQL).run(USER, OLD_FP, T0, T1);
      db.prepare(CODE_TOUCH_SQL).run(T1, USER, OLD_FP);
      const row = readCode(db);
      expect(row.code_fingerprint).toBe(NEW_FP);
      expect(row.use_count).toBe(0);
      expect(db.prepare("SELECT count(*) AS n FROM identity_recovery_code_legacy").get().n).toBe(0);
    }
    // 顺序 B：旧码恢复先提交（删旧行 + 升级旧指纹），新码的 batch 后提交（覆盖 + 删旧行）。
    {
      const db = freshDb();
      insertLegacy(db);
      db.prepare(LEGACY_DELETE_USER_SQL).run(USER);
      db.prepare(LEGACY_CODE_UPGRADE_SQL).run(USER, OLD_FP, T0, T0);
      db.prepare(CODE_UPSERT_SQL).run(USER, NEW_FP, T1, T1);
      db.prepare(LEGACY_DELETE_USER_SQL).run(USER);
      const row = readCode(db);
      expect(row.code_fingerprint).toBe(NEW_FP);
      expect(row.created_at).toBe(T0);
      expect(row.use_count).toBe(0);
      expect(db.prepare("SELECT count(*) AS n FROM identity_recovery_code_legacy").get().n).toBe(0);
    }
  });
});
