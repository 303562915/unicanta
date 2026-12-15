// 更新诊断上报写侧（edge/src/telemetry-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js / post-write.test.js 里那个同源，是「协议/状态机替身」，不是
// SQLite 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束或视图。
import { describe, expect, it } from "vitest";

import { telemetryWrite } from "./telemetry-write.js";

const REPORTS = "/api/v1/update-reports";
const IP = "203.0.113.7";

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

class FakeD1 {
  constructor() {
    this.throttle = new Map();
    this.reports = [];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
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
      _sql: sql,
      _args: () => args,
    };
  }

  async batch(statements) {
    return statements.map((statement) => ({
      success: true,
      meta: { changes: this.exec(statement._sql, statement._args()).changes },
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
    if (sql.includes("count(*) AS recent FROM update_reports")) {
      const [stage, code, model, since] = args;
      const recent = this.reports.filter((row) => row.stage === stage && row.code === code
        && row.model === model && row.received_at > since).length;
      return { rows: [{ recent }], changes: 0 };
    }
    if (sql.includes("INSERT INTO update_reports")) {
      const [
        receivedAt, platform, stage, outcome, channel, version, code, reason, detail,
        progress, bytes, elapsedMs, cantaVersion, brand, rom, romVersion, sdk, model, codename,
      ] = args;
      this.reports.push({
        id: this.reports.length + 1,
        received_at: receivedAt, platform, stage, outcome, channel, version, code, reason, detail,
        progress, bytes, elapsed_ms: elapsedMs, canta_version: cantaVersion, brand, rom,
        rom_version: romVersion, sdk, model, codename,
      });
      return { rows: [], changes: 1 };
    }
    return { rows: [], changes: 0 };
  }

  /** 直接铺几行历史上报（用来测每小时上限，绕开每分钟那道闸）。 */
  seedReports({ count = 1, stage = "install", code = "REFUSED_ALL_ROUTES", model = "SM-F9710", receivedAt = Date.now() } = {}) {
    for (let index = 0; index < count; index += 1) {
      this.reports.push({
        id: this.reports.length + 1,
        received_at: utcMicros(receivedAt), platform: "android", stage, outcome: "failed",
        channel: "dev", version: "4.3.0", code, reason: "", detail: "", progress: -1,
        bytes: 0, elapsed_ms: 0, canta_version: "4.3.0", brand: "unknown", rom: "unknown",
        rom_version: 0, sdk: 0, model, codename: "",
      });
    }
    return count;
  }
}

/** 一份客户端现在会发的载荷（`UpdateReport.kt`，v=1）。 */
function report(overrides = {}) {
  return {
    v: 1,
    platform: "android",
    stage: "install",
    outcome: "failed",
    channel: "dev",
    version: "4.3.0 (dev 239)",
    code: "REFUSED_ALL_ROUTES",
    reason: "四条通道都装不上",
    detail: "Shizuku·临时目录：INSTALL_FAILED_UPDATE_INCOMPATIBLE",
    progress: -1,
    bytes: 0,
    elapsedMs: 1_200,
    cantaVersion: "4.3.0",
    device: { brand: "samsung", rom: "One UI", romVersion: 16, sdk: 36, model: "SM-F9710", codename: "b6q" },
    ...overrides,
  };
}

function env(db, overrides = {}) {
  return { DB: db, ...overrides };
}

function call(db, { path = REPORTS, method = "POST", body, ip = IP, contentType = "application/json", headers = {} } = {}) {
  const all = { ...headers };
  if (contentType !== null) all["Content-Type"] = contentType;
  if (ip !== null) all["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers: all,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return telemetryWrite(request, env(db));
}

describe("update report route", () => {
  it("answers null for a path it does not serve", async () => {
    const db = new FakeD1();
    for (const path of ["/api/v1/update-report", "/api/v1/comments", "/rest/v1/rpc/update_report", "/api/v1"]) {
      expect(await call(db, { path, body: report() })).toBeNull();
    }
    expect(db.reports.length).toBe(0);
  });

  it("answers null on GET/HEAD — this table has no read side", async () => {
    const db = new FakeD1();
    for (const method of ["GET", "HEAD"]) {
      expect(await call(db, { method })).toBeNull();
    }
  });

  it("answers 405 on a method it does not serve", async () => {
    const db = new FakeD1();
    const response = await call(db, { method: "PUT", body: report() });
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
    expect(await response.json()).toEqual({ error: "method_not_allowed" });
  });

  it("refuses a body that is not JSON, one that does not parse, and one that is not an object", async () => {
    const db = new FakeD1();

    const wrongType = await call(db, { body: report(), contentType: "text/plain" });
    expect(wrongType.status).toBe(415);
    expect(await wrongType.json()).toEqual({ error: "unsupported_media_type" });

    const broken = await call(db, { contentType: "application/json", body: undefined });
    // 没有 body 时 Request 根本没有内容：读出空串，JSON.parse 失败。
    expect(broken.status).toBe(400);

    const notObject = await telemetryWrite(new Request(`https://edge.test${REPORTS}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP },
      body: "[1,2,3]",
    }), env(db));
    expect(notObject.status).toBe(400);
    expect(await notObject.json()).toEqual({ error: "invalid_body", field: "body" });

    expect(db.reports.length).toBe(0);
  });

  it("fails closed without D1", async () => {
    const response = await telemetryWrite(new Request(`https://edge.test${REPORTS}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP },
      body: JSON.stringify(report()),
    }), {});
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "service_unavailable" });
  });
});

describe("writing one report", () => {
  it("stores the RPC shape {payload: \"<json text>\"} and answers {ok:true}", async () => {
    const db = new FakeD1();
    const response = await call(db, { body: { payload: JSON.stringify(report()) } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.reports.length).toBe(1);
    expect(db.reports[0]).toMatchObject({
      platform: "android",
      stage: "install",
      outcome: "failed",
      channel: "dev",
      version: "4.3.0 (dev 239)",
      code: "REFUSED_ALL_ROUTES",
      reason: "四条通道都装不上",
      progress: -1,
      bytes: 0,
      elapsed_ms: 1_200,
      canta_version: "4.3.0",
      brand: "samsung",
      rom: "One UI",
      rom_version: 16,
      sdk: 36,
      model: "SM-F9710",
      codename: "b6q",
    });
    // 时间列必须是 0007 那种定长 UTC 微秒。
    expect(db.reports[0].received_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}000Z$/);
    expect(db.reports[0].received_at.length).toBe(27);
  });

  it("stores a bare JSON object body too, without needing a token", async () => {
    const db = new FakeD1();
    const response = await call(db, { body: report({ stage: "check", outcome: "ok", code: "RATE_LIMITED" }) });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.reports.length).toBe(1);
    expect(db.reports[0]).toMatchObject({ stage: "check", outcome: "ok", code: "RATE_LIMITED" });
  });

  it("refuses a payload version other than 1 with 200 {ok:false,reason}", async () => {
    const db = new FakeD1();
    for (const v of [2, "abc", undefined]) {
      const response = await call(db, { body: { payload: JSON.stringify(report({ v })) } });
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({ ok: false, reason: "unsupported_payload_version" });
    }
    expect(db.reports.length).toBe(0);
  });

  it("answers 400 when stage is missing or outside the whitelist", async () => {
    const db = new FakeD1();
    for (const stage of [undefined, "", "installer", 3]) {
      const response = await call(db, { body: report({ stage }) });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "stage" });
    }
    expect(db.reports.length).toBe(0);
  });

  it("answers 400 on an outcome outside the whitelist", async () => {
    const db = new FakeD1();
    for (const outcome of [undefined, "成功", "FAILED"]) {
      const response = await call(db, { body: report({ outcome }) });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "outcome" });
    }
    expect(db.reports.length).toBe(0);
  });

  it("answers 400 when the payload field is not a JSON object text", async () => {
    const db = new FakeD1();
    for (const payload of [42, "", "{", "[]", null]) {
      const response = await call(db, { body: { payload } });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "payload" });
    }
    expect(db.reports.length).toBe(0);
  });

  it("truncates reason to 400 and detail to 2000 characters, and code to 80", async () => {
    const db = new FakeD1();
    const response = await call(db, {
      body: report({ reason: "坏".repeat(500), detail: "d".repeat(2500), code: "C".repeat(90) }),
    });

    expect(response.status).toBe(200);
    const row = db.reports[0];
    expect(row.reason.length).toBe(400);
    expect(row.detail.length).toBe(2000);
    expect(row.code.length).toBe(80);
  });

  it("refuses a payload text over 20000 characters as a business refusal", async () => {
    const db = new FakeD1();
    const response = await call(db, { body: { payload: JSON.stringify(report({ detail: "d".repeat(20_001) })) } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, reason: "payload_too_large" });
    expect(db.reports.length).toBe(0);
  });

  it("fills 'unknown' and the numeric defaults exactly like the PL/pgSQL function", async () => {
    const db = new FakeD1();
    const response = await call(db, {
      body: { v: 1, stage: "download", outcome: "failed" },
    });

    expect(response.status).toBe(200);
    expect(db.reports[0]).toMatchObject({
      platform: "unknown",
      channel: "",
      version: "",
      code: "",
      reason: "",
      detail: "",
      progress: -1,
      bytes: 0,
      elapsed_ms: 0,
      canta_version: "",
      brand: "unknown",
      rom: "unknown",
      rom_version: 0,
      sdk: 0,
      model: "",
      codename: "",
    });
  });

  it("answers 400 for a numeric field it cannot read", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [report({ progress: "一半" }), "progress"],
      [report({ bytes: 1.5 }), "bytes"],
      [report({ elapsedMs: "unknown" }), "elapsedMs"],
      [report({ device: { brand: "samsung", rom: "One UI", sdk: "很高" } }), "device.sdk"],
    ]) {
      const response = await call(db, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.reports.length).toBe(0);
  });

  it("answers too_many_reports once one stage+code+model already has 120 rows this hour", async () => {
    const db = new FakeD1();
    db.seedReports({ count: 120 });

    const response = await call(db, { body: report() });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, reason: "too_many_reports" });
    expect(db.reports.length).toBe(120);

    // 换了阶段就是另一组，照收。
    const other = await call(db, { body: report({ stage: "check" }) });
    expect(await other.json()).toEqual({ ok: true });
    expect(db.reports.length).toBe(121);
  });

  it("keeps the hourly rows out of the count once they are older than an hour", async () => {
    const db = new FakeD1();
    db.seedReports({ count: 120, receivedAt: Date.now() - 61 * 60 * 1000 });

    const response = await call(db, { body: report() });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.reports.length).toBe(121);
  });

  it("rate limits the 31st report in the same minute from one IP", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, { body: report({ elapsedMs: index }) });
      expect(ok.status).toBe(200);
    }
    expect(db.reports.length).toBe(30);

    const limited = await call(db, { body: report() });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
    expect(db.reports.length).toBe(30);

    // 另一个出口 IP 不受这条闸影响。
    const otherIp = await call(db, { body: report(), ip: "198.51.100.9" });
    expect(otherIp.status).toBe(200);
  });

  it("keys the throttle by IP, so a rotating token cannot get round it", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, { body: report(), headers: { Authorization: `Bearer token-${index}`, apikey: `key-${index}` } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, { body: report(), headers: { Authorization: "Bearer token-elsewhere" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("queues the throttle row under the update_report bucket", async () => {
    const db = new FakeD1();
    await call(db, { body: report() });
    expect([...db.throttle.keys()]).toEqual([`update_report\u0000ip:${IP}`]);
  });
});
