// Cloudflare Pages Function: `/api/v1/identity-resolve` —— token 换 userId，只读。
//
// 客户端每次启动都要知道「我是谁」，而 Supabase 那一侧 402。这条只认请求头里的 token
// （`Authorization: Bearer` / `X-Canta-Token`），不读 body，所以 token 不会出现在 URL 或日志里。
import { identityResolvePublic } from "../../../../edge/src/identity.js";

export async function onRequest(context) {
  return identityResolvePublic(context.request, context.env);
}
