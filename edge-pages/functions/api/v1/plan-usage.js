import { planUsage } from "../../../../edge/src/plan-usage.js";

export async function onRequest({ request, env }) {
  return planUsage(request, env);
}
