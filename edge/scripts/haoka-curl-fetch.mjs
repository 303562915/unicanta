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
  globalThis.fetch = async (input, init = {}) => {
    const request = input instanceof Request ? input : null;
    const url = request ? request.url : String(input);
    if (new URL(url).hostname !== BACKEND_HOST) return nativeFetch(input, init);
    if (!proxy) throw new TypeError("fetch failed");

    const method = String(init.method || request?.method || "GET").toUpperCase();
    const headers = new Headers(init.headers || request?.headers);
    let body = init.body;
    if (body == null && request && method !== "GET" && method !== "HEAD") {
      body = await request.arrayBuffer();
    }
    if (body instanceof FormData) throw new TypeError("fetch failed");

    const args = ["-sS", "--max-time", "25", "--proxy", proxy, "-X", method, "-w", "\n%{http_code}"];
    for (const [name, value] of headers.entries()) {
      if (name.toLowerCase() !== "content-length") args.push("-H", `${name}: ${value}`);
    }
    if (body != null) {
      const text = typeof body === "string"
        ? body
        : body instanceof ArrayBuffer
          ? Buffer.from(body).toString("utf8")
          : String(body);
      args.push("--data-binary", text);
    }
    args.push(url);

    let stdout;
    try {
      ({ stdout } = await execFileAsync("curl", args, { maxBuffer: 8 * 1024 * 1024 }));
    } catch {
      throw new TypeError("fetch failed");
    }
    const split = stdout.lastIndexOf("\n");
    const status = Number(stdout.slice(split + 1));
    if (split < 0 || !Number.isFinite(status)) throw new TypeError("fetch failed");
    return new Response(stdout.slice(0, split), {
      status,
      headers: { "content-type": "application/json" },
    });
  };
}
