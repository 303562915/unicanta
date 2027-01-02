// 遥测补齐写侧（edge/src/telemetry-extra.js）的套件，与其他 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 与 comment-write.test.js / telemetry-write.test.js 里那个同源，是「协议/状态机替身」：
// 它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束或视图 —— 那一层由
// `edge/scripts/verify-writes-sqlite.mjs`（真 node:sqlite）与 0027 的 CHECK 负责。
import { createHash, hash } from "node:crypto";
import { describe, expect, it, vi } from "vitest";

import { telemetryExtraWrite } from "./telemetry-extra.js";

const CRASH = "/api/v1/crash-reports";
const TWEAK = "/api/v1/tweak-reports";
const FAILURE = "/api/v1/operation-failures";
const CHALLENGE = "/api/v1/telemetry-challenges";
const EVENTS = "/api/v1/telemetry-events";
const IP = "203.0.113.7";

// 这份夹具里**不该出现在任何一行**的东西：如果哪天某个模块把凭据写进了遥测表，下面的断言会红。
const TOKEN = "probe0123456789abcdef0123456789abcdef";
const DEVICE_KEY = "probe-device-key-value";
const SECRET_HEADERS = {
  Authorization: `Bearer ${TOKEN}`,
  apikey: "probe-publishable-key",
  "X-Identity-Token": TOKEN,
};

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function sha256Hex(value) {
  return createHash("sha256").update(value, "utf8").digest("hex");
}

/**
 * 与客户端 `solvePow`（util/Pow.kt）同一套：前 8 字节大端小于 floor(2^64 / (10000 * n))。
 *
 * 循环里不做字符串拼接、不新建摘要对象：250 条事件的目标是 250 万次散列，拼接的写法会让这条用例
 * 跑十几秒。
 */
function solvePow(challenge, payload, nEvents) {
  const prefix = Buffer.from(`${challenge}:${sha256Hex(payload)}:`, "utf8");
  const target = (1n << 64n) / (10000n * BigInt(nEvents));
  const buffer = Buffer.alloc(prefix.length + 20);
  prefix.copy(buffer, 0);
  for (let x = 0; ; x += 1) {
    const digits = String(x);
    buffer.write(digits, prefix.length, "ascii");
    const digest = hash("sha256", buffer.subarray(0, prefix.length + digits.length), "buffer");
    let head = 0n;
    for (let index = 0; index < 8; index += 1) head = (head << 8n) | BigInt(digest[index]);
    if (head < target) return x;
  }
}

class FakeD1 {
  constructor() {
    this.throttle = new Map();
    this.challenges = new Map();
    this.crashes = [];
    this.tweaks = [];
    this.failures = [];
    this.events = [];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      sql,
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        return db.exec(sql, args).rows[0] ?? null;
      },
      async run() {
        const result = db.exec(sql, args);
        return { success: true, meta: { changes: result.changes } };
      },
      async all() {
        return { results: db.exec(sql, args).rows };
      },
      _args: () => args,
    };
  }

  async batch(statements) {
    return statements.map((statement) => ({
      success: true,
      meta: { changes: this.exec(statement.sql, statement._args()).changes },
    }));
  }

  exec(sql, args) {
    if (sql.includes("INSERT INTO write_throttle")) {
      const [bucket, key, windowStart] = args;
      const id = `${bucket}\u0000${key}`;
      const previous = this.throttle.get(id);
      const count = previous && Number(previous.window_start) === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }
    if (sql.includes("count(*) AS recent FROM crash_reports")) {
      const [signature, model, since] = args;
      const recent = this.crashes.filter((row) => row.signature === signature
        && row.model === model && row.received_at > since).length;
      return { rows: [{ recent }], changes: 0 };
    }
    if (sql.includes("count(*) AS recent FROM operation_failures")) {
      const [pkg, since] = args;
      const recent = this.failures.filter((row) => row.pkg === pkg && row.received_at > since).length;
      return { rows: [{ recent }], changes: 0 };
    }
    if (sql.includes("INSERT INTO crash_reports")) {
      const [
        receivedAt, platform, cantaVersion, os, crashedAt, signature, stack,
        brand, rom, romVersion, sdk, model, codename,
      ] = args;
      this.crashes.push({
        id: this.crashes.length + 1,
        received_at: receivedAt,
        platform,
        canta_version: cantaVersion,
        os,
        crashed_at: crashedAt,
        signature,
        stack,
        brand,
        rom,
        rom_version: romVersion,
        sdk,
        model,
        codename,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO tweak_reports")) {
      const [
        receivedAt, platform, tweak, stage, outcome, code, level, configPath,
        entries, installed, diagnostics, output, cantaVersion,
        brand, rom, romVersion, sdk, model, codename,
      ] = args;
      this.tweaks.push({
        id: this.tweaks.length + 1,
        received_at: receivedAt,
        platform,
        tweak,
        stage,
        outcome,
        code,
        level,
        config_path: configPath,
        entries,
        installed,
        diagnostics,
        output,
        canta_version: cantaVersion,
        brand,
        rom,
        rom_version: romVersion,
        sdk,
        model,
        codename,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO operation_failures")) {
      const [
        receivedAt, platform, privilege, kind, pkg, status, message, reason, advice, systemApp,
        batchIndex, batchSize, androidUser, appVersion, cantaVersion,
        brand, rom, romVersion, sdk, model, codename,
      ] = args;
      this.failures.push({
        id: this.failures.length + 1,
        received_at: receivedAt,
        platform,
        privilege,
        kind,
        pkg,
        status,
        message,
        reason,
        advice,
        system_app: systemApp,
        batch_index: batchIndex,
        batch_size: batchSize,
        android_user: androidUser,
        app_version: appVersion,
        canta_version: cantaVersion,
        brand,
        rom,
        rom_version: romVersion,
        sdk,
        model,
        codename,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM telemetry_challenges")) {
      const [before] = args;
      let changes = 0;
      for (const [key, row] of [...this.challenges.entries()]) {
        if (row.created_at < before) {
          this.challenges.delete(key);
          changes += 1;
        }
      }
      return { rows: [], changes };
    }
    if (sql.includes("INSERT INTO telemetry_challenges")) {
      const [challenge, sig, createdAt] = args;
      this.challenges.set(challenge, { sig, created_at: createdAt, used_at: null });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT challenge FROM telemetry_challenges")) {
      const [challenge, sig, since] = args;
      const row = this.challenges.get(challenge);
      const ok = Boolean(row) && row.sig === sig && row.used_at === null && row.created_at > since;
      return { rows: ok ? [{ challenge }] : [], changes: 0 };
    }
    if (sql.includes("UPDATE telemetry_challenges SET used_at")) {
      const [usedAt, challenge, sig, since] = args;
      const row = this.challenges.get(challenge);
      const ok = Boolean(row) && row.sig === sig && row.used_at === null && row.created_at > since;
      if (!ok) return { rows: [], changes: 0 };
      row.used_at = usedAt;
      return { rows: [{ challenge }], changes: 1 };
    }
    if (sql.includes("INSERT INTO telemetry_events")) {
      const [receivedAt, platform, pkg, kind, cohortWeek, batchBucket, brand, rom, romVersion, sdk] = args;
      this.events.push({
        id: this.events.length + 1,
        received_at: receivedAt,
        platform,
        pkg,
        kind,
        cohort_week: cohortWeek,
        batch_bucket: batchBucket,
        brand,
        rom,
        rom_version: romVersion,
        sdk,
      });
      return { rows: [], changes: 1 };
    }
    return { rows: [], changes: 0 };
  }

  /** 直接铺几行历史（测每小时上限时绕开每分钟那道闸）。 */
  seedCrashes({ count, signature = "java.lang.IllegalStateException: Not an attached client", model = "SM-F9710", receivedAt = Date.now() }) {
    for (let index = 0; index < count; index += 1) {
      this.crashes.push({
        id: this.crashes.length + 1, received_at: utcMicros(receivedAt), platform: "android",
        canta_version: "4.3.0", os: "", crashed_at: "", signature, stack: "", brand: "unknown",
        rom: "unknown", rom_version: 0, sdk: 0, model, codename: "",
      });
    }
  }

  seedFailures({ count, pkg = "com.aistra.hail", receivedAt = Date.now() }) {
    for (let index = 0; index < count; index += 1) {
      this.failures.push({
        id: this.failures.length + 1, received_at: utcMicros(receivedAt), platform: "android",
        privilege: "", kind: "uninstall", pkg, status: 0, message: "", reason: "", advice: "",
        system_app: 0, batch_index: 0, batch_size: 0, android_user: 0, app_version: "",
        canta_version: "", brand: "unknown", rom: "unknown", rom_version: 0, sdk: 0, model: "",
        codename: "",
      });
    }
  }

  /** 整库拍平成一串字符串：隐私断言用。 */
  dump() {
    return JSON.stringify({
      crash: this.crashes,
      tweak: this.tweaks,
      failure: this.failures,
      events: this.events,
      challenges: [...this.challenges.entries()],
      throttle: [...this.throttle.entries()],
    });
  }
}

/** 客户端现在会发的一份载荷（`CrashReportPayload`，v=1）。 */
function crashReport(overrides = {}) {
  return {
    v: 1,
    platform: "android",
    cantaVersion: "4.3.48",
    os: "Android 15 (SDK 35)",
    crashedAt: "2026-12-16 01:02:03",
    signature: "java.lang.IllegalStateException: Not an attached client",
    stack: "java.lang.IllegalStateException: Not an attached client\n\tat rikka.shizuku...",
    device: { brand: "samsung", rom: "One UI", romVersion: 16, sdk: 36, model: "SM-F9710", codename: "b6q" },
    ...overrides,
  };
}

/** `TweakReport`（v=1）。 */
function tweakReport(overrides = {}) {
  return {
    v: 1,
    platform: "android",
    tweak: "xiaomi-audio-whitelist",
    stage: "run",
    outcome: "failed",
    code: "SET_FAIL",
    level: "1",
    configPath: "/data/system/trackefx_config.xml",
    entries: 3,
    installed: 2,
    diagnostics: "ro.product.mod_device=…\nro.miui.audio.x=…",
    output: "setprop failed",
    cantaVersion: "4.3.48",
    device: { brand: "xiaomi", rom: "HyperOS", romVersion: 2, sdk: 35, model: "23127PN0CC", codename: "aurora" },
    ...overrides,
  };
}

/** `FailureReport`（v=1）。 */
function failureReport(overrides = {}) {
  return {
    v: 1,
    platform: "android",
    privilege: "shizuku",
    kind: "uninstall",
    pkg: "com.aistra.hail",
    status: -2,
    message: "INSTALL_FAILED_UPDATE_INCOMPATIBLE",
    reason: "系统拒绝了这次卸载",
    advice: "换 Shizuku 通道再试",
    system: true,
    batchIndex: 0,
    batchSize: 3,
    user: 0,
    appVersion: "5.2.0",
    cantaVersion: "4.3.48",
    device: { brand: "samsung", rom: "One UI", romVersion: 16, sdk: 36, model: "SM-F9710", codename: "b6q" },
    ...overrides,
  };
}

/** 一份合法的事件载荷（客户端 `Payload`，v=1）。 */
function eventsPayload(overrides = {}) {
  return {
    v: 1,
    platform: "android",
    device: { brand: "samsung", rom: "One UI", romVersion: 16, sdk: 36 },
    events: [
      { e: "uninstalled", p: "com.google.android.apps.turbo", w: "2026-12-14", b: "2-10" },
      { e: "survived_reboot", p: "com.google.android.apps.turbo", w: "2026-12-14", b: "2-10" },
    ],
    ...overrides,
  };
}

function env(db, overrides = {}) {
  return { DB: db, ...overrides };
}

function call(db, { path, method = "POST", body, ip = IP, contentType = "application/json", headers = {} } = {}) {
  const all = { ...headers };
  if (contentType !== null) all["Content-Type"] = contentType;
  if (ip !== null) all["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers: all,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return telemetryExtraWrite(request, env(db));
}

/** 发一张 challenge 并解出 PoW，返回可以直接发 record 的正文。 */
async function solvedBatch(db, payload = eventsPayload()) {
  const issued = await (await call(db, { path: CHALLENGE, body: {} })).json();
  const text = JSON.stringify(payload);
  return { payload: text, challenge: issued.challenge, sig: issued.sig, x: solvePow(issued.challenge, text, payload.events.length) };
}

describe("routing", () => {
  it("answers null for a path it does not serve", async () => {
    const db = new FakeD1();
    for (const path of [
      "/api/v1/crash-report", "/api/v1/tweak-report", "/api/v1/operation-failure",
      "/api/v1/telemetry-challenge", "/api/v1/update-reports", "/rest/v1/rpc/crash_report", "/api/v1",
    ]) {
      expect(await call(db, { path, body: crashReport() })).toBeNull();
    }
    expect(db.crashes.length + db.tweaks.length + db.failures.length).toBe(0);
  });

  it("answers null on GET/HEAD — these tables have no read side", async () => {
    const db = new FakeD1();
    for (const path of [CRASH, TWEAK, FAILURE, CHALLENGE, EVENTS]) {
      for (const method of ["GET", "HEAD"]) {
        expect(await call(db, { path, method })).toBeNull();
      }
    }
  });

  it("answers 405 on a method it does not serve", async () => {
    const db = new FakeD1();
    for (const path of [CRASH, TWEAK, FAILURE, CHALLENGE, EVENTS]) {
      const response = await call(db, { path, method: "PUT", body: crashReport() });
      expect(response.status).toBe(405);
      expect(response.headers.get("Allow")).toBe("POST");
      expect(await response.json()).toEqual({ error: "method_not_allowed" });
    }
  });

  it("fails closed without D1", async () => {
    for (const path of [CRASH, TWEAK, FAILURE, CHALLENGE, EVENTS]) {
      const request = new Request(`https://edge.test${path}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP },
        body: JSON.stringify({ payload: JSON.stringify(crashReport()) }),
      });
      const response = await telemetryExtraWrite(request, {});
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "service_unavailable" });
    }
  });

  it("refuses a non-JSON body and one that does not parse", async () => {
    const db = new FakeD1();
    const wrongType = await call(db, { path: CRASH, body: crashReport(), contentType: "text/plain" });
    expect(wrongType.status).toBe(415);

    const broken = await call(db, { path: CRASH, contentType: "application/json", body: undefined });
    expect(broken.status).toBe(400);

    const notObject = await telemetryExtraWrite(new Request(`https://edge.test${CRASH}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP },
      body: "[1,2,3]",
    }), env(db));
    expect(notObject.status).toBe(400);
    expect(await notObject.json()).toEqual({ error: "invalid_body", field: "body" });
    expect(db.crashes.length).toBe(0);
  });
});

describe("crash reports", () => {
  it("stores the RPC shape {payload: \"<json text>\"} and answers {ok:true}", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: CRASH, body: { payload: JSON.stringify(crashReport()) } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.crashes.length).toBe(1);
    expect(db.crashes[0]).toMatchObject({
      platform: "android",
      canta_version: "4.3.48",
      os: "Android 15 (SDK 35)",
      crashed_at: "2026-12-16 01:02:03",
      signature: "java.lang.IllegalStateException: Not an attached client",
      brand: "samsung",
      rom: "One UI",
      rom_version: 16,
      sdk: 36,
      model: "SM-F9710",
      codename: "b6q",
    });
    expect(db.crashes[0].received_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}000Z$/);
    expect(db.crashes[0].received_at.length).toBe(27);
  });

  it("stores a bare JSON object body too", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: CRASH, body: crashReport({ platform: "desktop" }) });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.crashes[0].platform).toBe("desktop");
  });

  it("refuses a payload version other than 1", async () => {
    const db = new FakeD1();
    for (const v of [2, "abc", undefined]) {
      const response = await call(db, { path: CRASH, body: { payload: JSON.stringify(crashReport({ v })) } });
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({ ok: false, reason: "unsupported_payload_version" });
    }
    expect(db.crashes.length).toBe(0);
  });

  it("answers 400 for a payload that is not an object text, and for the payload field", async () => {
    const db = new FakeD1();
    for (const payload of [42, "", "{", "[]", null]) {
      const response = await call(db, { path: CRASH, body: { payload } });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "payload" });
    }
    expect(db.crashes.length).toBe(0);
  });

  it("refuses a payload text over 24000 characters", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: CRASH, body: { payload: JSON.stringify(crashReport({ stack: "s".repeat(24_001) })) } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, reason: "payload_too_large" });
    expect(db.crashes.length).toBe(0);
  });

  it("refuses a report without a signature", async () => {
    const db = new FakeD1();
    for (const signature of ["", "   "]) {
      const response = await call(db, { path: CRASH, body: crashReport({ signature }) });
      expect(await response.json()).toEqual({ ok: false, reason: "missing_signature" });
    }
    expect(db.crashes.length).toBe(0);
  });

  it("truncates with the same left() lengths as the PL/pgSQL function", async () => {
    const db = new FakeD1();
    const response = await call(db, {
      path: CRASH,
      body: crashReport({
        signature: `sig-${"x".repeat(400)}`,
        stack: "s".repeat(9000),
        os: "o".repeat(200),
        crashedAt: "c".repeat(60),
        cantaVersion: "v".repeat(60),
        device: { brand: "samsung", rom: "One UI", model: "m".repeat(120), codename: "k".repeat(120) },
      }),
    });

    expect(response.status).toBe(200);
    const row = db.crashes[0];
    expect(row.signature.length).toBe(200);
    expect(row.stack.length).toBe(8000);
    expect(row.os.length).toBe(120);
    expect(row.crashed_at.length).toBe(40);
    expect(row.canta_version.length).toBe(40);
    expect(row.model.length).toBe(80);
    expect(row.codename.length).toBe(80);
  });

  it("fills 'unknown' and the numeric defaults exactly like the original", async () => {
    const db = new FakeD1();
    const response = await call(db, {
      path: CRASH,
      body: { v: 1, signature: "java.lang.RuntimeException: boom" },
    });

    expect(response.status).toBe(200);
    expect(db.crashes[0]).toMatchObject({
      platform: "unknown",
      canta_version: "",
      os: "",
      crashed_at: "",
      stack: "",
      brand: "unknown",
      rom: "unknown",
      rom_version: 0,
      sdk: 0,
      model: "",
      codename: "",
    });
  });

  it("answers 400 for a field it cannot read", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [crashReport({ os: 3 }), "os"],
      [crashReport({ stack: { text: "x" } }), "stack"],
      [crashReport({ device: { brand: "samsung", sdk: "很高" } }), "device.sdk"],
      [crashReport({ device: "samsung" }), "device"],
    ]) {
      const response = await call(db, { path: CRASH, body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.crashes.length).toBe(0);
  });

  it("answers too_many_reports once the same signature+model already has 20 rows this hour", async () => {
    const db = new FakeD1();
    db.seedCrashes({ count: 20 });

    const response = await call(db, { path: CRASH, body: crashReport() });
    expect(await response.json()).toEqual({ ok: false, reason: "too_many_reports" });
    expect(db.crashes.length).toBe(20);

    // 换机型就是另一组，照收。
    const other = await call(db, { path: CRASH, body: crashReport({ device: { ...crashReport().device, model: "PHK110" } }) });
    expect(await other.json()).toEqual({ ok: true });
    expect(db.crashes.length).toBe(21);
  });

  it("keeps rows older than an hour out of the hourly cap", async () => {
    const db = new FakeD1();
    db.seedCrashes({ count: 20, receivedAt: Date.now() - 61 * 60 * 1000 });
    const response = await call(db, { path: CRASH, body: crashReport() });
    expect(await response.json()).toEqual({ ok: true });
  });
});

describe("tweak reports", () => {
  it("stores the report with every truncated field", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: TWEAK, body: { payload: JSON.stringify(tweakReport()) } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.tweaks[0]).toMatchObject({
      platform: "android",
      tweak: "xiaomi-audio-whitelist",
      stage: "run",
      outcome: "failed",
      code: "SET_FAIL",
      level: "1",
      config_path: "/data/system/trackefx_config.xml",
      entries: 3,
      installed: 2,
      canta_version: "4.3.48",
      brand: "xiaomi",
      rom: "HyperOS",
      rom_version: 2,
      sdk: 35,
      model: "23127PN0CC",
      codename: "aurora",
    });
    expect(db.tweaks[0].received_at.length).toBe(27);
  });

  it("answers 400 when stage / outcome / tweak are missing or outside the whitelist", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [tweakReport({ stage: undefined }), "stage"],
      [tweakReport({ stage: "installer" }), "stage"],
      [tweakReport({ outcome: "成功" }), "outcome"],
      [tweakReport({ tweak: "" }), "tweak"],
      [tweakReport({ tweak: 7 }), "tweak"],
    ]) {
      const response = await call(db, { path: TWEAK, body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.tweaks.length).toBe(0);
  });

  it("truncates diagnostics to 8000, output to 4000, code to 80, level to 40, path to 200, tweak to 60", async () => {
    const db = new FakeD1();
    const response = await call(db, {
      path: TWEAK,
      body: {
        v: 1,
        tweak: "t".repeat(80),
        stage: "read",
        outcome: "ok",
        code: "C".repeat(90),
        level: "l".repeat(50),
        configPath: "p".repeat(300),
        diagnostics: "d".repeat(9000),
        output: "o".repeat(5000),
      },
    });

    expect(response.status).toBe(200);
    const row = db.tweaks[0];
    expect(row.tweak.length).toBe(60);
    expect(row.code.length).toBe(80);
    expect(row.level.length).toBe(40);
    expect(row.config_path.length).toBe(200);
    expect(row.diagnostics.length).toBe(8000);
    expect(row.output.length).toBe(4000);
  });

  it("clamps entries and installed into 0..10000 like least(greatest(...))", async () => {
    const db = new FakeD1();
    await call(db, { path: TWEAK, body: tweakReport({ entries: 99_999, installed: -5 }) });
    expect(db.tweaks[0].entries).toBe(10000);
    expect(db.tweaks[0].installed).toBe(0);
  });

  it("refuses a payload text over 20000 characters", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: TWEAK, body: { payload: JSON.stringify(tweakReport({ output: "o".repeat(20_001) })) } });
    expect(await response.json()).toEqual({ ok: false, reason: "payload_too_large" });
    expect(db.tweaks.length).toBe(0);
  });

  it("answers 400 for a numeric field it cannot read", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [tweakReport({ entries: "三条" }), "entries"],
      [tweakReport({ installed: 1.5 }), "installed"],
      [tweakReport({ device: { ...tweakReport().device, romVersion: "很高" } }), "device.romVersion"],
    ]) {
      const response = await call(db, { path: TWEAK, body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
  });
});

describe("operation failures", () => {
  it("stores the report including the privilege route", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: FAILURE, body: { payload: JSON.stringify(failureReport()) } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.failures[0]).toMatchObject({
      platform: "android",
      privilege: "shizuku",
      kind: "uninstall",
      pkg: "com.aistra.hail",
      status: -2,
      message: "INSTALL_FAILED_UPDATE_INCOMPATIBLE",
      reason: "系统拒绝了这次卸载",
      advice: "换 Shizuku 通道再试",
      system_app: 1,
      batch_index: 0,
      batch_size: 3,
      android_user: 0,
      app_version: "5.2.0",
      canta_version: "4.3.48",
      model: "SM-F9710",
    });
    expect(db.failures[0].received_at.length).toBe(27);
  });

  it("keeps an unknown privilege as the empty string, like the case expression", async () => {
    const db = new FakeD1();
    await call(db, { path: FAILURE, body: failureReport({ privilege: "magisk" }) });
    expect(db.failures[0].privilege).toBe("");
  });

  it("answers 400 on a bad kind, and on an empty or over-long package name", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [failureReport({ kind: undefined }), "kind"],
      [failureReport({ kind: "freeze" }), "kind"],
      [failureReport({ pkg: "" }), "pkg"],
      [failureReport({ pkg: "a".repeat(201) }), "pkg"],
      [failureReport({ pkg: 42 }), "pkg"],
    ]) {
      const response = await call(db, { path: FAILURE, body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.failures.length).toBe(0);
  });

  it("truncates message / reason / advice to 400 and appVersion to 80", async () => {
    const db = new FakeD1();
    await call(db, {
      path: FAILURE,
      body: failureReport({
        message: "m".repeat(500),
        reason: "r".repeat(500),
        advice: "a".repeat(500),
        appVersion: "v".repeat(100),
        cantaVersion: "c".repeat(60),
      }),
    });
    const row = db.failures[0];
    expect(row.message.length).toBe(400);
    expect(row.reason.length).toBe(400);
    expect(row.advice.length).toBe(400);
    expect(row.app_version.length).toBe(80);
    expect(row.canta_version.length).toBe(40);
  });

  it("reads the 'system' flag the way PostgreSQL casts a boolean", async () => {
    const db = new FakeD1();
    for (const [system, expected] of [[true, 1], ["t", 1], ["1", 1], [false, 0], ["no", 0], [0, 0]]) {
      await call(db, { path: FAILURE, body: failureReport({ system }) });
      expect(db.failures.at(-1).system_app).toBe(expected);
    }
    const bad = await call(db, { path: FAILURE, body: failureReport({ system: "也许" }) });
    expect(bad.status).toBe(400);
    expect(await bad.json()).toEqual({ error: "invalid_body", field: "system" });
  });

  it("answers too_many_reports once one package already has 60 rows this hour", async () => {
    const db = new FakeD1();
    db.seedFailures({ count: 60 });

    const response = await call(db, { path: FAILURE, body: failureReport() });
    expect(await response.json()).toEqual({ ok: false, reason: "too_many_reports" });
    expect(db.failures.length).toBe(60);

    const other = await call(db, { path: FAILURE, body: failureReport({ pkg: "com.miui.audio" }) });
    expect(await other.json()).toEqual({ ok: true });
  });

  it("answers 400 for a field it cannot read", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [failureReport({ status: "未知" }), "status"],
      [failureReport({ batchSize: 1.5 }), "batchSize"],
      [failureReport({ user: "0号" }), "user"],
      [failureReport({ device: { ...failureReport().device, sdk: "很高" } }), "device.sdk"],
    ]) {
      const response = await call(db, { path: FAILURE, body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
  });
});

describe("challenge", () => {
  it("issues a single-use challenge with its sig", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: CHALLENGE, body: {} });

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.challenge).toMatch(/^[0-9a-f]{64}$/);
    expect(body.sig).toMatch(/^[0-9a-f]{32}$/);
    // sig 就是 sha256(challenge || 'canta') 的前 32 位，照原文算。
    expect(body.sig).toBe(sha256Hex(`${body.challenge}canta`).slice(0, 32));
    expect(db.challenges.get(body.challenge)).toMatchObject({ sig: body.sig, used_at: null });
    expect(db.challenges.get(body.challenge).created_at.length).toBe(27);
  });

  it("sweeps challenges older than an hour and keeps fresh ones", async () => {
    const db = new FakeD1();
    const old = "a".repeat(64);
    const fresh = "b".repeat(64);
    db.challenges.set(old, { sig: "s", created_at: utcMicros(Date.now() - 61 * 60 * 1000), used_at: null });
    db.challenges.set(fresh, { sig: "s", created_at: utcMicros(Date.now() - 5 * 60 * 1000), used_at: null });

    await call(db, { path: CHALLENGE, body: {} });
    expect(db.challenges.has(old)).toBe(false);
    expect(db.challenges.has(fresh)).toBe(true);
  });

  it("does not need a body or a media type", async () => {
    const db = new FakeD1();
    const response = await call(db, { path: CHALLENGE, contentType: null });
    expect(response.status).toBe(200);
    expect((await response.json()).challenge).toHaveLength(64);
  });
});

describe("record", () => {
  it("accepts a solved batch, stores every event and burns the challenge", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);

    const response = await call(db, { path: EVENTS, body: batch });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true, accepted: 2 });

    expect(db.events.length).toBe(2);
    expect(db.events[0]).toMatchObject({
      platform: "android",
      pkg: "com.google.android.apps.turbo",
      kind: "uninstalled",
      cohort_week: "2026-12-14",
      batch_bucket: "2-10",
      brand: "samsung",
      rom: "One UI",
      rom_version: 16,
      sdk: 36,
    });
    expect(db.events.every((row) => row.received_at.length === 27)).toBe(true);
    expect(db.challenges.get(batch.challenge).used_at).not.toBeNull();
  });

  it("answers 400 when an argument is missing", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);
    for (const [patch, field] of [
      [{ payload: undefined }, "payload"],
      [{ payload: "" }, "payload"],
      [{ challenge: undefined }, "challenge"],
      [{ sig: "" }, "sig"],
      [{ x: undefined }, "x"],
      [{ x: "一半" }, "x"],
      [{ x: 1.5 }, "x"],
    ]) {
      const response = await call(db, { path: EVENTS, body: { ...batch, ...patch } });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.events.length).toBe(0);
  });

  it("refuses an unknown, mismatched, reused or expired challenge", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);

    const unknown = await call(db, { path: EVENTS, body: { ...batch, challenge: "c".repeat(64) } });
    expect(await unknown.json()).toEqual({ ok: false, reason: "invalid_challenge" });

    const wrongSig = await call(db, { path: EVENTS, body: { ...batch, sig: "0".repeat(32) } });
    expect(await wrongSig.json()).toEqual({ ok: false, reason: "invalid_challenge" });

    expect((await call(db, { path: EVENTS, body: batch })).status).toBe(200);

    const reused = await call(db, { path: EVENTS, body: batch });
    expect(await reused.json()).toEqual({ ok: false, reason: "invalid_challenge" });
    expect(db.events.length).toBe(2);

    // 十年前的 challenge：原文 `created_at < now() - 10 minutes` 即拒。
    const stale = "d".repeat(64);
    db.challenges.set(stale, { sig: "e".repeat(32), created_at: utcMicros(Date.now() - 11 * 60 * 1000), used_at: null });
    const text = JSON.stringify(eventsPayload());
    const expired = await call(db, {
      path: EVENTS,
      body: { payload: text, challenge: stale, sig: "e".repeat(32), x: solvePow(stale, text, 2) },
    });
    expect(await expired.json()).toEqual({ ok: false, reason: "invalid_challenge" });
  });

  it("refuses an unsupported version and a bad event count without burning the challenge", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);

    const wrongVersion = await call(db, { path: EVENTS, body: { ...batch, payload: JSON.stringify(eventsPayload({ v: 2 })) } });
    expect(await wrongVersion.json()).toEqual({ ok: false, reason: "unsupported_payload_version" });

    const none = await call(db, { path: EVENTS, body: { ...batch, payload: JSON.stringify(eventsPayload({ events: [] })) } });
    expect(await none.json()).toEqual({ ok: false, reason: "bad_event_count" });

    const many = await call(db, {
      path: EVENTS,
      body: { ...batch, payload: JSON.stringify(eventsPayload({ events: Array.from({ length: 251 }, () => ({ e: "uninstalled", p: "p", w: "2026-12-14", b: "1" })) })) },
    });
    expect(await many.json()).toEqual({ ok: false, reason: "bad_event_count" });

    expect(db.challenges.get(batch.challenge).used_at).toBeNull();
    expect(db.events.length).toBe(0);
  });

  it("refuses a proof of work that does not check out", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);
    const wrong = await call(db, { path: EVENTS, body: { ...batch, x: batch.x + 1 } });
    expect(await wrong.json()).toEqual({ ok: false, reason: "proof_of_work_failed" });
    expect(db.events.length).toBe(0);
    expect(db.challenges.get(batch.challenge).used_at).toBeNull();
  });

  it("refuses an event value the table would reject, the way the exception handler does", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);
    const payload = JSON.stringify(eventsPayload({ events: [{ e: "frozen", p: "p", w: "2026-12-14", b: "1" }] }));
    const response = await call(db, {
      path: EVENTS,
      body: { ...batch, payload, x: solvePow(batch.challenge, payload, 1) },
    });
    expect(await response.json()).toEqual({ ok: false, reason: "invalid_event_value" });

    const badDate = JSON.stringify(eventsPayload({ events: [{ e: "uninstalled", p: "p", w: "上周", b: "1" }] }));
    const dated = await call(db, {
      path: EVENTS,
      body: { ...batch, payload: badDate, x: solvePow(batch.challenge, badDate, 1) },
    });
    expect(await dated.json()).toEqual({ ok: false, reason: "invalid_event_value" });
    expect(db.events.length).toBe(0);
  });

  it("drops events without all four keys, and refuses the batch when none is left", async () => {
    const db = new FakeD1();
    const batch = await solvedBatch(db);
    const partial = JSON.stringify(eventsPayload({ events: [
      { e: "uninstalled", p: "keep.me", w: "2026-12-14", b: "1" },
      { e: "uninstalled", p: "no.week" },
    ] }));
    const mixed = await call(db, { path: EVENTS, body: { ...batch, payload: partial, x: solvePow(batch.challenge, partial, 2) } });
    expect(await mixed.json()).toEqual({ ok: true, accepted: 1 });
    expect(db.events.map((row) => row.pkg)).toEqual(["keep.me"]);

    const onlyBroken = JSON.stringify(eventsPayload({ events: [{ e: "uninstalled", p: "no.bucket", w: "2026-12-14" }] }));
    // 换一张挑战：上一发已经把那张烧掉了（一次性）。
    const fresh = await solvedBatch(db);
    const refused = await call(db, {
      path: EVENTS,
      body: { ...fresh, payload: onlyBroken, x: solvePow(fresh.challenge, onlyBroken, 1) },
    });
    expect(await refused.json()).toEqual({ ok: false, reason: "no_usable_events" });
  });

  it("accepts the full 250-event batch and writes it in several D1 batches", async () => {
    const db = new FakeD1();
    const events = Array.from({ length: 250 }, (_, index) => ({ e: "uninstalled", p: `pkg.${index}`, w: "2026-12-14", b: "11+" }));
    const batch = await solvedBatch(db, eventsPayload({ events }));
    const response = await call(db, { path: EVENTS, body: batch });
    expect(await response.json()).toEqual({ ok: true, accepted: 250 });
    expect(db.events.length).toBe(250);
    expect(db.events.map((row) => row.pkg)).toEqual(events.map((event) => event.p));
  }, 30_000);
});

describe("rate limiting", () => {
  const routes = [
    [CRASH, () => ({ payload: JSON.stringify(crashReport()) })],
    [TWEAK, () => ({ payload: JSON.stringify(tweakReport()) })],
    [FAILURE, () => ({ payload: JSON.stringify(failureReport()) })],
    [CHALLENGE, () => ({})],
  ];

  for (const [path, body] of routes) {
    it(`answers 429 on the 31st request in the same minute from one IP (${path})`, async () => {
      vi.useFakeTimers({ toFake: ["Date"] });
      vi.setSystemTime(new Date("2027-01-02T00:00:00.000Z"));
      try {
        const db = new FakeD1();
        for (let index = 0; index < 30; index += 1) {
          const ok = await call(db, { path, body: body() });
          expect(ok.status).toBe(200);
        }

        const limited = await call(db, { path, body: body() });
        expect(limited.status).toBe(429);
        const payload = await limited.json();
        expect(payload.error).toBe("rate_limited");
        expect(payload.retryAfter).toBeGreaterThanOrEqual(1);
        expect(payload.retryAfter).toBeLessThanOrEqual(60);

        // 另一个出口 IP 不受这条闸影响。
        expect((await call(db, { path, body: body(), ip: "198.51.100.9" })).status).toBe(200);
      } finally {
        vi.useRealTimers();
      }
    });
  }

  it("answers 429 on the 31st batch in the same minute from one IP", async () => {
    // **冻结时钟**：这条测的是「同一分钟内第 31 批被拒」。以前它读真实 `Date.now()`，
    // 只要那 30 次循环跨过一次分钟边界，计数器就重置、第 31 次得到 200 —— 2026-12-16 在 CI 上真的红过一次。
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-16T00:00:00.000Z"));
    try {
    const db = new FakeD1();
    const batch = await solvedBatch(db);
    // 同一份正文重复发：PoW 只在挑战那一步被烧，这里只量限速。
    for (let index = 0; index < 30; index += 1) {
      const response = await call(db, { path: EVENTS, body: batch });
      expect(response.status).toBe(200);
    }
    const limited = await call(db, { path: EVENTS, body: batch });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("privacy", () => {
  it("never stores the token, the device key, the publishable key or the plain IP", async () => {
    const db = new FakeD1();
    const secret = { ...SECRET_HEADERS };
    const tainted = { token: TOKEN, deviceKey: DEVICE_KEY, account: TOKEN };

    await call(db, { path: CRASH, body: { ...crashReport(), ...tainted }, headers: secret });
    await call(db, { path: TWEAK, body: { ...tweakReport(), ...tainted }, headers: secret });
    await call(db, { path: FAILURE, body: { ...failureReport(), ...tainted }, headers: secret });
    const batch = await solvedBatch(db, eventsPayload({ ...tainted }));
    await call(db, { path: EVENTS, body: batch, headers: secret });

    const dump = db.dump();
    expect(dump).not.toContain(TOKEN);
    expect(dump).not.toContain(DEVICE_KEY);
    expect(dump).not.toContain("probe-publishable-key");
    // 限速 key 是 IP 的散列，明文地址不进库。
    expect(dump).not.toContain(IP);
    expect(dump).toContain("iph:");
    // 反过来确认这几张表真的有行，否则上面的断言是空过的。
    expect(db.crashes.length).toBe(1);
    expect(db.tweaks.length).toBe(1);
    expect(db.failures.length).toBe(1);
    expect(db.events.length).toBe(2);
  });

  it("keys the throttle by the hashed IP only, under one bucket per route", async () => {
    const db = new FakeD1();
    await call(db, { path: CRASH, body: crashReport(), headers: SECRET_HEADERS });
    await call(db, { path: TWEAK, body: tweakReport() });
    await call(db, { path: FAILURE, body: failureReport() });

    const buckets = [...db.throttle.keys()].map((id) => id.split("\u0000")[0]);
    expect(buckets).toEqual(["crash_report", "tweak_report", "operation_failure"]);
    for (const id of db.throttle.keys()) {
      const key = id.split("\u0000")[1];
      expect(key).toMatch(/^iph:[0-9a-f]{32}$/);
    }
  });
});
