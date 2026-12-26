import { describe, expect, it } from "vitest";
import { loadAiDeletionContext, queueAiJob } from "./chat-ai.js";

function contextDb({ shares = [], records = [], fail = false } = {}) {
  const calls = [];
  return {
    calls,
    prepare(sql) {
      return {
        bind(...args) {
          calls.push({ sql, args });
          return {
            async all() {
              if (fail) throw new Error("fixture D1 unavailable");
              if (sql.includes("FROM messages")) return { results: shares };
              const requester = String(args[0] ?? "");
              const shared = new Set(args.slice(1).map(String));
              return {
                results: records.filter((row) => String(row.owner) === requester
                  || (sql.includes("is_public = 1") && shared.has(String(row.owner)) && Number(row.is_public) === 1)),
              };
            },
          };
        },
      };
    },
  };
}

describe("chat AI deletion-record context", () => {
  it("loads the asker's private record and only deletion cards shared in this group", async () => {
    const db = contextDb({
      shares: [
        { sender: "30", body: JSON.stringify({ k: "app", t: "30" }) },
        { sender: "20", body: JSON.stringify({ k: "deletion", t: "20" }) },
        { sender: "20", body: JSON.stringify({ k: "deletion", t: "20" }) },
        { sender: "99", body: JSON.stringify({ k: "deletion", t: "40" }) },
        { sender: "30", body: JSON.stringify({ k: "deletion", t: "not-an-owner" }) },
        { sender: "99", body: JSON.stringify({ k: "deletion", t: "30" }) },
      ],
      records: [
        {
          owner: "10", uninstall_json: '["com.vendor.launcher","not a package"]',
          frozen_json: '["com.vendor.assistant"]', brand: "Google", rom: "aosp",
          rom_version: 35, model: "Pixel fixture", codename: "fixture",
        },
        {
          owner: "20", uninstall_json: '["com.vendor.share"]', frozen_json: "[]", is_public: 1,
          brand: "Vendor", rom: "custom", rom_version: 34, model: "Other fixture", codename: "other",
        },
        { owner: "30", uninstall_json: '["com.wrong.app"]', frozen_json: "[]" },
      ],
    });

    const result = await loadAiDeletionContext({ DB: db }, 18, "10");

    expect(db.calls).toHaveLength(2);
    expect(db.calls[0].args).toEqual([18]);
    expect(db.calls[1].args).toEqual(["10", "20"]);
    expect(db.calls[1].sql).toContain("owner = ? OR (owner IN (?) AND is_public = 1)");
    expect(result).toContain("提问者本人卸载记录 owner=10");
    expect(result).toContain("com.vendor.launcher");
    expect(result).toContain("停用包名：com.vendor.assistant");
    expect(result).toContain("群内已分享记录 owner=20");
    expect(result).toContain("com.vendor.share");
    expect(result).not.toContain("com.wrong.app");
    expect(result).not.toContain("not a package");
  });

  it("does not present a shared record as the asker's own record", async () => {
    const db = contextDb({
      shares: [{ sender: "20", body: JSON.stringify({ k: "deletion", t: "20" }) }],
      records: [{ owner: "20", uninstall_json: '["com.vendor.shared"]', frozen_json: "[]", is_public: 1 }],
    });

    const result = await loadAiDeletionContext({ DB: db }, 18, "10");

    expect(result).toContain("提问者本人卸载记录 owner=10】没有找到上传记录");
    expect(result).toContain("备份与恢复");
    expect(result).toContain("同步到云端");
    expect(result).toContain("群内已分享记录 owner=20");
    expect(result).toContain("不得用群友清单代替");
  });

  it("explains when neither own nor shared records exist", async () => {
    const result = await loadAiDeletionContext({ DB: contextDb() }, 18, "10");

    expect(result).toContain("提问者本人还没有上传卸载/停用记录");
    expect(result).toContain("备份与恢复");
    expect(result).toContain("同步到云端");
    expect(result).toContain("不要根据其他机型猜具体包名");
  });

  it("keeps the asker's own private record while excluding private records of others", async () => {
    const db = contextDb({
      shares: [{ sender: "20", body: JSON.stringify({ k: "deletion", t: "20" }) }],
      records: [
        { owner: "10", uninstall_json: '["com.asker.private"]', frozen_json: "[]", is_public: 0 },
        { owner: "20", uninstall_json: '["com.other.private"]', frozen_json: "[]", is_public: 0 },
      ],
    });

    const result = await loadAiDeletionContext({ DB: db }, 18, "10");

    expect(result).toContain("com.asker.private");
    expect(result).not.toContain("com.other.private");
  });

  it("bounds large records while keeping the model instruction footer", async () => {
    const uninstall = Array.from({ length: 4000 }, (_, i) => `com.vendor.application${i}`);
    const db = contextDb({
      records: [{ owner: "10", uninstall_json: JSON.stringify(uninstall), frozen_json: "[]" }],
    });

    const result = await loadAiDeletionContext({ DB: db }, 18, "10");

    expect(result.length).toBeLessThanOrEqual(24_000);
    expect(result).toContain("记录较长，名单内容已截断");
    expect(result).toContain("没有明确包名依据时说明不确定，不编造");
  });

  it("fails soft with an explicit lookup status when D1 is unavailable", async () => {
    const result = await loadAiDeletionContext({ DB: contextDb({ fail: true }) }, 18, "10");

    expect(result).toContain("D1 记录读取暂时失败");
    expect(result).toContain("备份与恢复");
    expect(result).toContain("不要推测具体包名");
  });

  it("does not query records for an invalid requester id", async () => {
    const db = contextDb();
    const result = await loadAiDeletionContext({ DB: db }, 18, "someone");

    expect(db.calls).toHaveLength(0);
    expect(result).toContain("提问者身份号格式无效");
  });
});
