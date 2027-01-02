// Cloudflare Pages Function: `/api/v1/browser-vault` — encrypted browser credential vault in D1.
import { browserVault } from "../../../../edge/src/browser-vault.js";

export async function onRequest({ request, env }) {
  return browserVault(request, env);
}
