from PIL import Image
from collections import Counter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()
W, H = im.size

def pal(label, x, y, w, h, thr=60, n=3):
    c = Counter()
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            p = px[xx, yy]
            if max(p) > thr:
                c[p] += 1
    tot = sum(c.values())
    out = ", ".join("#%02x%02x%02x x%d" % (k[0], k[1], k[2], v) for k, v in c.most_common(n))
    print("%-22s (%d,%d,%d,%d) ink=%d  %s" % (label, x, y, w, h, tot, out))

pal("eyebrow", 56, 244, 304, 29)
pal("title1", 56, 317, 466, 80)
pal("title2", 53, 421, 381, 93)
pal("weekline", 56, 520, 470, 34)
pal("panel_sort", 856, 296, 167, 28)
pal("panel_fetch", 790, 336, 233, 26)
pal("panel_insight", 895, 392, 125, 25)
pal("panel_8of10", 760, 433, 130, 52)
pal("panel_8label", 920, 450, 103, 25)
pal("panel_share", 858, 496, 164, 25)
pal("panel_prev", 891, 530, 123, 21)
pal("footer_brand", 56, 1974, 190, 30)
pal("footer_l1", 57, 2017, 719, 20, thr=45)
pal("footer_l2", 56, 2049, 588, 19, thr=45)
for i in range(10):
    y0 = 612 + 136 * i
    pal("row%d name" % (i+1), 150, y0+5, 460, 40)
    pal("row%d total" % (i+1), 200, y0+5, 420, 40)
    pal("row%d bignum" % (i+1), 880, y0-6, 150, 44, n=2)
    pal("row%d desc" % (i+1), 150, y0+50, 480, 30)
    pal("row%d stat" % (i+1), 760, y0+62, 270, 26)
print()
print("stripe probe: mean at x=1000..1040 per 8px")
prev = None
for y in range(200, 2100, 4):
    s = 0
    for x in range(1000, 1040):
        p = px[x, y]
        s += (p[0] + p[1] + p[2]) / 3
    m = round(s / 40, 1)
    if m != prev:
        print("  y=%4d mean=%.1f" % (y, m))
        prev = m
