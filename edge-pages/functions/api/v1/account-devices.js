import { accountDevices } from "../../../../edge/src/account-devices.js";

export async function onRequest({ request, env }) {
  return accountDevices(request, env);
}
