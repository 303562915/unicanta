#!/usr/bin/env python3
"""抓推荐目录里每个 GitHub 项目的 README 与仓库元数据，补全 `recommended_apps.json`。

每条开源/托管在 GitHub 的推荐条目补上这些字段（客户端 `RecommendedApp` 同名字段，缺省全部可选）：

  * `readmeSummary`  README 里抽出来的纯文本介绍（开头几段 + 功能要点，≤ 700 字）
  * `readmeMarkdown` README 原文（去徽章 / 图片 / HTML，截断到 ≤ 4000 字），客户端用 MiniMarkdown 渲染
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
import os
import re
import sys
import time
from datetime import datetime, timedelta, timezone

import requests

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_CATALOG = os.path.join(
    REPO_ROOT, "composeApp/src/commonMain/composeResources/files/recommended_apps.json"
)
DEFAULT_MIRROR = "https://gh-proxy.com/"
GITHUB_API = "https://api.github.com"
GITHUB_RAW = "https://raw.githubusercontent.com"
UA = "unicanta-recommend-readme/1.0"
README_MAX = 700
README_MD_MAX = 4000

GITHUB_URL = re.compile(r"^https?://(?:www\.)?github\.com/([^/?#]+)/([^/?#]+)", re.I)
FEATURE_HEADING = re.compile(
    r"(功能|特性|亮点|特色|优势|features?|highlights?|capabilities|what'?s inside)", re.I
)
SKIP_HEADING = re.compile(
    r"(install|安装|download|下载|build|编译|license|许可|贡献|contribut|thanks|致谢|sponsor|赞助|"
    r"star|统计|screenshot|截图|changelog|更新日志|faq|常见问题|disclaimer|免责声明|"
    r"setup|prerequisite|requirement|compatibility|gradle|android studio|开发环境|兼容|前置条件|"
    r"dependenc|third-party|第三方)",
    re.I,
)
LANG_SWITCH = re.compile(r"^(\[?[A-Za-z\u4e00-\u9fff ]+\]?\s*[|·/]\s*){1,3}\[?[A-Za-z\u4e00-\u9fff ]+\]?$")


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


def _strip_inline(s: str) -> str:
    s = re.sub(r"<br\s*/?>", " ", s, flags=re.I)
    s = re.sub(r"<[^>]+>", " ", s)
    s = re.sub(r"!\[[^\]]*\]\([^)]*\)", " ", s)
    s = re.sub(r"!\[[^\]]*\]\[[^\]]*\]", " ", s)
    s = re.sub(r"\[!\[[^\]]*\]\([^)]*\)\]\([^)]*\)", " ", s)
    s = re.sub(r"\[!\[[^\]]*\]\[[^\]]*\]\]\[[^\]]*\]", " ", s)
    s = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", s)
    s = re.sub(r"\[([^\]]+)\]\[[^\]]*\]", r"\1", s)
    s = re.sub(r"`([^`]*)`", r"\1", s)
    s = re.sub(r"\*\*([^*]+)\*\*", r"\1", s)
    s = re.sub(r"__([^_]+)__", r"\1", s)
    s = re.sub(r"(?<!\*)\*([^*\s][^*]*)\*(?!\*)", r"\1", s)
    s = re.sub(r"(?<![\w])_([^_\s][^_]*)_(?![\w])", r"\1", s)
    s = re.sub(r"~~([^~]+)~~", r"\1", s)
    s = html.unescape(s)
    s = s.replace("\u00a0", " ")
    s = re.sub(r"\s+", " ", s).strip()
    return s


def _is_noise(text: str) -> bool:
    if not text or len(text) < 6:
        return True
    if re.fullmatch(r"[\W_]+", text):
        return True
    low = text.lower()
    if re.fullmatch(r"https?://\S+", low):
        return True
    if "shields.io" in low:
        return True
    if LANG_SWITCH.match(text) and len(text) < 60:
        return True
    if low in ("table of contents", "目录", "contents", "readme"):
        return True
    # 导航行：用 • / · 串起来的短链接（Homepage • Discord • GitHub …）。
    parts = [p.strip() for p in re.split(r"[•·]", text) if p.strip()]
    if len(parts) >= 3 and all(len(p) <= 24 for p in parts):
        return True
    # 残留的引用式链接定义 / 徽章。
    if text.startswith("[") and "]:" in text:
        return True
    if "![[" in text:
        return True
    return False


def _cut(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    head = text[:limit]
    for sep in ("。", ". ", "！", "？", "; "):
        idx = head.rfind(sep)
        if idx >= limit * 0.6:
            return head[: idx + len(sep)].rstrip()
    return head.rstrip() + "…"


def parse_readme(markdown: str) -> str:
    """把 README 的 markdown 压成一段纯文本介绍（开头段落 + 功能要点）。"""
    if not markdown:
        return ""
    md = markdown.replace("\r\n", "\n").replace("\r", "\n")
    md = re.sub(r"^---\n.*?\n---\n", "", md, flags=re.S)
    md = re.sub(r"<!--.*?-->", "\n\n", md, flags=re.S)
    md = re.sub(r"```.*?```", "\n\n", md, flags=re.S)
    md = re.sub(r"<picture[^>]*>.*?</picture>", "\n\n", md, flags=re.S | re.I)
    md = re.sub(r"<img[^>]*>", " ", md, flags=re.I)

    blocks = []
    para = []
    in_quote = False

    def flush_para():
        if para:
            text = _strip_inline(" ".join(para))
            if not _is_noise(text):
                blocks.append(("p", text))
            para.clear()

    for raw in md.split("\n"):
        line = raw.rstrip()
        if not line.strip():
            flush_para()
            in_quote = False
            continue
        if in_quote:
            # 引用块的后续行（没有 > 前缀）也一起跳过。
            continue
        if line.lstrip().startswith(">"):
            # 引用块（警告 / 注记）不算项目介绍。
            flush_para()
            in_quote = True
            continue
        if re.fullmatch(r"\s*([-*_]\s*){3,}", line):
            flush_para()
            continue
        if line.lstrip().startswith("|"):
            flush_para()
            continue
        if re.match(r"^\s{0,3}\[[^\]]+\]:\s*\S+", line):
            flush_para()
            continue
        m = re.match(r"^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$", line)
        if m:
            flush_para()
            blocks.append(("h", _strip_inline(m.group(2))))
            continue
        m = re.match(r"^\s*(?:[-*+]|\d+[.)])\s+(.*)$", line)
        if m:
            flush_para()
            item = _strip_inline(m.group(1))
            if not _is_noise(item):
                blocks.append(("li", item))
            continue
        para.append(line.strip())
    flush_para()

    # 开头几段：取第一个标题（通常是项目名）下面的段落，直到下一个标题；
    # 那一节为空时再退到全文前几段。语言切换行 / 徽章已在上面的过滤里去掉。
    intro = []
    intro_len = 0
    seen_heading = False
    current_h = ""
    for kind, text in blocks:
        if kind == "h":
            if seen_heading:
                break
            seen_heading = True
            current_h = text
            continue
        if kind == "li":
            if intro:
                break
            continue
        if SKIP_HEADING.search(current_h) or FEATURE_HEADING.search(current_h):
            continue
        if len(text) < 20 or re.search(r"(?i)\benglish\b.*(中文|简体|繁體)|^(language|语言|語言)\s*[:：]", text):
            continue
        intro.append(text)
        intro_len += len(text)
        if intro_len >= 320 or len(intro) >= 3:
            break
    if not intro:
        current_h = ""
        for kind, text in blocks:
            if kind == "h":
                current_h = text
                continue
            if kind != "p" or SKIP_HEADING.search(current_h) or FEATURE_HEADING.search(current_h):
                continue
            if len(text) < 20 or re.search(r"(?i)\benglish\b.*(中文|简体|繁體)|^(language|语言|語言)\s*[:：]", text):
                continue
            intro.append(text)
            intro_len += len(text)
            if intro_len >= 320 or len(intro) >= 3:
                break
    description = _cut(" ".join(intro), 420)

    # 功能要点：只认 "Features/功能/特性/亮点" 这类标题后面的列表项；没有这样的标题就不硬凑。
    features = []
    in_features = False
    for kind, text in blocks:
        if kind == "h":
            in_features = bool(FEATURE_HEADING.search(text)) and not SKIP_HEADING.search(text)
            continue
        if kind == "li" and in_features:
            if text not in features:
                features.append(text)
            if len(features) >= 6:
                break

    parts = []
    if description:
        parts.append(description)
    if features:
        parts.append("\n".join("• " + _cut(f, 90) for f in features))
    out = "\n".join(parts).strip()
    if len(out) > README_MAX:
        out = out[: README_MAX - 1].rstrip() + "…"
    return out


def clean_readme_markdown(markdown: str, limit: int = README_MD_MAX) -> str:
    """README 原文 → 客户端能直接渲染的 Markdown：去徽章、图片、HTML，压掉多余空行，按上限截断。"""
    if not markdown:
        return ""
    md = markdown.replace("\r\n", "\n").replace("\r", "\n")
    md = re.sub(r"^---\n.*?\n---\n", "", md, flags=re.S)
    md = re.sub(r"<!--.*?-->", "\n", md, flags=re.S)
    md = re.sub(r"<picture[^>]*>.*?</picture>", "\n", md, flags=re.S | re.I)
    md = re.sub(r"<img[^>]*>", "", md, flags=re.I)
    md = re.sub(r"<br\s*/?>", "\n", md, flags=re.I)
    md = re.sub(
        r"</?(div|p|details|summary|center|table|tr|td|th|a|span|kbd|sub|sup|b|strong|i|em|code|pre)[^>]*>",
        "",
        md,
        flags=re.I,
    )
    lines = []
    for raw in md.split("\n"):
        line = raw.rstrip()
        low = line.lower()
        # 徽章 / 纯图片行：对介绍没有信息量，渲染出来也是一堆断图。
        if "shields.io" in low or "badgen.net" in low or "codecov.io" in low:
            continue
        if re.fullmatch(r"\s*(?:\[?!\[[^\]]*\]\([^)]*\)(?:\]\([^)]*\))?\s*)+", line):
            continue
        lines.append(line)
    md = "\n".join(lines)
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
    summary = parse_readme(readme)
    fields = {"readmeSummary": summary}
    fields["readmeMarkdown"] = clean_readme_markdown(readme)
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
                print(f"  ok  {aid:<20} {keys}  readme={len(fields.get('readmeSummary', ''))}字")
            else:
                errors[aid] = err or "no data"
                print(f"  --  {aid:<20} {errors[aid]}")

    changed = 0
    for app in apps:
        fields = results.get(app.get("id"))
        if not fields:
            continue
        # 本轮没解析出介绍（README 只有安装/构建说明之类）：把上一轮留下的介绍清掉，
        # 别让旧摘要继续挂在条目上。
        for readme_key in ("readmeSummary", "readmeMarkdown"):
            if fields.get(readme_key) == "":
                if app.pop(readme_key, None) is not None:
                    changed += 1
                fields.pop(readme_key, None)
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
