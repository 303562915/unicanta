from PIL import Image
from collections import Counter

orig = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
mine = Image.open(r"G:\trae\respositories\unicanta\weekly-poster\poster.png").convert("RGB")
po, pm = orig.load(), mine.load()

xs = [24, 140, 300, 460, 620, 780, 940, 1044]
ys = [210, 260, 320, 380, 450, 520, 590, 660, 760, 880, 1000, 1120, 1240, 1360, 1480, 1600, 1720, 1840, 1940, 2000, 2060]


def med(p, x, y):
    c = Counter()
    for yy in range(y - 8, y + 8):
        for xx in range(x - 8, x + 8):
            c[p[xx, yy]] += 1
    return c.most_common(1)[0][0]


print("bg deltas (mine - original), only cells that look like background:")
tot = 0
n = 0
for y in ys:
    row = []
    for x in xs:
        a = med(po, x, y)
        b = med(pm, x, y)
        if max(a) > 90 or max(b) > 90:
            row.append("  text  ")
            continue
        d = (b[0] - a[0] + b[1] - a[1] + b[2] - a[2]) / 3
        tot += abs(d)
        n += 1
        row.append("%+6.1f  " % d)
    print("%5d " % y + "".join(row))
print("mean abs bg delta: %.2f over %d cells" % (tot / max(1, n), n))
