// Cloudflare Pages Function: promotion ambassador applications and leaderboard.
import { promotionAmbassadors } from "../../../../edge/src/promotion-ambassadors.js";
import { disabledWriteResponse } from "../../../../edge/src/write-kill.js";

export async function onRequest(context) {
  if (context.request.method === "POST") {
    const disabled = disabledWriteResponse(context.env, "submit");
    if (disabled) return disabled;
  }
  return promotionAmbassadors(context.request, context.env);
}
