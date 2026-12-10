#!/usr/bin/env python
"""Writes the four messenger-bird item models: pigeon, pigeon_down, eagle, eagle_down.

Every model is cubes on flat vanilla block textures (concrete: one colour each), so there is no
new texture file and nothing to draw. The bird faces north (-z) in model space, which is the way
the item display's own 180 degree turn makes it face the way the entity faces. The plain model is
the wings-up pose and the *_down model is the wings-down pose; the flight swaps between them by
custom model data, and the perch uses the down pose (wings hanging in, near enough folded).

    python tools/make_birds.py            # rewrites resources/assets/colonies_at_war/models/item/{pigeon,eagle}*.json

Run it again after changing a number below; the render driver (render/render_birds.py) shows both
poses of both birds side by side.
"""
import json
import math
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resources", "assets",
                   "colonies_at_war", "models", "item")

TEX = {
    "light": "minecraft:block/light_gray_concrete",
    "mid": "minecraft:block/gray_concrete",
    "dark": "minecraft:block/black_concrete",
    "white": "minecraft:block/white_concrete",
    "cyan": "minecraft:block/cyan_terracotta",
    "purple": "minecraft:block/purple_terracotta",
    "orange": "minecraft:block/orange_concrete",
    "coral": "minecraft:block/pink_terracotta",
    "brown": "minecraft:block/brown_concrete",
    "soil": "minecraft:block/brown_terracotta",
    "sand": "minecraft:block/orange_terracotta",
    "yellow": "minecraft:block/yellow_concrete",
    "gold": "minecraft:block/orange_concrete",
}

FACES = ("north", "east", "south", "west", "up", "down")


def face_uv(a, b, face):
    """
    The game's own UV for this face of a cube from a to b, moved inside the 16 x 16 sprite. Left to
    itself the game takes a face's UV from the cube's place in the block, so a wing tip out at x = 26
    would read the texture next to concrete in the block atlas: some other block's pixels on the bird.
    A rectangle that already lies inside the sprite is kept as it is; one outside is moved in whole
    sprites (the same pixels, as the texture repeats), and one bigger than the sprite is cut to it.
    """
    x0, y0, z0 = a
    x1, y1, z1 = b
    raw = {"down": [x0, 16 - z1, x1, 16 - z0], "up": [x0, z0, x1, z1],
           "north": [16 - x1, 16 - y1, 16 - x0, 16 - y0], "south": [x0, 16 - y1, x1, 16 - y0],
           "west": [z0, 16 - y1, z1, 16 - y0], "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0]}[face]

    def fit(lo, hi):
        size = min(hi - lo, 16.0)
        if lo >= 0 and lo + size <= 16:
            return lo, lo + size
        lo = lo % 16.0
        if lo + size > 16:
            lo = 16.0 - size
        return lo, lo + size

    u0, u1 = fit(raw[0], raw[2])
    v0, v1 = fit(raw[1], raw[3])
    return [round(u0, 3), round(v0, 3), round(u1, 3), round(v1, 3)]


def box(a, b, tex, rot=None):
    """One cube, every face the same flat texture. rot = (axis, angle, origin)."""
    el = {"from": [round(v, 3) for v in a], "to": [round(v, 3) for v in b],
          "faces": {f: {"uv": face_uv(a, b, f), "texture": "#" + tex} for f in FACES}}
    if rot:
        axis, angle, origin = rot
        el["rotation"] = {"angle": angle, "axis": axis, "origin": [round(v, 3) for v in origin]}
    return el


def mirror(el):
    """The same cube on the other side of the body (x -> 16 - x, the tilt reversed)."""
    out = json.loads(json.dumps(el))
    a, b = el["from"], el["to"]
    out["from"] = [16 - b[0], a[1], a[2]]
    out["to"] = [16 - a[0], b[1], b[2]]
    for face, spec in out["faces"].items():
        spec["uv"] = face_uv(out["from"], out["to"], face)
    if "rotation" in el:
        r = out["rotation"]
        r["angle"] = -r["angle"]
        r["origin"][0] = 16 - r["origin"][0]
    return out


def turn(point, angle, origin):
    """Where a point goes when it is turned about the z axis through origin (x towards y when angle > 0)."""
    c, s = math.cos(math.radians(angle)), math.sin(math.radians(angle))
    x, y = point[0] - origin[0], point[1] - origin[1]
    return (origin[0] + x * c - y * s, origin[1] + x * s + y * c)


def both(elements):
    """Each element and its mirror image."""
    out = []
    for el in elements:
        out.append(el)
        out.append(mirror(el))
    return out


def wing(shoulder, sections, angles):
    """
    A wing to the right of the body (the left one is the mirror), in sections that follow each other out
    from the shoulder. Each section is (length, chord_front, chord_back, thickness, texture), every one
    turned about the z axis by its own angle (22.5 degree steps, that is all the format allows), so a
    wing can bend: the inner section one way, the tip another. Sections join end to end along the bent line.
    """
    out = []
    origin = [shoulder[0], shoulder[1]]
    x = shoulder[0]
    for (length, z0, z1, thick, tex), angle in zip(sections, angles):
        # the section is built straight along +x from its own start, then turned about that start
        out.append(box((origin[0], origin[1] - thick / 2, z0), (origin[0] + length, origin[1] + thick / 2, z1), tex,
                       ("z", angle, (origin[0], origin[1], shoulder[2]))))
        end = turn((origin[0] + length, origin[1]), angle, origin)
        origin = [end[0], end[1]]
    return out


def model(elements, scale, name):
    return {
        "credit": "Cubes on vanilla textures, written by tools/make_birds.py",
        "textures": {"particle": TEX["light"], **TEX},
        "elements": elements,
        "display": {
            "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [scale] * 3},
            "gui": {"rotation": [28, 215, 0], "translation": [0, -0.5, 0], "scale": [scale * 0.9] * 3},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [scale * 0.6] * 3},
            "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [scale * 0.6] * 3},
            "firstperson_righthand": {"rotation": [0, 160, 0], "translation": [0, 3, 1], "scale": [scale * 0.6] * 3},
        },
    }


# ---------------------------------------------------------------------------------------------- the pigeon

def pigeon_body():
    e = []
    e.append(box((6.0, 6.0, 5.2), (10.0, 9.8, 12.6), "light"))                     # body
    e.append(box((6.4, 5.8, 4.2), (9.6, 9.2, 6.0), "light"))                       # chest
    e.append(box((6.3, 8.3, 3.8), (9.7, 9.3, 6.6), "purple"))                      # the glossy collar, round the neck's foot
    e.append(box((6.7, 9.1, 3.5), (9.3, 10.6, 5.7), "cyan"))                       # the green sheen of the neck
    e.append(box((6.9, 10.0, 2.4), (9.1, 12.2, 4.8), "light"))                     # head
    e.append(box((6.75, 10.9, 2.9), (6.95, 11.5, 3.5), "orange"))                  # eyes
    e.append(box((9.05, 10.9, 2.9), (9.25, 11.5, 3.5), "orange"))
    e.append(box((7.7, 10.4, 1.1), (8.3, 11.0, 2.5), "mid"))                       # beak
    e.append(box((7.8, 10.95, 2.35), (8.2, 11.2, 2.7), "white"))                   # the soft patch above it
    e.append(box((6.4, 6.4, 12.4), (9.6, 7.5, 15.2), "light", ("x", -22.5, (8, 7, 12.4))))   # tail
    e.append(box((6.4, 6.4, 15.0), (9.6, 7.5, 16.4), "dark", ("x", -22.5, (8, 7, 12.4))))    # its dark band
    for x0 in (7.0, 8.4):
        e.append(box((x0, 3.4, 7.7), (x0 + 0.6, 6.4, 8.3), "coral"))               # legs
    e.append(box((6.5, 3.0, 6.5), (8.1, 3.6, 9.0), "coral"))                       # feet
    e.append(box((7.9, 3.0, 6.5), (9.5, 3.6, 9.0), "coral"))
    return e


def pigeon_wings(up):
    sh = (10.0, 9.0, 8.0)
    sections = [(3.3, 6.0, 11.4, 1.0, "light"),      # coverts
                (0.8, 5.8, 11.6, 0.9, "mid"),        # a dark bar
                (2.6, 5.2, 11.8, 0.8, "light"),      # the long feathers
                (0.8, 5.0, 11.4, 0.8, "mid"),        # the second bar
                (2.6, 4.6, 10.6, 0.7, "light")]      # the tips
    angles = [45, 45, 45, 22.5, 22.5] if up else [-45, -45, -45, -45, -22.5]
    return both(wing(sh, sections, angles))


# ---------------------------------------------------------------------------------------------- the eagle

def eagle_body():
    e = []
    e.append(box((5.0, 5.6, 4.6), (11.0, 10.6, 13.6), "brown"))                    # body
    e.append(box((5.6, 5.2, 3.8), (10.4, 9.8, 6.4), "brown"))                      # chest
    e.append(box((5.2, 6.2, 12.6), (10.8, 9.4, 13.9), "soil"))                     # darker back feathers
    e.append(box((5.8, 9.4, 3.6), (10.2, 11.4, 6.0), "white"))                     # the white neck
    e.append(box((6.1, 10.8, 1.6), (9.9, 13.8, 5.0), "white"))                     # the white head
    e.append(box((7.2, 10.8, -0.8), (8.8, 12.4, 1.8), "yellow"))                   # beak
    e.append(box((7.4, 10.0, -0.9), (8.6, 11.2, 0.4), "yellow"))                   # the hook
    e.append(box((7.5, 9.7, -0.9), (8.5, 10.3, -0.1), "gold"))                     # its tip
    e.append(box((6.0, 12.4, 1.9), (6.35, 13.2, 3.1), "yellow"))                   # eyes
    e.append(box((9.65, 12.4, 1.9), (10.0, 13.2, 3.1), "yellow"))
    e.append(box((5.95, 12.6, 2.2), (6.4, 13.0, 2.7), "dark"))
    e.append(box((9.6, 12.6, 2.2), (10.05, 13.0, 2.7), "dark"))
    e.append(box((6.3, 11.9, 1.3), (9.7, 12.3, 2.5), "white"))                     # the brow, a ridge over the eyes
    e.append(box((5.4, 5.6, 13.4), (10.6, 6.8, 17.6), "white", ("x", -22.5, (8, 6.2, 13.4))))     # the fan of the tail
    e.append(box((4.6, 5.4, 15.6), (6.6, 6.5, 19.4), "white", ("x", -22.5, (8, 6.2, 13.4))))
    e.append(box((9.4, 5.4, 15.6), (11.4, 6.5, 19.4), "white", ("x", -22.5, (8, 6.2, 13.4))))
    e.append(box((6.6, 5.4, 17.4), (9.4, 6.5, 20.4), "white", ("x", -22.5, (8, 6.2, 13.4))))
    for x0 in (6.0, 8.8):
        e.append(box((x0, 4.6, 6.6), (x0 + 1.6, 7.6, 9.2), "soil"))                # feathered thighs
        e.append(box((x0 + 0.3, 2.0, 7.4), (x0 + 1.3, 4.8, 8.4), "yellow"))        # legs
        e.append(box((x0 - 0.3, 1.2, 5.2), (x0 + 1.9, 2.2, 9.0), "yellow"))        # feet
        e.append(box((x0 - 0.1, 1.2, 4.5), (x0 + 1.7, 1.9, 5.2), "dark"))          # talons
    return e


def eagle_wings(up):
    sh = (10.6, 9.4, 9.0)
    sections = [(5.4, 4.6, 13.2, 1.3, "brown"),      # coverts
                (5.6, 3.8, 12.6, 1.1, "soil"),       # the long arm feathers
                (3.6, 3.4, 11.6, 0.9, "brown"),
                (2.8, 3.0, 5.0, 0.7, "dark"),        # the fingers: four, each a little longer or shorter
                (3.4, 5.0, 7.0, 0.7, "dark"),
                (4.0, 7.0, 9.2, 0.7, "dark"),
                (3.0, 9.2, 11.4, 0.7, "dark")]
    angles = [45, 22.5, 22.5, 22.5, 22.5, 22.5, 22.5] if up else [-45, -45, -22.5, -22.5, -22.5, -22.5, -22.5]
    # the fingers all start where the third section ends: build the first three as a chain, the rest from its end
    out = wing(sh, sections[:3], angles[:3])
    origin = [sh[0], sh[1]]
    for (length, *_), angle in zip(sections[:3], angles[:3]):
        end = turn((origin[0] + length, origin[1]), angle, origin)
        origin = [end[0], end[1]]
    for sec, angle in zip(sections[3:], angles[3:]):
        length, z0, z1, thick, tex = sec
        out.append(box((origin[0], origin[1] - thick / 2, z0), (origin[0] + length, origin[1] + thick / 2, z1), tex,
                       ("z", angle, (origin[0], origin[1], sh[2]))))
    return both(out)


# ---------------------------------------------------------------------------------------------- writing

# The size of each bird in the world: the model is drawn at full detail and shrunk by this much.
PIGEON_SCALE = 0.5
EAGLE_SCALE = 0.72


def write(name, data):
    path = os.path.join(OUT, name + ".json")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


ICON = [
    "....................",
    "....................",
    "...DD...............",
    "..DGGD..............",
    "..DGGGD.............",
    "...DGGGD.....DDD....",
    "....DGGGD...DGGGD...",
    ".....DGGGDDDGGGOGD..",
    "......DGGGGGGGGGGDDY",
    ".....DGGGGGGPPPGDDY.",
    "....DGGGGGGGPPPGD...",
    "...DDGGGGGGGGGGD....",
    "..DGDDGGGGGGGGD.....",
    "..DDD.DDGGGGGD......",
    ".......DDDDDD.......",
    "........R..R........",
    ".......RR.RR........",
    "....................",
    "....................",
    "....................",
]
PALETTE = {".": (0, 0, 0, 0), "D": (80, 80, 80, 255), "G": (150, 150, 150, 255), "P": (120, 70, 150, 255),
           "O": (210, 120, 40, 255), "Y": (210, 170, 60, 255), "R": (190, 90, 110, 255)}


def write_icon():
    """The loft tab's 20 x 20 icon, in the grey and gold of the other tabs'."""
    from PIL import Image
    im = Image.new("RGBA", (20, 20))
    for y, row in enumerate(ICON):
        for x, ch in enumerate(row):
            im.putpixel((x, y), PALETTE[ch])
    path = os.path.join(OUT, "..", "..", "textures", "gui", "loft.png")
    im.save(path)
    print("icon", os.path.normpath(path))


def main():
    write_icon()
    for kind, body, wings, scale in (("pigeon", pigeon_body, pigeon_wings, PIGEON_SCALE),
                                     ("eagle", eagle_body, eagle_wings, EAGLE_SCALE)):
        up = model(body() + wings(True), scale, kind)
        up["overrides"] = [{"predicate": {"custom_model_data": 1}, "model": "colonies_at_war:item/" + kind + "_down"}]
        write(kind, up)
        write(kind + "_down", model(body() + wings(False), scale, kind))
    print("written to", os.path.normpath(OUT))


if __name__ == "__main__":
    main()
