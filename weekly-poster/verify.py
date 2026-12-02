import json
from PIL import Image

els_json = json.load(open(r"G:\trae\respositories\unicanta\weekly-poster\elements.json", encoding="utf-8")) \
    if False else None

import importlib.util
spec = importlib.util.spec_from_file_location("build", r"G:\trae\respositories\unicanta\weekly-poster\build.py")
build = importlib.util.module_from_spec(spec)
import sys
sys.argv = ["build.py", "0"]
spec.loader.exec_module(build)

img = Image.open(r"G:\trae\respositories\unicanta\weekly-poster\poster.png").convert("RGB")
px = img.load()
els = build.elements()


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


bad = []
st = build.load_state(els)
for e in els:
    x, y, w, h = e["ink"]
    tr, tg, tb = hex2rgb(st[e["id"]].get("color", e["color"]))
    x0, x1 = max(0, x - 30), min(1079, x + w + 30)
    y0, y1 = max(0, y - 16), min(2399, y + h + 16)
    xs = []; ys = []
    for yy in range(y0, y1 + 1):
        for xx in range(x0, x1 + 1):
            r, g, b = px[xx, yy]
            if max(r, g, b) < 45:
                continue
            if abs(r - tr) < 12 and abs(g - tg) < 12 and abs(b - tb) < 12:
                xs.append(xx); ys.append(yy)
    if not xs:
        bad.append((e["id"], "NOINK"))
        continue
    bx = (min(xs), min(ys), max(xs) - min(xs) + 1, max(ys) - min(ys) + 1)
    dx = bx[0] - x; dy = bx[1] - y; dw = bx[2] - w; dh = bx[3] - h
    if abs(dx) > 2 or abs(dy) > 2 or abs(dw) > 6 or abs(dh) > 4:
        bad.append((e["id"], "dx=%+d dy=%+d dw=%+d dh=%+d  target=%s got=%s" % (dx, dy, dw, dh, (x, y, w, h), bx)))
print("mismatches: %d / %d" % (len(bad), len(els)))
for b in bad:
    print("  ", b[0], b[1])
