#!/usr/bin/env node
import { execFile } from "node:child_process";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);
const appId = String(process.env.ZDOPEN_APP_ID || "").trim();
const akey = String(process.env.ZDOPEN_AKEY || "").trim();
if (!appId || !akey) throw new Error("ZDOPEN_APP_ID / ZDOPEN_AKEY missing");

const imgUrl = "https://haokaapi.lot-ml.com/api/User/ImgCode";
const productUrl = "https://haokaapi.lot-ml.com/api/Products/Query?page=1&limit=1";

function proxyUrl(item) {
  const protocol = String(item.protocol || "http").toLowerCase();
  // Node's built-in env proxy only accepts http/https URLs. Choosing a SOCKS proxy here makes
  // the following Node sync process fail before it sends any request.
  if (protocol !== "http" && protocol !== "https") return "";
  return `${protocol}://${item.ip}:${item.port}`;
}

async function curlThrough(proxy, url) {
  const { stdout } = await execFileAsync("curl", [
    "-sS", "--max-time", "6", "--proxy", proxy, "-w", "\n%{http_code}", url,
  ], { maxBuffer: 2 * 1024 * 1024 });
  const split = stdout.lastIndexOf("\n");
  return { body: stdout.slice(0, split), status: Number(stdout.slice(split + 1)) };
}

async function works(proxy) {
  try {
    const image = await curlThrough(proxy, imgUrl);
    if (image.status !== 200 || !/"code"\s*:\s*0/.test(image.body)) return false;
    const product = await curlThrough(proxy, productUrl);
    if (product.status === 401) return true;
    return product.status === 200 && /"code"\s*:/.test(product.body);
  } catch {
    return false;
  }
}

const response = await fetch(
  `http://www.zdopen.com/FreeProxy/Get/?app_id=${encodeURIComponent(appId)}&akey=${encodeURIComponent(akey)}&dalu=1&return_type=3`,
  { headers: { "User-Agent": "UniCanta/haoka-proxy" } },
);
if (!response.ok) throw new Error(`zdopen_http_${response.status}`);
const payload = await response.json();
const items = Array.isArray(payload?.data?.proxy_list) ? payload.data.proxy_list : [];
if (!items.length) throw new Error(`zdopen_no_proxies_${payload?.code || "unknown"}`);

const candidates = [...new Set(items.map(proxyUrl).filter(Boolean))];
let found = "";
for (let offset = 0; offset < candidates.length && !found; offset += 20) {
  const batch = candidates.slice(offset, offset + 20);
  const results = await Promise.all(batch.map(async (proxy) => ({ proxy, ok: await works(proxy) })));
  found = results.find((item) => item.ok)?.proxy || "";
}
if (!found) throw new Error("no_working_domestic_proxy");
process.stdout.write(`${found}\n`);
