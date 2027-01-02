// Cloudflare Pages Function: `/api/v1/sponsor-claims/mine` — list my sponsorship claims.
import { sponsorClaims } from "../../../../../edge/src/sponsor-claims.js";

export async function onRequest(context) {
  return sponsorClaims(context.request, context.env);
}
