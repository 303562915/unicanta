import { userEmailAuth } from "../../../../edge/src/user-email-auth.js";

export async function onRequest({ request, env }) {
  return userEmailAuth(request, env);
}
