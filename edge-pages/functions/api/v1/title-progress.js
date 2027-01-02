// Cloudflare Pages Function: `/api/v1/title-progress` —— 称号进度（只给本人看）。
//
// 与 `/titles` 的口径不同：这条在原文里是 `revoke all from public`，所以必须带身份，且 `?owner` 与身份不符就 403。
import { readTitles } from "../../../../edge/src/title-read.js";

export async function onRequest(context) {
  const answered = await readTitles(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
