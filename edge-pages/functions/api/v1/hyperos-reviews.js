// Cloudflare Pages Function: `/api/v1/hyperos-reviews` — 机型 / 系统版本评价读写。
import { hyperosReviews } from "../../../../edge/src/hyperos-reviews.js";

export async function onRequest({ request, env }) {
  return hyperosReviews(request, env);
}
