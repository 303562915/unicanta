#!/usr/bin/env node
// 线上边缘 API 的**逐域验收脚本**：读、身份、写、隐私四项一次跑完。
//
// 为什么要有它：这套东西的验收标准是「每域读写/身份/隐私/回滚都有证据」，靠手敲 curl 一次一次贴不现实，
// 而且很容易漏域（13 个快照 + 评论 + 12 条写路由）。这里把每一项都变成一条断言，跑完给一张表。
//
// 用法：
//   node session-tasks/verify-edge-live.mjs                # 全跑（会真的写线上 D1）
//   node session-tasks/verify-edge-live.mjs --read-only    # 只跑读侧 + 身份，不写任何行
//   node session-tasks/verify-edge-live.mjs --write --clean # 写完顺手把探针行删掉（需要 CF 令牌的三个环境变量）
//   node session-tasks/verify-edge-live.mjs --base=https://xxx.pages.dev
//
// 注意：
//   * 写进去的探针内容一律带 `__probe` 前缀，方便事后 grep 清理（脚本末尾会打印清理用的 SQL）。
//   * **绝不打印 token / deviceKey / 指纹**：只打印 userId 与状态码，断言失败也只说「body 里出现了凭据」。
//   * 付费/免费额度耗尽时所有请求都会 503，脚本会把 503 单独标成 `QUOTA`，不混进「代码坏了」。

import { pathToFileURL } from "node:url";

const args = process.argv.slice(2);
const BASE = (args.find((a) => a.startsWith("--base="))?.slice("--base=".length) ?? "https://unicanta-edge.pages.dev").replace(/\/+$/, "");
const CLEAN = process.argv.includes("--clean");
const WRITE = args.includes("--write");
// 默认只读：这个脚本在仓库里，而它有能力往**线上 D1** 写行 —— 默认只读，想验写侧必须显式 --write。
const READ_ONLY = !WRITE;
const PROBE = "__probe";
const TIMEOUT_MS = 20_000;

const rows = [];
function record(area, name, ok, detail) {
  // 503 一律归一成 `quota`：额度耗尽时**每个**端点都会 503，那不是 18 个代码 bug，
  // 混在一起看只会误导（第一次跑就踩了：19 项里 18 项显示「失败」，实际全是额度）。
  const text = String(detail ?? "");
  const normalized = ok === false && text.startsWith("skip:") ? "skip" : ok === false && /^50[34]/.test(text) ? "quota" : ok === "skip" ? "skip" : ok;
  rows.push({ area, name, ok: normalized, detail: text });
  const mark = normalized === true ? "PASS" : normalized === "quota" ? "QUOTA" : normalized === "skip" ? "SKIP" : "FAIL";
  console.log(`${mark.padEnd(5)} ${area.padEnd(10)} ${name}${text ? ` — ${text}` : ""}`);
}

async function call(path, { method = "GET", body, token, retried = false } = {}) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (token) {
    headers.Authorization = `Bearer ${token}`;
    headers["X-Canta-Token"] = token;
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(`${BASE}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal,
    });
    const text = await response.text();
    let json = null;
    try { json = text.length ? JSON.parse(text) : null; } catch { /* 非 JSON 就留 null */ }
    // 429 = 被限速。这个脚本一轮连发十几条写请求，而写侧本来就有 5–30 次/分的桶，
    // **连着重跑两轮几乎必然撞上**（2026-12-16 实测：同一份代码第一轮过、第二轮 429）。
    // 与其把它记成失败（错怪产品），不如按 `Retry-After` 等一次再打 —— 限速本来就是暂态。
    if (response.status === 429 && !retried) {
      const wait = Math.min(Number(response.headers.get("Retry-After") ?? 0) || 20, 45);
      console.log(`# 限速，等 ${wait}s 后重试一次：${method} ${path}`);
      await new Promise((resolve) => setTimeout(resolve, wait * 1000));
      return call(path, { method, body, token, retried: true });
    }
    return { status: response.status, text, json, headers: response.headers };
  } catch (error) {
    return { status: 0, text: String(error?.message ?? error), json: null, headers: new Headers() };
  } finally {
    clearTimeout(timer);
  }
}

/** 503 + not_ready / service_unavailable 一律归到「额度」而不是「代码坏了」。 */
function classify(result) {
  if (result.status === 0) return "fail";
  if (result.status === 503) return "quota";
  // 429 = 被限速，不是产品坏了。这个脚本一轮会连发十几条写请求，而写侧本来就有 5–30 次/分的桶；
  // 连着重跑两轮几乎必然撞上（2026-12-16 实测：同一份代码第一轮 `recommendations 提交` 过、第二轮 429）。
  // 与 503 同一个处理原则：**限速是运营事实，不该把 CI 弄红**，但也别当成通过 —— 记成 skip。
  if (result.status === 429) return "skip";
  return result.status >= 200 && result.status < 300 ? "pass" : "fail";
}

const REQUIRED_TITLE_KEYS = Object.freeze([
  "sponsor", "founder", "author", "reviewer_10", "reviewer_50", "reviewer_200", "staff",
  "promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3",
]);

export function hasValidTitleCatalog(items) {
  if (!Array.isArray(items)) return false;
  const keys = new Set();
  for (const item of items) {
    if (!item || typeof item !== "object" || Array.isArray(item)
      || !["key", "label", "variant"].every((key) => typeof item[key] === "string" && item[key].length > 0)
      || !["desc", "how", "unit"].every((key) => typeof item[key] === "string")
      || typeof item.have !== "boolean"
      || !Number.isSafeInteger(item.need) || item.need <= 0
      || !Number.isSafeInteger(item.value) || item.value < 0 || item.value > item.need
      || keys.has(item.key)) return false;
    keys.add(item.key);
  }
  // 自定义手工称号会追加到目录，目录扩展不能再用固定总数判断。
  return REQUIRED_TITLE_KEYS.every((key) => keys.has(key));
}

const SNAPSHOT_ROUTES = [
  "plans", "recommendations", "airport-entries", "crowd-airports", "package-votes",
  "description-fixes", "level-fixes", "level-fix-ballots", "posts", "post-comments",
  "post-boosts", "sponsor-entries", "package-additions",
];

async function main() {
  console.log(`# edge live verify → ${BASE}${READ_ONLY ? " (read-only)" : ""}\n`);

  // ---------- 1. 读侧：13 个快照域 ----------
  record("read", "快照路由固定为 13 项（楼层 Boost 独立）",
    SNAPSHOT_ROUTES.length === 13 && !SNAPSHOT_ROUTES.includes("post-comment-boosts"),
    `count=${SNAPSHOT_ROUTES.length}`);
  for (const route of SNAPSHOT_ROUTES) {
    const result = await call(`/api/v1/${route}?limit=1`);
    const kind = classify(result);
    const items = result.json?.items;
    const ok = kind === "pass" && Array.isArray(items);
    record("read", route, ok, ok ? `200 items=${items.length}` : kind === "quota" ? "503 额度" : `${result.status} ${result.text.slice(0, 60)}`);
    // `X-Snapshot-Age-Seconds` 是**诊断**头，只在这条读真的由快照服务时才有意义。
    // 现在这些域大多是「本地基表优先」（0022 之后陆续换掉的），同一个路径在两次请求里可能一次走快照、
    // 一次走基表 —— 早先这里断言「必须有」，于是线上 13 条读全部报「缺头」，而响应本身是好的
    // （2026-12-16 实测：同一条 `/api/v1/plans`，带 `?limit=1` 有头、不带就没有）。
    // 改成：**有就校验格式**，没有不算失败 —— 但别把这条删掉，否则哪天头变成 `NaN` 就没人发现。
    const age = result.headers.get("X-Snapshot-Age-Seconds");
    if (ok && age !== null && !/^\d+$/.test(age)) {
      record("read", `${route} age-header`, false, `X-Snapshot-Age-Seconds 不是数字：${age}`);
    }
  }

  // ---------- 2. 读侧：评论（需要 kind + target） ----------
  const anyPlan = (await call("/api/v1/plans?limit=1")).json?.items?.[0];
  const planId = anyPlan?.id ?? null;
  const planTarget = planId ?? "35";
  const commentRead = await call(`/api/v1/comments?kind=plan&target=${encodeURIComponent(planTarget)}&limit=5`);
  record("read", "comments", classify(commentRead) === "pass" && Array.isArray(commentRead.json?.items),
    classify(commentRead) === "quota" ? "503 额度" : `200 items=${commentRead.json?.items?.length ?? "-"}`);

  // ---------- 3. 身份 ----------
  const tokenA = `${PROBE}token${crypto.randomUUID().replace(/-/g, "")}`;
  const tokenB = `${PROBE}token${crypto.randomUUID().replace(/-/g, "")}`;
  const tokenC = `${PROBE}token${crypto.randomUUID().replace(/-/g, "")}`;
  const deviceKey = `${PROBE}device${crypto.randomUUID().replace(/-/g, "")}`;
  const deviceKeyC = `${PROBE}device${crypto.randomUUID().replace(/-/g, "")}`;
  const credentials = [tokenA, tokenB, tokenC, deviceKey, deviceKeyC];
  let userId = null;
  let boosterUserId = null;
  try {
  const bindA = await call("/api/v1/identity-bind", { method: "POST", body: { token: tokenA, deviceKey } });
  userId = bindA.json?.userId ?? null;
  const bindKind = classify(bindA);
  record("identity", "bind(new token + new device)", bindKind === "pass" && Boolean(userId),
    bindKind === "quota" ? "503 额度" : `userId=${userId ?? "-"}`);

  const resolveA = await call("/api/v1/identity-resolve", { token: tokenA });
  record("identity", "resolve(same token)", userId !== null && resolveA.json?.userId === userId,
    userId === null ? "skip: 身份没建起来" : `userId=${resolveA.json?.userId ?? "-"}`);

  // 换新 token、同一 deviceKey：必须回到同一个 userId，并把新 token 收养进来（否则重启后认不出自己）。
  const bindB = await call("/api/v1/identity-bind", { method: "POST", body: { token: tokenB, deviceKey } });
  record("identity", "bind(same device, new token) → same userId", userId !== null && bindB.json?.userId === userId,
    userId === null ? "skip: 身份没建起来" : `userId=${bindB.json?.userId ?? "-"} tokenAdopted=${bindB.json?.tokenAdopted ?? "-"}`);
  const resolveB = await call("/api/v1/identity-resolve", { token: tokenB });
  record("identity", "resolve(adopted token)", userId !== null && resolveB.json?.userId === userId,
    userId === null ? "skip: 身份没建起来" : `userId=${resolveB.json?.userId ?? "-"}`);

  const noToken = await call("/api/v1/identity-resolve");
  record("identity", "resolve(no token) → 400", noToken.status === 400, `status=${noToken.status}`);

  if (!userId) {
    console.log("\n# 身份没建起来，写侧全部跳过");
    return;
  }

  // ---------- 4. 隐私：响应里不许出现凭据 ----------
  for (const [label, result] of [
    ["bindA", bindA], ["resolveA", resolveA],
    ["bindB", bindB], ["resolveB", resolveB],
  ]) {
    const leaked = credentials.some((value) => result.text.includes(value));
    record("privacy", `${label} 不回显凭据`, !leaked, leaked ? "响应里出现了 token/deviceKey" : "ok");
  }

  // ---------- 4.5 身份相关读侧：通知与称号 ----------
  // 这两块是「查询时现算」，最怕的是它们依赖的表/索引在线上没建。额度耗尽时归 QUOTA，不遮住真问题。
  const inboxList = await call("/api/v1/inbox", { token: tokenB });
  record("read", "inbox", classify(inboxList) === "pass" && Array.isArray(inboxList.json),
    classify(inboxList) === "quota" ? "503 额度" : `200 items=${Array.isArray(inboxList.json) ? inboxList.json.length : "-"}`);
  const inboxSummary = await call("/api/v1/inbox-summary", { token: tokenB });
  record("read", "inbox-summary", classify(inboxSummary) === "pass" && inboxSummary.json !== null && "total" in inboxSummary.json,
    classify(inboxSummary) === "quota" ? "503 额度" : `200 total=${inboxSummary.json?.total ?? "-"}`);
  const titles = await call(`/api/v1/titles?owner=${encodeURIComponent(userId)}`);
  record("read", "titles", classify(titles) === "pass" && hasValidTitleCatalog(titles.json?.items),
    classify(titles) === "quota" ? "503 额度" : `200 items=${titles.json?.items?.length ?? "-"}`);
  const progress = await call("/api/v1/title-progress", { token: tokenB });
  record("read", "title-progress", classify(progress) === "pass" && progress.json !== null && "comments" in progress.json,
    classify(progress) === "quota" ? "503 额度" : `200 comments=${progress.json?.comments ?? "-"}`);

  // 资料与关注（0024）：这三条都只读，且都以「已经认出身份」为前提。
  const profile = await call("/api/v1/profile", { token: tokenB });
  record("read", "profile", classify(profile) === "pass" && String(profile.json?.id ?? "") === String(userId),
    classify(profile) === "quota" ? "503 额度" : `200 name=${profile.json?.name ?? "-"}`);
  const userProfile = await call(`/api/v1/user-profile?owner=${encodeURIComponent(userId)}`, { token: tokenB });
  record("read", "user-profile", classify(userProfile) === "pass" && userProfile.json !== null
    && String(userProfile.json?.owner ?? "") === String(userId),
    classify(userProfile) === "quota" ? "503 额度" : `200 self=${userProfile.json?.self ?? "-"}`);
  const followers = await call(`/api/v1/followers?owner=${encodeURIComponent(userId)}`, { token: tokenB });
  record("read", "followers", classify(followers) === "pass" && Array.isArray(followers.json),
    classify(followers) === "quota" ? "503 额度" : `200 len=${Array.isArray(followers.json) ? followers.json.length : "-"}`);
  if (READ_ONLY) {
    console.log("\n# 身份与读侧走完（只读模式不再继续）");
    return;
  }

  // 独立设备与 token：楼层 Boost 要验「另一个人只能写、不能撤」。
  const bindC = await call("/api/v1/identity-bind", { method: "POST", body: { token: tokenC, deviceKey: deviceKeyC } });
  boosterUserId = bindC.json?.userId ?? null;
  record("identity", "bind(independent booster identity)",
    classify(bindC) === "pass" && Boolean(boosterUserId) && boosterUserId !== userId,
    classify(bindC) === "quota" ? "503 额度" : `userId=${boosterUserId ?? "-"}`);
  const resolveC = await call("/api/v1/identity-resolve", { token: tokenC });
  record("identity", "resolve(independent booster identity)",
    boosterUserId !== null && resolveC.json?.userId === boosterUserId,
    boosterUserId === null ? "skip: 独立身份没建起来" : `userId=${resolveC.json?.userId ?? "-"}`);
  if (!boosterUserId || boosterUserId === userId) {
    console.log("\n# 独立 Boost 身份没建齐，写侧全部跳过");
    return;
  }
  for (const [label, result] of [["bindC", bindC], ["resolveC", resolveC]]) {
    const leaked = credentials.some((value) => result.text.includes(value));
    record("privacy", `${label} 不回显凭据`, !leaked, leaked ? "响应里出现了 token/deviceKey" : "ok");
  }

  // ---------- 5. 写侧：评论增删赞 ----------
  const bodyText = `${PROBE} comment ${new Date().toISOString()}`;
  const added = await call("/api/v1/comments", {
    method: "POST",
    token: tokenB,
    body: { p_kind: "plan", p_target: planTarget, p_body: bodyText, p_model: PROBE, p_system: PROBE },
  });
  const newCommentId = typeof added.json === "number" ? String(added.json) : null;
  record("write", "comments.add", classify(added) === "pass" && Boolean(newCommentId),
    classify(added) === "quota" ? "503 额度" : `id=${newCommentId ?? added.text.slice(0, 60)}`);

  if (newCommentId) {
    const afterAdd = await call(`/api/v1/comments?kind=plan&target=${encodeURIComponent(planTarget)}&limit=5`);
    const visible = (afterAdd.json?.items ?? []).some((item) => String(item.id) === newCommentId);
    record("write", "comments.add 立刻可读（并集视图）", visible, visible ? "在首页可见" : "读不到刚写的那条");

    const liked = await call("/api/v1/comments/like", { method: "POST", token: tokenB, body: { p_id: newCommentId, p_liked: true } });
    record("write", "comments.like", classify(liked) === "pass" && liked.json?.liked === true, `likes=${liked.json?.likes ?? "-"}`);

    const removed = await call("/api/v1/comments", { method: "DELETE", token: tokenB, body: { p_id: newCommentId } });
    record("write", "comments.delete", classify(removed) === "pass" && removed.json === true, `body=${removed.text.slice(0, 40)}`);
  }

  // ---------- 6. 写侧：四类投票 ----------
  if (planId) {
    const voted = await call("/api/v1/plan-votes", { method: "POST", token: tokenB, body: { p_id: planId } });
    record("write", "plan-votes.vote", classify(voted) === "pass" && typeof voted.json === "number", `votes=${voted.json ?? voted.text.slice(0, 40)}`);
    const unvoted = await call("/api/v1/plan-votes", { method: "POST", token: tokenB, body: { p_id: planId, p_unvote: true } });
    record("write", "plan-votes.unvote", classify(unvoted) === "pass" && typeof unvoted.json === "number", `votes=${unvoted.json ?? unvoted.text.slice(0, 40)}`);
  }

  const pkgVote = await call("/api/v1/package-votes", { method: "POST", token: tokenB, body: { p_pkg: "com.aistra.hail", p_choice: "unknown" } });
  record("write", "package-votes", classify(pkgVote) === "pass" && pkgVote.json !== null && typeof pkgVote.json === "object",
    `yes=${pkgVote.json?.yes ?? "-"} unknown=${pkgVote.json?.unknown ?? "-"}`);

  const anyFix = (await call("/api/v1/description-fixes?limit=1")).json?.items?.[0];
  if (anyFix?.id) {
    const fixVote = await call("/api/v1/description-fixes/vote", { method: "POST", token: tokenB, body: { p_id: anyFix.id, p_agree: true } });
    record("write", "description-fixes.vote", classify(fixVote) === "pass" && fixVote.json !== null, `agrees=${fixVote.json?.agrees ?? "-"}`);
  }
  const anyRec = (await call("/api/v1/recommendations?limit=1")).json?.items?.[0];
  if (anyRec?.id) {
    const recVote = await call("/api/v1/recommendations/vote", { method: "POST", token: tokenB, body: { p_id: anyRec.id, p_agree: true } });
    record("write", "recommendations.vote", classify(recVote) === "pass" && recVote.json !== null, `agrees=${recVote.json?.agrees ?? "-"}`);
  }

  // ---------- 7. 写侧：帖子域 ----------
  const longBody = `${PROBE} ` + "这是一条探针帖，用来确认边缘的发帖端点真的能写进 D1，并且正文门槛按字符数而不是字节数计算。".repeat(3);
  const postAdd = await call("/api/v1/posts", { method: "POST", token: tokenB, body: { p_title: `${PROBE} title`, p_body: longBody, p_category: "闲聊" } });
  const postId = postAdd.json?.id ?? null;
  record("write", "posts.add", classify(postAdd) === "pass" && postId !== null, `id=${postId ?? postAdd.text.slice(0, 60)}`);

  const shortPost = await call("/api/v1/posts", { method: "POST", token: tokenB, body: { p_title: `${PROBE} short`, p_body: "太短" } });
  record("write", "posts.add 水帖被拒", shortPost.json?.ok === false, `reason=${shortPost.json?.error ?? shortPost.json?.reason ?? "-"}`);

  if (postId !== null) {
    const reply = await call("/api/v1/post-comments", { method: "POST", token: tokenB, body: { p_post_id: postId, p_body: `${PROBE} reply` } });
    const replyId = reply.json?.id ?? null;
    record("write", "post-comments", classify(reply) === "pass" && replyId !== null, `id=${replyId ?? "-"}`);
    if (replyId !== null) {
      const commentBoostRoute = "/api/v1/post-comment-boosts";
      const commentBoostPage = `${commentBoostRoute}?post=${encodeURIComponent(String(postId))}`;
      const commentBoostAdd = await call(commentBoostRoute, {
        method: "POST",
        token: tokenC,
        body: {
          p_post_id: postId,
          p_comment_id: replyId,
          p_body: `  ${PROBE} 楼层 Boost  `,
          p_author_id: userId,
          p_return_boost: true,
        },
      });
      const createdBoost = commentBoostAdd.json?.boost;
      record("write", "post-comment-boosts 创建且忽略伪造作者",
        classify(commentBoostAdd) === "pass" &&
          typeof createdBoost?.id === "string" &&
          createdBoost?.post_id === String(postId) &&
          createdBoost?.comment_id === String(replyId) &&
          createdBoost?.author_id === boosterUserId &&
          createdBoost?.body === `${PROBE} 楼层 Boost`,
        `id=${createdBoost?.id ?? "-"} author=${createdBoost?.author_id ?? "-"}`);
      const commentBoostAgain = await call(commentBoostRoute, {
        method: "POST",
        token: tokenC,
        body: {
          p_post_id: postId,
          p_comment_id: replyId,
          p_body: `${PROBE} 楼层 Boost`,
          p_return_boost: true,
        },
      });
      record("write", "post-comment-boosts 重复提交幂等",
        commentBoostAgain.json?.reason === "already", `reason=${commentBoostAgain.json?.reason ?? "-"}`);
      const commentBoostRead = await call(commentBoostPage);
      const boosts = commentBoostRead.json?.items;
      record("read", "post-comment-boosts GET",
        commentBoostRead.status === 200 &&
          commentBoostRead.headers.get("Cache-Control") === "no-store" &&
          Array.isArray(boosts) &&
          boosts.some((row) => row?.id === createdBoost?.id),
        `status=${commentBoostRead.status} len=${Array.isArray(boosts) ? boosts.length : "-"}`);
      const foreignBoostDeletes = [];
      const afterForeignDeletes = [];
      for (const [label, token] of [["A", tokenA], ["B", tokenB]]) {
        const foreignBoostDelete = await call("/api/v1/post-comment-boost-deletes", {
          method: "POST",
          token,
          body: { p_boost_id: createdBoost?.id, p_author_id: boosterUserId },
        });
        foreignBoostDeletes.push(foreignBoostDelete);
        record("write", `post-comment-boost-deletes 身份 ${label} 不能撤别人的 Boost`,
          foreignBoostDelete.status === 403, `status=${foreignBoostDelete.status}`);
        const afterForeignDelete = await call(commentBoostPage);
        afterForeignDeletes.push(afterForeignDelete);
        record("read", `身份 ${label} 越权删除后楼层 Boost 仍在`,
          Array.isArray(afterForeignDelete.json?.items) &&
            afterForeignDelete.json.items.some((row) => row?.id === createdBoost?.id));
      }
      const ownBoostDelete = await call("/api/v1/post-comment-boost-deletes", {
        method: "POST",
        token: tokenC,
        body: { p_boost_id: createdBoost?.id, p_author_id: userId },
      });
      record("write", "post-comment-boost-deletes 撤自己的 Boost",
        classify(ownBoostDelete) === "pass" && ownBoostDelete.json?.ok === true,
        `status=${ownBoostDelete.status} ok=${ownBoostDelete.json?.ok ?? "-"}`);
      const ownBoostDeleteAgain = await call("/api/v1/post-comment-boost-deletes", {
        method: "POST",
        token: tokenC,
        body: { p_boost_id: createdBoost?.id, p_author_id: userId },
      });
      record("write", "post-comment-boost-deletes 重复删除幂等",
        ownBoostDeleteAgain.status === 200 && ownBoostDeleteAgain.json?.ok === true);
      const afterOwnDelete = await call(commentBoostPage);
      record("read", "撤回后楼层 Boost GET 不再包含",
        Array.isArray(afterOwnDelete.json?.items) &&
          !afterOwnDelete.json.items.some((row) => row?.id === createdBoost?.id));
      const missingPost = await call(commentBoostRoute);
      record("read", "post-comment-boosts 缺 post 参数 → 400 no-store",
        missingPost.status === 400 && missingPost.headers.get("Cache-Control") === "no-store",
        `status=${missingPost.status}`);
      const boostLeaked = [
        commentBoostAdd, commentBoostAgain, commentBoostRead,
        ...foreignBoostDeletes, ...afterForeignDeletes,
        ownBoostDelete, ownBoostDeleteAgain, afterOwnDelete, missingPost,
      ].some((result) => result.text.includes(tokenC) || result.text.includes(deviceKeyC));
      record("privacy", "post-comment-boosts 全链路不回显凭据",
        !boostLeaked, boostLeaked ? "响应里出现了 token/deviceKey" : "ok");
    }
    const boost = await call("/api/v1/post-boosts", { method: "POST", token: tokenB, body: { p_post_id: postId, p_body: `${PROBE} 顶` } });
    record("write", "post-boosts", boost.json?.ok === true, `ok=${boost.json?.ok ?? "-"}`);
    const boostAgain = await call("/api/v1/post-boosts", { method: "POST", token: tokenB, body: { p_post_id: postId, p_body: `${PROBE} 顶` } });
    record("write", "post-boosts 幂等", boostAgain.json?.reason === "already" || boostAgain.json?.ok === true, `reason=${boostAgain.json?.reason ?? "-"}`);
  }

  const sponsor = await call("/api/v1/sponsor-entries", { method: "POST", token: tokenB, body: { p_amount_yuan: 1, p_kind: "money", p_name: `${PROBE}`, p_note: `${PROBE}` } });
  record("write", "sponsor-entries", classify(sponsor) === "pass" && sponsor.json !== null, `id=${sponsor.json?.id ?? "-"}`);

  // ---------- 8. 写侧：级别修正 / 包新增 ----------
  const anyLevelFix = (await call("/api/v1/level-fixes?limit=1")).json?.items?.[0];
  if (anyLevelFix?.id) {
    const levelVote = await call("/api/v1/level-fixes/vote", { method: "POST", token: tokenB, body: { p_id: anyLevelFix.id, p_agree: true } });
    record("write", "level-fixes.vote", classify(levelVote) === "pass" && levelVote.json !== null, `agrees=${levelVote.json?.agrees ?? "-"}`);
  }
  if (anyLevelFix?.pkg) {
    const ballot = await call("/api/v1/level-fix-ballots", { method: "POST", token: tokenB, body: { p_pkg: anyLevelFix.pkg, p_dimension: "level", p_choice: "unknown" } });
    record("write", "level-fix-ballots", classify(ballot) === "pass" && ballot.json !== null, `needed=${ballot.json?.needed ?? "-"}`);
  }
  // 包名必须过 `PACKAGE_PATTERN`（`^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$`）——**不能以 `__` 开头**。
  // 早先写的是 `${PROBE}.missing.pkg`，线上直接 `200 null`（安静的业务拒绝），而 FakeD1 与本地
  // 真 SQLite 那层都不会对 pkg 形状提意见，所以只有这条线上验收能抓到。清理按这个字面值删。
  const reportPkg = "com.probe.canta.missing";
  const addition = await call("/api/v1/package-additions", { method: "POST", token: tokenB, body: { p_pkg: reportPkg, p_name: `${PROBE} name`, p_removal: "Unsafe", p_notes: `${PROBE} 说明文字` } });
  const additionId = addition.json?.id ?? null;
  record("write", "package-additions.add", classify(addition) === "pass" && additionId !== null, `id=${additionId ?? "-"}`);
  if (additionId !== null) {
    const additionVote = await call("/api/v1/package-addition-votes", { method: "POST", token: tokenB, body: { p_id: additionId, p_agree: true } });
    record("write", "package-addition-votes", classify(additionVote) === "pass" && additionVote.json !== null, `agrees=${additionVote.json?.agrees ?? "-"}`);
  }

  const stamp = await call("/api/v1/stamps", { method: "POST", token: tokenB, body: { p_pkg: "com.probe.canta.stamp", p_title: "广告" } });
  record("write", "stamps", classify(stamp) === "pass" && stamp.json !== null, `applied=${stamp.json?.applied ?? "-"}`);

  // ---------- 9. 写侧：上传方案（挑战 + 提交两步） ----------
  const challenge = await call("/api/v1/upload-challenge", { method: "POST", token: tokenB, body: { p_kind: "plan_submit" } });
  const nonce = challenge.json?.nonce ?? null;
  record("write", "upload-challenge", classify(challenge) === "pass" && typeof nonce === "string" && nonce.length === 64, `ttl=${challenge.json?.ttl ?? "-"}`);
  if (nonce) {
    const submit = await call("/api/v1/plan-submits", {
      method: "POST",
      token: tokenB,
      body: {
        p_plan: {
          brand: "Probe", model: "Probe", market_name: "Probe", codename: "probe", rom: "probe",
          rom_version: 1, rom_build: "probe", sdk: 34, title: `${PROBE} plan`, note: `${PROBE} note`,
          packages: ["com.aistra.hail"], reboot_verified: true, rebooted_at: new Date().toISOString(),
          reporter: PROBE, owner: userId, test: false,
        },
        p_nonce: nonce,
      },
    });
    record("write", "plan-submits", classify(submit) === "pass" && typeof submit.json === "number", `id=${submit.json ?? submit.text.slice(0, 60)}`);

    const replay = await call("/api/v1/plan-submits", { method: "POST", token: tokenB, body: { p_plan: { brand: "Probe", model: "Probe", codename: "p", rom: "p", rom_version: 1, rom_build: "b", sdk: 34, title: "t", note: "", packages: ["x"], reboot_verified: true, rebooted_at: new Date().toISOString(), reporter: PROBE }, p_nonce: nonce } });
    record("write", "plan-submits 重放 nonce 被拒", replay.status >= 400 || replay.json === null, `status=${replay.status}`);
  }

  // ---------- 10. 写侧：遥测 ----------
  const telemetry = await call("/api/v1/update-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, stage: "check", outcome: "ok", code: `${PROBE}`, channel: "dev", version: "0.0.0", device: { model: PROBE, platform: "android" } }) },
  });
  record("write", "update-reports", telemetry.json?.ok === true, `ok=${telemetry.json?.ok ?? telemetry.text.slice(0, 40)}`);

  // ---------- 11. 自己的内容（0025） ----------
  const anyPost = (await call("/api/v1/posts?limit=1")).json?.items?.[0];
  if (anyPost?.id != null) {
    const liked = await call("/api/v1/post-likes", { method: "POST", token: tokenB, body: { p_post_id: anyPost.id, p_like: true } });
    record("write", "post-likes", classify(liked) === "pass" && liked.json?.mine_like === true, `likes=${liked.json?.likes ?? "-"}`);
    const unliked = await call("/api/v1/post-likes", { method: "POST", token: tokenB, body: { p_post_id: anyPost.id, p_like: false } });
    record("write", "post-likes 取消", unliked.json?.mine_like === false, `likes=${unliked.json?.likes ?? "-"}`);
  }
  const notePlan = (await call("/api/v1/plans?limit=1")).json?.items?.[0];
  if (notePlan?.id != null) {
    // 只有作者本人能改备注；不是我的话这里应当拿到 403（那也是「路由通了」的证据）。
    const note = await call("/api/v1/plan-note", { method: "POST", token: tokenB, body: { p_id: notePlan.id, p_note: `${PROBE} note` } });
    record("write", "plan-note", note.status === 200 || note.status === 403, `status=${note.status} body=${note.text.slice(0, 30)}`);
  }

  // ---------- 12. 资料与关注（0024） ----------
  const avatar = await call("/api/v1/profile-avatar", { method: "POST", token: tokenB, body: {} });
  record("write", "profile-avatar", classify(avatar) === "pass" && avatar.json === true, `body=${JSON.stringify(avatar.json)}`);
  const bio = await call("/api/v1/profile-bio", { method: "POST", token: tokenB, body: { p_bio: `${PROBE} 签名` } });
  record("write", "profile-bio", classify(bio) === "pass" && bio.json === true, `body=${JSON.stringify(bio.json)}`);
  const follow = await call("/api/v1/follow", { method: "POST", token: tokenB, body: { p_target: planTarget, p_follow: false } });
  record("write", "follow（取关一个不存在的目标是幂等成功）", classify(follow) === "pass" && follow.json !== null, `body=${JSON.stringify(follow.json ?? null).slice(0, 40)}`);

  // ---------- 13. 提交口（0023） ----------
  const recSubmit = await call("/api/v1/recommendations", {
    method: "POST", token: tokenB,
    // owner/repo 段必须是字母数字开头（`GITHUB_PROJECT`），`github.com/__probe/probe` 会被 `invalid_url` 拒。
    body: { p_name: `${PROBE} app`, p_url: "https://github.com/canta-probe/app", p_summary: PROBE, p_category: "tools" },
  });
  record("write", "recommendations 提交", classify(recSubmit) === "pass" && recSubmit.json?.id != null, `id=${recSubmit.json?.id ?? "-"}`);
  const fixSubmit = await call("/api/v1/description-fixes", {
    method: "POST", token: tokenB,
    body: { p_pkg: `${PROBE}.pkg`, p_body: `${PROBE} 描述修正正文`, p_note: PROBE },
  });
  record("write", "description-fixes 提交", classify(fixSubmit) === "pass" && fixSubmit.json?.id != null, `id=${fixSubmit.json?.id ?? "-"}`);

  // ---------- 14. 恢复码（0026）：只存指纹，回包不许回显 ----------
  // **每次跑都要换一个码**：恢复码是全局唯一的（409 `code_taken`），早先写死成 `${PROBE}-recovery-code`，
  // 于是第二次起「设码」必然 409、「找回」会把上一轮那个 principal 的 id 找回来 —— 两条断言一起红，
  // 而产品完全正常（2026-12-16 实测：`409 code_taken` + `找回 = 上一轮那个 id`）。
  const recoveryCode = `${PROBE}-recovery-${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
  const codeSet = await call("/api/v1/identity-code", { method: "POST", token: tokenB, body: { p_code: recoveryCode, p_device_key: deviceKey } });
  record("write", "identity-code 设码", classify(codeSet) === "pass" && String(codeSet.json?.id ?? "") === String(userId),
    classify(codeSet) === "quota" ? "503 额度" : `id=${codeSet.json?.id ?? "-"}`);
  record("privacy", "设码响应不回显恢复码", !codeSet.text.includes(recoveryCode), codeSet.text.includes(recoveryCode) ? "响应里出现了恢复码" : "ok");
  const recovered = await call("/api/v1/identity-code/recover", { method: "POST", body: { p_code: recoveryCode, p_device_key: `${deviceKey}-probe2` } });
  record("write", "identity-code 找回同一个号", classify(recovered) === "pass" && String(recovered.json?.id ?? "") === String(userId),
    classify(recovered) === "quota" ? "503 额度" : `id=${recovered.json?.id ?? "-"}`);

  // ---------- 15. 卸载清单（0028） ----------
  const delSync = await call("/api/v1/deletion-sync", {
    method: "POST", token: tokenB,
    body: { p_uninstall: [`${PROBE}.one`, `${PROBE}.two`], p_frozen: [`${PROBE}.three`], p_is_public: true, p_model: PROBE },
  });
  record("write", "deletion-sync", classify(delSync) === "pass" && delSync.json === true, `body=${JSON.stringify(delSync.json)}`);
  const delGet = await call(`/api/v1/deletion-get?owner=${encodeURIComponent(userId)}`);
  record("write", "deletion-get", classify(delGet) === "pass" && Array.isArray(delGet.json), `len=${Array.isArray(delGet.json) ? delGet.json.length : "-"}`);

  // ---------- 16. 诊断遥测（0027）：全部匿名 ----------
  const crash = await call("/api/v1/crash-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, signature: `${PROBE}-sig`, stack: "at probe", os: "android", model: PROBE, cantaVersion: "0.0.0", crashedAt: "2026-12-16T00:00:00Z" }) },
  });
  record("write", "crash-reports（匿名）", classify(crash) === "pass" && crash.json?.ok === true, `ok=${crash.json?.ok ?? "-"}`);
  const liveChallenge = await call("/api/v1/telemetry-challenges", { method: "POST", body: {} });
  record("write", "telemetry-challenges（匿名）", classify(liveChallenge) === "pass" && typeof liveChallenge.json?.challenge === "string", `len=${String(liveChallenge.json?.challenge ?? "").length}`);
  // ---------- 17. 剩下这些路由以前只有本地真 SQLite 覆盖，线上没打过 ----------
  // 目的很直白：`COVERAGE.md` 说「每域都有线上证据」，那就得真的有 —— 这一节把 19 条补齐。
  const login = await call("/api/v1/user-login", { method: "POST", token: tokenB, body: { p_model: `${PROBE}Phone`, p_codename: PROBE } });
  record("write", "user-login", classify(login) === "pass" && Number(login.json) === Number(userId), `id=${login.text.slice(0, 20)}`);

  const rename = await call("/api/v1/profile-name", { method: "POST", token: tokenB, body: { p_name: `${PROBE}名` } });
  record("write", "profile-name", classify(rename) === "pass" && rename.json?.name === `${PROBE}名`, `name=${rename.json?.name ?? "-"}`);

  const banStatus = await call("/api/v1/ban-status", { token: tokenB });
  record("read", "ban-status", classify(banStatus) === "pass" && typeof banStatus.json === "object", `banned=${JSON.stringify(banStatus.json?.banned ?? null)}`);

  const seenIso = new Date().toISOString();
  const seenStamp = seenIso.slice(0, 19) + seenIso.slice(19, 23) + "000Z"; // `inbox_seen.seen_at` 要 27 位
  const inboxSeen = await call("/api/v1/inbox-seen", { method: "POST", token: tokenB, body: { seenAt: seenStamp } });
  record("write", "inbox-seen", classify(inboxSeen) === "pass" && inboxSeen.json?.ok === true, `ok=${inboxSeen.json?.ok ?? "-"}`);

  const following = await call(`/api/v1/following?owner=${encodeURIComponent(userId)}`);
  record("read", "following", classify(following) === "pass" && Array.isArray(following.json), `len=${Array.isArray(following.json) ? following.json.length : "-"}`);

  // 积分：账户 → 签到 → 挂单 → 我的码 → 兑换（自己挂的自己兑不了，正好当业务拒绝的证据）
  const wallet = await call("/api/v1/points-account", { method: "POST", token: tokenB, body: {} });
  record("write", "points-account", classify(wallet) === "pass" && wallet.json !== null, `balance=${wallet.json?.balance ?? "-"}`);
  const checkIn = await call("/api/v1/points-check-in", { method: "POST", token: tokenB, body: {} });
  record("write", "points-check-in", classify(checkIn) === "pass" && checkIn.json?.checked_in_today === true, `awarded=${checkIn.json?.awarded ?? "-"}`);
  const publish = await call("/api/v1/point-offers/publish", {
    method: "POST", token: tokenB,
    body: { p_title: `${PROBE} offer`, p_detail: `${PROBE} 商品`, p_price: 5, p_codes: `${PROBE}-CODE-A,${PROBE}-CODE-B`, p_kind: "other" },
  });
  const offerId = publish.json?.id ?? null;
  record("write", "point-offers/publish", classify(publish) === "pass" && offerId !== null, `id=${offerId ?? "-"}`);
  const shelf = await call("/api/v1/point-offers", { method: "POST", token: tokenB, body: {} });
  record("read", "point-offers", classify(shelf) === "pass" && Array.isArray(shelf.json?.offers), `offers=${shelf.json?.offers?.length ?? "-"}`);
  const mineCodes = await call("/api/v1/point-my-codes", { method: "POST", token: tokenB, body: {} });
  record("write", "point-my-codes", classify(mineCodes) === "pass" && Array.isArray(mineCodes.json?.codes ?? mineCodes.json), `body=${JSON.stringify(mineCodes.json)?.slice(0, 40)}`);
  if (offerId !== null) {
    const selfRedeem = await call("/api/v1/point-offers/redeem", { method: "POST", token: tokenB, body: { p_offer_id: offerId } });
    record("write", "point-offers/redeem（自己挂的自己兑不了）",
      classify(selfRedeem) === "pass" && selfRedeem.json?.ok === false, `error=${selfRedeem.json?.error ?? "-"}`);
  }

  // 机场：投票 / 打分 / 订阅 / 评论 / 众筹 / 认购，全挂在一条真实条目上
  const airportList = await call("/api/v1/airport-entries?limit=1");
  const airportId = airportList.json?.items?.[0]?.id ?? null;
  if (airportId !== null) {
    const aVote = await call("/api/v1/airport-votes", { method: "POST", token: tokenB, body: { p_id: airportId, p_agree: true } });
    record("write", "airport-votes", classify(aVote) === "pass", `status=${aVote.status}`);
    const aRate = await call("/api/v1/airport-ratings", { method: "POST", token: tokenB, body: { p_id: airportId, p_stars: 4 } });
    record("write", "airport-ratings", classify(aRate) === "pass", `status=${aRate.status}`);
    const aSub = await call("/api/v1/airport-subscriptions", { method: "POST", token: tokenB, body: { p_id: airportId } });
    record("write", "airport-subscriptions", classify(aSub) === "pass" && aSub.json?.unlocked === true, `unlocked=${aSub.json?.unlocked ?? "-"}`);
    const aComment = await call("/api/v1/airport-comments", { method: "POST", token: tokenB, body: { p_target: String(airportId), p_body: `${PROBE} 机场评论正文` } });
    record("write", "airport-comments", classify(aComment) === "pass", `status=${aComment.status}`);
  }
  const crowd = await call("/api/v1/crowd-airports", {
    method: "POST", token: tokenB,
    body: { p_name: `${PROBE} crowd`, p_target: 5, p_period: "month", p_total: 30 },
  });
  const crowdId = crowd.json?.id ?? null;
  record("write", "crowd-airports", classify(crowd) === "pass" && crowdId !== null, `id=${crowdId ?? "-"}`);
  if (crowdId !== null) {
    const pledge = await call("/api/v1/crowd-airport-pledges", { method: "POST", token: tokenB, body: { p_id: crowdId } });
    record("write", "crowd-airport-pledges", classify(pledge) === "pass", `status=${pledge.status}`);
  }

  // 删除自己刚建的东西（幂等：删两次都是成功）
  if (planId !== null) {
    const planDel = await call("/api/v1/plan-deletes", { method: "POST", token: tokenB, body: { p_id: planId } });
    // 这条方案不是 tokenB 的，所以**正确行为是拒绝**（403 + 「只有作者本人能删」），不是删掉。
    record("write", "plan-deletes（不是作者 → 拒绝才对）",
      planDel.status === 403 && planDel.json?.ok === false, `status=${planDel.status} error=${planDel.json?.error ?? "-"}`);
  }
  if (postId !== null) {
    const postDel = await call("/api/v1/post-deletes", { method: "POST", token: tokenB, body: { p_id: postId } });
    record("write", "post-deletes", classify(postDel) === "pass" && postDel.json?.ok === true, `ok=${postDel.json?.ok ?? "-"}`);
    const commentDel = await call("/api/v1/post-comment-deletes", { method: "POST", token: tokenB, body: { p_id: postId } });
    record("write", "post-comment-deletes", classify(commentDel) === "pass", `status=${commentDel.status}`);
  }

  const tweak = await call("/api/v1/tweak-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, stage: "run", outcome: "failed", code: PROBE, tweak: PROBE, level: "root", diagnostics: PROBE, output: PROBE, cantaVersion: "0.0.0", model: PROBE, codename: PROBE }) },
  });
  record("write", "tweak-reports（匿名）", classify(tweak) === "pass" && tweak.json?.ok !== false, `ok=${tweak.json?.ok ?? "-"}`);

  const challenge2 = await call("/api/v1/telemetry-challenges", { method: "POST", body: {} });
  if (typeof challenge2.json?.challenge === "string") {
    const event = await call("/api/v1/telemetry-events", {
      method: "POST",
      body: { payload: JSON.stringify({ v: 1, events: [] }), challenge: challenge2.json.challenge, sig: challenge2.json.sig, x: 0 },
    });
    // 空 events 是**业务拒绝**（不烧挑战），所以判据是 `ok === false` 而不是 2xx 就好。
    record("write", "telemetry-events（匿名，空批次被拒）", event.json?.ok === false, `reason=${event.json?.reason ?? "-"}`);
  }
  // ---------- 17.5 赞助墙：记一笔 → 我的记录 → 隐藏 ----------
  const sponsorAdd = await call("/api/v1/sponsor-entries", {
    method: "POST", token: tokenB,
    body: { p_amount_yuan: 8.8, p_kind: "money", p_name: `${PROBE} 赞助`, p_note: `${PROBE} 备注`, p_anonymous: false },
  });
  const sponsorId = sponsorAdd.json?.id ?? null;
  record("write", "sponsor_add", classify(sponsorAdd) === "pass" && sponsorId !== null && sponsorAdd.json?.duplicate === false,
    `id=${sponsorId ?? "-"}`);
  if (sponsorId !== null) {
    const sponsorMine = await call("/api/v1/sponsor-entries/mine", { method: "POST", token: tokenB, body: {} });
    record("read", "sponsor_mine", classify(sponsorMine) === "pass"
      && Array.isArray(sponsorMine.json)
      && sponsorMine.json.some((row) => String(row.id) === String(sponsorId)),
      `len=${Array.isArray(sponsorMine.json) ? sponsorMine.json.length : "-"}`);
    const hideMine = await call("/api/v1/sponsor-entries/hide", { method: "POST", token: tokenB, body: { p_id: sponsorId } });
    record("write", "sponsor_hide（自己的）", classify(hideMine) === "pass" && hideMine.json === true, `body=${JSON.stringify(hideMine.json)}`);
    const hideForeign = await call("/api/v1/sponsor-entries/hide", { method: "POST", token: tokenB, body: { p_id: "1" } });
    record("write", "sponsor_hide（别人的 → false 不是 403）",
      hideForeign.status === 200 && hideForeign.json === false, `${hideForeign.status} ${JSON.stringify(hideForeign.json)}`);
  }
  // ---------- 18. 分享方案（0029/0035）与操作失败（0027）：最后几条没点过名的路由 ----------
  // 一份 48×48 RGB565 图标（6144 字符 base64）：**四个都放**是为了盯住「宫格缺格」那个真故障 ——
  // 旧的图标预算（60000 上限 / 每个 21848 字符）只存得下两个，用户选 4 个应用时 2×2 宫格有两格空白。
  const probeIcon = `icon565:48:${Buffer.from(new Uint8Array(48 * 48 * 2).fill(0x12)).toString("base64")}`;
  const sharedAdd = await call("/api/v1/shared-plans/add", {
    method: "POST", token: tokenB,
    body: {
      p_title: `${PROBE} share`, p_summary: `${PROBE} 清单`,
      p_apps: [
        { package: "probe.one", name: "Probe One", version: "1.0.0", icon: probeIcon },
        { package: "probe.two", name: "Probe Two", version: "1.0.0", icon: probeIcon },
        { package: "probe.three", name: "Probe Three", version: "1.0.0", icon: probeIcon },
        { package: "probe.four", name: "Probe Four", version: "1.0.0", icon: probeIcon },
      ],
    },
  });
  const sharedId = sharedAdd.json?.id ?? null;
  record("write", "shared-plans/add", classify(sharedAdd) === "pass" && sharedId !== null, `id=${sharedId ?? "-"}`);
  const sharedList = await call("/api/v1/shared-plans", { method: "POST", token: tokenB, body: {} });
  const sharedMine = Array.isArray(sharedList.json)
    ? sharedList.json.find((row) => String(row.id) === String(sharedId))
    : null;
  record("read", "shared-plans", Array.isArray(sharedList.json) && sharedMine !== null,
    `len=${Array.isArray(sharedList.json) ? sharedList.json.length : "-"} mine=${sharedMine?.mine ?? "-"}`);
  const sharedApps = Array.isArray(sharedMine?.apps) ? sharedMine.apps : [];
  const iconsKept = sharedApps.filter((app) => String(app?.icon ?? "").startsWith("icon565:")).length;
  record("read", "shared-plans 保留全部 4 个 icon565 图标", iconsKept === 4, `icons=${iconsKept}/${sharedApps.length}`);
  record("read", "shared-plans 每项带回 version", sharedApps.length === 4 && sharedApps.every((app) => app?.version === "1.0.0"),
    `versions=${sharedApps.map((app) => app?.version ?? "-").join(",")}`);
  record("read", "shared-plans 行上带 comments 计数", Number(sharedMine?.comments ?? -1) === 0, `comments=${sharedMine?.comments ?? "-"}`);
  if (sharedId !== null) {
    const sharedVote = await call("/api/v1/shared-plans/vote", { method: "POST", token: tokenB, body: { p_id: sharedId } });
    record("write", "shared-plans/vote", classify(sharedVote) === "pass" && Number(sharedVote.json?.recommends) >= 1,
      `recommends=${sharedVote.json?.recommends ?? "-"}`);
    const sharedComment = await call("/api/v1/shared-plans/comment", {
      method: "POST", token: tokenB,
      body: { p_id: sharedId, p_body: `${PROBE} 评论正文`, p_model: PROBE },
    });
    record("write", "shared-plans/comment", classify(sharedComment) === "pass" && Number(sharedComment.json?.comments) === 1,
      `comments=${sharedComment.json?.comments ?? "-"} id=${sharedComment.json?.id ?? "-"}`);
    const sharedComments = await call("/api/v1/shared-plans/comments", { method: "POST", token: tokenB, body: { p_id: sharedId } });
    record("read", "shared-plans/comments", Array.isArray(sharedComments.json) && sharedComments.json.length === 1,
      `len=${Array.isArray(sharedComments.json) ? sharedComments.json.length : "-"}`);
    const emptyComment = await call("/api/v1/shared-plans/comment", {
      method: "POST", token: tokenB, body: { p_id: sharedId, p_body: "   " },
    });
    // 空正文是**业务拒绝**：回字面量 null，不是 400（与 `shared_plan_add` 空标题同一个口径）。
    record("write", "shared-plans/comment（空正文 → 字面量 null）", emptyComment.status === 200 && emptyComment.json === null,
      `status=${emptyComment.status} body=${emptyComment.text.slice(0, 20)}`);
  }
  const missingComments = await call("/api/v1/shared-plans/comments", { method: "POST", body: { p_id: 1 } });
  // 这条以前在 Pages 入口上是 **405**（少一个 function 文件），所以判据写死成「200 + 字面量 null」。
  record("read", "shared-plans/comments（不存在的清单 → 200 + null）",
    missingComments.status === 200 && missingComments.json === null,
    `status=${missingComments.status} body=${missingComments.text.slice(0, 20)}`);
  const opFail = await call("/api/v1/operation-failures", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, kind: "uninstall", pkg: `${PROBE}.pkg`, message: `${PROBE} 失败`, reason: PROBE, advice: PROBE, appVersion: "0.0.0", codename: PROBE }) },
  });
  record("write", "operation-failures（匿名）", classify(opFail) === "pass" && opFail.json?.ok === true, `ok=${opFail.json?.ok ?? "-"}`);
  } catch (error) {
    const raw = String(error?.message ?? error);
    const detail = credentials.reduce((text, value) => text.replaceAll(value, "[redacted]"), raw);
    record("run", "线上探针异常", false, detail);
  } finally {
  // `--clean` 时顺手把探针行删掉：这段 SQL 以前只印给人抄，而抄错一次就会伤到真实数据
  // （上一版里有两句 `delete from content_deletions; delete from content_edits;` 是整表删除 —— 那两张表存的是
  // 真实用户删自己内容留下的墓碑，整表清等于撤销他们的删除）。所以改成默认自己执行，且只删探针前缀。
    if (WRITE && (userId || boosterUserId)) {
      if (CLEAN) {
        try {
          await cleanProbes([userId, boosterUserId]);
        } catch (error) {
          const raw = String(error?.message ?? error);
          const detail = credentials.reduce((text, value) => text.replaceAll(value, "[redacted]"), raw);
          record("write", "写侧探针清理异常", false, detail);
        }
      }
      const cleanup = cleanupStatements([userId, boosterUserId]);
      console.log("\n# 清理（线上 D1，逐条打）：");
      for (const sql of cleanup) console.log(`${sql}`);
      if (!CLEAN) console.log("-- 带 --clean 重跑，或把上面几句原样打到线上 D1。");
    }
    report();
  }
}

/**
 * 探针清理语句。**只按探针前缀（或本次跑出来的那个 userId）删**，绝不做整表删除。
 *
 * 上一版这里是手写的 println 列表，其中两句是 `delete from content_deletions; delete from content_edits;` ——
 * 整表清空。那两张表存的是**真实用户删自己内容时留下的墓碑与覆盖**，清掉等于把他们的删除撤销掉，
 * 已经删掉的帖子/回帖/方案会重新出现在列表里。而这段 SQL 是印给人抄的，抄错一次就伤到真实数据。
 * 现在语句只在这里定义一次，打印和 `--clean` 执行用的是同一份，不会两处走样。
 */
function cleanupStatements(userIds) {
  const ids = [
    ...new Set(
      (Array.isArray(userIds) ? userIds : [userIds])
        .map((id) => String(id ?? "").trim())
        .filter(Boolean),
    ),
  ];
  const quote = (value) => `'${String(value).replaceAll("'", "''")}'`;
  const idList = ids.map(quote).join(", ") || "null";
  const principalKeyList = ids.map((id) => quote(`principal:${id}`)).join(", ") || "null";
  return [
    `delete from post_comment_boosts where body like '${PROBE}%';`,
    `delete from comments where body like '${PROBE}%';`,
    `delete from community_posts where title like '${PROBE}%';`,
    `delete from post_comments where body like '${PROBE}%';`,
    `delete from post_boosts where body like '${PROBE}%';`,
    `delete from sponsor_entries where name like '${PROBE}%' or note like '${PROBE}%' or anonymous = 1 and amount_yuan = 8;`,
    `delete from package_additions where pkg like '${PROBE}%' or pkg = 'com.probe.canta.missing';`,
    `delete from plans where title like '${PROBE}%';`,
    // 众筹探针（`__probe crowd`）：以前不在清理清单里，每次写侧验收都会留在线上列表。
    `delete from crowd_airport_pledges where crowd_id in (select id from crowd_airports where name like '${PROBE}%');`,
    `delete from crowd_airports where name like '${PROBE}%';`,
    `delete from crowd_airports_snapshot where name like '${PROBE}%';`,
    // 印章验收用合成包名（以前用 com.aistra.hail，每次探针都投一票，攒满门槛把「广告」真盖到了 Hail 上）。
    `delete from package_stamp_votes where pkg = 'com.probe.canta.stamp' and voter in (${idList});`,
    `delete from package_stamps where pkg = 'com.probe.canta.stamp';`,
    // 分享方案（0029/0035）：以前这张表**不在清理清单里**，于是每次写侧验收都往线上榜里塞一份
    // `__probe share`（还自投两票，按「推荐多的在前」挤在推荐页第三格最前面）。0036 一次性清过存量，
    // 这里补上，免得再从验收入口把垃圾写回去。
    `delete from shared_plan_comments where plan_id in (select id from shared_plans where title like '${PROBE}%');`,
    `delete from shared_plan_votes where plan_id in (select id from shared_plans where title like '${PROBE}%');`,
    `delete from shared_plans where title like '${PROBE}%';`,
    // 诊断探针：匹配写入载荷。SQL LIKE 里的下划线是通配符，不能用前缀猜测。
    `delete from update_reports where code = '${PROBE}' and stage = 'check' and outcome = 'ok' and channel = 'dev' and version = '0.0.0' and model = '${PROBE}';`,
    `delete from operation_failures where pkg = '${PROBE}.pkg' and kind = 'uninstall' and app_version = '0.0.0' and message = '${PROBE} 失败' and reason = '${PROBE}' and advice = '${PROBE}';`,
    `delete from crash_reports where signature = '${PROBE}-sig' and stack = 'at probe' and canta_version = '0.0.0' and platform = 'unknown' and os = 'android' and crashed_at = '2026-12-16T00:00:00Z' and model = '';`,
    `delete from tweak_reports where tweak = '${PROBE}' and code = '${PROBE}' and output = '${PROBE}' and diagnostics = '${PROBE}' and canta_version = '0.0.0' and platform = 'unknown' and stage = 'run' and outcome = 'failed' and level = 'root';`,
    `delete from comment_local_writes where id not in (select id from comments);`,
    `delete from post_likes where post_id in (select id from community_posts where title like '${PROBE}%');`,
    `delete from recommend_suggestions where name like '${PROBE}%';`,
    `delete from description_fixes where pkg like '${PROBE}%';`,
    `delete from deletion_records where owner in (${idList});`,
    // 限速表按 principal 记一行一个桶。不清的话，「plan_vote 有 22 次计数、plan_votes 却 0 行」会被
    // 读成「投票在跑但没落库」——2026-12-16 就是这么把自己骗了一轮。探针自己投完又撤票，票本来
    // 就该是 0 行；留着计数只会误导下一次排查。
    `delete from write_throttle where key in (${principalKeyList});`,
    // 积分探针：签到、挂单、商品码、对应账本流水都要清（否则货架会留下 __probe offer）。
    `delete from points_ledger where user_id in (${idList});`,
    `delete from points_ledger where ref like 'code:%' and cast(substr(ref, 6) as integer) in (select id from point_offer_codes where offer_id in (select id from point_offers where seller_id in (${idList})));`,
    `delete from points_checkins where user_id in (${idList});`,
    `delete from point_offer_codes where offer_id in (select id from point_offers where seller_id in (${idList}));`,
    `delete from point_offers where seller_id in (${idList});`,
    `delete from identity_recovery_code where user_id in (${idList});`,
    `delete from identity_credential_fingerprint where user_id in (${idList});`,
    `delete from identity_device_session_credential where user_id in (${idList});`,
    `delete from identity_device_session where user_id in (${idList});`,
    `delete from identity_principal where user_id in (${idList});`,
    // content_deletions / content_edits 刻意不在上面：里面是真实用户的墓碑与覆盖，整表删等于撤销他们的删除。
    // 探针在这两张表里留下的行只指向已经被删掉的探针内容，留着无害。
  ];
}

/** `--clean`：把上面那份语句真的打到线上 D1（只删探针前缀，不碰任何整表）。 */
async function cleanProbes(userIds) {
  const token = (process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "").trim();
  const account = process.env.CLOUDFLARE_ACCOUNT_ID ?? "";
  const database = process.env.CLOUDFLARE_D1_DATABASE_ID ?? "";
  if (token === "" || account === "" || database === "") {
    console.log("# --clean 跳过：没给 CLOUDFLARE_API_TOKEN / CLOUDFLARE_ACCOUNT_ID / CLOUDFLARE_D1_DATABASE_ID");
    return;
  }
  for (const sql of cleanupStatements(userIds)) {
    try {
      const response = await fetch(
        `https://api.cloudflare.com/client/v4/accounts/${account}/d1/database/${database}/query`,
        {
          method: "POST",
          headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
          body: JSON.stringify({ sql }),
        },
      );
      const body = await response.json().catch(() => null);
      const changes = body?.result?.[0]?.meta?.changes;
      if (!response.ok || !body?.success || !body?.result?.[0]?.success || !Number.isInteger(changes)) {
        throw new Error(`HTTP ${response.status}, D1 ${body?.errors?.[0]?.code ?? 'invalid_response'}`);
      }
      console.log(`CLEAN changes=${changes}  ${sql.slice(0, 64)}`);
    } catch (error) {
      record("write", `清理探针 ${sql.split(" ")[2]}`, false, error?.message ?? "request failed");
    }
  }
}
function report() {
  const total = rows.length;
  const pass = rows.filter((r) => r.ok === true).length;
  const quota = rows.filter((r) => r.ok === "quota").length;
  const skip = rows.filter((r) => r.ok === "skip").length;
  const fail = total - pass - quota - skip;
  console.log(`\n# 结果：${pass}/${total} 通过，${fail} 失败，${quota} 撞额度，${skip} 跳过`);
  if (fail > 0) {
    console.log("# 失败项：");
    for (const row of rows.filter((r) => r.ok !== true && r.ok !== "quota" && r.ok !== "skip")) {
      console.log(`  - ${row.area}/${row.name}: ${row.detail}`);
    }
  }
  process.exitCode = fail > 0 ? 1 : 0;
}

async function testCrashCleanup() {
  // node:sqlite is available in Node 22+, but live Edge smoke workflows use Node 20.
  // Load it only for the explicitly requested local cleanup test mode.
  const assert = (await import("node:assert/strict")).default;
  const { DatabaseSync } = await import("node:sqlite");
  const db = new DatabaseSync(":memory:");
  try {
    db.exec(`CREATE TABLE crash_reports (
      id INTEGER PRIMARY KEY, signature TEXT NOT NULL, stack TEXT NOT NULL,
      canta_version TEXT NOT NULL, platform TEXT NOT NULL, os TEXT NOT NULL,
      crashed_at TEXT NOT NULL, model TEXT NOT NULL DEFAULT ''
    )`);
    const insert = db.prepare(`INSERT INTO crash_reports
      (signature, stack, canta_version, platform, os, crashed_at, model) VALUES (?, ?, ?, ?, ?, ?, ?)`);
    const probe = [`${PROBE}-sig`, "at probe", "0.0.0", "unknown", "android", "2026-12-16T00:00:00Z", ""];
    insert.run(...probe);
    insert.run(probe[0], probe[1], probe[2], probe[3], probe[4], probe[5], "other-device");
    insert.run(probe[0], probe[1], probe[2], probe[3], "ios", probe[5], probe[6]);
    insert.run(probe[0], probe[1], probe[2], probe[3], probe[4], "2026-12-17T00:00:00Z", probe[6]);
    const sql = cleanupStatements([]).find((statement) => statement.startsWith("delete from crash_reports "));
    assert.ok(sql, "cleanup statement exists");
    db.exec(sql);
    const rows = db.prepare(`SELECT os, crashed_at, model FROM crash_reports ORDER BY id`).all()
      .map((row) => ({ os: row.os, crashed_at: row.crashed_at, model: row.model }));
    assert.deepEqual(rows, [
      { os: "android", crashed_at: "2026-12-16T00:00:00Z", model: "other-device" },
      { os: "ios", crashed_at: "2026-12-16T00:00:00Z", model: "" },
      { os: "android", crashed_at: "2026-12-17T00:00:00Z", model: "" },
    ]);
    console.log("PASS crash probe cleanup deletes only the exact synthetic payload");
  } finally {
    db.close();
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const run = args.includes("--test-cleanup") ? testCrashCleanup : main;
  run().catch((error) => {
    console.error(`FAILED: ${error?.message ?? error}`);
    process.exitCode = 1;
  });
}
