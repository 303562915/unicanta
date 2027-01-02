// Cloudflare Pages Function: `/api/v1/hyperos-subscription` — read/write HyperOS email subscription.
import { hyperosSubscription } from "../../../../edge/src/hyperos-notify.js";

export async function onRequest({ request, env }) {
  return hyperosSubscription(request, env);
}
