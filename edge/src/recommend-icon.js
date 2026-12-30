// 新推荐条目上传时的即时图标解析（best-effort）。
//
// 只走 github.com/<owner>/<repo>/raw/HEAD/<常见路径>：HEAD 跟随重定向后，res.url 是固定在当前
// commit 的 raw.githubusercontent.com 地址，不消耗 GitHub API 额度，也不需要额外 secret。
// 仓库布局特殊（只有 SVG logo、空壳仓库靠 APK 出图）时这里找不到；定时 recommend-icons.yml
// 会用 tools/fetch-recommend-icons.py 补齐并改写成 Pages 静态地址。

const ICON_PATHS = [
  "fastlane/metadata/android/en-US/images/icon.png",
  "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
  "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
  "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
  "app/src/main/ic_launcher-playstore.png",
  "app/src/main/ic_launcher-web.png",
  "core/resources/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
  "core/resources/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
  "core/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
  "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
  "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
  "app/src/main/res/mipmap-xxhdpi/ic_launcher.webp",
];

const RASTER_TYPES = new Set(["image/png", "image/webp", "image/jpeg", "image/jpg"]);
const MAX_ICON_URL = 300;

/** 只接受 GitHub 项目根（与 submit-write.js 的提交校验同一形状），返回 [owner, repo] 或 null。 */
export function githubProjectParts(value) {
  if (typeof value !== "string" || value.length > MAX_ICON_URL) return null;
  let parsed;
  try { parsed = new URL(value); } catch { return null; }
  if (parsed.protocol !== "https:") return null;
  const host = parsed.hostname.toLowerCase();
  if (host !== "github.com" && host !== "www.github.com") return null;
  if (parsed.username || parsed.password || parsed.port) return null;
  const segments = parsed.pathname.split("/").filter(Boolean);
  if (segments.length !== 2) return null;
  const owner = segments[0];
  const repo = segments[1].replace(/\.git$/i, "");
  if (!/^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$/i.test(owner)) return null;
  if (!repo || repo === "." || repo === ".." || /\.git$/i.test(repo) || !/^[a-z0-9._-]+$/i.test(repo)) return null;
  return [owner, repo];
}

function encodedPath(path) {
  return path.split("/").map(encodeURIComponent).join("/");
}

function readmeIconCandidates(text) {
  const found = [];
  const consider = (src, hint) => {
    if (!src) return;
    const hay = `${src} ${hint ?? ""}`.toLowerCase();
    if (/(shield|badge|screenshot|screen[-_ ]?shot|feature|banner|preview)/.test(hay)) return;
    if (/(ic_launcher|launcher|app[-_ ]?icon|logo)/.test(hay)) found.push(src);
  };
  for (const match of text.matchAll(/!\[[^\]]*\]\(\s*([^)\s]+)(?:\s+["'][^"']*["'])?\s*\)/g)) {
    consider(match[1], match[0]);
  }
  for (const match of text.matchAll(/<img\b[^>]*\bsrc\s*=\s*["']([^"']+)["'][^>]*>/gi)) {
    consider(match[1], match[0]);
  }
  return [...new Set(found)].slice(0, 4);
}

function readmeImageUrl(src, owner, repo) {
  try {
    const base = `https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/raw/HEAD/`;
    const url = new URL(src, base);
    if (url.protocol !== "https:") return null;
    const host = url.hostname.toLowerCase();
    if (host === "raw.githubusercontent.com") return url.toString();
    if (host === "github.com" || host === "www.github.com") {
      if (!/^\/[^/]+\/[^/]+\/raw\//i.test(url.pathname)) return null;
      return url.toString();
    }
    return null;
  } catch {
    return null;
  }
}

async function checkIconUrl(source, fetchImpl, signal) {
  const response = await fetchImpl(source, {
    method: "HEAD",
    redirect: "follow",
    signal,
    headers: { Accept: "image/png,image/webp,image/jpeg;q=0.9,*/*;q=0.1", "User-Agent": "UniCanta-Recommend-Icon" },
  });
  if (!response || !response.ok) throw new Error("not_found");
  const type = String(response.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
  if (!RASTER_TYPES.has(type)) throw new Error("not_image");
  const finalUrl = typeof response.url === "string" && response.url ? response.url : "";
  if (!finalUrl || finalUrl.length > MAX_ICON_URL) throw new Error("too_long");
  if (!/^https:\/\/(?:raw\.githubusercontent\.com|github\.com)\//i.test(finalUrl)) throw new Error("bad_host");
  return finalUrl;
}

async function readmeIcon(owner, repo, fetchImpl, signal) {
  for (const name of ["README.md", "readme.md", "README_EN.md"]) {
    const readmeUrl = `https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/raw/HEAD/${name}`;
    const response = await fetchImpl(readmeUrl, {
      method: "GET",
      redirect: "follow",
      signal,
      headers: { Accept: "text/plain,text/markdown,*/*;q=0.1", "User-Agent": "UniCanta-Recommend-Icon" },
    });
    if (!response || !response.ok) continue;
    const text = await response.text();
    for (const src of readmeIconCandidates(text)) {
      const iconUrl = readmeImageUrl(src, owner, repo);
      if (!iconUrl) continue;
      try {
        return await checkIconUrl(iconUrl, fetchImpl, signal);
      } catch {
        // 继续看 README 里的下一张候选图。
      }
    }
  }
  throw new Error("no_readme_icon");
}

/**
 * 找仓库里常见位置的一张 PNG/WebP 启动图标。
 * 命中返回固定在 commit 上的 raw.githubusercontent.com 直链；找不到/超时返回 null。
 */
export async function resolveRecommendationIcon(projectUrl, { fetchImpl = fetch, timeoutMs = 4500 } = {}) {
  const project = githubProjectParts(projectUrl);
  if (!project) return null;
  const [owner, repo] = project;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), Math.max(1, Math.min(timeoutMs, 5000)));
  try {
    const checks = ICON_PATHS.map((path) => {
      const source = `https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/raw/HEAD/${encodedPath(path)}`;
      return checkIconUrl(source, fetchImpl, controller.signal);
    });
    // 命中任意一张就立刻返回，不等其余 HEAD 全部超时。
    try {
      return await Promise.any(checks);
    } catch {
      // 常见路径都找不到（比如 logo 只写在 README 里）时，再从 README 的 icon/logo 图片兜底。
      return await readmeIcon(owner, repo, fetchImpl, controller.signal);
    }
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

// ---------------------------------------------------------------- 上传到我们的图床
//
// 协议与客户端 `data/imagebed/ImageBed.kt` 一致：POST multipart 到 /api/upload，字段 uid /
// folder / fileName / overwrite / file。uid 是公开的上传 token（本来就在 APK 里），不是用户身份。
// 目录固定 `unicanta/推荐图标`，文件名用 owner-repo 的 slug（与 tools/fetch-recommend-icons.py 同名）。
export const IMAGE_BED_UPLOAD_URL = "https://cloudflare-imgbed-erh.pages.dev/api/upload";
const IMAGE_BED_DELETE_URL = "https://cloudflare-imgbed-erh.pages.dev/api/delete";
export const IMAGE_BED_TOKEN = "imgbed_a9ca1aaf9b3ada8ef67725bc04122824f1db3123dc4a5b46434f1fad2c24cb20";
const IMAGE_BED_ICON_FOLDER = "unicanta/推荐图标";
const MAX_ICON_BYTES = 2 * 1024 * 1024;
const RASTER_ICON_TYPES = new Set(["image/png", "image/webp", "image/jpeg", "image/jpg"]);

/** owner-repo 的 slug；拿不到 GitHub 项目名时用 rec-<id>。 */
export function iconSlug(projectUrl, id = "") {
  const parts = githubProjectParts(projectUrl);
  const raw = parts ? `${parts[0]}-${parts[1]}` : `rec-${id || "icon"}`;
  const slug = raw.toLowerCase().replace(/[^a-z0-9._-]+/g, "-").replace(/^[-._]+|[-._]+$/g, "");
  return slug || `rec-${id || "icon"}`;
}

function iconTypeFromBytes(bytes) {
  if (bytes.length >= 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) return "image/png";
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return "image/jpeg";
  if (bytes.length >= 12 && bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46
      && bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50) return "image/webp";
  return "";
}

function extensionOf(type) {
  if (type === "image/png") return "png";
  if (type === "image/webp") return "webp";
  return "jpg";
}

/**
 * 把 [iconUrl] 的图标下载下来，上传到我们的图床（`cloudflare-imgbed-erh.pages.dev`），返回图床直链。
 * 任何一步失败都返回 null（调用方退回 GitHub raw 地址）。
 */
export async function uploadRecommendationIcon(iconUrl, projectUrl, id = "", { fetchImpl = fetch, timeoutMs = 6000 } = {}) {
  if (typeof iconUrl !== "string" || !/^https:\/\//i.test(iconUrl)) return null;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), Math.max(1, Math.min(timeoutMs, 10000)));
  try {
    const response = await fetchImpl(iconUrl, {
      method: "GET",
      redirect: "follow",
      signal: controller.signal,
      headers: { Accept: "image/png,image/webp,image/jpeg;q=0.9,*/*;q=0.1", "User-Agent": "UniCanta-Recommend-Icon" },
    });
    if (!response || !response.ok) return null;
    const declared = String(response.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
    const bytes = new Uint8Array(await response.arrayBuffer());
    if (bytes.length === 0 || bytes.length > MAX_ICON_BYTES) return null;
    const type = RASTER_ICON_TYPES.has(declared) ? declared : iconTypeFromBytes(bytes);
    if (!type) return null;
    const fileName = `${iconSlug(projectUrl, id)}.${extensionOf(type)}`;
    const form = new FormData();
    form.append("uid", IMAGE_BED_TOKEN);
    form.append("folder", IMAGE_BED_ICON_FOLDER);
    form.append("fileName", fileName);
    form.append("overwrite", "1");
    form.append("file", new Blob([bytes], { type }), fileName);
    const uploaded = await fetchImpl(IMAGE_BED_UPLOAD_URL, {
      method: "POST",
      body: form,
      signal: controller.signal,
      headers: { "User-Agent": "UniCanta-Recommend-Icon" },
    });
    if (!uploaded || !uploaded.ok) return null;
    const body = await uploaded.json().catch(() => null);
    if (!body || Number(body.code ?? 0) !== 0) return null;
    const url = typeof body.url === "string" ? body.url : "";
    return /^https:\/\//i.test(url) ? url : null;
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

/**
 * 删除图床文件。接口本身幂等，文件不存在也返回成功；鉴权失败或存储异常返回 false。
 */
export async function deleteImageBedFile(id, { fetchImpl = globalThis.fetch, timeoutMs = 8000 } = {}) {
  if (typeof id !== "string" || !id) return false;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), Math.max(1, Math.min(timeoutMs, 10000)));
  try {
    const endpoint = new URL(IMAGE_BED_DELETE_URL);
    endpoint.searchParams.set("id", id);
    const response = await fetchImpl(endpoint.toString(), {
      method: "DELETE",
      signal: controller.signal,
      headers: {
        Authorization: `Bearer ${IMAGE_BED_TOKEN}`,
        "User-Agent": "UniCanta-Bug-Report-Delete",
      },
    });
    if (!response || !response.ok) return false;
    const body = await response.json().catch(() => null);
    return Boolean(body && Number(body.code) === 0);
  } catch {
    return false;
  } finally {
    clearTimeout(timer);
  }
}
