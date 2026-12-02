from PIL import Image
from collections import Counter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def pal(x0, y0, x1, y1, label, minb=70, top=6):
    c = Counter()
    for y in range(y0, y1):
        for x in range(x0, x1):
            p = px[x, y]
            if max(p) >= minb:
                c[p] += 1
    print("== %s (%d,%d)-(%d,%d)" % (label, x0, y0, x1, y1))
    for col, n in c.most_common(top):
        print("   #%02x%02x%02x  %5d" % (col[0], col[1], col[2], n))
    if not c:
        print("   (all dark)")

pal(150, 610, 400, 665, "row1 name")
pal(40, 600, 140, 700, "row1 index badge")
pal(860, 590, 1040, 660, "row1 big number")
pal(700, 615, 830, 660, "row1 chip")
pal(150, 660, 620, 700, "row1 desc")
pal(820, 665, 1030, 700, "row1 stat line")
pal(56, 300, 520, 520, "title")
pal(56, 235, 370, 280, "eyebrow")
pal(56, 510, 540, 560, "weekline")
pal(740, 280, 1030, 560, "right panel")
pal(56, 1965, 250, 2010, "footer brand")
pal(56, 2010, 790, 2075, "footer text")
pal(150, 750, 400, 790, "row2 name superpowers")
pal(890, 735, 1030, 790, "row2 big num")
pal(660, 750, 810, 790, "row2 chip")
