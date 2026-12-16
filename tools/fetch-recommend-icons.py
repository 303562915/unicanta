#!/usr/bin/env python3
"""Auto-detect and fill icons for community recommendations.

读 D1 的 `recommendations_visible`（快照 + 本地提交 + 0042 图标 overlay 的并集，即应用实际读取的视图）
里 `icon` 为空的条目（上榜的、还在候选池的都算），逐个去它的 GitHub 仓库找启动图标（优先
ic_launcher / logo 的 PNG/webp），下载、裁方、压成 256×256 PNG，写进仓库的 `site/icons/<slug>.png`，
再把 GitHub Pages 直链写进 D1 的 `recommendation_icon_overlay`（`recommendations_visible` 会把它
叠回 `recommend_suggestions.icon`）。快照行不能直接改：`snapshot-refresh` 每轮会从 Supabase
整表覆盖 `recommendations_snapshot`；本地 `recommend_suggestions` 表又没有 icon 列，overlay
是两者共同的可写落点。

为什么不再传图床：图床 `cloudflare-imgbed-erh.pages.dev` 是 Cloudflare Pages + Functions，免费档
每天只有 10 万次 Functions 请求，曾经被同一批图标请求打到 75%。图标是**不可变**的小静态图，放进
`site/icons/` 就是纯静态资产，由 `pages.yml` 把 `site/` 推到 `gh-pages` 分支、再由 GitHub Pages
直接吐给客户端，完全不经过 Functions，也不占那 10 万次额度。所以本脚本只写文件、只回填 Pages
直链（`SITE_BASE + <slug>.png`），没有任何往图床写图的代码。

幂等：只处理 `icon = ''` 的条目；`site/icons/<slug>.png` 已存在就直接复用（不覆盖，避免把维护者
挑过的高清图标压回去），只把数据库里的地址补成 Pages 直链。找不到图的条目跳过、下次再试。
vector-only（LSPosed / Magisk 那类）不在此脚本能力内，留给维护者手工补。

在 GitHub Actions 里跑（见 .github/workflows/recommend-icons.yml，新写出的图标由那一步提交推送，
`pages.yml` 随后发布）；本机跑时走 HTTPS_PROXY。
"""
from __future__ import annotations

import io
import os
import re
from datetime import datetime, timezone

import requests
from PIL import Image

# Cloudflare D1 HTTP API（常量沿用 .github/workflows/cloudflare-d1-ops.yml 等文件的仓库惯例）。
CF_API = "https://api.cloudflare.com/client/v4/accounts/{account}/d1/database/{db}/query"
# 图标对外地址：site/icons/ 由 pages.yml 发布到 gh-pages 分支（https://303562915.github.io/unicanta/）。
SITE_BASE = "https://303562915.github.io/unicanta/icons/"
# 仓库根 = 本文件所在目录（tools/）的上一级；不硬编码任何本机路径。
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ICON_DIR = os.path.join(REPO_ROOT, "site", "icons")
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

_HEAD = {"Authorization": f"Bearer {GH_TOKEN}"} if GH_TOKEN else {}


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
    result = d1_query(
        "select id, name, url from recommendations_visible "
        "where coalesce(icon, '') = '' order by id"
    )
    return result.get("results") or []


def repo_of(url: str):
    m = re.match(r"^https://github\.com/([^/]+)/([^/?#]+)", (url or "").strip())
    return (m.group(1), m.group(2)) if m else None


def icon_path(slug: str) -> str:
    return os.path.join(ICON_DIR, slug + ".png")


def icon_url(slug: str) -> str:
    return SITE_BASE + slug + ".png"


def save_icon(slug: str, png: bytes) -> str:
    """把 PNG 落到 site/icons/<slug>.png，返回它的 Pages 直链。"""
    os.makedirs(ICON_DIR, exist_ok=True)
    path = icon_path(slug)
    with open(path, "wb") as f:
        f.write(png)
    return icon_url(slug)


def default_branch(owner: str, repo: str) -> str:
    r = requests.get(f"{GH_API}/repos/{owner}/{repo}", headers=_HEAD, timeout=30)
    if r.status_code == 200:
        return r.json().get("default_branch") or "main"
    return "main"


def _download(url: str):
    r = requests.get(url, timeout=30)
    if r.status_code != 200:
        return None
    try:
        im = Image.open(io.BytesIO(r.content))
        im.load()
        return r.content
    except Exception:
        return None


def find_icon(owner: str, repo: str):
    """按常见路径 + 树搜索找仓库里的一张启动图标，返回原始字节或 None。"""
    branch = default_branch(owner, repo)
    prefixes = ("app", "manager", "core", "app/core")
    suffixes = (
        "src/main/ic_launcher-web.png",
        "src/main/ic_launcher-playstore.png",
        "src/main/res/mipmap-xxxhdpi/ic_launcher.png",
        "src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
        "src/main/res/mipmap-xxhdpi/ic_launcher.png",
        "src/main/res/mipmap-xxhdpi/ic_launcher.webp",
        "src/main/res/mipmap-xhdpi/ic_launcher.png",
        "src/main/res/drawable/ic_launcher.png",
        "src/main/ic_launcher.png",
    )
    for b in dict.fromkeys((branch, "main", "master")):
        for prefix in prefixes:
            for suffix in suffixes:
                data = _download(f"{GH_RAW}/{owner}/{repo}/{b}/{prefix}/{suffix}")
                if data:
                    return data
        for path in ("fastlane/metadata/android/en-US/images/icon.png", "logo.png", "icon.png"):
            data = _download(f"{GH_RAW}/{owner}/{repo}/{b}/{path}")
            if data:
                return data

    # 兜底：递归树里挑一张最像图标的。
    for b in dict.fromkeys((branch, "main", "master")):
        r = requests.get(
            f"{GH_API}/repos/{owner}/{repo}/git/trees/{b}?recursive=1", headers=_HEAD, timeout=60
        )
        if r.status_code != 200:
            continue
        paths = [t.get("path", "") for t in r.json().get("tree", [])]
        icon_paths = [p for p in paths if re.search(r"(?i)(ic_launcher|logo|icon).*\.(png|webp)$", p)]
        order = ("ic_launcher-web", "ic_launcher-playstore", "xxxhdpi", "xxhdpi", "xhdpi", "icon.png", "logo.png")
        for pref in order:
            for p in icon_paths:
                if pref in p.lower():
                    data = _download(f"{GH_RAW}/{owner}/{repo}/{b}/{p}")
                    if data:
                        return data
        for p in icon_paths[:10]:
            data = _download(f"{GH_RAW}/{owner}/{repo}/{b}/{p}")
            if data:
                return data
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


def main() -> None:
    if not D1_TOKEN:
        raise SystemExit("CLOUDFLARE_D1_TOKEN / CLOUDFLARE_API_TOKEN is required")
    entries = missing_icon()
    if not entries:
        print("no entries missing icons")
        print("本轮新写了 0 个图标到 site/icons/")
        return
    print(f"{len(entries)} entries to fill")
    written = 0
    for e in entries:
        eid, name, url = e.get("id"), e.get("name"), e.get("url") or ""
        repo = repo_of(url)
        if not repo:
            print(f"  skip id={eid} ({name}): not a github project")
            continue
        slug = repo[1].lower()
        try:
            # site/icons/ 里已有同名文件就直接复用（比如和内置目录重复的条目），不覆盖。
            if os.path.exists(icon_path(slug)):
                link = icon_url(slug)
                update_icon(eid, link)
                print(f"  reuse id={eid} ({name}) -> {link}")
                continue
            data = find_icon(repo[0], repo[1])
            if not data:
                print(f"  skip id={eid} ({name}): no icon found")
                continue
            link = save_icon(slug, normalize(data))
            update_icon(eid, link)
            written += 1
            print(f"  ok id={eid} ({name}) -> {link}")
        except Exception as exc:  # noqa: BLE001 - 单条失败不该中断整批
            print(f"  fail id={eid} ({name}): {exc}")
    print(f"本轮新写了 {written} 个图标到 site/icons/")


if __name__ == "__main__":
    main()
