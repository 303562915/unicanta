// Cloudflare Pages Function: `/api/v1/haoka-sync` — accepts a private catalog snapshot.
// The scheduled GitHub Action uses the Worker host, but keeping the Pages route in sync avoids
// drift and makes the route available from either deployment.
import { haokaSync } from "../../../../edge/src/haoka-sync.js";

export async function onRequest({ request, env }) {
  return haokaSync(request, env);
}
