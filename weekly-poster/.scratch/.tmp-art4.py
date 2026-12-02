from PIL import Image
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("L")
px = im.load()
x0, x1, y0, y1 = 262, 380, 616, 648
print("     " + "".join(str((x//10) % 10) for x in range(x0, x1)))
print("     " + "".join(str(x % 10) for x in range(x0, x1)))
for y in range(y0, y1):
    row = []
    for x in range(x0, x1):
        v = px[x, y]
        row.append("#" if v > 190 else ("+" if v > 110 else ("." if v > 50 else " ")))
    print("%4d|%s" % (y, "".join(row)))
print()
# ink column profile over the whole name band to find glyph segments
xs = []
for x in range(140, 460):
    ink = 0
    for y in range(616, 648):
        if px[x, y] > 60:
            ink += 1
    xs.append((x, ink))
print("ink columns (x:count), gaps as 0:")
print(" ".join("%d:%d" % (x, c) for x, c in xs if c))
