// Cloudflare Pages Function: the comment read route, on a *.pages.dev host.
// `*.workers.dev` is unreachable on some mainland networks; `*.pages.dev` is not.
// The public snapshot routes are separate files (plans.js, recommendations.js, ...) because a Pages
// Function only answers the path its filename maps to.
import { readComments } from "../../../../edge/src/comment-read.js";

export async function onRequest(context) {
  return readComments(context.request, context.env);
}
