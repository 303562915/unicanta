// Cloudflare Pages Function: `/api/v1/inbox-summary` —— 通知（查询时现算，不引入写入钩子）。
//
// 三条都只认请求头 token；Pages 项目必须配同一个 `IDENTITY_HMAC_SECRET`，否则这里恒 503。
import { readInbox } from "../../../../edge/src/inbox-read.js";

export async function onRequest(context) {
  const answered = await readInbox(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
