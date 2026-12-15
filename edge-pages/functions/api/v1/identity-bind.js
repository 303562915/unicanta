// Cloudflare Pages Function: `/api/v1/identity-bind` —— 装机/换设备时换一个身份。
//
// 为什么需要这条公开路由：Supabase 数据面 402 之后，客户端的 `identity_bind` 全挂，
// 新装机的用户拿不到身份，等于什么都写不了。Worker 内部的 `/internal/v1/identity-bind` 要
// `SYNC_SECRET`，客户端拿不到也不该拿到；这里用 `identityBindPublic`：只要 token 本身。
//
// 公开不等于裸奔：按来源 IP 每分钟 30 次、body ≤ 8 KiB、token 8..120 字符，封禁返回 403。
import { identityBindPublic } from "../../../../edge/src/identity.js";

export async function onRequest(context) {
  return identityBindPublic(context.request, context.env);
}
