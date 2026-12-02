from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def art(x0, y0, x1, y1, sx, sy):
    print("--- x%d-%d y%d-%d" % (x0, x1, y0, y1))
    for y in range(y0, y1, sy):
        row = []
        for x in range(x0, x1, sx):
            r, g, b = px[x, y]
            v = (r + g + b) / 3
            row.append("#" if v > 170 else ("+" if v > 100 else ("." if v > 40 else " ")))
        print("%4d|%s" % (y, "".join(row)))

art(180, 24, 900, 72, 3, 2)
art(880, 24, 1070, 72, 2, 2)
art(30, 20, 130, 72, 2, 2)
