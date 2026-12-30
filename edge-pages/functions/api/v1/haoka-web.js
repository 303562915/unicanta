// Cloudflare Pages Function: `/api/v1/haoka-web` — standalone private-card catalog + commission.
import { haokaWeb } from "../../../../edge/src/haoka-web.js";

export async function onRequest({ request, env }) {
  return haokaWeb(request, env);
}
