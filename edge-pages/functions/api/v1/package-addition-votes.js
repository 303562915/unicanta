// Cloudflare Pages Function: `/api/v1/package-addition-votes` —— 包新增的支持票。
//
// 注意与 `/api/v1/package-additions`（读投影）不是一回事：那条是列表，这条是投票。
import { levelfixWrite } from "../../../../edge/src/levelfix-write.js";

export async function onRequest(context) {
  const written = await levelfixWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
