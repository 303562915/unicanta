import { IMAGE_BED_TOKEN, IMAGE_BED_UPLOAD_URL } from "../src/recommend-icon.js";
import { curlWithProxyFallback } from "./haoka-proxy-utils.mjs";

const FOLDER = "unicanta/haoka-products";
const MAX_IMAGE_BYTES = 8 * 1024 * 1024;

function imageType(bytes) {
  if (bytes.length >= 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) return ["image/png", "png"];
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return ["image/jpeg", "jpg"];
  if (bytes.length >= 12 && bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46
    && bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50) return ["image/webp", "webp"];
  if (bytes.length >= 6 && bytes[0] === 0x47 && bytes[1] === 0x49 && bytes[2] === 0x46) return ["image/gif", "gif"];
  return null;
}

/** Download a private product image through the domestic proxy and mirror it to our image bed. */
export async function mirrorHaokaImage(imageUrl, productId, proxies) {
  if (!/^https:\/\//i.test(String(imageUrl || ""))) return "";
  try {
    const stdout = await curlWithProxyFallback(proxies, (proxy) => [
      "-sS", "--max-time", "25", "--proxy", proxy, "-L", String(imageUrl),
    ], { encoding: null, maxBuffer: MAX_IMAGE_BYTES });
    const bytes = Buffer.isBuffer(stdout) ? stdout : Buffer.from(stdout);
    if (!bytes.length || bytes.length > MAX_IMAGE_BYTES) return "";
    const type = imageType(bytes);
    if (!type) return "";
    const safeId = String(productId || "image").replace(/[^a-zA-Z0-9_-]+/g, "").slice(0, 100) || "image";
    const fileName = `${safeId}.${type[1]}`;
    const form = new FormData();
    form.append("uid", IMAGE_BED_TOKEN);
    form.append("folder", FOLDER);
    form.append("fileName", fileName);
    form.append("overwrite", "1");
    form.append("file", new Blob([bytes], { type: type[0] }), fileName);
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 30000);
    try {
      const response = await fetch(IMAGE_BED_UPLOAD_URL, {
        method: "POST",
        body: form,
        signal: controller.signal,
        headers: { "User-Agent": "UniCanta/haoka-product-image" },
      });
      if (!response.ok) return "";
      const body = await response.json().catch(() => null);
      const url = String(body?.url || "");
      return Number(body?.code ?? 0) === 0 && /^https:\/\//i.test(url) ? url : "";
    } finally {
      clearTimeout(timer);
    }
  } catch {
    return "";
  }
}
