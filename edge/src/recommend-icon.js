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
    const checks = ICON_PATHS.map(async (path) => {
      const source = `https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/raw/HEAD/${encodedPath(path)}`;
      const response = await fetchImpl(source, {
        method: "HEAD",
        redirect: "follow",
        signal: controller.signal,
        headers: { Accept: "image/png,image/webp,image/jpeg;q=0.9,*/*;q=0.1", "User-Agent": "UniCanta-Recommend-Icon" },
      });
      if (!response || !response.ok) throw new Error("not_found");
      const type = String(response.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
      if (!RASTER_TYPES.has(type)) throw new Error("not_image");
      const finalUrl = typeof response.url === "string" && response.url ? response.url : "";
      if (!finalUrl || finalUrl.length > MAX_ICON_URL) throw new Error("too_long");
      if (!/^https:\/\/(?:raw\.githubusercontent\.com|github\.com)\//i.test(finalUrl)) throw new Error("bad_host");
      return finalUrl;
    });
    // 命中任意一张就立刻返回，不等其余 HEAD 全部超时。
    return await Promise.any(checks);
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}
