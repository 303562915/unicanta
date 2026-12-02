from PIL import Image
orig = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
mine = Image.open(r"G:\trae\respositories\unicanta\weekly-poster\poster.png").convert("RGB")
po, pm = orig.load(), mine.load()

def cnt(p, box, thr=60):
    x, y, w, h = box
    n = 0
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            if max(p[xx, yy]) > thr:
                n += 1
    return n

def peak(p, box):
    x, y, w, h = box
    best = (0, 0, 0); bv = -1
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            c = p[xx, yy]
            if sum(c) > bv:
                bv = sum(c); best = c
    return "#%02x%02x%02x" % best

checks = {
    "eyebrow": (56, 244, 304, 29),
    "t1": (56, 317, 466, 80),
    "t2": (53, 421, 381, 93),
    "week": (56, 520, 472, 34),
    "r2name": (157, 757, 231, 29),
    "r2big": (896, 746, 127, 34),
    "r2desc": (156, 801, 421, 25),
    "r2stat": (778, 814, 244, 20),
    "r2chip": (714, 764, 87, 23),
    "r2total": (405, 757, 105, 20),
    "f1": (57, 2017, 719, 20),
    "f2": (56, 2049, 588, 19),
    "brand": (56, 1974, 182, 30),
}
for k, box in checks.items():
    print("%-8s ink orig=%5d mine=%5d   peak orig=%s mine=%s"
          % (k, cnt(po, box), cnt(pm, box), peak(po, box), peak(pm, box)))
