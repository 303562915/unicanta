import { applyCommentEvents } from "./comment-events.js";
import { readAiDeletionContext } from "./ai-deletion-context.js";
import { identityBind, identityBindPublic, identityResolve, identityResolvePublic } from "./identity.js";
import { identityCodeWrite } from "./identity-code.js";
import { accountWrite } from "./account-write.js";
import { airportWrite, readAirportTags } from "./airport-write.js";
import { batteryHealth } from "./battery-health.js";
import { bugReports } from "./bug-reports.js";
import { commentWrite } from "./comment-write.js";
import { cleanupExpiredCommentReports, commentReports } from "./comment-reports.js";
import { deletionSyncWrite } from "./deletion-sync.js";
import { contentWrite } from "./content-write.js";
import { readComments } from "./comment-read.js";
import { writeReadiness, renewReadiness } from "./comment-readiness.js";
import { readInbox } from "./inbox-read.js";
import { handleChat } from "./chat-route.js";
import { handleChatSocket } from "./chat-room.js";
import { readLevelFixHistory } from "./levelfix-history.js";
import { levelfixWrite } from "./levelfix-write.js";
import { pointsWrite } from "./points-write.js";
import { profileWrite } from "./profile-write.js";
import { postWrite } from "./post-write.js";
import { sponsorClaims } from "./sponsor-claims.js";
import { researchAccess } from "./research-access.js";
import { researchEntryConfig } from "./research-config.js";
import { notifyResearchApplicants } from "./research-notifications.js";
import { researchReview } from "./research-review.js";
import { discoverySurvey } from "./discovery-survey.js";
import { readPackageScores, readSnapshot } from "./snapshot-read.js";
import { readSponsorOwner } from "./sponsor-read.js";
import { sharedPlanWrite } from "./shared-plan-write.js";
import { submitWrite } from "./submit-write.js";
import { resolveRecommendationIcon, uploadRecommendationIcon } from "./recommend-icon.js";
import { recommendAppMeta } from "./recommend-app-meta.js";
import { telemetryExtraWrite } from "./telemetry-extra.js";
import { telemetryWrite } from "./telemetry-write.js";
import { readTitles } from "./title-read.js";
import { promotionAmbassadors } from "./promotion-ambassadors.js";
import { disabledWriteResponse } from "./write-kill.js";
import { voteWrite } from "./vote-write.js";
import { readHyperosCatalog, refreshHyperosCatalog } from "./hyperos-catalog.js";
import { readRecommendedApps } from "./recommended-apps.js";
import { hyperosSubscription, notifyHyperosSubscribers } from "./hyperos-notify.js";
import { haokaUpdates, haokaWatches } from "./haoka-watches.js";
import { haokaWeb, haokaWebWatch } from "./haoka-web.js";
import { haokaSync } from "./haoka-sync.js";
import { runHaokaCron } from "./haoka-catalog.js";
import { profileEmail } from "./user-email.js";
import { userEmailAuth } from "./user-email-auth.js";
import { accountDevices } from "./account-devices.js";
import { planUsage } from "./plan-usage.js";
import { favoriteApps, notifyFavoriteAppComments } from "./favorite-apps.js";
import { favoriteAirports, notifyFavoriteAirportComments, notifyFavoriteAirportPromos } from "./favorite-airports.js";
import { favoritesSync } from "./favorites.js";
import { hyperosReviews } from "./hyperos-reviews.js";
import { purgeOfficialChatsDaily } from "./chat-maintenance.js";
import { browserVault } from "./browser-vault.js";

const HEALTH_HEADERS = {
  "Cache-Control": "public, max-age=30, s-maxage=60",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

const NO_STORE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

const META_BODY = JSON.stringify({
  service: "unicanta-edge",
  apiVersion: 1,
  mode: "metadata",
});
const META_ETAG = '"unicanta-edge-meta-v1"';
const META_HEADERS = {
  "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
  "Content-Type": "application/json; charset=utf-8",
  ETag: META_ETAG,
  "X-Content-Type-Options": "nosniff",
};

/** 路径 → 写域名；不是写路径就返回 null（读口、内部口一律不受总闸影响）。 */
function domainOfPath(pathname) {
  if (pathname === "/api/v1/identity-bind" || pathname === "/api/v1/identity-resolve") return "identity";
  if (pathname === "/api/v1/comments" || pathname === "/api/v1/comments/like") return "comments";
  if (pathname === "/api/v1/comment-reports" || pathname === "/api/v1/comment-reports/vote") return "comments";
  if (pathname === "/api/v1/update-reports"
    || pathname === "/api/v1/crash-reports"
    || pathname === "/api/v1/tweak-reports"
    || pathname === "/api/v1/operation-failures"
    || pathname === "/api/v1/telemetry-challenges"
    || pathname === "/api/v1/telemetry-events") return "telemetry";
  if (pathname.startsWith("/api/v1/level-fix") || pathname === "/api/v1/package-addition-votes") return "levelfix";
  if (
    pathname === "/api/v1/plan-votes"
    || pathname === "/api/v1/package-votes"
    || pathname === "/api/v1/description-fixes/vote"
    || pathname === "/api/v1/recommendations/vote"
  ) return "votes";
  if (
    pathname === "/api/v1/posts"
    || pathname === "/api/v1/post-comments"
    || pathname === "/api/v1/post-boosts"
    || pathname === "/api/v1/post-comment-boosts"
    || pathname === "/api/v1/sponsor-entries"
    || pathname === "/api/v1/sponsor-entries/mine" || pathname === "/api/v1/sponsor-entries/hide"
  ) return "posts";
  if (pathname === "/api/v1/sponsor-claims" || pathname === "/api/v1/sponsor-claims/mine") return "posts";
  if (["/api/v1/research-access/apply", "/api/v1/research-access/invite", "/api/v1/research-access/redeem"].includes(pathname)) return "airport";
  if (pathname === "/api/v1/discovery-survey" || pathname === "/api/v1/promotion-ambassadors") return "submit";
  if (
    pathname === "/api/v1/package-additions"
    || pathname === "/api/v1/stamps"
    || pathname === "/api/v1/plan-submits"
    || pathname === "/api/v1/upload-challenge"
  ) return "content";
  if (
    pathname === "/api/v1/user-login"
    || pathname === "/api/v1/profile-name"
    || pathname === "/api/v1/ban-status"
    // 0024 之后资料/关注也归账号域：关掉 `account` 应该把它们一起关掉，否则要记两组名字。
    || pathname === "/api/v1/profile"
    || pathname === "/api/v1/user-profile"
    || pathname === "/api/v1/profile-avatar"
    || pathname === "/api/v1/profile-bio"
    || pathname === "/api/v1/follow"
    || pathname === "/api/v1/account-devices"
  ) return "account";
  // 0023 的两个提交口与推荐下载元数据写口归 submit；总闸只拦非 GET。
  if (pathname === "/api/v1/browser-vault") return "browser";
  if (pathname === "/api/v1/plan-usage") return "content";
  if (pathname === "/api/v1/recommendations" || pathname === "/api/v1/description-fixes"
    || pathname === "/api/v1/description-fix-deletes"
    || pathname === "/api/v1/recommend-app-meta") return "submit";
  // 0025：改/删自己的内容。
  if (pathname === "/api/v1/post-likes" || pathname === "/api/v1/post-deletes"
    || pathname === "/api/v1/post-comment-deletes"
    // 撤 boost 与 `post_boost_add` 同一个域：`EDGE_WRITE_KILL=posts` 应该把它们一起关掉。
    || pathname === "/api/v1/post-boost-deletes"
    || pathname === "/api/v1/post-comment-boost-deletes") return "posts";
  // 0029 + 0035：分享方案与它下面的评论。评论读写归同一个域：关掉 `sharedplans` 就该一起关掉。
  if (pathname === "/api/v1/shared-plans" || pathname === "/api/v1/shared-plans/add"
    || pathname === "/api/v1/shared-plans/vote"
    || pathname === "/api/v1/shared-plans/voters"
    || pathname === "/api/v1/shared-plans/comments"
    || pathname === "/api/v1/shared-plans/comment"
    || pathname === "/api/v1/shared-plans/update"
    || pathname === "/api/v1/shared-plans/delete") return "sharedplans";
  if (pathname === "/api/v1/plans" || pathname === "/api/v1/plan-note" || pathname === "/api/v1/plan-deletes"
    || pathname === "/api/v1/deletion-sync" || pathname === "/api/v1/deletion-get") return "content";
  // 0026：恢复码走身份域，与 bind/resolve 一起关。
  if (pathname === "/api/v1/identity-code" || pathname === "/api/v1/identity-code/recover") return "identity";
  if (pathname.startsWith("/api/v1/airport-") || pathname.startsWith("/api/v1/crowd-airport")) return "airport";
  if (pathname.startsWith("/api/v1/point")) return "points";
  if (pathname === "/api/v1/battery-reports" || pathname === "/api/v1/battery-ranking") return "battery";
  // 0089：聊天读口。单独一个域：关掉聊天不该连带关掉社区，聊天出问题也不该让推荐页白屏。
  if (pathname === "/api/v1/hyperos-reviews") return "hyperos";
  if (pathname === "/api/v1/haoka-watches" || pathname === "/api/v1/haoka-web-watch" || pathname === "/api/v1/haoka-sync") return "haoka";
  if (pathname === "/api/v1/chat") return "chat";
  return null;
}
function ifNoneMatchMatches(header, etag) {
  if (!header) return false;
  return header.split(",").some((candidate) => {
    const tag = candidate.trim();
    return tag === "*" || tag === etag || tag === `W/${etag}`;
  });
}

function jsonResponse(body, status, headers) {
  return new Response(JSON.stringify(body), { status, headers });
}

export default {
  async fetch(request, env = {}, ctx = null) {
    const url = new URL(request.url);

    if (url.pathname === "/internal/v1/ai-deletion-context") {
      return readAiDeletionContext(request, env);
    }

    if (url.pathname === "/internal/v1/comment-events") {
      return applyCommentEvents(request, env);
    }

    // The reconciler's verdict: the only supported way to open or close the read route.
    if (url.pathname === "/internal/v1/comment-readiness") {
      // `?renew=1` runs the outage-mode renewal and reports why it did or did not happen. It is
      // authenticated like the write path and is the only way to observe renewal from outside.
      if (url.searchParams.get("renew") === "1") {
        return renewReadiness(env).then((result) => jsonResponse(result, 200, NO_STORE_HEADERS));
      }
      return writeReadiness(request, env);
    }

    // Identity shadow: private D1 fingerprint mapping. Same service gate as the comment routes, and
    // no `/api/v1/*` equivalent — nothing public may reveal whether a token exists. Both routes do
    // nothing until IDENTITY_HMAC_SECRET is configured, and neither participates in any read or
    // write path yet (see IDENTITY.md).
    if (url.pathname === "/internal/v1/identity-bind") {
      return identityBind(request, env);
    }

    if (url.pathname === "/internal/v1/identity-resolve") {
      return identityResolve(request, env);
    }

    if (url.pathname === "/health") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return jsonResponse({ error: "method_not_allowed" }, 405, {
          ...NO_STORE_HEADERS,
          Allow: "GET, HEAD",
        });
      }

      return new Response(request.method === "HEAD" ? null : JSON.stringify({ status: "ok" }), {
        status: 200,
        headers: HEALTH_HEADERS,
      });
    }

    // 远端总闸：`EDGE_WRITE_KILL` 是一个逗号/空格分隔的域名清单（也接受 `all`），命中的域当场 503。
    //
    // 客户端开关改不了线上；这个闸允许暂停单个写域，被暂停的请求明确返回服务不可用。
    if (env?.EDGE_WRITE_KILL && request.method !== "GET" && request.method !== "HEAD") {
      const domain = domainOfPath(url.pathname);
      const disabled = domain !== null && disabledWriteResponse(env, domain);
      if (disabled) return disabled;
    }

    // 公开身份口：客户端以 token 绑定和解析 D1 身份；按来源 IP 限速，并在这里检查封禁。
    if (url.pathname === "/api/v1/identity-bind") {
      return identityBindPublic(request, env);
    }

    if (url.pathname === "/api/v1/identity-resolve") {
      return identityResolvePublic(request, env);
    }

    // 恢复码（0026）：设码与用码找回。只存 HMAC 指纹，明文只在这次请求的内存里。
    if (url.pathname === "/api/v1/identity-code" || url.pathname === "/api/v1/identity-code/recover") {
      const coded = await identityCodeWrite(request, env);
      if (coded) return coded;
    }

    if (url.pathname === "/api/v1/comments/like") {
      return commentWrite(request, env, ctx);
    }

    if (url.pathname === "/api/v1/comment-reports" || url.pathname === "/api/v1/comment-reports/vote") {
      const reported = await commentReports(request, env);
      if (reported) return reported;
    }

    if (url.pathname === "/api/v1/bug-reports") {
      return bugReports(request, env);
    }

    if (url.pathname === "/api/v1/comments") {
      // 写侧先试；GET/HEAD 返回 null（不接管），读侧照旧走 readiness 闸门 + 游标分页。
      const written = await commentWrite(request, env, ctx);
      if (written) return written;
      return readComments(request, env);
    }

    // 更新诊断上报（0012）：在 D1 留下检查、下载和安装的诊断证据。
    // 遥测扩展（0027）：崩溃 / 调整 / 操作失败 / 挑战 + 事件批次。全部匿名，只以散列记限速 key。
    if (
      url.pathname === "/api/v1/crash-reports"
      || url.pathname === "/api/v1/tweak-reports"
      || url.pathname === "/api/v1/operation-failures"
      || url.pathname === "/api/v1/telemetry-challenges"
      || url.pathname === "/api/v1/telemetry-events"
    ) {
      const reported = await telemetryExtraWrite(request, env);
      if (reported) return reported;
    }

    if (url.pathname === "/api/v1/update-reports") {
      const written = await telemetryWrite(request, env);
      if (written) return written;
    }

    // 级别修正与包新增投票（0013 / 0033）。`level-fixes` 与 `level-fix-ballots` 都是读写同路：
    // POST 归写侧（提一条提案 / 投三维度票），GET/HEAD 返回 null（不接管），照旧落到下面的快照路由表
    // —— 0033 之后那两条读走 `level_fixes_visible` / `level_fix_ballots_visible`。
    if (
      url.pathname === "/api/v1/level-fixes"
      || url.pathname === "/api/v1/level-fixes/vote"
      || url.pathname === "/api/v1/level-fix-ballots"
      || url.pathname === "/api/v1/package-addition-votes"
    ) {
      const written = await levelfixWrite(request, env);
      if (written) return written;
    }

    // 修正历史（0013 的 `level_fix_ballots` 明细）：`level_fix_ballot_history` 也在 402 那一侧，
    // 只走 RPC 的话「修正历史」永远是空的。读口不在上面那张写路由表里，所以要单独接一段 ——
    // 不接就是落到最后的 501（`snapshotRoutes` 里也没有它，它不是投影路由）。
    if (url.pathname === "/api/v1/level-fix-history") {
      return readLevelFixHistory(request, env);
    }

    // 投票写侧（0010）：D1 是权威写入点。POST 归这里；GET/HEAD 返回 null（不接管），
    // 于是 `/api/v1/package-votes` 的读请求照旧落到下面的快照路由表。
    if (
      url.pathname === "/api/v1/plan-votes"
      || url.pathname === "/api/v1/package-votes"
      || url.pathname === "/api/v1/description-fixes/vote"
      || url.pathname === "/api/v1/recommendations/vote"
    ) {
      const written = await voteWrite(request, env);
      if (written) return written;
    }

    if (url.pathname === "/api/v1/sponsor-claims" || url.pathname === "/api/v1/sponsor-claims/mine") {
      const claims = await sponsorClaims(request, env);
      if (claims) return claims;
    }

    if (url.pathname === "/api/v1/research-access/config") return researchEntryConfig(request, env);
    if (["/api/v1/research-access", "/api/v1/research-access/apply", "/api/v1/research-access/invite", "/api/v1/research-access/redeem"].includes(url.pathname)) {
      return researchAccess(request, env);
    }

    if (url.pathname === "/api/v1/research-review/list"
      || url.pathname === "/api/v1/research-review/detail"
      || url.pathname === "/api/v1/research-review/review") {
      // 专用审核口在模块内校验独立能力密钥及审核写闸，不授予其他后台操作。
      return researchReview(request, env);
    }

    if (url.pathname === "/api/v1/promotion-ambassadors") {
      return promotionAmbassadors(request, env);
    }

    if (url.pathname === "/api/v1/discovery-survey") {
      return discoverySurvey(request, env);
    }

    if (url.pathname === "/api/v1/recommend-app-meta") {
      const response = await recommendAppMeta(request, env, { ctx });
      return response;
    }

    // 帖子域写侧（0011）：D1 是权威写入点。POST 归这里；GET/HEAD 返回 null（不接管），
    // 读请求由下面的快照路由表分发。
    if (
      url.pathname === "/api/v1/posts"
      || url.pathname === "/api/v1/post-comments"
      || url.pathname === "/api/v1/post-boosts"
      || url.pathname === "/api/v1/post-comment-boosts"
      || url.pathname === "/api/v1/sponsor-entries"
      || url.pathname === "/api/v1/sponsor-entries/mine"
      || url.pathname === "/api/v1/sponsor-entries/hide"
      // 0025：点赞帖子、删帖、删回帖。
      || url.pathname === "/api/v1/post-likes"
      || url.pathname === "/api/v1/post-deletes"
      || url.pathname === "/api/v1/post-comment-deletes"
      // 撤自己发的那条 boost（`post_boost_delete`）。
      || url.pathname === "/api/v1/post-boost-deletes"
      || url.pathname === "/api/v1/post-comment-boost-deletes"
    ) {
      const written = await postWrite(request, env, ctx);
      if (written) return written;
    }

    // 用户产内容的写侧（0014）：包新增上报 / 印章 / 方案提交 / 上传挑战。
    // **必须排在 snapshotRoutes 之前** —— `package-additions` 就在那张表里，
    // 跑到那行会被 `readSnapshot` 吃掉，POST 会变成 405。
    if (
      url.pathname === "/api/v1/package-additions"
      || url.pathname === "/api/v1/stamps"
      || url.pathname === "/api/v1/plan-submits"
      || url.pathname === "/api/v1/upload-challenge"
      // 0025：改/删自己的方案与备注。`/api/v1/plans` 同时是快照读的第一条路由，
      // 所以这一段必须排在 `snapshotRoutes` 之前 —— contentWrite 对 GET 返回 null，读照旧交出去。
      || url.pathname === "/api/v1/plans"
      || url.pathname === "/api/v1/plan-note"
      || url.pathname === "/api/v1/plan-deletes"
    ) {
      const written = await contentWrite(request, env);
      if (written) return written;
    }

    // 账号资料（0017）：改名与「我被封了吗」。`profile-name` 是客户端真正调的那个改名 RPC。
    if (
      url.pathname === "/api/v1/user-login"
      || url.pathname === "/api/v1/profile-name"
      || url.pathname === "/api/v1/ban-status"
    ) {
      const handled = await accountWrite(request, env);
      if (handled) return handled;
    }

    // 机场域（0016）：加条目 / 投票 / 评分 / 订阅 / 众筹加条目 / 众筹参与 / 机场评论。
    // 必须排在 snapshotRoutes 之前 —— `airport-entries` 与 `crowd-airports` 就在那张表里。
    if (
      url.pathname === "/api/v1/airport-entries"
      || url.pathname === "/api/v1/airport-votes"
      || url.pathname === "/api/v1/airport-ratings"
      || url.pathname === "/api/v1/airport-subscriptions"
      || url.pathname === "/api/v1/crowd-airports"
      || url.pathname === "/api/v1/crowd-airport-pledges"
      || url.pathname === "/api/v1/airport-comments"
      || url.pathname === "/api/v1/airport-tags"
    ) {
      const written = await airportWrite(request, env, ctx);
      if (written) return written;
    }

    // 个人资料与关注（0024）：头像/签名/关注/粉丝。七条都只认请求头 token。
    // 注意 `/api/v1/profile` 与 `/api/v1/profile-name` 是两个不同字符串，不冲突。
    if (
      url.pathname === "/api/v1/profile"
      || url.pathname === "/api/v1/user-profile"
      || url.pathname === "/api/v1/profile-avatar"
      || url.pathname === "/api/v1/profile-bio"
      || url.pathname === "/api/v1/follow"
      || url.pathname === "/api/v1/followers"
      || url.pathname === "/api/v1/following"
    ) {
      const profiled = await profileWrite(request, env);
      if (profiled) return profiled;
    }

    // 提交口（0023）：推荐条目与描述修正的「提交」那一半。这两条路径同时也是快照读，
    // 所以必须排在 snapshotRoutes 之前，且写模块对 GET 返回 null 把读让出去。
    if (url.pathname === "/api/v1/recommendations" || url.pathname === "/api/v1/description-fixes"
      || url.pathname === "/api/v1/description-fix-deletes") {
      const submitted = await submitWrite(request, env, { resolveIcon: resolveRecommendationIcon, uploadIcon: uploadRecommendationIcon });
      if (submitted) return submitted;
    }

    // 电池健康上报、历史与排名（0040/0041）：POST 上传一条解析结果，GET 拉自己的历史 / 排名。
    if (url.pathname === "/api/v1/battery-reports" || url.pathname === "/api/v1/battery-ranking") {
      const battery = await batteryHealth(request, env);
      if (battery) return battery;
    }

    // 分享方案（0029）：列表 / 发布 / 投票。读口允许匿名（`mine` 恒 false），写口要身份。
    // 评论两条（0035）：`/comments` 读（匿名可读）、`/comment` 写（要身份）。
    if (
      url.pathname === "/api/v1/shared-plans"
      || url.pathname === "/api/v1/shared-plans/add"
      || url.pathname === "/api/v1/shared-plans/vote"
      || url.pathname === "/api/v1/shared-plans/voters"
      || url.pathname === "/api/v1/shared-plans/comments"
      || url.pathname === "/api/v1/shared-plans/comment"
    ) {
      const shared = await sharedPlanWrite(request, env, ctx);
      if (shared) return shared;
    }

    // 卸载/冻结清单同步（0028）：一人一行、每次全量覆盖。
    if (url.pathname === "/api/v1/deletion-sync" || url.pathname === "/api/v1/deletion-get") {
      const recorded = await deletionSyncWrite(request, env);
      if (recorded) return recorded;
    }

    // 通知（0018）：查询时现算，不引入写入钩子。三条都只认请求头 token。
    if (
      url.pathname === "/api/v1/inbox"
      || url.pathname === "/api/v1/inbox-summary"
      || url.pathname === "/api/v1/inbox-seen"
      || url.pathname === "/api/v1/inbox-clear"
    ) {
      const inbox = await readInbox(request, env);
      if (inbox) return inbox;
    }

    // 称号（0019）：`/titles` 可以查别人（与原文 anon 授权一致），`/title-progress` 只给本人。
    if (url.pathname === "/api/v1/titles" || url.pathname === "/api/v1/title-progress" || url.pathname === "/api/v1/title-leaderboard") {
      const titled = await readTitles(request, env);
      if (titled) return titled;
    }

    // 称号「赞助者」的逐笔明细（`sponsor_by_owner` 的读口）。与 `/api/v1/sponsor-entries` 那条
    // 赞助墙同源：同一张本机表、同一份投影、同一个 overlay，只是按 owner 收窄。
    if (url.pathname === "/api/v1/sponsor-owner") {
      const sponsor = await readSponsorOwner(request, env);
      if (sponsor) return sponsor;
    }

    // 聊天读口（0089）：`conversations_for` / `conversation_detail` / `messages_*` / `conversation_live`。
    // 一条 POST 按 body 里的 `fn` 分发 —— 与客户端 `rpc(name, payload)` 一一对应，切流只换地址。
    if (url.pathname === "/api/v1/chat/socket") {
      const socket = await handleChatSocket(request, env);
      if (socket) return socket;
    }

    if (url.pathname === "/api/v1/chat") {
      const chat = await handleChat(request, env);
      if (chat) return chat;
    }

    // 兑换中心（0020）：积分账本 / 货架 / 发布兑换码 / 兑换 / 我的码 / 签到。
    // 用前缀匹配而不是逐个列路径：这一域的路由还在长（签到就是后补的），
    // 漏列一条的表现是「404 或落到快照表的 405」，不好查。
    if (url.pathname.startsWith("/api/v1/point")) {
      const spent = await pointsWrite(request, env);
      if (spent) return spent;
    }

    if (url.pathname === "/api/v1/package-scores") return readPackageScores(request, env);
    if (url.pathname === "/api/v1/hyperos-subscription") return hyperosSubscription(request, env);
    if (url.pathname === "/api/v1/haoka-watches") return haokaWatches(request, env);
    if (url.pathname === "/api/v1/haoka-updates") return haokaUpdates(request, env);
    if (url.pathname === "/api/v1/haoka-web") return haokaWeb(request, env);
    if (url.pathname === "/api/v1/haoka-web-watch") return haokaWebWatch(request, env);
    if (url.pathname === "/api/v1/haoka-sync") return haokaSync(request, env);
    if (url.pathname === "/api/v1/profile-email") return profileEmail(request, env);
    if (url.pathname === "/api/v1/email-account") return userEmailAuth(request, env);
    if (url.pathname === "/api/v1/account-devices") return accountDevices(request, env);
    if (url.pathname === "/api/v1/plan-usage") return planUsage(request, env);
    if (url.pathname === "/api/v1/browser-vault") return browserVault(request, env);
    if (url.pathname === "/api/v1/favorite-apps") return favoriteApps(request, env);
    if (url.pathname === "/api/v1/favorite-airports") return favoriteAirports(request, env);
    if (url.pathname === "/api/v1/favorites") return favoritesSync(request, env);
    if (url.pathname === "/api/v1/hyperos-catalog") return readHyperosCatalog(request, env);
    if (url.pathname === "/api/v1/hyperos-reviews") return hyperosReviews(request, env);
    if (url.pathname === "/api/v1/recommended-apps") return readRecommendedApps(request, env);
    if (url.pathname === "/api/v1/airport-tags") {
      const tags = await readAirportTags(request, env);
      if (tags) return tags;
    }

    const snapshotRoutes = new Map([
      ["/api/v1/plans", "plans"],
      ["/api/v1/recommendations", "recommendations"],
      ["/api/v1/airport-entries", "airportEntries"],
      ["/api/v1/crowd-airports", "crowdAirports"],
      ["/api/v1/package-votes", "packageVotes"],
      ["/api/v1/description-fixes", "descriptionFixes"],
      ["/api/v1/level-fixes", "levelFixes"],
      ["/api/v1/level-fix-ballots", "levelFixBallots"],
      ["/api/v1/posts", "posts"],
      ["/api/v1/post-comments", "postComments"],
      ["/api/v1/post-boosts", "postBoosts"],
      ["/api/v1/post-comment-boosts", "postCommentBoosts"],
      ["/api/v1/sponsor-entries", "sponsorEntries"],
      ["/api/v1/package-additions", "packageAdditions"],
    ]);
    const snapshotKind = snapshotRoutes.get(url.pathname);
    if (snapshotKind) return readSnapshot(request, env, snapshotKind);

    if (url.pathname === "/api/v1/meta") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return jsonResponse({ error: "method_not_allowed" }, 405, {
          ...NO_STORE_HEADERS,
          Allow: "GET, HEAD",
        });
      }

      if (ifNoneMatchMatches(request.headers.get("If-None-Match"), META_ETAG)) {
        return new Response(null, { status: 304, headers: META_HEADERS });
      }

      return new Response(request.method === "HEAD" ? null : META_BODY, {
        status: 200,
        headers: META_HEADERS,
      });
    }

    return jsonResponse(
      { error: "not_implemented", message: "This API route is not implemented." },
      501,
      NO_STORE_HEADERS,
    );
  },

  // Cron entry point：D1 内容维护、公开目录抓取和订阅通知。
  async scheduled(controller, env, ctx) {
    const scheduledAt = controller?.scheduledTime ?? Date.now();
    const task = (async () => {
      const researchNotify = await notifyResearchApplicants(env).catch(() => ({ sent: 0, failed: 0, error: "notify_unavailable" }));
      console.log(JSON.stringify({ task: "research_review_notify", ...researchNotify }));
      const reportCleanup = await cleanupExpiredCommentReports(env, scheduledAt)
        .catch((error) => ({ deleted: 0, error: String(error?.message ?? error).slice(0, 200) }));
      console.log(JSON.stringify({ task: "comment_report_expiry", ...reportCleanup }));
      const chatPurge = await purgeOfficialChatsDaily(env, scheduledAt)
        .catch((error) => ({ skipped: true, error: String(error?.message ?? error).slice(0, 200) }));
      console.log(JSON.stringify({ task: "chat_official_daily_purge", ...chatPurge }));
      const catalogRefresh = await refreshHyperosCatalog(env).catch(() => ({ ok: false, error: "refresh_crashed" }));
      // Worker invocation logs are the only durable clue when source/API data drifts.
      console.log(JSON.stringify({ task: "hyperos_catalog_refresh", ...catalogRefresh }));
      const notify = await notifyHyperosSubscribers(env).catch(() => ({ ok: false, error: "notify_crashed" }));
      console.log(JSON.stringify({ task: "hyperos_notify", ...notify }));
      const haoka = await runHaokaCron(env).catch((error) => ({
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
      console.log(JSON.stringify({ task: "haoka_watch", ...haoka }));
      const appNotify = await notifyFavoriteAppComments(env).catch(() => ({ ok: false, error: "app_notify_crashed" }));
      console.log(JSON.stringify({ task: "favorite_app_notify", ...appNotify }));
      const airportNotify = await notifyFavoriteAirportComments(env).catch(() => ({ ok: false, error: "airport_notify_crashed" }));
      console.log(JSON.stringify({ task: "favorite_airport_notify", ...airportNotify }));
      const airportPromoNotify = await notifyFavoriteAirportPromos(env).catch(() => ({ ok: false, error: "airport_promo_notify_crashed" }));
      console.log(JSON.stringify({ task: "favorite_airport_promo_notify", ...airportPromoNotify }));
      return {
        researchNotify,
        hyperosCatalog: catalogRefresh,
        hyperosNotify: notify,
        favoriteAppNotify: appNotify,
        favoriteAirportNotify: airportNotify,
        favoriteAirportPromoNotify: airportPromoNotify,
      };
    })();

    if (ctx && typeof ctx.waitUntil === "function") {
      ctx.waitUntil(task);
      return new Response(JSON.stringify({ scheduled: true }), {
        status: 200,
        headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8" },
      });
    }
    return new Response(JSON.stringify(await task), {
      status: 200,
      headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8" },
    });
  },
};

// Durable Object：每个会话一个 ChatRoom（见 chat-room.js）。
export { ChatRoom } from "./chat-room.js";

