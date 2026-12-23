#!/usr/bin/env python3
"""抓推荐目录里每个 GitHub 项目的 README 与仓库元数据，补全 `recommended_apps.json`。

每条开源/托管在 GitHub 的推荐条目补上这些字段（客户端 `RecommendedApp` 同名字段，缺省全部可选）：

  * `readmeMarkdown` README 原文（Markdown，图片地址转成可直连的绝对地址 / gh-proxy、相对链接转 GitHub 绝对地址，≤ 20000 字），客户端用 MiniMarkdown 渲染
  * `homepage`       仓库主页（GitHub 仓库设置里的 homepage；与仓库地址相同则省略）
  * `language`       GitHub 识别的主要开发语言
  * `stars`          GitHub Star 数
  * `topics`         仓库 topics（最多 8 个）
  * `repoUpdatedAt`  最近一次 push 的日期（YYYY-MM-DD）

用法：

    python tools/enrich-recommend-readmes.py                # 全量，走 gh-proxy.com
    python tools/enrich-recommend-readmes.py --direct       # 直连 api.github.com（带 GH_TOKEN）
    python tools/enrich-recommend-readmes.py --only shizuku,hail
    python tools/enrich-recommend-readmes.py --dry-run

`--mirror` 可以换代理前缀（默认 `https://gh-proxy.com/`，也支持 `https://gh-proxy.org/`）。
走公共代理时默认不发送 GitHub Token（避免把凭据交给第三方）；直连时读 `GITHUB_TOKEN` / `GH_TOKEN`。
失败条目保留原有字段不动，不会把已经抓到的信息清掉。跑完把 `version` +1、`updated` 改成当天。
"""

from __future__ import annotations

import argparse
import base64
import concurrent.futures
import html
import json
import posixpath
import os
import re
import sys
import time
from datetime import datetime, timedelta, timezone
from urllib.parse import quote, urljoin, urlparse

import requests

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_CATALOG = os.path.join(
    REPO_ROOT, "composeApp/src/commonMain/composeResources/files/recommended_apps.json"
)
DEFAULT_MIRROR = "https://gh-proxy.com/"
GITHUB_API = "https://api.github.com"
GITHUB_RAW = "https://raw.githubusercontent.com"
UA = "unicanta-recommend-readme/1.0"
README_MD_MAX = 20000

GITHUB_URL = re.compile(r"^https?://(?:www\.)?github\.com/([^/?#]+)/([^/?#]+)", re.I)
def repo_of(url: str):
    m = GITHUB_URL.match((url or "").strip())
    if not m:
        return None
    repo = m.group(2)
    if repo.lower().endswith(".git"):
        repo = repo[:-4]
    return m.group(1), repo


def today_shanghai() -> str:
    return datetime.now(timezone(timedelta(hours=8))).date().isoformat()


def _resolve_refs(md: str) -> str:
    """把引用式链接定义 `[id]: url` 展开成行内链接 / 图片，丢掉定义行本身。"""
    defs: dict[str, str] = {}
    kept = []
    for line in md.split("\n"):
        m = re.match(r"^\s{0,3}\[([^\]]+)\]:\s*(\S+)(?:\s+.*)?$", line)
        if m and not line.lstrip().startswith("!["):
            defs[m.group(1).strip().lower()] = m.group(2).strip("<>")
            continue
        kept.append(line)
    out = "\n".join(kept)
    if not defs:
        return out

    def img_ref(m):
        url = defs.get(m.group(2).strip().lower())
        return f"![{m.group(1)}]({url})" if url else m.group(0)

    out = re.sub(r"!\[([^\]]*)\]\[([^\]]*)\]", img_ref, out)

    def link_ref(m):
        url = defs.get(m.group(2).strip().lower())
        return f"[{m.group(1)}]({url})" if url else m.group(0)

    out = re.sub(r"\[([^\]]+)\]\[([^\]]*)\]", link_ref, out)
    return out


def _abs_asset_url(src: str, owner: str, repo: str, branch: str, mirror: str) -> str:
    """README 里的图片地址转成客户端能直接打开的绝对地址：相对路径 → raw，GitHub blob → raw。"""
    s = html.unescape((src or "").strip().strip("'\""))
    s = s.strip("<>")
    if not s or s.startswith("data:"):
        return ""
    if s.startswith("//"):
        s = "https:" + s
    m = re.match(r"^https?://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/([^/]+)/(.+)$", s, re.I)
    if m:
        s = f"https://raw.githubusercontent.com/{m.group(1)}/{m.group(2)}/{m.group(3)}/{m.group(4)}"
    if re.match(r"^https?://", s, re.I):
        if mirror and s.startswith(mirror):
            return s
        host = (urlparse(s).hostname or "").lower()
        if mirror and host == "raw.githubusercontent.com":
            return mirror + s
        return s
    if not owner or not repo:
        return ""
    path = s.split("#")[0].split("?")[0].lstrip("/")
    path = posixpath.normpath(path)
    if not path or path == "." or path.startswith(".."):
        return ""
    url = f"https://raw.githubusercontent.com/{owner}/{repo}/{quote(branch, safe='/')}/{quote(path)}"
    return (mirror + url) if mirror else url


SVG_HOSTS = (
    "api.star-history.com", "hosted.weblate.org", "trendshift.io", "badgen.net", "app.codacy.com",
    "opencollective.com", "localsend.org", "github-stats-extended.vercel.app", "shields.rbtlog.dev",
    "repology.org", "codecov.io", "coveralls.io", "ci.appveyor.com",
)
SVG_PATH = re.compile(r"\.svg(?:\?|#|$)", re.I)


def _raster_url(src: str, owner: str, repo: str, branch: str, mirror: str) -> str:
    """客户端只能解码位图：shields.io 换 .png 变体；其余 SVG / 非位图地址丢掉（返回空串）。"""
    url = _abs_asset_url(src, owner, repo, branch, mirror)
    if not url:
        return ""
    # CodeFactor 的官方徽章只有 SVG；Shields 提供同数据源的 PNG 徽章。
    codefactor = re.match(r"^https?://(?:www\.)?codefactor\.io/repository/github/([^/]+)/([^/?#]+)/badge(?:\?.*)?$", url, re.I)
    if codefactor:
        return f"https://img.shields.io/codefactor/grade/github/{codefactor.group(1)}/{codefactor.group(2)}.png"
    host = urlparse(url).netloc.lower()
    if host == "img.shields.io" or host.endswith(".img.shields.io"):
        base, sep, query = url.partition("?")
        low = base.lower()
        if low.endswith(".svg"):
            base = base[:-4] + ".png"
        elif low.endswith(".json"):
            return ""
        elif not low.endswith(".png"):
            base += ".png"
        return base + sep + query
    if SVG_PATH.search(url):
        return ""
    if any(host == h or host.endswith("." + h) for h in SVG_HOSTS):
        return ""
    return url


def _abs_link_url(dest: str, owner: str, repo: str, branch: str) -> str:
    """README 里的相对链接转成 GitHub 绝对地址（相对仓库根解析，`..` 由 urljoin 规整）。"""
    d = (dest or "").strip().strip("<>")
    if not d:
        return ""
    low = d.lower()
    if low.startswith(("http://", "https://", "mailto:", "#", "data:")):
        return d
    base = f"https://github.com/{owner}/{repo}/blob/{quote(branch, safe='/')}/"
    try:
        return urljoin(base, d)
    except ValueError:
        return d


def _inline_markdown(line: str, owner: str, repo: str, branch: str, mirror: str) -> str:
    """一行普通文本（不在代码块里）：HTML 图 / 链接转 Markdown，图片地址转绝对地址。"""
    def img_tag(m):
        tag = m.group(0)
        src = re.search(r"""src\s*=\s*["']([^"']+)["']""", tag, re.I)
        alt = re.search(r"""alt\s*=\s*["']([^"']*)["']""", tag, re.I)
        if not src:
            return ""
        url = _raster_url(src.group(1), owner, repo, branch, mirror)
        if not url:
            return ""
        return f"![{html.unescape(alt.group(1)) if alt else ''}]({url})"

    def anchor_tag(m):
        inner = re.sub(r"<[^>]+>", "", m.group(2))
        return f"[{inner}]({m.group(1)})"

    def linked_image(m):
        alt, src, link = m.group(1), m.group(2), m.group(3)
        url = _raster_url(src, owner, repo, branch, mirror)
        if url:
            # MiniMarkdown 不认 [![alt](img)](link) 这种嵌套：把外层链接拆掉，只留图片。
            return f"![{alt}]({url})"
        return f"[{alt}]({link})" if alt.strip() else ""

    def md_image(m):
        alt, src = m.group(1), m.group(2)
        url = _raster_url(src, owner, repo, branch, mirror)
        if not url:
            return ""
        return f"![{alt}]({url})"

    line = re.sub(r"<img\b[^>]*>", img_tag, line, flags=re.I)
    line = re.sub(r"""<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", anchor_tag, line, flags=re.I | re.S)
    line = re.sub(
        r"""\[!\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)(?:\s+["'][^)]*["'])?\s*\)\]\(\s*([^)\s]+)(?:\s+["'][^)]*["'])?\s*\)""",
        linked_image,
        line,
    )
    line = re.sub(r"""!\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)(?:\s+["'][^)]*["'])?\s*\)""", md_image, line)

    def md_link(m):
        label, dest = m.group(1), m.group(2)
        url = _abs_link_url(dest, owner, repo, branch)
        if not url:
            return m.group(0)
        return f"[{label}]({url})"

    # 相对链接（语言版本 README.zh_CN.md / docs/xxx.md / LICENSE / ../../releases）转 GitHub 绝对地址，
    # 客户端只把 http(s) 地址做成可点链接。
    line = re.sub(
        r"""(?<!!)\[([^\]]*)\]\(\s*(<[^>]+>|[^)\s]+)(?:\s+["'][^)]*["'])?\s*\)""",
        md_link,
        line,
    )
    # `<https://…>` / `<user@host>` 自动链接：先把尖括号去掉，否则会被下面的标签正则整段吞掉。
    line = re.sub(
        r"<((?:https?://|mailto:)[^>\s]+)>",
        lambda m: m.group(1)[7:] if m.group(1).lower().startswith("mailto:") else m.group(1),
        line,
        flags=re.I,
    )
    line = re.sub(r"<([^<>\s]+@[^<>\s]+)>", r"\1", line)
    line = re.sub(r"</?br\s*/?>", "\n", line, flags=re.I)
    line = re.sub(r"</?[a-zA-Z][^>]*>", "", line)
    return line


def clean_readme_markdown(
    markdown: str,
    owner: str = "",
    repo: str = "",
    branch: str = "main",
    mirror: str = "",
    limit: int = README_MD_MAX,
) -> str:
    """README 原文 → 客户端能直接渲染的 Markdown（保留图片，相对 / blob 图片地址转绝对地址）。"""
    if not markdown:
        return ""
    md = markdown.replace("\r\n", "\n").replace("\r", "\n")
    md = re.sub(r"^---\n.*?\n---\n", "", md, flags=re.S)
    md = re.sub(r"<!--.*?-->", "\n", md, flags=re.S)

    def picture_block(m):
        tag = re.search(r"<img\b[^>]*>", m.group(0), re.I)
        return tag.group(0) if tag else ""

    md = re.sub(r"<picture[^>]*>.*?</picture>", picture_block, md, flags=re.S | re.I)

    def img_tag_multiline(m):
        tag = m.group(0)
        src = re.search(r"""src\s*=\s*["']([^"']+)["']""", tag, re.I)
        alt = re.search(r"""alt\s*=\s*["']([^"']*)["']""", tag, re.I)
        if not src:
            return ""
        url = _raster_url(src.group(1), owner, repo, branch, mirror)
        if not url:
            return ""
        return f"![{html.unescape(alt.group(1)) if alt else ''}]({url})"

    # 多行 <img ...>（Aegis / AdAway 的截图是跨行属性）先并成一行 Markdown 图片，
    # 下面的逐行处理才能把它和包着它的链接一起整理。
    md = re.sub(r"<img\b[^>]*>", img_tag_multiline, md, flags=re.I | re.S)
    md = _resolve_refs(md)

    out = []
    lines = md.split("\n")
    fence_idx = [
        i for i, raw in enumerate(lines)
        if raw.lstrip().startswith("```") or raw.lstrip().startswith("~~~")
    ]
    # 未闭合的最后一个围栏（README 手误，如 clashmi 少一个 ```）不算围栏，
    # 否则它后面整篇（包括 `<div>` / `<br>`）都会跳过清理、原样显示成 HTML。
    if len(fence_idx) % 2 == 1:
        fence_idx = fence_idx[:-1]
    fence_set = set(fence_idx)
    in_fence = False
    for i, raw in enumerate(lines):
        line = raw.rstrip()
        if i in fence_set:
            in_fence = not in_fence
            out.append(line)
            continue
        if in_fence:
            out.append(line)
            continue
        out.append(_inline_markdown(line, owner, repo, branch, mirror))
    md = "\n".join(out)
    md = re.sub(r"\n{3,}", "\n\n", md).strip()
    if len(md) > limit:
        cut = md[:limit]
        idx = cut.rfind("\n\n")
        if idx > limit * 0.6:
            cut = cut[:idx]
        md = cut.rstrip() + "\n\n…"
    return md


class Fetcher:
    def __init__(self, mirror: str, direct: bool, token: str, send_token: bool, timeout: float):
        self.mirror = (mirror or "").rstrip("/") + "/" if mirror else ""
        self.direct = direct
        self.token = token
        self.send_token = send_token
        self.timeout = timeout
        self.session = requests.Session()
        self.session.headers.update({"User-Agent": UA})

    def bases(self):
        out = []
        if not self.direct and self.mirror:
            out.append((self.mirror + GITHUB_API, False))
        out.append((GITHUB_API, True))
        if self.mirror and self.direct:
            out.append((self.mirror + GITHUB_API, False))
        return out

    def get(self, path: str, accept: str | None = None, allow_404: bool = False):
        last_err = None
        for base, is_direct in self.bases():
            headers = {}
            if accept:
                headers["Accept"] = accept
            if self.token and (is_direct or self.send_token):
                headers["Authorization"] = f"Bearer {self.token}"
            url = base + path
            for attempt in range(2):
                try:
                    r = self.session.get(url, headers=headers, timeout=self.timeout)
                    if r.status_code == 200:
                        return r
                    if r.status_code == 404 and allow_404:
                        last_err = f"404 {url}"
                        break
                    last_err = f"{r.status_code} {url}"
                    if r.status_code in (403, 429):
                        # 限流时等一会儿换下一条线路，别硬撞。
                        time.sleep(1.0 + attempt)
                except Exception as exc:  # noqa: BLE001 - 单条失败换线路
                    last_err = f"{exc} {url}"
                    time.sleep(0.3 + attempt * 0.5)
        if last_err:
            print(f"    ! {last_err}", file=sys.stderr)
        return None

    def repo_meta(self, owner: str, repo: str):
        r = self.get(f"/repos/{owner}/{repo}")
        if r is None:
            return None
        try:
            return r.json()
        except ValueError:
            return None

    def readme(self, owner: str, repo: str, branch: str):
        r = self.get(f"/repos/{owner}/{repo}/readme", accept="application/vnd.github.raw")
        if r is not None:
            ctype = (r.headers.get("Content-Type") or "").lower()
            if "json" in ctype and not r.text.lstrip().startswith(("#", "<", "[", "!")):
                try:
                    payload = r.json()
                    if isinstance(payload, dict) and payload.get("content"):
                        return base64.b64decode(payload["content"]).decode("utf-8", "replace")
                except Exception:  # noqa: BLE001
                    pass
            if r.text.strip():
                return r.text
        # 兜底：直接拉 raw 文件（README 名称大小写不一）。
        names = ["README.md", "readme.md", "Readme.md", "README_EN.md", "README.en.md", "README.MD"]
        branches = list(dict.fromkeys([b for b in (branch, "main", "master") if b]))
        for b in branches:
            for name in names:
                url = f"{GITHUB_RAW}/{owner}/{repo}/{b}/{name}"
                candidates = []
                if self.mirror and not self.direct:
                    candidates.append(self.mirror + url)
                candidates.append(url)
                for u in candidates:
                    try:
                        rr = self.session.get(u, timeout=self.timeout)
                        if rr.status_code == 200 and rr.text.strip():
                            return rr.text
                    except Exception:  # noqa: BLE001
                        continue
        return ""


def enrich_one(app: dict, fetcher: Fetcher):
    """返回 (id, fields, error)。fields 为空表示没有可写的新信息。"""
    repo = repo_of(app.get("url", ""))
    if not repo:
        return app.get("id"), {}, None
    owner, name = repo
    meta = fetcher.repo_meta(owner, name)
    if meta is None:
        return app.get("id"), {}, f"repo meta failed for {owner}/{name}"
    branch = meta.get("default_branch") or "main"
    readme = fetcher.readme(owner, name, branch)
    fields = {
        "readmeMarkdown": clean_readme_markdown(
            readme,
            owner=owner,
            repo=name,
            branch=branch,
            mirror=fetcher.mirror,
        )
    }
    homepage = (meta.get("homepage") or "").strip()
    if homepage.startswith("http://") or homepage.startswith("https://"):
        if homepage.rstrip("/").lower() != f"https://github.com/{owner}/{name}".lower():
            fields["homepage"] = homepage
    language = (meta.get("language") or "").strip()
    if language:
        fields["language"] = language
    stars = meta.get("stargazers_count")
    if isinstance(stars, int):
        fields["stars"] = stars
    topics = [str(t).strip() for t in (meta.get("topics") or []) if str(t).strip()]
    if topics:
        fields["topics"] = topics[:8]
    pushed = (meta.get("pushed_at") or "")[:10]
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", pushed):
        fields["repoUpdatedAt"] = pushed
    return app.get("id"), fields, None


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--catalog", default=DEFAULT_CATALOG)
    ap.add_argument("--mirror", default=os.environ.get("GITHUB_MIRROR_PREFIX", DEFAULT_MIRROR))
    ap.add_argument("--direct", action="store_true", help="直连 api.github.com（带 GH_TOKEN）")
    ap.add_argument("--send-token", action="store_true", help="走代理时也发送 GitHub Token")
    ap.add_argument("--only", default="", help="逗号分隔的 id 或 owner/repo，只处理这些")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--workers", type=int, default=6)
    ap.add_argument("--timeout", type=float, default=25.0)
    ap.add_argument("--dry-run", action="store_true", help="只打印，不写文件")
    args = ap.parse_args()

    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    with open(args.catalog, encoding="utf-8") as f:
        doc = json.load(f)
    apps = doc.get("apps") or []

    only = {x.strip().lower() for x in args.only.split(",") if x.strip()}

    def wanted(app: dict) -> bool:
        if not repo_of(app.get("url", "")):
            return False
        if not only:
            return True
        rid = str(app.get("id", "")).lower()
        repo = repo_of(app.get("url", ""))
        rname = f"{repo[0]}/{repo[1]}".lower() if repo else ""
        return rid in only or rname in only

    targets = [a for a in apps if wanted(a)]
    if args.limit:
        targets = targets[: args.limit]
    print(f"catalog: {args.catalog}  apps={len(apps)}  github-targets={len(targets)}  mirror={args.mirror or '-'}  direct={args.direct}")

    fetcher = Fetcher(args.mirror, args.direct, token, args.send_token, args.timeout)
    results = {}
    errors = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        futures = {pool.submit(enrich_one, app, fetcher): app for app in targets}
        for fut in concurrent.futures.as_completed(futures):
            app = futures[fut]
            try:
                aid, fields, err = fut.result()
            except Exception as exc:  # noqa: BLE001 - 单条失败不中断整批
                aid, fields, err = app.get("id"), {}, repr(exc)
            if fields:
                results[aid] = fields
                keys = ",".join(fields.keys())
                print(f"  ok  {aid:<20} {keys}  readme={len(fields.get('readmeMarkdown', ''))}字")
            else:
                errors[aid] = err or "no data"
                print(f"  --  {aid:<20} {errors[aid]}")

    changed = 0
    for app in apps:
        # `readmeSummary` 是早期那只放 700 字纯文本摘要的字段：README 原文渲染之后不再需要。
        if app.pop("readmeSummary", None) is not None:
            changed += 1
        fields = results.get(app.get("id"))
        if not fields:
            continue
        # 本轮没抓到 README：把上一轮留下的清掉，别让旧内容继续挂在条目上。
        if fields.get("readmeMarkdown") == "":
            if app.pop("readmeMarkdown", None) is not None:
                changed += 1
            fields.pop("readmeMarkdown", None)
        before = {k: app.get(k) for k in fields}
        if before != fields:
            changed += 1
        app.update(fields)

    if not args.dry_run and changed:
        doc["version"] = int(doc.get("version", 0)) + 1
        doc["updated"] = today_shanghai()
        with open(args.catalog, "w", encoding="utf-8", newline="\n") as f:
            json.dump(doc, f, ensure_ascii=False, indent=2)
            f.write("\n")
        print(f"wrote {args.catalog}: {changed} entries updated, version -> {doc['version']}")
    else:
        print(f"{'dry-run: ' if args.dry_run else ''}{changed} entries would change / changed; failed={len(errors)}")
    if errors:
        print("failed ids: " + ", ".join(sorted(errors)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
