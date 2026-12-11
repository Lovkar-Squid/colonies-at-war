"""The Caravan Post's Guards tab icon: a knight's great helm with a red plume, 20 x 20, in the flat style and
the palette of the mod's other tab icons (convoy, loft, wartable: a grey outline, steel, gold, the War Room red).

  python tools/gen_guards_icon.py     writes resources/assets/colonies_at_war/textures/gui/guards.png
"""
import pathlib

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "resources/assets/colonies_at_war/textures/gui/guards.png"

COLOURS = {
    "O": (80, 80, 80, 255),      # outline, as every tab icon
    "S": (150, 150, 150, 255),   # steel
    "L": (200, 200, 200, 255),   # the light down the helm's ridge
    "D": (50, 50, 50, 255),      # the eye slit and the breathing holes
    "G": (210, 170, 60, 255),    # the gold band, the convoy's gold
    "R": (150, 40, 40, 255),     # the plume, the War Room's red
}

HELM = [
    ".........OOO........",
    "........ORRRO.......",
    ".......ORRRRRO......",
    "........ORRRO.......",
    ".....OOOOOOOOOO.....",
    "....OSSSSLLSSSSO....",
    "...OSSSSSLLSSSSSO...",
    "...OSSSSSLLSSSSSO...",
    "...OGGGGGGGGGGGGO...",
    "...OSSSSSLLSSSSSO...",
    "...ODDDDDLLDDDDDO...",
    "...OSSSSSLLSSSSSO...",
    "...OSSSSSLLSDSDSO...",
    "...OSSSSSLLSDSDSO...",
    "...OSSSSSLLSSSSSO...",
    "...OSSSSSLLSSSSSO...",
    "....OSSSSLLSSSSO....",
    ".....OGGGGGGGGO.....",
    "......OOOOOOOO......",
    "....................",
]


def main():
    assert len(HELM) == 20 and all(len(row) == 20 for row in HELM), "the helm is 20 x 20"
    img = Image.new("RGBA", (20, 20), (0, 0, 0, 0))
    for y, row in enumerate(HELM):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), COLOURS[c])
    img.save(OUT)
    print(f"wrote {OUT}")


if __name__ == "__main__":
    main()
