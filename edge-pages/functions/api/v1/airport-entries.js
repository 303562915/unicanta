// Cloudflare Pages Function: `/api/v1/airport-entries` —— 读写同路：POST 加机场，GET 读快照投影。
//
// 写侧（0016）先试，不接管（GET/HEAD）就照旧走 `airport_entries_visible`（投影 + 本机写入）。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { airportWrite } from "../../../../edge/src/airport-write.js";

export async function onRequest(context) {
  const written = await airportWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "airportEntries");
}
