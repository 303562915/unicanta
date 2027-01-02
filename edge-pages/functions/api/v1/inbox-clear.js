// Cloudflare Pages Function: `/api/v1/inbox-clear` —— 清空本人的互动通知水位。
import { readInbox } from "../../../../edge/src/inbox-read.js";

export async function onRequest(context) {
  const answered = await readInbox(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
