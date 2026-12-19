// Cloudflare Pages proxy for the shared Edge Worker recommendation metadata endpoint.
import { recommendAppMeta } from "../../../../edge/src/recommend-app-meta.js";

export async function onRequest(context) {
  return recommendAppMeta(context.request, context.env, { ctx: context });
}
