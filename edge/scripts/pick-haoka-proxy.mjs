#!/usr/bin/env node
import { execFile } from "node:child_process";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);
const appId = String(process.env.ZDOPEN_APP_ID || "").trim();
const akey = String(process.env.ZDOPEN_AKEY || "").trim();
if (!appId || !akey) throw new Error("ZDOPEN_APP_ID / ZDOPEN_AKEY missing");

const imgUrl = "https://haokaapi.lot-ml.com/api/User/ImgCode";
const productUrl = "https://haokaapi.lot-ml.com/api/Products/Query?page=1&limit=1";
const fallbackUrl = "https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/countries/CN/data.txt";

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function normalizeProxy(raw) {
  const value = String(raw || "").trim();
  if (!value) return "";
  const match = /^(https?|socks[45]h?):\/\/(.+)$/i.exec(value);
  if (match) {
    const protocol = match[1].toLowerCase();
    if (protocol === "socks5" || protocol === "socks5h") return `socks5h://${match[2]}`;
    if (protocol === "socks4" || protocol === "socks4a") return `socks4a://${match[2]}`;
    return `${protocol}://${match[2]}`;
  }
  if (/^[\d.]+:\d+$/.test(value)) return `http://${value}`;
  return "";
}

function proxyUrl(item) {
  const protocol = String(item.protocol || "http").toLowerCase();
  if (protocol === "socks5") return `socks5h://${item.ip}:${item.port}`;
  if (protocol === "socks4") return `socks4a://${item.ip}:${item.port}`;
  if (protocol === "http" || protocol === "https") return `${protocol}://${item.ip}:${item.port}`;
  return "";
}

async function curlText(url) {
  const { stdout } = await execFileAsync("curl", [
    "-sS", "--max-time", "30", url,
  ], { maxBuffer: 16 * 1024 * 1024 });
  return stdout;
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

async function findWorking(candidates, limit = 3) {
  const found = [];
  for (let offset = 0; offset < candidates.length; offset += 40) {
    const batch = candidates.slice(offset, offset + 40);
    const results = await Promise.all(batch.map(async (proxy) => ({ proxy, ok: await works(proxy) })));
    for (const item of results) {
      if (item.ok && !found.includes(item.proxy)) found.push(item.proxy);
      if (found.length >= limit) return found;
    }
  }
  return found;
}

async function zdonCandidates() {
  const url = `http://www.zdopen.com/FreeProxy/Get/?app_id=${encodeURIComponent(appId)}&akey=${encodeURIComponent(akey)}&dalu=1&return_type=3`;
  let lastError = "zdopen_request_failed";
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      const payload = JSON.parse(await curlText(url));
      const items = Array.isArray(payload?.data?.proxy_list) ? payload.data.proxy_list : [];
      const candidates = [...new Set(items.map(proxyUrl).filter(Boolean))];
      if (candidates.length) return candidates;
      lastError = `zdopen_no_proxies_${payload?.code || "unknown"}`;
    } catch {
      lastError = "zdopen_request_failed";
    }
    if (attempt < 2) await delay(3000);
  }
  throw new Error(lastError);
}

async function fallbackCandidates() {
  const text = await curlText(fallbackUrl);
  const candidates = text.split(/\r?\n/).map(normalizeProxy).filter(Boolean);
  if (!candidates.length) throw new Error("fallback_list_empty");
  return [...new Set(candidates)];
}

const found = [];
let lastError = "";
try {
  found.push(...await findWorking(await zdonCandidates(), 3));
} catch (error) {
  lastError = String(error?.message || "zdopen_failed");
}
if (found.length < 3) {
  try {
    const extra = await findWorking(await fallbackCandidates(), 3 - found.length);
    for (const proxy of extra) if (!found.includes(proxy)) found.push(proxy);
  } catch {
    if (!lastError) lastError = "fallback_request_failed";
  }
}
if (!found.length) throw new Error(lastError ? `${lastError}; no_working_domestic_proxy` : "no_working_domestic_proxy");
process.stdout.write(`${found.join(",")}\n`);
