from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def art(x0, y0, x1, y1, step=2, thr=80):
    print("--- region x%d-%d y%d-%d step%d" % (x0, x1, y0, y1, step))
    for y in range(y0, y1, step):
        row = []
        for x in range(x0, x1, step):
            r, g, b = px[x, y]
            mx = max(r, g, b)
            if mx > 200:
                row.append("#")
            elif mx > 150:
                row.append("+")
            elif mx > thr:
                row.append("-")
            else:
                row.append(" ")
        print("%4d|%s" % (y, "".join(row)))

art(40, 596, 470, 664, 2)
