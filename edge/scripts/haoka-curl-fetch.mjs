import { execFile } from "node:child_process";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);
const BACKEND_HOST = "haokaapi.lot-ml.com";
const nativeFetch = globalThis.fetch;

/**
 * The private backend only accepts domestic requests. Node's built-in env proxy rejects
 * socks5h/socks4a URLs, so route only backend API requests through curl. OCR and the
 * snapshot upload stay on native fetch so they never depend on the domestic proxy.
 */
export function installHaokaCurlProxy(proxy) {
  const proxies = String(proxy || "").split(",").map((value) => value.trim()).filter(Boolean);
  let active = 0;
  globalThis.fetch = async (input, init = {}) => {
    const request = input instanceof Request ? input : null;
    const url = request ? request.url : String(input);
    if (new URL(url).hostname !== BACKEND_HOST) return nativeFetch(input, init);
    if (!proxies.length) throw new TypeError("fetch failed");

    const method = String(init.method || request?.method || "GET").toUpperCase();
    const headers = new Headers(init.headers || request?.headers);
    let body = init.body;
    if (body == null && request && method !== "GET" && method !== "HEAD") {
      body = await request.arrayBuffer();
    }
    if (body instanceof FormData) throw new TypeError("fetch failed");

    const baseArgs = ["-sS", "--max-time", "25", "-X", method, "-w", "\n%{http_code}"];
    for (const [name, value] of headers.entries()) {
      if (name.toLowerCase() !== "content-length") baseArgs.push("-H", `${name}: ${value}`);
    }
    if (body != null) {
      const text = typeof body === "string"
        ? body
        : body instanceof ArrayBuffer
          ? Buffer.from(body).toString("utf8")
          : String(body);
      baseArgs.push("--data-binary", text);
    }
    baseArgs.push(url);

    for (let attempt = 0; attempt < proxies.length; attempt++) {
      const index = (active + attempt) % proxies.length;
      let stdout;
      try {
        ({ stdout } = await execFileAsync("curl", [
          ...baseArgs.slice(0, 3), "--proxy", proxies[index], ...baseArgs.slice(3),
        ], { maxBuffer: 8 * 1024 * 1024 }));
      } catch {
        continue;
      }
      const split = stdout.lastIndexOf("\n");
      const status = Number(stdout.slice(split + 1));
      if (split < 0 || !Number.isFinite(status)) continue;
      active = index;
      return new Response(stdout.slice(0, split), {
        status,
        headers: { "content-type": "application/json" },
      });
    }
    throw new TypeError("fetch failed");
  };
}
