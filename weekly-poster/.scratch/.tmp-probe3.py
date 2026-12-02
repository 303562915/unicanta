from PIL import Image
from collections import Counter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def box(label, x, y, w, h, thr=50):
    c = Counter()
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            p = px[xx, yy]
            if max(p) > thr:
                c[p] += 1
    print("%-14s ink=%4d  %s" % (label, sum(c.values()),
          ", ".join("#%02x%02x%02x x%d" % (k[0], k[1], k[2], v) for k, v in c.most_common(4))))

for i in range(10):
    y0 = 612 + 136 * i
    box("idx%d" % (i + 1), 56, y0, 84, 72)

print()
print("badge geometry scan (row1): columns with ink at y=650, rows with ink at x=100")
for y in (608, 610, 612, 616, 620, 645, 655, 660, 665, 670, 675, 678, 680, 682, 686):
    xs = [x for x in range(40, 160) if max(px[x, y]) > 60]
    print("  y=%3d x-extent=%s" % (y, (min(xs), max(xs)) if xs else None))
for x in (54, 56, 60, 68, 76, 100, 120, 130, 134, 136, 140):
    ys = [y for y in range(600, 700) if max(px[x, y]) > 60]
    print("  x=%3d y-extent=%s" % (x, (min(ys), max(ys)) if ys else None))

print()
print("zebra extent: sample bg at various x for row2 (y=760) and row1 (y=650)")
for label, y in (("row1", 650), ("row2", 760), ("row2b", 840), ("row3", 900), ("row4", 1040)):
    vals = []
    for x in (20, 30, 40, 45, 50, 60, 300, 600, 900, 1030, 1035, 1040, 1045, 1050, 1060):
        p = px[x, y]
        vals.append("%d:#%02x%02x%02x" % (x, p[0], p[1], p[2]))
    print("  %s y=%d  %s" % (label, y, " ".join(vals)))
