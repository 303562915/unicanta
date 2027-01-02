// Cloudflare Pages Function: `/api/v1/identity-bind` —— 装机/换设备时换一个身份。
//
// 客户端以 token 绑定 D1 身份。内部路由的 `SYNC_SECRET` 不向客户端开放。
//
// 公开不等于裸奔：按来源 IP 每分钟 30 次、body ≤ 8 KiB、token 8..120 字符，封禁返回 403。
import { identityBindPublic } from "../../../../edge/src/identity.js";

export async function onRequest(context) {
  return identityBindPublic(context.request, context.env);
}
