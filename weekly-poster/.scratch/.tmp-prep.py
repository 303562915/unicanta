from PIL import Image, ImageOps, ImageFilter
im = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("L")

def prep(box, out, scale=8, thr=None):
    c = im.crop(box)
    c = c.resize((c.width*scale, c.height*scale), Image.LANCZOS)
    c = ImageOps.autocontrast(c)
    if thr is not None:
        c = c.point(lambda v: 255 if v > thr else 0)
    else:
        c = ImageOps.invert(c)
    c.save(out)
    print(out, c.size)

prep((150, 608, 360, 652), r"G:\trae\respositories\unicanta\.tmp-name1a.png", 8)
prep((150, 608, 360, 652), r"G:\trae\respositories\unicanta\.tmp-name1b.png", 8, thr=70)
prep((40, 596, 150, 700), r"G:\trae\respositories\unicanta\.tmp-badge1.png", 8, thr=70)
prep((860, 600, 1040, 660), r"G:\trae\respositories\unicanta\.tmp-big1.png", 8, thr=70)
