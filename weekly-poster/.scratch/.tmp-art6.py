from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def art(x0, y0, x1, y1, sx, sy):
    print("--- x%d-%d y%d-%d step %dx%d" % (x0, x1, y0, y1, sx, sy))
    for y in range(y0, y1, sy):
        row = []
        for x in range(x0, x1, sx):
            r, g, b = px[x, y]
            v = (r + g + b) / 3
            row.append("#" if v > 160 else ("+" if v > 90 else ("." if v > 25 else " ")))
        print("%4d|%s" % (y, "".join(row)))

art(0, 0, 1080, 120, 6, 3)
art(0, 600, 1080, 700, 6, 3)
art(0, 2040, 1080, 2200, 6, 3)
