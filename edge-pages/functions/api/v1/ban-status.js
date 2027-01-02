// Cloudflare Pages Function: `/api/v1/ban-status` —— 「这台机器/这个 token 被封了吗」。
//
// 读口：GET/HEAD 认请求头 token；客户端现在还发 POST + body `{"p_token":…}`（`rpc` 的形状），
// `accountWrite` 两种都收，所以这里直接交给它、不另设 405 分支。
import { accountWrite } from "../../../../edge/src/account-write.js";

export async function onRequest(context) {
  return accountWrite(context.request, context.env);
}
