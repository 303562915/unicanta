// Cloudflare Pages Function: `/api/v1/haoka-updates` — recent shelf changes for the in-app page.
import { haokaUpdates } from "../../../../edge/src/haoka-watches.js";

export async function onRequest({ request, env }) {
  return haokaUpdates(request, env);
}
