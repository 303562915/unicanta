#!/usr/bin/env python3
"""Auto-detect and fill icons for community recommendations that got applied (上榜).

读 `recommend_suggestions` 里 `applied = true` 且 `icon` 为空的条目，逐个去它的 GitHub 仓库找
启动图标（优先 ic_launcher / logo 的 PNG/webp），下载、裁方、压成 256×256 PNG，传到我们自己的
图床（`unicanta/推荐图标/<repo>.png`），再把直链写回 `recommend_suggestions.icon`。

幂等：只处理 `icon = ''` 的条目；图床上已有同名对象就直接复用（不覆盖，避免把内置目录里
维护者挑过的高清图标压回去），找不到图的条目跳过、下次再试。vector-only（LSPosed / Magisk 那类）
不在此脚本能力内，留给维护者手工补。

在 GitHub Actions 里跑（见 .github/workflows/recommend-icons.yml）；本机跑时走 HTTPS_PROXY。
"""
from __future__ import annotations

import io
import os
import re
from urllib.parse import quote

import requests
from PIL import Image

SUPABASE_API = "https://api.supabase.com/v1/projects/{ref}/database/query"
IMGBED_UPLOAD = "https://cloudflare-imgbed-erh.pages.dev/api/upload"
IMGBED_BASE = "https://cloudflare-imgbed-erh.pages.dev"
# 图床上传 token：与 ImageBed.kt 的 TOKEN 同一份，本来就是打进 APK 的匿名上传权限，非机密。
IMGBED_TOKEN = "imgbed_a9ca1aaf9b3ada8ef67725bc04122824f1db3123dc4a5b46434f1fad2c24cb20"
FOLDER = "unicanta/推荐图标"
GH_API = "https://api.github.com"
GH_RAW = "https://raw.githubusercontent.com"
SIZE = 256

REF = os.environ.get("PROJECT_REF", "axuhfogeovtsbxokqccf")
SUPABASE_TOKEN = os.environ.get("SUPABASE_ACCESS_TOKEN", "")
GH_TOKEN = os.environ.get("GH_TOKEN", "") or os.environ.get("GITHUB_TOKEN", "")

_HEAD = {"Authorization": f"Bearer {GH_TOKEN}"} if GH_TOKEN else {}


def mgmt_query(sql: str):
    """跑一条 Supabase Management API 查询（simple query，可多语句，隐式事务）。"""
    r = requests.post(
        SUPABASE_API.format(ref=REF),
        json={"query": sql},
        headers={"Authorization": f"Bearer {SUPABASE_TOKEN}", "Content-Type": "application/json"},
        timeout=60,
    )
    r.raise_for_status()
    return r.json()


def applied_no_icon():
    rows = mgmt_query(
        "select id, name, url from public.recommend_suggestions "
        "where applied and coalesce(icon, '') = '' order by id"
    )
    return rows or []


def repo_of(url: str):
    m = re.match(r"^https://github\.com/([^/]+)/([^/?#]+)", (url or "").strip())
    return (m.group(1), m.group(2)) if m else None


def file_url(slug: str) -> str:
    return f"{IMGBED_BASE}/file/{quote(FOLDER, safe='/')}/{quote(slug + '.png')}"


def exists(url: str) -> bool:
    try:
        return requests.head(url, timeout=30).status_code == 200
    except requests.RequestException:
        return False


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


def upload(slug: str, png: bytes):
    r = requests.post(
        IMGBED_UPLOAD,
        data={"uid": IMGBED_TOKEN, "folder": FOLDER, "fileName": f"{slug}.png"},
        files={"file": (f"{slug}.png", png, "image/png")},
        timeout=90,
    )
    try:
        j = r.json()
    except ValueError:
        return None
    return j.get("url") if j.get("code") == 0 else None


def update_icon(entry_id: int, url: str):
    # url 来自图床直链（自己拼/自己传回来的），不含引号，可安全拼进 SQL。
    mgmt_query(
        f"update public.recommend_suggestions set icon = '{url}', updated_at = now() where id = {entry_id}"
    )


def main() -> None:
    if not SUPABASE_TOKEN:
        raise SystemExit("SUPABASE_ACCESS_TOKEN is required")
    entries = applied_no_icon()
    if not entries:
        print("no applied entries missing icons")
        return
    print(f"{len(entries)} entries to fill")
    for e in entries:
        eid, name, url = e.get("id"), e.get("name"), e.get("url") or ""
        repo = repo_of(url)
        if not repo:
            print(f"  skip id={eid} ({name}): not a github project")
            continue
        slug = repo[1].lower()
        try:
            # 图床上已有同名对象就直接复用（比如和内置目录重复的条目），不覆盖。
            existing = file_url(slug)
            if exists(existing):
                update_icon(eid, existing)
                print(f"  reuse id={eid} ({name}) -> {existing}")
                continue
            data = find_icon(repo[0], repo[1])
            if not data:
                print(f"  skip id={eid} ({name}): no icon found")
                continue
            icon_url = upload(slug, normalize(data))
            if not icon_url:
                print(f"  skip id={eid} ({name}): upload failed")
                continue
            update_icon(eid, icon_url)
            print(f"  ok id={eid} ({name}) -> {icon_url}")
        except Exception as exc:  # noqa: BLE001 - 单条失败不该中断整批
            print(f"  fail id={eid} ({name}): {exc}")


if __name__ == "__main__":
    main()
