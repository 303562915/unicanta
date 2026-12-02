import os
from PIL import Image, ImageDraw, ImageFont

im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("L")
px = im.load()

# name region
X0, X1, Y0, Y1 = 150, 220, 616, 648
mask = [[1 if px[x, y] > 70 else 0 for x in range(X0, X1)] for y in range(Y0, Y1)]
# column ink
cols = [sum(mask[r][c] for r in range(len(mask))) for c in range(X1 - X0)]
segs = []
run = None
for i, c in enumerate(cols):
    if c > 0:
        if run is None: run = i
    else:
        if run is not None: segs.append((run, i - 1)); run = None
if run is not None: segs.append((run, len(cols) - 1))
print("col segments:", [(a + X0, b + X0, b - a + 1) for a, b in segs])

def bbox_of(seg):
    a, b = seg
    rows = [r for r in range(len(mask)) if any(mask[r][c] for c in range(a, b + 1))]
    return a, b, rows[0], rows[-1]

fonts = {}
for name in ["msyh.ttc", "msyhbd.ttc", "arial.ttf", "arialbd.ttf", "segoeui.ttf",
             "seguisb.ttf", "tahoma.ttf", "tahomabd.ttf", "verdana.ttf", "consola.ttf",
             "calibri.ttf", "calibrib.ttf", "Bahnschrift.ttf", "Deng.ttf", "Dengb.ttf"]:
    p = os.path.join(r"C:\Windows\Fonts", name)
    if os.path.exists(p):
        fonts[name] = p
print("fonts:", len(fonts))

def glyph_mask(seg):
    a, b, t, bt = bbox_of(seg)
    return [[mask[r][c] for c in range(a, b + 1)] for r in range(t, bt + 1)]

def render(ch, path, size):
    f = ImageFont.truetype(path, size)
    img = Image.new("L", (size * 3, size * 3), 0)
    d = ImageDraw.Draw(img)
    d.text((size, size), ch, fill=255, font=f)
    return img

def to_bin(img):
    bb = img.point(lambda v: 255 if v > 60 else 0).getbbox()
    if not bb: return None
    c = img.point(lambda v: 255 if v > 60 else 0).crop(bb)
    return c

def iou(m1, m2):
    h = max(len(m1), len(m2)); w = max(len(m1[0]), len(m2[0]))
    A = Image.new("L", (w, h), 0); B = Image.new("L", (w, h), 0)
    A.paste(Image.frombytes("L", (len(m1[0]), len(m1)), bytes(sum(m1, []))), (0, 0))
    B.paste(Image.frombytes("L", (len(m2[0]), len(m2)), bytes(sum(m2, []))), (0, 0))
    inter = 0; union = 0
    pa, pb = A.load(), B.load()
    for y in range(h):
        for x in range(w):
            a = 1 if pa[x, y] else 0; b = 1 if pb[x, y] else 0
            if a and b: inter += 1
            if a or b: union += 1
    return inter / union if union else 0

chars = "abcdefghijklmnopqrstuvwxyz0123456789"
results = []
for idx, seg in enumerate(segs):
    gm = glyph_mask(seg)
    gh, gw = len(gm), len(gm[0])
    best = []
    for fname, fpath in fonts.items():
        for size in range(16, 34, 2):
            for ch in chars:
                img = to_bin(render(ch, fpath, size))
                if img is None: continue
                r = img.resize((gw, gh), Image.LANCZOS).point(lambda v: 255 if v > 100 else 0)
                rm = [[1 if r.getpixel((x, y)) else 0 for x in range(gw)] for y in range(gh)]
                s = iou(gm, rm)
                best.append((s, ch, fname, size))
    best.sort(reverse=True)
    print("glyph %d  (%d x %d):" % (idx, gw, gh))
    for s, ch, fname, size in best[:6]:
        print("    %.3f  %r  %s %d" % (s, ch, fname, size))
