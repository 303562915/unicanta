import { researchReview } from "../../../../../edge/src/research-review.js";

export function onRequest({ request, env }) {
  return researchReview(request, env);
}
