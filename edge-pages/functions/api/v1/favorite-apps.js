// Cloudflare Pages Function: `/api/v1/favorite-apps` — sync the apps this account follows.
import { favoriteApps } from "../../../../edge/src/favorite-apps.js";

export async function onRequest({ request, env }) {
  return favoriteApps(request, env);
}
