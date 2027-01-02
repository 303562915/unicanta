import { bugReports } from "../../../../edge/src/bug-reports.js";

export function onRequest(context) {
  return bugReports(context.request, context.env);
}
