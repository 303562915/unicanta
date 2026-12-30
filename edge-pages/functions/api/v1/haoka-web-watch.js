// Cloudflare Pages Function: `/api/v1/haoka-web-watch` — email-only private-card subscriptions.
import { haokaWebWatch } from "../../../../edge/src/haoka-web.js";

export async function onRequest({ request, env }) {
  return haokaWebWatch(request, env);
}
