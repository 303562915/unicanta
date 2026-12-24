// Cloudflare Pages Function: `/api/v1/profile-email` — read/write the account's bound email.
import { profileEmail } from "../../../../edge/src/user-email.js";

export async function onRequest({ request, env }) {
  return profileEmail(request, env);
}
