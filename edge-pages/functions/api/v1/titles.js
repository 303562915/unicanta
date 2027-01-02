// Cloudflare Pages Function: `/api/v1/titles` —— 某人的称号（含进度与解锁条件）。
//
// 读口：`?owner=` 可查别人（与 Supabase 原函数的 anon 授权一致），认得出 token 就把它当默认 owner。
import { readTitles } from "../../../../edge/src/title-read.js";

export async function onRequest(context) {
  const answered = await readTitles(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
