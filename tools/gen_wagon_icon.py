"""The Caravan Post's Wagon tab icon: a small covered wagon, 20 x 20, in the flat style and the palette of the
mod's other tab icons (a grey outline, wood, gold, the War Room red).

  python tools/gen_wagon_icon.py     writes resources/assets/colonies_at_war/textures/gui/wagon.png
"""
import pathlib

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "resources/assets/colonies_at_war/textures/gui/wagon.png"

COLOURS = {
    "O": (80, 80, 80, 255),      # outline, as every tab icon
    "W": (150, 100, 55, 255),    # wood
    "L": (190, 140, 80, 255),    # light wood
    "C": (225, 215, 190, 255),   # the canvas cover
    "G": (210, 170, 60, 255),    # gold, the wheels' rims
    "R": (150, 40, 40, 255),     # the War Room red, the cover's stripe
    "D": (50, 50, 50, 255),      # the hubs
}

WAGON = [
    "....................",
    "....OOOOOOOOOO......",
    "...OCCCCRRCCCCO.....",
    "..OCCCCCRRCCCCCO....",
    "..OCCCCCRRCCCCCO....",
    "..OCCCCCRRCCCCCO....",
    "..OCCCCCRRCCCCCO....",
    "..OWWWWWWWWWWWWO....",
    "..OLLLLLLLLLLLLOOO..",
    "..OWWWWWWWWWWWWO.OO.",
    "...OOOOOOOOOOOOO..OO",
    "...OGGGO...OGGGO....",
    "..OGOOOGO.OGOOOGO...",
    "..OGODOGO.OGODOGO...",
    "..OGOOOGO.OGOOOGO...",
    "...OGGGO...OGGGO....",
    "....OOO.....OOO.....",
    "....................",
    "....................",
    "....................",
]


def main():
    assert len(WAGON) == 20 and all(len(row) == 20 for row in WAGON), "the wagon is 20 x 20"
    img = Image.new("RGBA", (20, 20), (0, 0, 0, 0))
    for y, row in enumerate(WAGON):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), COLOURS[c])
    img.save(OUT)
    print(f"wrote {OUT}")


if __name__ == "__main__":
    main()
