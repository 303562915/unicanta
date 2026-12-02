from PIL import Image
from collections import Counter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()
W, H = im.size

def rowcolors(y, x0=0, x1=W, thr=45):
    c = Counter()
    for x in range(x0, x1):
        p = px[x, y]
        if max(p) > thr:
            c[p] += 1
    return c

print("== background probe (single pixels)")
for (x, y) in [(20,20),(540,20),(1060,20),(20,300),(540,300),(1060,300),(540,600),(20,900),(540,900),(1060,900),(20,1600),(540,1600),(1060,1600),(540,2000),(540,2100),(540,2300),(20,2390),(1060,2390)]:
    print("  (%4d,%4d) #%02x%02x%02x" % (x, y, *px[x, y]))

print("== saturated accent colors per element")
def top_sat(x0, y0, x1, y1, label, minsat=40, n=4):
    c = Counter()
    for y in range(y0, y1):
        for x in range(x0, x1):
            r, g, b = px[x, y]
            if max(r,g,b) - min(r,g,b) > minsat and max(r,g,b) > 90:
                c[(r,g,b)] += 1
    print("  %s:" % label, ", ".join("#%02x%02x%02x(%d)" % (k[0],k[1],k[2],v) for k, v in c.most_common(n)))

top_sat(50, 300, 530, 530, "title area")
top_sat(50, 420, 480, 520, "title line2 (kaiyuan zhoubang)")
top_sat(50, 310, 520, 400, "title line1 (GitHub AI)")
for i in range(10):
    y0 = 612 + 136*i
    top_sat(56, y0+8, 140, y0+70, "row%d index" % (i+1))
    top_sat(700, y0+10, 830, y0+40, "row%d chip" % (i+1))
    top_sat(880, y0-6, 1030, y0+36, "row%d bignum" % (i+1))
top_sat(40, 280, 1060, 570, "header right panel")

print("== divider / band probe: mean brightness per y (sampled x=560..600)")
for y in range(560, 2000, 2):
    s = 0
    for x in range(560, 600):
        p = px[x, y]
        s += (p[0]+p[1]+p[2])/3
    m = s/40
    if m > 26:
        print("  y=%4d mean=%.1f" % (y, m))
