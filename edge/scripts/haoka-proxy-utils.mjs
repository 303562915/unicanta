import { execFile } from "node:child_process";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);

export function proxyList(value) {
  if (Array.isArray(value)) return value.map((item) => String(item).trim()).filter(Boolean);
  return String(value || "").split(",").map((item) => item.trim()).filter(Boolean);
}

/** Run curl through the first proxy that succeeds; argsBuilder receives one proxy URL. */
export async function curlWithProxyFallback(proxies, argsBuilder, options = {}) {
  const list = proxyList(proxies);
  let lastError;
  for (const proxy of list) {
    try {
      const { stdout } = await execFileAsync("curl", argsBuilder(proxy), options);
      return stdout;
    } catch (error) {
      lastError = error;
    }
  }
  throw lastError || new Error("no_proxy");
}
