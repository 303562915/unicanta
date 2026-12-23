#!/usr/bin/env python3
"""Auto-detect and fill icons for community recommendations.

读 D1 的 `recommendations_visible`（快照 + 本地提交 + 0042 图标 overlay 的并集，即应用实际读取的视图）
里 `icon` 为空、或仍是 GitHub raw 临时地址的条目（上榜的、还在候选池的都算），按下面的顺序取图标：

  1. 打包目录 `recommended_apps.json` 里同一项目的本地图标（例如 Bitwarden -> bitwarden.png）；
  2. `site/icons/<slug>.png` 已存在就复用；
  3. GitHub 仓库树里挑启动图标（fastlane icon / mipmap-* / ic_launcher / logo，支持 PNG/WebP/JPG/SVG）；
  4. 仓库里只有矢量资源或空壳时，从最新 release 的 APK 里按 Range 读取 ZIP 中央目录并抽出
     `mipmap-*/ic_launcher*.png|webp`（不下载整个 APK）；
  5. 已经是 GitHub raw 地址的条目直接把图取回来托管到 Pages。

下载后裁方、压成 256×256 PNG，写进仓库的 `site/icons/<slug>.png`，并上传到我们的图床
`cloudflare-imgbed-erh.pages.dev`（目录 `unicanta/推荐图标`）；D1 的
`recommendation_icon_overlay` 里写图床直链（`recommendations_visible` 会把它叠回
`recommend_suggestions.icon`）。图床上传失败时退回 GitHub Pages 直链。

幂等：只处理「没图」或「只是 GitHub raw 临时地址」的条目；`site/icons/<slug>.png` 已存在就直接复用
（不覆盖维护者挑过的图），只把数据库里的地址补成图床直链。找不到图的条目跳过、下次再试。

在 GitHub Actions 里跑（见 .github/workflows/recommend-icons.yml，新写出的图标由那一步提交推送，
`pages.yml` 随后发布）；本机跑时走 HTTPS_PROXY。
"""
from __future__ import annotations

import io
import json
import os
import re
import time
import zipfile
from datetime import datetime, timezone
from urllib.parse import quote

import requests
from PIL import Image

# Cloudflare D1 HTTP API（常量沿用 .github/workflows/cloudflare-d1-ops.yml 等文件的仓库惯例）。
CF_API = "https://api.cloudflare.com/client/v4/accounts/{account}/d1/database/{db}/query"
# 图标对外地址：site/icons/ 由 pages.yml 发布到 gh-pages 分支（https://303562915.github.io/unicanta/）。
SITE_BASE = "https://303562915.github.io/unicanta/icons/"
# 仓库根 = 本文件所在目录（tools/）的上一级；不硬编码任何本机路径。
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
# 图床（与客户端 ImageBed.kt 同一套）：地址 / token / 根目录从 ImageBed.kt 读，不另抄一份。
IMAGE_BED_KT = os.path.join(
    REPO_ROOT, "composeApp/src/commonMain/kotlin/io/github/samolego/canta/data/imagebed/ImageBed.kt"
)


def _image_bed_const(name: str, default: str = "") -> str:
    try:
        with open(IMAGE_BED_KT, encoding="utf-8") as f:
            text = f.read()
    except OSError:
        return default
    match = re.search(rf'const val {name} = "([^"]*)"', text)
    return match.group(1) if match else default


IMAGE_BED_BASE = _image_bed_const("BASE_URL", "https://cloudflare-imgbed-erh.pages.dev")
IMAGE_BED_TOKEN = _image_bed_const("TOKEN")
IMAGE_BED_ROOT = _image_bed_const("ROOT", "unicanta")
IMAGE_BED_FOLDER = f"{IMAGE_BED_ROOT}/推荐图标"
ICON_DIR = os.path.join(REPO_ROOT, "site", "icons")
BUNDLED_CATALOG = os.path.join(
    REPO_ROOT, "ops/recommended_apps.json"
)
RESOURCES_DIR = os.path.join(REPO_ROOT, "composeApp/src/commonMain/composeResources")
GH_API = "https://api.github.com"
GH_RAW = "https://raw.githubusercontent.com"
SIZE = 256

ACCOUNT_ID = os.environ.get("CLOUDFLARE_ACCOUNT_ID") or "b26f72da84a182f2702ae1e1b175c467"
DATABASE_ID = os.environ.get("CLOUDFLARE_D1_DATABASE_ID") or "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b"
D1_TOKEN = (
    os.environ.get("CLOUDFLARE_D1_TOKEN")
    or os.environ.get("CLOUDFLARE_API_TOKEN")
    or ""
)
GH_TOKEN = os.environ.get("GH_TOKEN", "") or os.environ.get("GITHUB_TOKEN", "")

_HEAD = {"Accept": "application/vnd.github+json", "User-Agent": "UniCanta-Recommend-Icons"}
if GH_TOKEN:
    _HEAD["Authorization"] = f"Bearer {GH_TOKEN}"

RASTER_EXT = re.compile(r"\.(png|webp|jpe?g)$", re.I)
SVG_EXT = re.compile(r"\.svg$", re.I)
APK_ICON_PATH = re.compile(
    r"(?:^|/)mipmap-([a-z]+)(?:-v\d+)?/ic_launcher(_round)?\.(png|webp)$", re.I
)
DENSITY_SCORE = {"xxxhdpi": 40, "xxhdpi": 30, "xhdpi": 20, "hdpi": 10, "mdpi": 5}


def now_utc() -> str:
    """D1 时间列口径：UTC 六位微秒定长字符串（27 字符，如 ...T00:00:00.000000Z）。"""
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%fZ")


def d1_query(sql: str, params=None):
    """跑一条 D1 HTTP API 查询，返回 result[0]（含 results / meta）。"""
    body = {"sql": sql}
    if params:
        body["params"] = params
    r = requests.post(
        CF_API.format(account=ACCOUNT_ID, db=DATABASE_ID),
        json=body,
        headers={"Authorization": f"Bearer {D1_TOKEN}", "Content-Type": "application/json"},
        timeout=60,
    )
    r.raise_for_status()
    payload = r.json()
    if not payload.get("success"):
        raise RuntimeError(f"D1 query failed: {payload.get('errors')}")
    result = payload.get("result") or []
    return result[0] if result else {}


def missing_icon():
    """没有图标、只有 GitHub raw 临时地址，或 Pages 直链对应的本地文件丢了（D1 已写但没提交成功）。"""
    result = d1_query(
        "select id, name, url, coalesce(icon, '') as icon from recommendations_visible "
        "where coalesce(icon, '') = '' or icon like '%raw.githubusercontent.com/%' or icon like ? "
        "order by id",
        [SITE_BASE + "%"],
    )
    entries = []
    for entry in result.get("results") or []:
        icon = str(entry.get("icon") or "")
        if icon.startswith(SITE_BASE):
            name = icon[len(SITE_BASE):]
            slug = name[:-4] if name.endswith(".png") else ""
            if slug and "/" not in slug and os.path.exists(icon_path(slug)):
                continue
        entries.append(entry)
    return entries


def github_project(url: str):
    m = re.match(
        r"^https?://(?:www\.)?github\.com/([^/]+)/([^/?#]+)(?:[/?#].*)?$",
        (url or "").strip(),
        re.I,
    )
    if not m:
        return None
    owner, repo = m.group(1), re.sub(r"\.git$", "", m.group(2), flags=re.I)
    return (owner, repo) if owner and repo and repo not in (".", "..") else None


def repo_of(url: str):
    project = github_project(url)
    return project if project else None


def normalize_name(value: str) -> str:
    return re.sub(r"[^a-z0-9]+", "", (value or "").lower())


def slugify(value: str, fallback: str) -> str:
    slug = re.sub(r"[^a-z0-9._-]+", "-", (value or "").lower()).strip("-._")
    return slug or fallback


def icon_path(slug: str) -> str:
    return os.path.join(ICON_DIR, slug + ".png")


def icon_url(slug: str) -> str:
    return SITE_BASE + slug + ".png"


def load_known_icons():
    """打包目录里的 icon 是维护者挑好的：优先复用，尤其仓库只有 vector XML、脚本抓不到栅格图时。"""
    by_project, by_name = {}, {}
    try:
        with open(BUNDLED_CATALOG, encoding="utf-8") as f:
            doc = json.load(f)
    except (OSError, ValueError):
        return by_project, by_name
    for app in doc.get("apps") or []:
        icon = str(app.get("icon") or "").strip()
        if not icon:
            continue
        project = github_project(str(app.get("url") or ""))
        if project:
            by_project[f"{project[0].lower()}/{project[1].lower()}"] = icon
        name = normalize_name(str(app.get("name") or ""))
        if name:
            by_name[name] = icon
    return by_project, by_name


def bundled_icon_file(icon: str):
    """把 recommended_apps.json 的 icon 字段换算成仓库内文件；外链/不存在返回 None。"""
    if icon.startswith("files/"):
        path = os.path.join(RESOURCES_DIR, icon)
        return path if os.path.isfile(path) else None
    return None


def bundled_icon_slug(icon: str) -> str:
    base = icon.rstrip("/").rsplit("/", 1)[-1]
    base = re.sub(r"\.[a-z0-9]+$", "", base, flags=re.I)
    return slugify(base, "")


def upload_icon_to_image_bed(slug: str, png: bytes) -> str | None:
    """把 PNG 上传到图床 `unicanta/推荐图标/<slug>.png`（覆盖式），返回图床直链；失败返回 None。"""
    if not IMAGE_BED_TOKEN or not png:
        return None
    name = slug + ".png"
    try:
        r = requests.post(
            IMAGE_BED_BASE + "/api/upload",
            files={"file": (name, png, "image/png")},
            data={
                "uid": IMAGE_BED_TOKEN,
                "folder": IMAGE_BED_FOLDER,
                "fileName": name,
                "overwrite": "1",
            },
            timeout=60,
        )
        if r.status_code >= 400:
            return None
        payload = r.json()
        url = str(payload.get("url") or "")
        if payload.get("code") not in (None, 0) or not url.startswith("https://"):
            return None
        return url
    except (requests.RequestException, ValueError):
        return None


def save_icon(slug: str, png: bytes) -> str:
    """把 PNG 落到 site/icons/<slug>.png，并上传到图床；返回图床直链（失败退回 Pages 直链）。"""
    os.makedirs(ICON_DIR, exist_ok=True)
    with open(icon_path(slug), "wb") as f:
        f.write(png)
    return upload_icon_to_image_bed(slug, png) or icon_url(slug)


def github_get(url: str, **kwargs):
    return requests.get(url, headers=_HEAD, timeout=kwargs.pop("timeout", 30), **kwargs)


def default_branch(owner: str, repo: str) -> str:
    r = github_get(f"{GH_API}/repos/{owner}/{repo}")
    if r.status_code == 200:
        return r.json().get("default_branch") or "main"
    return "main"


def _download(url: str):
    try:
        r = requests.get(url, timeout=30)
    except requests.RequestException:
        return None
    if r.status_code != 200:
        return None
    return r.content or None


def _rasterize_svg(data: bytes) -> bytes:
    """SVG -> 512 宽的 PNG 字节；优先 resvg-py（纯 wheel、跨平台），退回 cairosvg。"""
    try:
        import resvg_py  # type: ignore

        return resvg_py.svg_to_bytes(
            svg_string=data.decode("utf-8", errors="replace"), width=512
        )
    except Exception:
        pass
    try:
        import cairosvg  # type: ignore

        return cairosvg.svg2png(bytestring=data, output_width=512)
    except Exception:
        return b""


def image_data(data: bytes, path: str = ""):
    """把下载到的 PNG/WebP/JPG/SVG 统一变成 Pillow 能处理的 PNG 字节。"""
    if not data:
        return None
    if data.lstrip().startswith(b"<svg") or SVG_EXT.search(path or ""):
        data = _rasterize_svg(data)
        if not data:
            return None
    try:
        im = Image.open(io.BytesIO(data))
        im.load()
        if im.width < 16 or im.height < 16:
            return None
        buf = io.BytesIO()
        im.convert("RGBA").save(buf, "PNG")
        return buf.getvalue()
    except Exception:
        return None


def icon_score(path: str) -> int:
    low = path.lower()
    parts = low.split("/")
    base = parts[-1]
    if not (RASTER_EXT.search(base) or SVG_EXT.search(base)):
        return -1
    ignored_dirs = {
        "docs", "doc", "tests", "test", "sample", "samples", "example", "examples",
        "node_modules", "website", "site", "phonescreenshots", "banner",
    }
    if any(part in ignored_dirs for part in parts[:-1]):
        return -1
    if any(x in base for x in (
        "screenshot", "screen_shot", "featuregraphic", "banner",
        "foreground", "background", "monochrome",
    )):
        return -1
    density = 0
    for key, value in DENSITY_SCORE.items():
        if key in low:
            density = max(density, value)
    if "fastlane/metadata" in low and base in ("icon.png", "icon.webp"):
        score = 105
    elif base in ("ic_launcher-playstore.png", "ic_launcher-web.png", "ic_launcher-playstore.webp"):
        score = 98
    elif re.match(r"ic_launcher\.(png|webp|jpe?g)$", base):
        score = 82 + density
    elif re.match(r"ic_launcher_round\.(png|webp|jpe?g)$", base):
        score = 72 + density
    elif "launcher" in base or "appicon" in base or "app_icon" in base or "app-icon" in base:
        score = 55 + density
    elif base in ("icon.png", "icon.webp", "icon.jpg", "icon.jpeg", "logo.png", "logo.webp"):
        score = 42 + density
    elif "logo" in base or "icon" in base:
        score = 28 + density
    else:
        return -1
    if "src/main" in low or "src/commonmain" in low:
        score += 5
    if SVG_EXT.search(base):
        score -= 15
    return score


KNOWN_ICON_PATHS = (
    "fastlane/metadata/android/en-US/images/icon.png",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
    "app/src/main/ic_launcher-playstore.png",
    "app/src/main/ic_launcher-web.png",
    "core/resources/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "core/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
    "app/src/main/res/mipmap-xxhdpi/ic_launcher.webp",
    "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
    "ic_launcher-playstore.png",
    "ic_launcher-web.png",
    "logo.png",
    "icon.png",
)

# 少数仓库的图标不在常规位置：直接指定仓库里那张官方 logo / 应用图标文件（owner/repo → 路径）。
KNOWN_REPO_ICONS = {
    "baka-su/bakasu": "docs/BakaSU_Clean.svg",
    "shumameme/memekit": "memekit.ico",
}


def github_tree(owner: str, repo: str, branch: str):
    r = github_get(
        f"{GH_API}/repos/{owner}/{repo}/git/trees/{quote(branch, safe='')}?recursive=1",
        timeout=60,
    )
    if r.status_code != 200:
        return []
    try:
        return [
            t.get("path", "")
            for t in r.json().get("tree", [])
            if t.get("type") == "blob" and t.get("path")
        ]
    except ValueError:
        return []


def _raw(owner: str, repo: str, branch: str, path: str) -> str:
    return f"{GH_RAW}/{owner}/{repo}/{quote(branch, safe='')}/{quote(path, safe='/')}"


def _first_valid(candidates, fetch_one):
    for path, url in candidates:
        data = fetch_one(path, url)
        if not data:
            continue
        png = image_data(data, path)
        if png:
            return png
    return None


def _download_valid(path: str, url: str):
    return _download(url)


def find_icon(owner: str, repo: str):
    """按常见路径 + 树搜索找仓库里的一张启动图标，返回统一后的 PNG 字节或 None。"""
    branch = default_branch(owner, repo)
    branches = list(dict.fromkeys((branch, "main", "master")))
    # 少数仓库的图标不在常规位置（仓库自带的 logo / 应用图标文件）。
    pinned_path = KNOWN_REPO_ICONS.get(f"{owner}/{repo}".lower())
    if pinned_path:
        data = _download(_raw(owner, repo, branch, pinned_path))
        if data:
            png = image_data(data, pinned_path)
            if png:
                return png
    paths = github_tree(owner, repo, branch)
    if not paths:
        for b in branches[1:]:
            paths = github_tree(owner, repo, b)
            if paths:
                branch = b
                break

    ranked = sorted(
        ((icon_score(p), p) for p in paths if icon_score(p) >= 0),
        key=lambda item: (-item[0], len(item[1]), item[1]),
    )
    data = _first_valid(
        [(p, _raw(owner, repo, branch, p)) for _, p in ranked[:12]],
        _download_valid,
    )
    if data is not None:
        return data

    # 仓库树太大被截断 / 树 API 失败时，再按常见路径试一遍。
    for b in branches:
        candidates = [(p, _raw(owner, repo, b, p)) for p in KNOWN_ICON_PATHS]
        data = _first_valid(candidates, _download_valid)
        if data is not None:
            return data
    return None


class _HttpRangeFile(io.RawIOBase):
    """把支持 Range 的 HTTP 资源伪装成可 seek 的文件，让 zipfile 只读中央目录和图标条目。"""

    def __init__(self, url: str):
        self.url = url
        self.pos = 0
        self.length = None
        self.session = requests.Session()

    def readable(self):
        return True

    def seekable(self):
        return True

    def tell(self):
        return self.pos

    def _ensure_length(self):
        if self.length is None:
            r = self.session.get(
                self.url, headers={"Range": "bytes=0-0"}, timeout=60, allow_redirects=True
            )
            if r.status_code == 206:
                m = re.search(r"/(\d+)$", r.headers.get("Content-Range", ""))
                if not m:
                    raise RuntimeError("Content-Range missing")
                self.length = int(m.group(1))
            elif r.status_code == 200:
                self.length = len(r.content)
            else:
                raise RuntimeError(f"range probe HTTP {r.status_code}")
        return self.length

    def seek(self, offset, whence=0):
        if whence == 0:
            self.pos = offset
        elif whence == 1:
            self.pos += offset
        elif whence == 2:
            self.pos = self._ensure_length() + offset
        else:
            raise ValueError("invalid whence")
        return self.pos

    def read(self, size=-1):
        if size is None or size < 0:
            size = 8 * 1024 * 1024
        if size == 0 or (self.length is not None and self.pos >= self.length):
            return b""
        end = self.pos + size - 1
        r = self.session.get(
            self.url, headers={"Range": f"bytes={self.pos}-{end}"}, timeout=90, allow_redirects=True
        )
        if r.status_code == 206:
            data = r.content
        elif r.status_code == 200:
            data = r.content[self.pos:end + 1]
        else:
            raise RuntimeError(f"range HTTP {r.status_code}")
        self.pos += len(data)
        return data

    def readinto(self, buffer):
        data = self.read(len(buffer))
        buffer[:len(data)] = data
        return len(data)


def find_release_apk_icon(owner: str, repo: str):
    """仓库只有 release APK 时的兜底：用 Range 打开远端 ZIP，抽 mipmap 启动图标。"""
    releases = []
    r = github_get(f"{GH_API}/repos/{owner}/{repo}/releases?per_page=10")
    if r.status_code == 200 and isinstance(r.json(), list):
        releases = r.json()
    if not releases:
        r = github_get(f"{GH_API}/repos/{owner}/{repo}/releases/latest")
        if r.status_code == 200:
            releases = [r.json()]
        elif r.status_code != 404:
            return None

    for release in releases:
        if release.get("draft"):
            continue
        assets = [
            a for a in release.get("assets") or []
            if str(a.get("name") or "").lower().endswith(".apk")
            and int(a.get("size") or 0) > 50 * 1024
            and a.get("browser_download_url")
        ]
        # 图标在各版本间基本不变：优先小的 APK；但最小包可能是缺主资源的 split，所以多试几个。
        assets.sort(key=lambda a: int(a.get("size") or 0))
        for asset in assets[:3]:
            try:
                remote = _HttpRangeFile(asset["browser_download_url"])
                with zipfile.ZipFile(io.BufferedReader(remote, buffer_size=64 * 1024)) as zf:
                    matches = []
                    for info in zf.infolist():
                        m = APK_ICON_PATH.search(info.filename)
                        if not m:
                            continue
                        density, round_mark = m.group(1).lower(), m.group(2)
                        score = DENSITY_SCORE.get(density, 0) + (20 if not round_mark else 0)
                        matches.append((score, info))
                    matches.sort(key=lambda item: (-item[0], item[1].filename))
                    for _, info in matches[:4]:
                        raw = zf.read(info)
                        png = image_data(raw, info.filename)
                        if png:
                            return normalize(png)
            except Exception as exc:  # noqa: BLE001 - 单条 release 失败不影响结论
                print(f"    apk fallback failed for {owner}/{repo} ({asset.get('name')}): {exc}")
    return None


def normalize(data: bytes) -> bytes:
    im = Image.open(io.BytesIO(data)).convert("RGBA")
    w, h = im.size
    side = min(w, h)
    left, top = (w - side) // 2, (h - side) // 2
    im = im.crop((left, top, left + side, top + side)).resize((SIZE, SIZE), Image.LANCZOS)
    buf = io.BytesIO()
    im.save(buf, "PNG", optimize=True)
    return buf.getvalue()


def update_icon(entry_id: int, url: str):
    # overlay 按 id 覆盖快照行与本地提交行的 icon，视图负责叠回；参数绑定，不拼 SQL。
    d1_query(
        "insert into recommendation_icon_overlay (id, icon, updated_at) values (?, ?, ?) "
        "on conflict(id) do update set icon = excluded.icon, updated_at = excluded.updated_at",
        [str(entry_id), url, now_utc()],
    )


def resolve_entry(entry, known_by_project, known_by_name):
    """返回 (slug, png_bytes) 或 None；slug 决定 Pages 上的文件名。"""
    eid, name, url = entry.get("id"), entry.get("name") or "", entry.get("url") or ""
    icon = str(entry.get("icon") or "").strip()
    repo = repo_of(url)
    project = github_project(url)
    known_icon = ""
    if project:
        known_icon = known_by_project.get(f"{project[0].lower()}/{project[1].lower()}", "")
    if not known_icon:
        known_icon = known_by_name.get(normalize_name(name), "")

    bundle_file = bundled_icon_file(known_icon)
    bundle_slug = bundled_icon_slug(known_icon) if known_icon else ""
    if bundle_slug:
        slug = slugify(bundle_slug, str(eid))
    elif project:
        # owner + repo 避免不同仓库同名时复用错图（旧脚本只用 repo 名）。
        slug = slugify(f"{project[0]}-{project[1]}", str(eid))
    else:
        slug = slugify(f"{normalize_name(name)}-{eid}", str(eid))

    # 1) 已经托管在同名静态文件：直接复用，避免把维护者挑的图压回去。
    for candidate in dict.fromkeys(x for x in (bundle_slug, slug) if x):
        if os.path.exists(icon_path(candidate)):
            return candidate, None

    # 2) 打包目录里已有同一项目的本地 icon（Bitwarden 这类 vector-only 仓库靠它）。
    if bundle_file and bundle_slug:
        with open(bundle_file, "rb") as f:
            png = image_data(f.read(), bundle_file)
        if png:
            return bundle_slug, normalize(png)

    # 3) Worker 上传时垫的 GitHub raw 地址：取回来托管到 Pages。
    if icon.startswith("https://raw.githubusercontent.com/"):
        raw = _download(icon)
        png = image_data(raw or b"", icon)
        if png:
            return slug, normalize(png)

    # 4) GitHub 仓库里找启动图标（含 SVG，已统一转成 PNG）。
    if repo:
        print(f"    searching github {repo[0]}/{repo[1]} ...")
        png = find_icon(repo[0], repo[1])
        if png:
            return slug, normalize(png)

        # 5) 仓库空壳/只有 APK release：从 APK 里解析启动图标（已是 256 方图）。
        print(f"    searching release apk for {repo[0]}/{repo[1]} ...")
        png = find_release_apk_icon(repo[0], repo[1])
        if png:
            return slug, png
    return None


def main() -> None:
    if not D1_TOKEN:
        raise SystemExit("CLOUDFLARE_D1_TOKEN / CLOUDFLARE_API_TOKEN is required")
    entries = missing_icon()
    if not entries:
        print("no entries missing icons")
        print("本轮新写了 0 个图标到 site/icons/")
        return
    known_by_project, known_by_name = load_known_icons()
    print(f"{len(entries)} entries to fill")
    written = 0
    for e in entries:
        eid, name, url = e.get("id"), e.get("name"), e.get("url") or ""
        try:
            resolved = resolve_entry(e, known_by_project, known_by_name)
            if not resolved:
                print(f"  skip id={eid} ({name}): no icon found")
                continue
            slug, png = resolved
            if png is None:
                # 复用的本地文件也传一份到图床，D1 里统一写图床直链；传不上去才退回 Pages 直链。
                try:
                    with open(icon_path(slug), "rb") as f:
                        existing = f.read()
                except OSError:
                    existing = b""
                link = upload_icon_to_image_bed(slug, existing) or icon_url(slug)
                update_icon(eid, link)
                print(f"  reuse id={eid} ({name}) -> {link}")
                continue
            link = save_icon(slug, png)
            update_icon(eid, link)
            written += 1
            print(f"  ok id={eid} ({name}) -> {link}")
        except Exception as exc:  # noqa: BLE001 - 单条失败不该中断整批
            print(f"  fail id={eid} ({name}): {exc}")
    print(f"本轮新写了 {written} 个图标到 site/icons/")


if __name__ == "__main__":
    main()
