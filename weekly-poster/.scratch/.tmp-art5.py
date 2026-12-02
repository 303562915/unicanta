from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("L")
px = im.load()
x0, x1, y0, y1 = 155, 215, 617, 645
print("     " + "".join(str((x//10) % 10) for x in range(x0, x1)))
print("     " + "".join(str(x % 10) for x in range(x0, x1)))
for y in range(y0, y1):
    row = []
    for x in range(x0, x1):
        v = px[x, y]
        row.append("#" if v > 190 else ("+" if v > 110 else ("." if v > 50 else " ")))
    print("%4d|%s" % (y, "".join(row)))
