// Cloudflare Pages Function: `/api/v1/airport-tags` —— 读标签票数（GET），投票写侧（POST）走 airportWrite。
import { airportWrite, readAirportTags } from "../../../../edge/src/airport-write.js";

export async function onRequest(context) {
  const written = await airportWrite(context.request, context.env);
  if (written) return written;
  const tags = await readAirportTags(context.request, context.env);
  if (tags) return tags;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST" },
  });
}
