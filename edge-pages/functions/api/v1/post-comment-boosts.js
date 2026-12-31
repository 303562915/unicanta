import { postWrite } from "../../../../edge/src/post-write.js";
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";

export async function onRequest(context) {
  const written = await postWrite(context.request, context.env);
  return written ?? readSnapshot(context.request, context.env, "postCommentBoosts");
}
