"""Puts the four wagon renders side by side: docs/renders/wagon-sheet.png (python make_sheet.py [folder with wagon-level2..5.png])."""
import os
import sys
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "..", "..", "docs", "renders")
box = (60, 100, 960, 730)
ims = [Image.open(os.path.join(OUT, f"wagon-level{i}.png")).convert("RGB").crop(box) for i in (2, 3, 4, 5)]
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
sheet.save(os.path.join(OUT, "wagon-sheet.png"))
print(sheet.size)
