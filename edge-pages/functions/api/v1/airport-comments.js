// Cloudflare Pages Function: `/api/v1/airport-comments` —— 纯写路径，没有对应的公开投影，所以不接管即 405。
import { airportWrite } from "../../../../edge/src/airport-write.js";

export async function onRequest(context) {
  const handled = await airportWrite(context.request, context.env, context.waitUntil ? context : null);
  if (handled) return handled;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST" },
  });
}
