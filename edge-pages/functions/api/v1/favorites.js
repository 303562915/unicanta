// Cloudflare Pages Function: `/api/v1/favorites` — sync saved plans / posts / shared plans.
import { favoritesSync } from "../../../../edge/src/favorites.js";

export async function onRequest({ request, env }) {
  return favoritesSync(request, env);
}
