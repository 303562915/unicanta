import { readSnapshot } from "../../../../edge/src/snapshot-read.js";

export async function onRequest(context) {
  return readSnapshot(context.request, context.env, "descriptionFixes");
}
