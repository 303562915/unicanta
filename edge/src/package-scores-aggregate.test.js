// package_scores 本地聚合的真实 SQLite 断言。
//
// 源 SQL 直接跑在 D1（SQLite）上，FakeD1 只能证明控制流，证明不了聚合口径和保留式合并；
// 这里用 Node 内置 node:sqlite 加载真实迁移（0027 telemetry_events / 0043 package_scores_snapshot /
// 0056 索引），逐条核对与 Supabase public.package_scores() + verdict_of() 的同一套口径，
// 以及「D1 历史不足时保留基线、不删行」的策略。
import { describe, expect, it } from "vitest";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";

import { DOMAINS, hashOrder } from "./snapshot-domains.js";

const packageScores = DOMAINS.find((domain) => domain.domain === "package_scores");
const packageScoresRom = DOMAINS.find((domain) => domain.domain === "package_scores_rom");
const TELEMETRY_MIGRATION = new URL("../migrations/0027_telemetry_extra.sql", import.meta.url);
const SCORES_MIGRATION = new URL("../migrations/0043_package_scores_snapshot.sql", import.meta.url);
const INDEX_MIGRATION = new URL("../migrations/0056_package_scores_d1_aggregate.sql", import.meta.url);
const ROM_MIGRATION = new URL("../migrations/0067_package_scores_rom_projection.sql", import.meta.url);

function makeDb() {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(TELEMETRY_MIGRATION, "utf8"));
  // 0043 会把 snapshot_metadata widen-and-copy 一份；这个测试不关心 manifest，补个最小旧表满足迁移。
  db.exec(
    `CREATE TABLE snapshot_metadata (
       domain TEXT PRIMARY KEY, generation TEXT NOT NULL, row_count INTEGER NOT NULL,
       source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
     ) STRICT`,
  );
  db.exec(readFileSync(SCORES_MIGRATION, "utf8"));
  // 0056 必须可重放（CI 会把迁移逐份重放第二遍）。
  db.exec(readFileSync(INDEX_MIGRATION, "utf8"));
  db.exec(readFileSync(INDEX_MIGRATION, "utf8"));
  // 0067 同样要可重放：新表 + snapshot_metadata 白名单 widen-and-copy。
  db.exec(readFileSync(ROM_MIGRATION, "utf8"));
  db.exec(readFileSync(ROM_MIGRATION, "utf8"));
  return db;
}

function ts(value) {
  // 真实表 CHECK 要求 27 位 UTC 微秒字符串，例如 2026-12-16T00:00:00.000000Z。
  const iso = new Date(value).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function addEvent(db, event) {
  db.prepare(
    `INSERT INTO telemetry_events (
       received_at, platform, pkg, kind, cohort_week, batch_bucket, brand, rom, rom_version, sdk
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    ts(event.at),
    event.platform ?? "android",
    event.pkg,
    event.kind ?? "uninstalled",
    event.week ?? "2026-12-15",
    event.batch ?? "1",
    event.brand ?? "Xiaomi",
    event.rom ?? "hyperos",
    event.romVersion ?? 1,
    event.sdk ?? 34,
  );
}

function addBaseline(db, row) {
  db.prepare(
    `INSERT INTO package_scores_snapshot (
       pkg, source_id_order, uninstalls, small_batch, verdict, updated_at, main_rom, snapshot_generation
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    row.pkg,
    hashOrder(`package_scores\u0000${row.pkg}`),
    row.uninstalls,
    row.small_batch,
    row.verdict,
    row.updated_at,
    row.main_rom,
    "sync-old",
  );
}

function scoreRows(db) {
  return db.prepare(packageScores.localSql).all();
}

function addRomBaseline(db, row) {
  db.prepare(
    `INSERT INTO package_scores_rom_snapshot (
       rom, rom_version, pkg, source_id_order, uninstalls, small_batch, verdict, updated_at,
       snapshot_generation
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    row.rom,
    row.rom_version,
    row.pkg,
    hashOrder(`package_scores_rom\u0000${row.rom}\u0000${row.rom_version}\u0000${row.pkg}`),
    row.uninstalls,
    row.small_batch,
    row.verdict,
    row.updated_at,
    "sync-old",
  );
}

function romScoreRows(db) {
  return db.prepare(packageScoresRom.localSql).all();
}

describe("package_scores D1 本地聚合", () => {
  it("telemetry_events 为空时原样返回已有基线，不删不清空", () => {
    const db = makeDb();
    addBaseline(db, {
      pkg: "com.keep.a", uninstalls: 9, small_batch: 0, verdict: "BREAKS",
      updated_at: "2026-11-26T07:26:48.108234Z", main_rom: "funtouch",
    });
    addBaseline(db, {
      pkg: "com.keep.b", uninstalls: 0, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: "2026-11-20T00:00:00.000000Z", main_rom: "stock",
    });

    expect(scoreRows(db)).toEqual([
      {
        pkg: "com.keep.a", uninstalls: 9, small_batch: 0, verdict: "BREAKS",
        updated_at: "2026-11-26T07:26:48.108234Z", main_rom: "funtouch",
      },
      {
        pkg: "com.keep.b", uninstalls: 0, small_batch: 1, verdict: "INSUFFICIENT",
        updated_at: "2026-11-20T00:00:00.000000Z", main_rom: "stock",
      },
    ]);
    expect(scoreRows(db).map(packageScores.map)).toEqual([
      {
        pkg: "com.keep.a", source_id_order: hashOrder("package_scores\u0000com.keep.a"),
        uninstalls: 9, small_batch: 0, verdict: "BREAKS",
        updated_at: "2026-11-26T07:26:48.108234Z", main_rom: "funtouch",
      },
      {
        pkg: "com.keep.b", source_id_order: hashOrder("package_scores\u0000com.keep.b"),
        uninstalls: 0, small_batch: 1, verdict: "INSUFFICIENT",
        updated_at: "2026-11-20T00:00:00.000000Z", main_rom: "stock",
      },
    ]);
  });

  it("空的库直接返回 0 行", () => {
    expect(scoreRows(makeDb())).toEqual([]);
  });

  it("uninstalls / small_batch / verdict / main_rom / updated_at 与 Supabase 口径一致", () => {
    const db = makeDb();

    // SAFE：u=10，survived=6 (60%)，back=0；small_batch_uninstalls=6 → 12 >= 10；主 ROM hyperos。
    for (let i = 0; i < 6; i += 1) {
      addEvent(db, { pkg: "com.safe", kind: "uninstalled", batch: "1", rom: "hyperos", at: "2026-12-16T00:00:0" + i + "Z" });
    }
    for (let i = 0; i < 4; i += 1) {
      addEvent(db, { pkg: "com.safe", kind: "uninstalled", batch: "11+", rom: "coloros", at: "2026-12-16T00:01:0" + i + "Z" });
    }
    for (let i = 0; i < 6; i += 1) {
      addEvent(db, { pkg: "com.safe", kind: "survived_reboot", rom: "hyperos", at: "2026-12-16T00:02:0" + i + "Z" });
    }

    // BOOTLOOP(rescue >= 15%)：u=5，restored=1。
    for (let i = 0; i < 5; i += 1) addEvent(db, { pkg: "com.boot", kind: "uninstalled", at: "2026-12-16T01:00:00Z" });
    addEvent(db, { pkg: "com.boot", kind: "restored", at: "2026-12-16T01:01:00Z" });

    // BOOTLOOP(back >= 30%)：u=10，reinstalled=3。
    for (let i = 0; i < 10; i += 1) addEvent(db, { pkg: "com.boot2", kind: "uninstalled", at: "2026-12-16T01:10:00Z" });
    for (let i = 0; i < 3; i += 1) addEvent(db, { pkg: "com.boot2", kind: "reinstalled", at: "2026-12-16T01:11:00Z" });

    // BREAKS(back 10%) 且 small_batch=false：u=10，reinstalled=1，全 11+ 批次。
    for (let i = 0; i < 10; i += 1) addEvent(db, { pkg: "com.breaks", kind: "uninstalled", batch: "11+", at: "2026-12-16T01:20:00Z" });
    addEvent(db, { pkg: "com.breaks", kind: "reinstalled", at: "2026-12-16T01:21:00Z" });

    // UNCLEAR：u=5，survived=2 (40%)，back=0。
    for (let i = 0; i < 5; i += 1) addEvent(db, { pkg: "com.unclear", kind: "uninstalled", batch: "2-10", at: "2026-12-16T01:30:00Z" });
    for (let i = 0; i < 2; i += 1) addEvent(db, { pkg: "com.unclear", kind: "survived_reboot", at: "2026-12-16T01:31:00Z" });

    // INSUFFICIENT：u=4 < 5。
    for (let i = 0; i < 4; i += 1) addEvent(db, { pkg: "com.insufficient", kind: "uninstalled", at: "2026-12-16T01:40:00Z" });

    // 平票主 ROM：两个 ROM 各 4 次 uninstalled，取字典序小的 alpha。
    for (let i = 0; i < 4; i += 1) addEvent(db, { pkg: "com.tie", kind: "uninstalled", rom: "zeta", at: "2026-12-16T01:50:00Z" });
    for (let i = 0; i < 4; i += 1) addEvent(db, { pkg: "com.tie", kind: "uninstalled", rom: "alpha", at: "2026-12-16T01:51:00Z" });

    // 只有 voided：uninstalls=0，仍然出现在结果里（与 Supabase 的 group by pkg 一致）。
    addEvent(db, { pkg: "com.voided", kind: "voided", rom: "oneui", at: "2026-12-16T02:00:00Z" });

    const byPkg = Object.fromEntries(scoreRows(db).map((row) => [row.pkg, row]));

    expect(byPkg["com.safe"]).toEqual({
      pkg: "com.safe", uninstalls: 10, small_batch: 1, verdict: "SAFE",
      updated_at: ts("2026-12-16T00:02:05Z"), main_rom: "hyperos",
    });
    expect(byPkg["com.boot"]).toMatchObject({ uninstalls: 5, small_batch: 1, verdict: "BOOTLOOP" });
    expect(byPkg["com.boot2"]).toMatchObject({ uninstalls: 10, small_batch: 1, verdict: "BOOTLOOP" });
    expect(byPkg["com.breaks"]).toMatchObject({ uninstalls: 10, small_batch: 0, verdict: "BREAKS" });
    expect(byPkg["com.unclear"]).toMatchObject({ uninstalls: 5, small_batch: 1, verdict: "UNCLEAR" });
    expect(byPkg["com.insufficient"]).toMatchObject({ uninstalls: 4, small_batch: 1, verdict: "INSUFFICIENT" });
    expect(byPkg["com.tie"]).toMatchObject({ uninstalls: 8, main_rom: "alpha", verdict: "UNCLEAR" });
    expect(byPkg["com.voided"]).toEqual({
      pkg: "com.voided", uninstalls: 0, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: ts("2026-12-16T02:00:00Z"), main_rom: "oneui",
    });

    const safe = byPkg["com.safe"];
    expect(safe.updated_at).toBe("2026-12-16T00:02:05.000000Z");
    // 注意 max(received_at) 是 00:02:05，来自 survived_reboot 的最后一个事件。
  });

  it("历史不足保留基线、证据足够覆盖、无基线的聚合行插入、绝不删除基线", () => {
    const db = makeDb();

    // 基线 uninstalls=9，D1 只有 1 次（新遥测）→ 保留基线。
    addBaseline(db, {
      pkg: "com.partial", uninstalls: 9, small_batch: 0, verdict: "BREAKS",
      updated_at: "2026-11-26T07:26:48.108234Z", main_rom: "funtouch",
    });
    // 基线 uninstalls=1，D1 有 5 次 → 用聚合覆盖。
    addBaseline(db, {
      pkg: "com.full", uninstalls: 1, small_batch: 0, verdict: "INSUFFICIENT",
      updated_at: "2026-11-20T00:00:00.000000Z", main_rom: "coloros",
    });
    // 只有基线，没有事件 → 原样保留。
    addBaseline(db, {
      pkg: "com.only-baseline", uninstalls: 4, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: "2026-11-10T00:00:00.000000Z", main_rom: "stock",
    });
    // 聚合 uninstalls 不小于基线，但 updated_at 比基线旧 → 仍保留基线（证据不够新）。
    addBaseline(db, {
      pkg: "com.old-agg", uninstalls: 2, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: "2026-12-20T00:00:00.000000Z", main_rom: "stock",
    });

    addEvent(db, { pkg: "com.partial", kind: "uninstalled", at: "2026-12-16T00:00:00Z" });
    for (let i = 0; i < 5; i += 1) {
      addEvent(db, { pkg: "com.full", kind: "uninstalled", at: "2026-12-16T00:00:00Z" });
    }
    for (let i = 0; i < 2; i += 1) {
      addEvent(db, { pkg: "com.old-agg", kind: "uninstalled", at: "2026-12-01T00:00:00Z" });
    }
    addEvent(db, { pkg: "com.new", kind: "uninstalled", at: "2026-12-16T00:00:00Z" });
    addEvent(db, { pkg: "com.new", kind: "uninstalled", at: "2026-12-16T00:01:00Z" });

    const rows = scoreRows(db);
    const byPkg = Object.fromEntries(rows.map((row) => [row.pkg, row]));

    expect(rows).toHaveLength(5);
    expect(byPkg["com.partial"]).toEqual({
      pkg: "com.partial", uninstalls: 9, small_batch: 0, verdict: "BREAKS",
      updated_at: "2026-11-26T07:26:48.108234Z", main_rom: "funtouch",
    });
    expect(byPkg["com.full"]).toMatchObject({
      pkg: "com.full", uninstalls: 5, verdict: "UNCLEAR",
      updated_at: ts("2026-12-16T00:00:00Z"), main_rom: "hyperos",
    });
    expect(byPkg["com.only-baseline"]).toEqual({
      pkg: "com.only-baseline", uninstalls: 4, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: "2026-11-10T00:00:00.000000Z", main_rom: "stock",
    });
    expect(byPkg["com.old-agg"]).toEqual({
      pkg: "com.old-agg", uninstalls: 2, small_batch: 1, verdict: "INSUFFICIENT",
      updated_at: "2026-12-20T00:00:00.000000Z", main_rom: "stock",
    });
    expect(byPkg["com.new"]).toMatchObject({ uninstalls: 2, verdict: "INSUFFICIENT", main_rom: "hyperos" });
  });

  it("证据更多时也不把基线里更严重的风险降级（全局域风险护栏）", () => {
    const db = makeDb();
    addBaseline(db, {
      pkg: "com.keep-risk", uninstalls: 5, small_batch: 1, verdict: "BOOTLOOP",
      updated_at: "2026-11-26T00:00:00.000000Z", main_rom: "hyperos",
    });
    for (let i = 0; i < 10; i += 1) {
      addEvent(db, { pkg: "com.keep-risk", kind: "uninstalled", batch: "1", at: "2026-12-16T00:00:00Z" });
    }
    for (let i = 0; i < 9; i += 1) {
      addEvent(db, { pkg: "com.keep-risk", kind: "survived_reboot", batch: "1", at: "2026-12-16T00:01:00Z" });
    }

    expect(scoreRows(db)).toEqual([
      {
        pkg: "com.keep-risk", uninstalls: 5, small_batch: 1, verdict: "BOOTLOOP",
        updated_at: "2026-11-26T00:00:00.000000Z", main_rom: "hyperos",
      },
    ]);
  });

  it("按 (rom, rom_version) 投影：精确组、家族 -1 组与全局口径一致", () => {
    const db = makeDb();
    const pkg = "com.scope";

    for (let i = 0; i < 6; i += 1) {
      addEvent(db, { pkg, kind: "uninstalled", batch: "1", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:00:00Z" });
    }
    for (let i = 0; i < 4; i += 1) {
      addEvent(db, { pkg, kind: "survived_reboot", batch: "1", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:01:00Z" });
    }
    for (let i = 0; i < 4; i += 1) {
      addEvent(db, { pkg, kind: "uninstalled", batch: "11+", rom: "hyperos", romVersion: 3, at: "2026-12-16T00:02:00Z" });
    }
    for (let i = 0; i < 5; i += 1) {
      addEvent(db, { pkg, kind: "uninstalled", batch: "2-10", rom: "coloros", romVersion: 17, at: "2026-12-16T00:03:00Z" });
    }
    addEvent(db, { pkg, kind: "restored", batch: "2-10", rom: "coloros", romVersion: 17, at: "2026-12-16T00:04:00Z" });
    for (let i = 0; i < 10; i += 1) {
      addEvent(db, { pkg, kind: "uninstalled", batch: "11+", rom: "oneui", romVersion: 9, at: "2026-12-16T00:05:00Z" });
    }
    for (let i = 0; i < 4; i += 1) {
      addEvent(db, { pkg, kind: "reinstalled", batch: "11+", rom: "oneui", romVersion: 9, at: "2026-12-16T00:06:00Z" });
    }
    addEvent(db, { pkg, kind: "uninstalled", batch: "1", rom: "unknown", romVersion: 0, at: "2026-12-16T00:07:00Z" });
    addEvent(db, { pkg: "com.void", kind: "voided", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:08:00Z" });

    const globalRows = scoreRows(db);
    const romRows = romScoreRows(db);
    const globalRow = globalRows.find((row) => row.pkg === pkg);
    expect(globalRow).toMatchObject({
      pkg, uninstalls: 26, small_batch: 0, verdict: "BREAKS", main_rom: "hyperos",
    });

    const exact = romRows.filter((row) => row.pkg === pkg && row.rom_version !== -1);
    expect(exact.map((row) => [row.rom, row.rom_version, row.uninstalls, row.small_batch, row.verdict])).toEqual([
      ["coloros", 17, 5, 1, "BOOTLOOP"],
      ["hyperos", 3, 4, 0, "INSUFFICIENT"],
      ["hyperos", 4, 6, 1, "SAFE"],
      ["oneui", 9, 10, 0, "BOOTLOOP"],
      ["unknown", 0, 1, 1, "INSUFFICIENT"],
    ]);
    expect(exact.reduce((sum, row) => sum + row.uninstalls, 0)).toBe(globalRow.uninstalls);

    const family = romRows.find((row) => row.pkg === pkg && row.rom === "hyperos" && row.rom_version === -1);
    expect(family).toMatchObject({ uninstalls: 10, small_batch: 1, verdict: "UNCLEAR" });
    expect(
      exact.filter((row) => row.rom === "hyperos").reduce((sum, row) => sum + row.uninstalls, 0),
    ).toBe(family.uninstalls);

    expect(romRows.find((row) => row.pkg === "com.void" && row.rom_version === 4)).toMatchObject({
      uninstalls: 0, verdict: "INSUFFICIENT",
    });
    const mappedSample = romRows.find((row) => row.pkg === pkg && row.rom === "coloros" && row.rom_version === 17);
    expect(packageScoresRom.map(mappedSample)).toMatchObject({
      rom: "coloros", rom_version: 17, pkg,
      source_id_order: hashOrder(`package_scores_rom\u0000coloros\u000017\u0000com.scope`),
    });
  });

  it("按版本投影：空事件保留基线、弱证据保留基线、风险不降级", () => {
    const db = makeDb();
    addRomBaseline(db, {
      rom: "hyperos", rom_version: -1, pkg: "com.only-baseline", uninstalls: 4,
      small_batch: 1, verdict: "INSUFFICIENT", updated_at: "2026-11-10T00:00:00.000000Z",
    });
    expect(romScoreRows(db)).toEqual([{
      rom: "hyperos", rom_version: -1, pkg: "com.only-baseline", uninstalls: 4,
      small_batch: 1, verdict: "INSUFFICIENT", updated_at: "2026-11-10T00:00:00.000000Z",
    }]);

    addRomBaseline(db, {
      rom: "hyperos", rom_version: 4, pkg: "com.partial", uninstalls: 9,
      small_batch: 0, verdict: "BREAKS", updated_at: "2026-11-26T07:26:48.108234Z",
    });
    addRomBaseline(db, {
      rom: "hyperos", rom_version: 4, pkg: "com.keep-risk", uninstalls: 5,
      small_batch: 1, verdict: "BOOTLOOP", updated_at: "2026-11-26T07:26:48.108234Z",
    });
    addEvent(db, { pkg: "com.partial", kind: "uninstalled", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:00:00Z" });
    for (let i = 0; i < 10; i += 1) {
      addEvent(db, { pkg: "com.keep-risk", kind: "uninstalled", batch: "1", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:00:00Z" });
    }
    for (let i = 0; i < 9; i += 1) {
      addEvent(db, { pkg: "com.keep-risk", kind: "survived_reboot", batch: "1", rom: "hyperos", romVersion: 4, at: "2026-12-16T00:01:00Z" });
    }

    const rows = romScoreRows(db);
    expect(rows.find((row) => row.rom_version === 4 && row.pkg === "com.partial")).toMatchObject({
      uninstalls: 9, verdict: "BREAKS",
    });
    expect(rows.find((row) => row.rom_version === 4 && row.pkg === "com.keep-risk")).toMatchObject({
      uninstalls: 5, verdict: "BOOTLOOP",
    });
  });

  it("0067 的 snapshot_metadata 白名单接受 package_scores_rom", () => {
    const db = makeDb();
    db.prepare(
      `INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
       VALUES ('package_scores_rom', 'g', 0, 't', 't')`,
    ).run();
    expect(
      db.prepare(`SELECT count(*) AS n FROM snapshot_metadata WHERE domain = 'package_scores_rom'`).get().n,
    ).toBe(1);
  });
});
