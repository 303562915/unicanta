from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
px = im.load()

def art(x0, y0, x1, y1, step=1, label=""):
    print("--- %s x%d-%d y%d-%d step%d" % (label, x0, x1, y0, y1, step))
    for y in range(y0, y1, step):
        row = []
        for x in range(x0, x1, step):
            r, g, b = px[x, y]
            mx = max(r, g, b)
            if mx > 200: row.append("#")
            elif mx > 140: row.append("+")
            elif mx > 80: row.append("-")
            elif mx > 40: row.append(".")
            else: row.append(" ")
        print("%4d|%s" % (y, "".join(row)))

art(40, 600, 150, 730, 2, "badge1")
art(150, 605, 360, 660, 1, "name1")
art(860, 585, 1030, 650, 1, "bignum1")
