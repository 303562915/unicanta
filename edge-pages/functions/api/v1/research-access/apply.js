import { researchAccess } from "../../../../../edge/src/research-access.js";

export function onRequest({ request, env }) {
  return researchAccess(request, env);
}
