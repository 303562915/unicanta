// Cloudflare Pages Function: anonymous one-time source survey stored in D1.
import { discoverySurvey } from "../../../../edge/src/discovery-survey.js";

export async function onRequest(context) {
  return discoverySurvey(context.request, context.env);
}
