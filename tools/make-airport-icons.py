"""给机场生成 128px 的方图标：深色渐变底 + 名字首字（白色粗体）。

为什么要生成而不是抓 favicon：程表里的机场没有官网域名（抓取时刻意剥掉了第三方域名，
UI 也不该出现），所以没法抓 favicon。这里用"名字首字 + 按名字取色的渐变"做一枚稳定的
本地图标：离线可用、每家不同、比纯色文字块更像图标。

用法：
    python tools/make-airport-icons.py          # 读随包目录，写 composeResources/files/airport_icons/

脚本可重复跑（幂等）：同一家名字生成同一张图。
"""

from __future__ import annotations

import colorsys
import hashlib
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
CATALOG = ROOT / "composeApp/src/commonMain/composeResources/files/airports_catalog.json"
OUT_DIR = ROOT / "composeApp/src/commonMain/composeResources/files/airport_icons"
FONT_CANDIDATES = [
    "C:/Windows/Fonts/msyhbd.ttc",
    "C:/Windows/Fonts/msyh.ttc",
    "C:/Windows/Fonts/simhei.ttf",
]

SIZE = 128
CORNER = 30


def hue_of(name: str) -> float:
    digest = hashlib.sha1(name.encode("utf-8")).digest()
    return digest[0] / 255.0


def colors_for(name: str) -> tuple[tuple[int, int, int], tuple[int, int, int]]:
    h = hue_of(name)
    top = colorsys.hsv_to_rgb(h, 0.62, 0.92)
    bottom = colorsys.hsv_to_rgb((h + 0.06) % 1.0, 0.72, 0.55)
    to255 = lambda c: tuple(int(round(x * 255)) for x in c)  # noqa: E731
    return to255(top), to255(bottom)


def gradient(size: int, top, bottom) -> Image.Image:
    img = Image.new("RGB", (size, size))
    px = img.load()
    for y in range(size):
        t = y / max(1, size - 1)
        row = tuple(int(round(top[i] + (bottom[i] - top[i]) * t)) for i in range(3))
        for x in range(size):
            px[x, y] = row
    return img


def load_font(size: int) -> ImageFont.FreeTypeFont:
    for path in FONT_CANDIDATES:
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def make_icon(name: str, slug: str) -> Path:
    top, bottom = colors_for(name)
    img = gradient(SIZE, top, bottom).convert("RGBA")

    # 圆角遮罩
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, SIZE - 1, SIZE - 1], radius=CORNER, fill=255)
    img.putalpha(mask)

    mark = (name.strip() or "?").lstrip("#").strip()[:2]
    font_size = 60 if len(mark) <= 1 else 46
    font = load_font(font_size)

    draw = ImageDraw.Draw(img)
    bbox = draw.textbbox((0, 0), mark, font=font)
    w, h = bbox[2] - bbox[0], bbox[3] - bbox[1]
    draw.text(
        ((SIZE - w) / 2 - bbox[0], (SIZE - h) / 2 - bbox[1] - 2),
        mark,
        font=font,
        fill=(255, 255, 255, 245),
    )
    # 底部一条浅色高光，缩到 30px 也认得出方向
    draw.rounded_rectangle([18, SIZE - 16, SIZE - 18, SIZE - 12], radius=2, fill=(255, 255, 255, 60))

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    path = OUT_DIR / f"{slug}.png"
    img.save(path, "PNG", optimize=True)
    return path


def main() -> None:
    catalog = json.loads(CATALOG.read_text("utf-8"))
    entries = catalog.get("entries") or []
    made = 0
    for entry in entries:
        slug = entry.get("slug") or ""
        name = entry.get("name") or ""
        if not slug:
            continue
        make_icon(name, slug)
        entry["icon"] = f"files/airport_icons/{slug}.png"
        made += 1
    CATALOG.write_text(json.dumps(catalog, ensure_ascii=False, indent=1) + "\n", "utf-8")
    print(f"icons: {made} -> {OUT_DIR}")


if __name__ == "__main__":
    main()
