// Cloudflare Pages Function: `/api/v1/title-leaderboard` —— 贡献排行榜。
import { readTitles } from "../../../../edge/src/title-read.js";

export async function onRequest(context) {
  const answered = await readTitles(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
