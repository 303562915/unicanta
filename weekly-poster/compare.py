from PIL import Image, ImageChops
import os

HERE = r"G:\trae\respositories\unicanta\weekly-poster"
orig = Image.open(r"G:\trae\respositories\unicanta\.tmp-attach.jpg").convert("RGB")
mine = Image.open(os.path.join(HERE, "github-ai-weekly-rank47-1080x2400.png")).convert("RGB")

# ink coverage per band
po, pm = orig.load(), mine.load()
print("band coverage (orig / mine), non-bg pixel counts in the poster area")
for y in range(200, 2088, 136):
    co = cm = 0
    for yy in range(y, min(y + 136, 2088)):
        for xx in range(0, 1080, 2):
            a = po[xx, yy]
            b = pm[xx, yy]
            if max(a) > 96:
                co += 1
            if max(b) > 96:
                cm += 1
    print("  y=%4d  %5d / %5d   ratio=%.2f" % (y, co, cm, cm / max(1, co)))

# side by side
w = 540
sbs = Image.new("RGB", (w * 2 + 24, 1200), (10, 10, 10))
sbs.paste(orig.resize((w, 1200), Image.LANCZOS), (0, 0))
sbs.paste(mine.resize((w, 1200), Image.LANCZOS), (w + 24, 0))
sbs.save(os.path.join(HERE, "compare-original-vs-rebuild.png"))

# difference map
diff = ImageChops.difference(orig, mine).convert("L").point(lambda v: min(255, v * 3))
diff.save(os.path.join(HERE, "compare-diff-map.png"))

# poster only (drop the black bands + status bar)
mine.crop((0, 200, 1080, 2086)).save(os.path.join(HERE, "github-ai-weekly-rank47-poster-1080x1886.png"))
print("wrote compare-side-by-side.png / compare-diff.png / poster-only-1080x1886.png")
