// Cloudflare Pages Function: `/api/v1/comment-reports` — list / submit comment reports.
import { commentReports } from "../../../../edge/src/comment-reports.js";

export async function onRequest(context) {
  return commentReports(context.request, context.env);
}
