from PIL import Image
from collections import Counter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

xs = [24, 140, 300, 460, 620, 780, 940, 1044]
ys = [210, 260, 320, 380, 450, 520, 590, 660, 760, 880, 1000, 1120, 1240, 1360, 1480, 1600, 1720, 1840, 1940, 2000, 2060]
print("bg matrix (median of 16x16 patch):")
print("       " + "".join("%-9d" % x for x in xs))
for y in ys:
    row = []
    for x in xs:
        c = Counter()
        for yy in range(max(0, y - 8), min(im.height, y + 8)):
            for xx in range(max(0, x - 8), min(im.width, x + 8)):
                c[px[xx, yy]] += 1
        k = c.most_common(1)[0][0]
        row.append("%02x%02x%02x" % k)
    print("%5d  " % y + "".join("%-9s" % v for v in row))
