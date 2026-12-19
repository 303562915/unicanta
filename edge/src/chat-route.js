// `POST /api/v1/chat` 的统一入口：方法、身份、请求体各判一次，然后按 `fn` 交给读侧 / 写侧 / 群管理。
//
// 为什么要有这一层：请求体只能读一次（`request.text()` 第二次会抛 "body already used"），
// 所以「读侧尝试 → 写侧尝试」这种串联不能各自去解 body。谁都想解，就得有人先解一次再分发。
//
// 参数名：客户端 `SocialRepository.rpc(name, payload)` 发的是 Supabase 的 `p_owner` / `p_conversation` /
// `p_body` / `p_mentions` 这一套名字。切流时客户端只换地址、不换参数，所以入口这里把 `p_` 前缀
// 拆掉复制一份 —— 模块里统一用短名（`conversation` / `body` / `mentions`），两种写法都认。
//
// 身份口径（与原文的差异写在 chat-read.js / chat-write.js 表头，这里只重复最要紧的一条）：
// 原文 22 个聊天函数都收 `p_token text default ''`，认不出 token 就退回自报的 `p_owner`。
// 边缘只认 token —— 认不出 401；`body.owner` 与 token 不一致 403。聊天内容不是公开数据，
// 那个「认不出就信自报」的口子在单机沙箱里挡不住任何人。
import { resolveIdentity } from "./identity.js";
import { readChatPayload, chatRequestHelpers } from "./chat-read.js";
import { writeChatPayload } from "./chat-write.js";
import { groupChatPayload } from "./chat-group.js";

const { hasD1, readBody, normalizeOwner, fail } = chatRequestHelpers;

/** `p_conversation` → `conversation`，短名原样保留。`p_token` 也照做，但没人会去读它。 */
function normalizePayload(raw) {
  const out = { ...raw };
  for (const [key, value] of Object.entries(raw)) {
    if (key.startsWith("p_")) out[key.slice(2)] = value;
  }
  return out;
}

export async function handleChat(request, env) {
  if (!hasD1(env)) return null;
  // 切流闸：`CHAT_ENABLED` 不是 `"true"` 就回 503，客户端见到 5xx 会落回 Supabase。
  // 聊天是两边都能写的域，旧客户端还在往 Supabase 写的时候不能先让新客户端往 D1 写 ——
  // 同一个群会在两边各长一半。所以闸默认关着，等所有在线客户端都带上路由再翻。
  if (env?.CHAT_ENABLED !== "true") {
    return fail(503, "chat_disabled", "聊天边缘口还没开");
  }
  if (request.method !== "POST") {
    return fail(405, "method_not_allowed", "聊天接口只接受 POST");
  }

  const identity = await resolveIdentity(request, env);
  if (!identity) return fail(401, "identity_required", "没认出身份，登录一下再来");
  const me = identity.userId;

  const body = await readBody(request);
  if (body.error === "payload_too_large") return fail(413, "payload_too_large", "请求体太大");
  if (body.error) return fail(400, "invalid_body", "请求体不是 JSON 对象");

  const payload = normalizePayload(body.value);

  // `owner` 只用来核对，不用来定身份。
  const claimed = normalizeOwner(payload.owner);
  if (claimed !== "" && claimed !== me) {
    return fail(403, "identity_mismatch", "请求里的身份与登录身份不一致");
  }

  // 三侧依次判：写口（13 个）→ 群管理（13 个）→ 读口（8 个）。都不是才是不认识。
  // 顺序不影响正确性（三张表互不重叠），写侧更少、判得更快，所以放前面。
  const ip = request.headers.get("cf-connecting-ip") ?? "";

  const written = await writeChatPayload(payload, env, me, identity.displayName ?? "");
  if (written) return written;

  const grouped = await groupChatPayload(payload, env, me, ip);
  if (grouped) return grouped;

  const read = await readChatPayload(payload, env, me);
  if (read) return read;

  const fn = typeof payload.fn === "string" ? payload.fn : "";
  return fail(400, "unknown_function", `不认识的聊天接口：${fn.slice(0, 40)}`);
}
