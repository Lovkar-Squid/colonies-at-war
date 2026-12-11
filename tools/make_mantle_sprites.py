"""Draw the three Mantle particle types as pixel art (house palette only), the sprites of the Mantle wagon's particles
(Colonies at War 0.4.1, from wagon-design/mantle-final/particles):
mantle_mote_0..3 8x8 twinkle, mantle_glyph_0..5 8x8 code marks, mantle_signal_0..5 16x16 ring growing + fading.

    python tools/make_mantle_sprites.py   -> resources/assets/colonies_at_war/textures/particle/*.png (needs Pillow)

The particle definitions (particles/mantle_*.json) are written by make_wagons.py, which also checks that these files are there."""
import math, os, random
from PIL import Image
H = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resources", "assets", "colonies_at_war", "textures", "particle")
os.makedirs(H, exist_ok=True)
M1, M2, M3 = (0x3F, 0xD1, 0xA8), (0x7E, 0xE2, 0xBA), (0xB8, 0xFF, 0xD9)

def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), c + (a,))

# motes: soft dot; frames twinkle (core bright / cross / dim / cross)
spec = [
    [(3, 3, M2, 255), (4, 3, M1, 150), (3, 4, M1, 150), (4, 4, M2, 255), (2, 3, M1, 60), (5, 4, M1, 60), (3, 2, M1, 60), (4, 5, M1, 60)],
    [(3, 3, M3, 255), (4, 4, M3, 255), (4, 3, M2, 220), (3, 4, M2, 220), (2, 3, M1, 150), (5, 4, M1, 150), (3, 2, M1, 150), (4, 5, M1, 150), (2, 4, M1, 70), (5, 3, M1, 70), (3, 5, M1, 70), (4, 2, M1, 70)],
    [(3, 3, M1, 170), (4, 4, M1, 170), (4, 3, M1, 90), (3, 4, M1, 90)],
    [(3, 3, M2, 255), (4, 4, M2, 255), (4, 3, M1, 190), (3, 4, M1, 190), (2, 3, M1, 90), (5, 4, M1, 90)],
]
for i, px in enumerate(spec):
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for x, y, c, a in px:
        put(im, x, y, c, a)
    im.save(os.path.join(H, f"mantle_mote_{i}.png"))

# glyphs: code marks like the screen texture (short dashes, dots, brackets, no letters)
rnd = random.Random(11)
marks = [
    [(1, 1), (2, 1), (3, 1), (5, 1), (1, 3), (3, 3), (4, 3), (5, 3), (1, 5), (2, 5), (4, 5), (5, 5)],
    [(2, 1), (3, 1), (2, 2), (2, 4), (2, 5), (3, 5), (5, 2), (5, 3), (5, 4)],
    [(1, 2), (1, 3), (1, 4), (2, 2), (4, 2), (5, 2), (5, 3), (5, 4), (3, 5)],
    [(1, 1), (2, 2), (3, 3), (2, 4), (1, 5), (5, 1), (5, 3), (5, 5), (4, 3)],
    [(1, 2), (2, 2), (3, 2), (4, 2), (3, 3), (3, 4), (1, 5), (5, 5), (4, 5)],
    [(2, 1), (4, 1), (1, 3), (2, 3), (4, 3), (5, 3), (2, 5), (3, 5), (4, 5)],
]
for i, px in enumerate(marks):
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for j, (x, y) in enumerate(px):
        put(im, x, y, M2 if (x + y + i) % 3 == 0 else M1, 255 if (x + y) % 2 else 215)
    im.save(os.path.join(H, f"mantle_glyph_{i}.png"))

# signal: one-pixel ring, radius 2.5 -> 7, alpha fading, brightest pixels on the top arc
for i in range(6):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    r = 2.6 + i * 0.95
    fade = [255, 255, 215, 160, 105, 55][i]
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if abs(d - r) < 0.55:
                top = (7.5 - y) / max(d, 0.1)
                c = M3 if top > 0.75 else (M2 if top > 0.0 else M1)
                put(im, x, y, c, int(fade * (0.55 + 0.45 * max(top, 0))))
    im.save(os.path.join(H, f"mantle_signal_{i}.png"))
print("sprites written")
