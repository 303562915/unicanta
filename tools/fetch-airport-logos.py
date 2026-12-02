"""把源站列表页上的机场 logo 抓下来，缩成 64px 覆盖 `airport_icons/<slug>.png`。

为什么缩到 64：原图是 400×400、单张 140 KB 左右，直接打进 APK 会是 8 MB 级别；
列表里那个格子只有 36 dp（≈ 108 px @3x），64 px 足够，44 张合起来不到 400 KB。

依赖一个已保存的列表页 markdown（`r.jina.ai` 抓的，见 sync-airport-catalog.mjs 的说明）：

    curl -s -x $env:HTTPS_PROXY "https://r.jina.ai/https://huarun.win/jichang" -o <list.md>
    python tools/fetch-airport-logos.py <list.md>

没在列表页里出现的机场保留原来生成的图标。
"""

from __future__ import annotations

import io
import json
import os
import re
import sys
import urllib.request
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
CATALOG = ROOT / "composeApp/src/commonMain/composeResources/files/airports_catalog.json"
OUT_DIR = ROOT / "composeApp/src/commonMain/composeResources/files/airport_icons"

CARD = re.compile(
    r"\[!\[[^\]]*\]\((https://huarun\.win/jichang-icons/[a-f0-9]+\.png)\)[^\]]*\]"
    r"\(https://huarun\.win/jichang/([\w.-]+)\)"
)
SIZE = 64
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"


def fetch(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "image/*,*/*"})
    with urllib.request.urlopen(req, timeout=40) as resp:
        return resp.read()


def main() -> None:
    if len(sys.argv) < 2:
        print("usage: fetch-airport-logos.py <list.md>")
        raise SystemExit(2)
    text = Path(sys.argv[1]).read_text("utf-8", errors="ignore")
    pairs = {slug: url for url, slug in CARD.findall(text)}
    print(f"list page: {len(pairs)} logos")

    catalog = json.loads(CATALOG.read_text("utf-8"))
    wanted = [e for e in (catalog.get("entries") or []) if e.get("slug")]
    done = skipped = failed = 0
    for entry in wanted:
        slug = entry["slug"]
        url = pairs.get(slug)
        if not url:
            skipped += 1
            continue
        try:
            raw = fetch(url)
            img = Image.open(io.BytesIO(raw)).convert("RGBA")
            # 方图：居中裁成正方形再缩，避免长图被压扁。
            side = min(img.size)
            left = (img.width - side) // 2
            top = (img.height - side) // 2
            img = img.crop((left, top, left + side, top + side)).resize((SIZE, SIZE), Image.LANCZOS)
            OUT_DIR.mkdir(parents=True, exist_ok=True)
            img.save(OUT_DIR / f"{slug}.png", "PNG", optimize=True)
            done += 1
        except Exception as exc:  # noqa: BLE001 - 单家失败不该中断整批
            failed += 1
            print(f"  ! {slug}: {exc}")
        if done % 10 == 0:
            print(f"  {done} done")
    print(f"logos: {done} replaced, {skipped} not on the list page, {failed} failed")


if __name__ == "__main__":
    main()
