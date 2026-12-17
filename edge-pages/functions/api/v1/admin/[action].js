// Cloudflare Pages Function：`/api/v1/admin/<action>` —— 边缘版管理后台入口。
//
// 路由按文件名挂载：`functions/api/v1/admin/[action].js` 捕获 `/api/v1/admin/*` 的单段动作名
// （check / users / user-detail / bans / ban / unban / stats / content / content-moderate）。
// 具体鉴权、限速、SQL 都在 `edge/src/admin-console.js`，这里只转发 request/env/action。
import { adminConsole } from "../../../../../edge/src/admin-console.js";

export async function onRequest(context) {
  const raw = context?.params?.action;
  const action = Array.isArray(raw) ? raw[0] : raw;
  return adminConsole(context.request, context.env, action);
}
