// Cloudflare Pages Function: `/api/v1/favorite-airports` — sync the airports this account follows.
import { favoriteAirports } from "../../../../edge/src/favorite-airports.js";

export async function onRequest({ request, env }) {
  return favoriteAirports(request, env);
}
