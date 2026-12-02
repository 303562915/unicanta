from PIL import Image
src = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
bands = {
    "top":    (0, 0, 1080, 620),
    "row1":   (0, 580, 1080, 760),
    "row2":   (0, 720, 1080, 900),
    "footer": (0, 1930, 1080, 2400),
}
for name, box in bands.items():
    c = src.crop(box)
    c = c.resize((c.width*3, c.height*3), Image.LANCZOS)
    c.save(r"G:\trae\respositories\unicanta\.tmp-band-%s.png" % name)
    print(name, box, c.size)
