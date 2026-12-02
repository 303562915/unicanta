import sys
from PIL import Image
img = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
w, h = img.size
print("size", w, h)
px = img.load()
from collections import Counter
c = Counter(img.getdata())
print("top colors:")
for col, n in c.most_common(25):
    print("  #%02x%02x%02x" % col, n, round(n*100.0/(w*h), 2))

# coarse grid map
gw, gh = 36, 100
bw, bh = w//gw, h//gh
def cls(rgb):
    r, g, b = rgb
    mx, mn = max(rgb), min(rgb)
    if mx < 30: return '.'
    if mn > 240: return ' '
    if mx - mn < 18:
        avg = (r+g+b)//3
        if avg > 215: return 'W'
        if avg > 160: return 'w'
        if avg > 100: return 'g'
        if avg > 60: return 'd'
        return '.'
    if r > g and r > b: return 'R' if g >= b else 'M'
    if g > r and g > b: return 'G'
    return 'B'
print("grid %dx%d (each %dx%d px)" % (gw, gh, bw, bh))
for gy in range(gh):
    row = []
    for gx in range(gw):
        x = gx*bw + bw//2
        y = gy*bh + bh//2
        row.append(cls(px[x, y]))
    print("%3d %s" % (gy*bh, "".join(row)))
