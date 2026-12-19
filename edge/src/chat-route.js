// `POST /api/v1/chat` 的统一入口：方法、身份、请求体各判一次，然后按 `fn` 交给读侧或写侧。
//
// 为什么要有这一层：请求体只能读一次（`request.text()` 第二次会抛 "body already used"），
// 所以「读侧尝试 → 写侧尝试」这种串联不能各自去解 body。谁都想解，就得有人先解一次再分发。
//
// 身份口径（与原文的差异写在 chat-read.js / chat-write.js 表头，这里只重复最要紧的一条）：
// 原文 22 个聊天函数都收 `p_token text default ''`，认不出 token 就退回自报的 `p_owner`。
// 边缘只认 token —— 认不出 401；`body.owner` 与 token 不一致 403。聊天内容不是公开数据，
// 那个「认不出就信自报」的口子在单机沙箱里挡不住任何人。
import { resolveIdentity } from "./identity.js";
import { readChatPayload, chatRequestHelpers } from "./chat-read.js";
import { writeChatPayload } from "./chat-write.js";

const { MAX_BODY_BYTES, hasD1, readBody, normalizeOwner, fail } = chatRequestHelpers;

export async function handleChat(request, env) {
  if (!hasD1(env)) return null;
  if (request.method !== "POST") {
    return fail(405, "method_not_allowed", "聊天接口只接受 POST");
  }

  const identity = await resolveIdentity(request, env);
  if (!identity) return fail(401, "identity_required", "没认出身份，登录一下再来");
  const me = identity.userId;

  const body = await readBody(request);
  if (body.error === "payload_too_large") return fail(413, "payload_too_large", "请求体太大");
  if (body.error) return fail(400, "invalid_body", "请求体不是 JSON 对象");

  const payload = body.value;

  // `owner` 只用来核对，不用来定身份。
  const claimed = normalizeOwner(payload.owner);
  if (claimed !== "" && claimed !== me) {
    return fail(403, "identity_mismatch", "请求里的身份与登录身份不一致");
  }

  // 先写后读：写口的 fn 是有限的十三个，读侧不认识就会返回 null，顺序不影响正确性，
  // 但写口更少、判得更快。两边都返回 null 才是真的不认识。
  const written = await writeChatPayload(payload, env, me, identity.displayName ?? "");
  if (written) return written;

  const read = await readChatPayload(payload, env, me);
  if (read) return read;

  const fn = typeof payload.fn === "string" ? payload.fn : "";
  return fail(400, "unknown_function", `不认识的聊天接口：${fn.slice(0, 40)}`);
}

/** 请求体上限公开给 Pages 那一层做同样的判断。 */
export const CHAT_MAX_BODY_BYTES = MAX_BODY_BYTES;
