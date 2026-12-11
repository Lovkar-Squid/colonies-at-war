"""Puts the four wagon renders side by side: docs/renders/wagon-sheet.png (python make_sheet.py [folder with wagon-level2..5.png] [prefix: wagon, wagon-a or wagon-c])."""
import os
import sys
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "..", "..", "docs", "renders")
PFX = sys.argv[2] if len(sys.argv) > 2 else "wagon"
box = (60, 100, 960, 730)
full = [Image.open(os.path.join(OUT, f"{PFX}-level{i}.png")).convert("RGB") for i in (2, 3, 4, 5)]
if PFX != "wagon":
    # the longer styles: the box that holds every wagon of the four pictures, a little room round it
    from PIL import ImageChops
    boxes = []
    for im in full:
        diff = ImageChops.difference(im, Image.new("RGB", im.size, im.getpixel((2, 2)))).convert("L").point(lambda v: 255 if v > 14 else 0)
        boxes.append(diff.getbbox())
    box = (max(0, min(b[0] for b in boxes) - 25), max(0, min(b[1] for b in boxes) - 25),
           min(full[0].width, max(b[2] for b in boxes) + 25), min(full[0].height, max(b[3] for b in boxes) + 25))
ims = [im.crop(box) for im in full]
w, h = ims[0].size
sc = 0.7
tw, th = int(w * sc), int(h * sc)
sheet = Image.new("RGB", (tw * 4, th + 60), (238, 238, 232))
try:
    font = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 30)
except Exception:
    font = ImageFont.load_default()
d = ImageDraw.Draw(sheet)
for k, im in enumerate(ims):
    sheet.paste(im.resize((tw, th), Image.LANCZOS), (k * tw, 0))
    d.text((k * tw + tw // 2, th + 8), f"L{k+2}", fill=(40, 35, 30), font=font, anchor="ma")
sheet.save(os.path.join(OUT, f"{PFX}-sheet.png"))
print(sheet.size)
