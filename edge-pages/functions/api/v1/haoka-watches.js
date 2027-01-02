// Cloudflare Pages Function: `/api/v1/haoka-watches` — read/write account-owned SIM/broadband category reminders.
import { haokaWatches } from "../../../../edge/src/haoka-watches.js";

export async function onRequest({ request, env }) {
  return haokaWatches(request, env);
}
