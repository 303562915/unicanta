// Cloudflare Pages Function: `/api/v1/comment-reports/vote` — judge a reported comment.
import { commentReports } from "../../../../../edge/src/comment-reports.js";

export async function onRequest(context) {
  return commentReports(context.request, context.env);
}
