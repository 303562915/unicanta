import { researchEntryConfig } from "../../../../../edge/src/research-config.js";

export function onRequest({ request, env }) {
  return researchEntryConfig(request, env);
}
