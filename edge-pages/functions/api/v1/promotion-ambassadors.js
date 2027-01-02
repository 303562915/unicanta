// Cloudflare Pages Function: promotion ambassador applications and leaderboard.
import { promotionAmbassadors } from "../../../../edge/src/promotion-ambassadors.js";

export async function onRequest(context) {
  return promotionAmbassadors(context.request, context.env);
}
