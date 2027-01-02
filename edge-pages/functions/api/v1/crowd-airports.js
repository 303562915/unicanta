// Cloudflare Pages Function: `/api/v1/crowd-airports` —— 读写同路：POST 发起众筹，GET 读快照投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { airportWrite } from "../../../../edge/src/airport-write.js";

export async function onRequest(context) {
  const written = await airportWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "crowdAirports");
}
