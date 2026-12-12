#!/usr/bin/env python
"""Writes the messenger-bird item models: the Merchant pigeon, pigeon_down, eagle and eagle_down (as in 0.4.0), and the
birds of the other caravan looks (country, painted, mantle; see "the caravan looks" below and BirdLooks.java).

Every model is cubes on flat vanilla block textures (concrete: one colour each), so there is no
new texture file and nothing to draw. The bird faces north (-z) in model space, which is the way
the item display's own 180 degree turn makes it face the way the entity faces. The plain model is
the wings-up pose and the *_down model is the wings-down pose; the flight swaps between them by
custom model data, and the perch uses the down pose (wings hanging in, near enough folded).

    python tools/make_birds.py            # rewrites resources/assets/colonies_at_war/models/item/*{pigeon,eagle}*.json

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


def box(a, b, tex, rot=None, uv=None, glow=False):
    """One cube, every face the same flat texture. rot = (axis, angle, origin).
    uv: one fixed rectangle of the sprite for every face (for a texture with a pattern: the glow's pale centre).
    glow: the cube belongs to the Mantle bird's glow model (marks starting with _ never reach the file)."""
    el = {"from": [round(v, 3) for v in a], "to": [round(v, 3) for v in b],
          "faces": {f: {"uv": list(uv) if uv else face_uv(a, b, f), "texture": "#" + tex} for f in FACES}}
    if rot:
        axis, angle, origin = rot
        el["rotation"] = {"angle": angle, "axis": axis, "origin": [round(v, 3) for v in origin]}
    if uv:
        el["_uv"] = list(uv)
    if glow:
        el["_glow"] = True
    return el


def mirror(el, tidy=False):
    """The same cube on the other side of the body (x -> 16 - x, the tilt reversed). tidy rounds the new x to 3 places
    (the looks; the Merchant birds are written as in 0.4.0, unrounded, so their files stay byte for byte the same)."""
    out = json.loads(json.dumps(el))
    a, b = el["from"], el["to"]
    out["from"] = [round(16 - b[0], 3) if tidy else 16 - b[0], a[1], a[2]]
    out["to"] = [round(16 - a[0], 3) if tidy else 16 - a[0], b[1], b[2]]
    for face, spec in out["faces"].items():
        spec["uv"] = list(el["_uv"]) if "_uv" in el else face_uv(out["from"], out["to"], face)
    if "rotation" in el:
        r = out["rotation"]
        r["angle"] = -r["angle"]
        r["origin"][0] = round(16 - r["origin"][0], 3) if tidy else 16 - r["origin"][0]
    return out


def turn(point, angle, origin):
    """Where a point goes when it is turned about the z axis through origin (x towards y when angle > 0)."""
    c, s = math.cos(math.radians(angle)), math.sin(math.radians(angle))
    x, y = point[0] - origin[0], point[1] - origin[1]
    return (origin[0] + x * c - y * s, origin[1] + x * s + y * c)


def both(elements, tidy=False):
    """Each element and its mirror image."""
    out = []
    for el in elements:
        out.append(el)
        out.append(mirror(el, tidy))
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


# ---------------------------------------------------------------------------------------------- the caravan looks
# A bird sent by a Caravan Post wears the post's wagon look (BirdLooks.java). Merchant is the pigeon and the eagle above.
# The other three use the same frame (body, head forward at -z, feet, shoulders, wing sections and angles, scale), so the
# flight needs nothing but the item. Textures are vanilla block textures named bare ("black_concrete"); look_model() lists
# the ones a model uses. Approved 12 Dec 2026: golden eagle for country, Steller's sea eagle for painted, red ribbon.
#
#   country   wood pigeon (taupe, wine breast, white neck patch and wing bar) and golden eagle (dark brown, golden crown and
#             nape), the letter in a tan leather tube with copper caps
#   painted   white dove and Steller's sea eagle (white shoulders, thighs and wedge tail, the big orange bill), the letter a
#             parchment scroll tied with a ribbon in the painted wagon's red, gold leg ring
#   mantle    ink black, deep-teal bands, a sculk hood on the eagle; pale mint eyes and a mint wax seal that glow. The glowing
#             cubes are marked _glow: they are the glow model (a second display at full brightness rides on the bird), the
#             body model is the bird without them, the whole model the bird with them (when there is no glow display).

PARCHMENT = "sandstone_top"
GLOW = "verdant_froglight_top"           # the pale mint-white centre of the verdant froglight (the Mantle eye)
GLOW_UV = [8, 0, 10, 1]                  # two pixels of it: the badge mint of the house style
SEAL = "oxidized_copper"                 # the mint wax (the Mantle glow green, a shade darker)
SEAL_UV = [0, 0, 1, 12]                  # its lightest column
LEATHER = "brown_concrete"
ESH = (10.6, 9.4, 9.0)                   # the eagle's shoulder


def lboth(elements):
    return both(elements, True)


def patch(shoulder, length, thick, z0, z1, angle, tex, inset=0.25, lift=0.08):
    """A band lying on the first wing section (same turn about the shoulder), a little proud of it on top and below and
    short of its ends, so no face of the two shares a plane: Steller's white shoulder, the Mantle eagle's teal band."""
    o = shoulder
    return box((o[0] + inset, o[1] - thick / 2 - lift, z0), (o[0] + length - inset, o[1] + thick / 2 + lift, z1), tex,
               ("z", angle, (o[0], o[1], o[2])))


def look_pigeon_frame(p, tail_band=True):
    """The parts every look's pigeon shares; p maps a part to its texture."""
    e = []
    e.append(box((6.0, 6.0, 5.2), (10.0, 9.8, 12.6), p["body"]))                    # body
    e.append(box((6.4, 5.8, 4.2), (9.6, 9.2, 6.0), p["breast"]))                    # breast
    e.append(box((6.3, 8.3, 3.8), (9.7, 9.3, 6.6), p["collar"]))                    # collar round the neck's foot
    e.append(box((6.7, 9.1, 3.5), (9.3, 10.6, 5.7), p["neck"]))                     # neck
    e.append(box((6.9, 10.0, 2.4), (9.1, 12.2, 4.8), p["head"]))                    # head
    e.append(box((7.7, 10.4, 1.1), (8.3, 11.0, 2.5), p["beak"]))                    # beak
    e.append(box((7.8, 10.95, 2.35), (8.2, 11.25, 2.7), p["cere"]))                 # the soft patch above it
    e.append(box((6.4, 6.4, 12.4), (9.6, 7.5, 15.2), p["tail"], ("x", -22.5, (8, 7, 12.4))))       # tail
    if tail_band:
        e.append(box((6.45, 6.45, 15.2), (9.55, 7.45, 16.4), p["band"], ("x", -22.5, (8, 7, 12.4))))   # its end band
    for x0 in (7.0, 8.4):
        e.append(box((x0, 3.4, 7.7), (x0 + 0.6, 6.05, 8.3), p["legs"]))             # legs
    e.append(box((6.5, 3.0, 6.5), (7.95, 3.6, 9.0), p["legs"]))                     # feet
    e.append(box((8.05, 3.0, 6.5), (9.5, 3.6, 9.0), p["legs"]))
    return e


def look_pigeon_wings(up, sections):
    sh = (10.0, 9.0, 8.0)
    angles = [45, 45, 45, 22.5, 22.5] if up else [-45, -45, -45, -45, -22.5]
    return lboth(wing(sh, sections, angles))


def pigeon_country(up):
    """Wood pigeon: warm taupe back and wings, wine-pink breast, lavender-grey head, the white neck patch and the white bar
    across each wing, dark flight feathers and tail band, pale eye, ochre bill; a leather letter tube with copper caps on
    the right leg."""
    p = dict(body="light_gray_terracotta", breast="light_gray_terracotta", collar="magenta_terracotta",
             neck="light_blue_terracotta", head="light_blue_terracotta", beak="yellow_terracotta", cere="white_concrete",
             tail="light_gray_terracotta", band="gray_terracotta", legs="pink_terracotta")
    e = look_pigeon_frame(p)
    e += lboth([box((6.6, 9.35, 4.0), (6.75, 10.15, 5.3), "white_concrete")])      # white neck patch
    e += lboth([box((6.78, 10.9, 2.9), (6.95, 11.5, 3.5), "bone_block_side"),      # pale eye
                box((6.72, 11.05, 3.05), (6.9, 11.35, 3.35), "black_concrete")])   # its pupil
    e.append(box((8.95, 4.0, 7.45), (9.95, 5.7, 8.55), LEATHER))                   # leather letter tube
    e.append(box((8.9, 5.7, 7.4), (10.0, 5.95, 8.6), "copper_block"))             # its copper caps
    e.append(box((8.9, 3.75, 7.4), (10.0, 4.0, 8.6), "copper_block"))
    e += look_pigeon_wings(up, [(3.0, 6.0, 11.4, 1.0, "light_gray_terracotta"),
                                (1.2, 5.8, 11.6, 0.9, "white_concrete"),       # the white wing bar
                                (2.3, 5.2, 11.8, 0.8, "light_gray_terracotta"),
                                (1.0, 5.0, 11.4, 0.75, "gray_terracotta"),
                                (2.6, 4.6, 10.6, 0.7, "gray_terracotta")])
    return e


def pigeon_painted(up, ribbon="red_terracotta"):
    """White dove: warm white, a cooler white on the flight feathers so the wing reads, dark eye, flesh bill, coral feet,
    a gold ring on the right leg; a parchment scroll crosswise in the bill, tied with a ribbon in the painted wagon's red."""
    W, W2 = "white_concrete_powder", "white_concrete"
    p = dict(body=W, breast=W, collar=W, neck=W, head=W, beak="white_terracotta", cere="white_concrete",
             tail=W, band="white_concrete", legs="pink_terracotta")
    e = look_pigeon_frame(p)
    e += lboth([box((6.75, 10.95, 2.95), (6.95, 11.5, 3.5), "black_concrete")])    # dark eye
    e.append(box((8.35, 4.6, 7.6), (9.1, 5.1, 8.4), "gold_block", uv=[4, 4, 8, 8]))  # gold leg ring
    e.append(box((6.5, 10.15, 1.5), (9.5, 10.95, 2.3), PARCHMENT))               # the scroll, crosswise in the bill
    e.append(box((8.6, 10.1, 1.45), (9.2, 11.0, 2.35), ribbon))                  # the ribbon round it
    e.append(box((8.55, 8.9, 1.7), (8.8, 10.15, 1.9), ribbon, ("z", -22.5, (8.8, 10.15, 1.8))))   # its two ends, apart
    e.append(box((9.0, 9.1, 1.7), (9.25, 10.15, 1.9), ribbon, ("z", 22.5, (9.0, 10.15, 1.8))))
    e += look_pigeon_wings(up, [(3.3, 6.0, 11.4, 1.0, W),
                                (0.8, 5.8, 11.6, 0.9, W),
                                (2.6, 5.2, 11.8, 0.8, W2),
                                (0.8, 5.0, 11.4, 0.75, W2),
                                (2.6, 4.6, 10.6, 0.7, W2)])
    return e


def pigeon_mantle(up):
    """Ink-black pigeon, a deep-teal neck and teal bars on the wings and tail, a black brow over each pale mint eye, slate
    bill and feet; a slate letter on the right leg with a mint wax seal. Glow: both eyes and the seal."""
    INK, CLOTH, TEAL, SLATE = "black_concrete", "black_wool", "dark_prismarine", "gray_concrete"
    p = dict(body=INK, breast=CLOTH, collar=INK, neck=TEAL, head=INK, beak=SLATE, cere="cyan_terracotta",
             tail=INK, band=TEAL, legs=SLATE)
    e = look_pigeon_frame(p)
    e += lboth([box((6.6, 11.45, 2.2), (7.45, 11.75, 3.85), INK)])                 # brow over the eye
    e.append(box((8.95, 4.1, 7.45), (9.75, 5.75, 8.55), "cyan_terracotta"))         # the letter, rolled, on the leg
    e += look_pigeon_wings(up, [(3.3, 6.0, 11.4, 1.0, INK),
                                (0.8, 5.8, 11.6, 0.9, TEAL),
                                (2.6, 5.2, 11.8, 0.8, INK),
                                (0.8, 5.0, 11.4, 0.75, TEAL),
                                (2.6, 4.6, 10.6, 0.7, CLOTH)])
    e += lboth([box((6.75, 10.95, 2.3), (7.35, 11.45, 3.75), GLOW, uv=GLOW_UV, glow=True)])        # the eyes, round the corner
    e.append(box((9.7, 4.5, 7.65), (9.95, 5.35, 8.35), SEAL, uv=SEAL_UV, glow=True))               # the wax seal
    return e


def look_eagle_wings(up, tex, extra=None):
    """tex = (coverts, arm, outer, fingers); extra(angle) gives bands laid on the first section."""
    sections = [(5.4, 4.7, 13.2, 1.3, tex[0]),
                (5.6, 3.8, 12.6, 1.1, tex[1]),
                (3.6, 3.4, 11.6, 0.9, tex[2]),
                (2.8, 3.0, 5.0, 0.7, tex[3]),
                (3.4, 5.0, 7.0, 0.7, tex[3]),
                (4.0, 7.0, 9.2, 0.7, tex[3]),
                (3.0, 9.2, 11.4, 0.7, tex[3])]
    angles = [45, 22.5, 22.5, 22.5, 22.5, 22.5, 22.5] if up else [-45, -45, -22.5, -22.5, -22.5, -22.5, -22.5]
    out = wing(ESH, sections[:3], angles[:3])
    origin = [ESH[0], ESH[1]]
    for (length, *_), angle in zip(sections[:3], angles[:3]):
        end = turn((origin[0] + length, origin[1]), angle, origin)
        origin = [end[0], end[1]]
    for sec, angle in zip(sections[3:], angles[3:]):
        length, z0, z1, thick, t = sec
        out.append(box((origin[0], origin[1] - thick / 2, z0), (origin[0] + length, origin[1] + thick / 2, z1), t,
                       ("z", angle, (origin[0], origin[1], ESH[2]))))
    if extra:
        out += extra(angles[0])
    return lboth(out)


def look_eagle_tail(fan, sides, centre):
    r = ("x", -22.5, (8, 6.2, 13.4))
    return [box((5.4, 5.6, 13.4), (10.6, 6.8, 17.6), fan, r),
            box((4.6, 5.45, 15.6), (6.6, 6.55, 19.4), sides, r),
            box((9.4, 5.45, 15.6), (11.4, 6.55, 19.4), sides, r),
            box((6.6, 5.5, 17.6), (9.4, 6.5, 20.4), centre, r)]


def look_eagle_legs(thigh, leg, foot, talon):
    e = []
    for x0 in (6.0, 8.8):
        e.append(box((x0, 4.6, 6.6), (x0 + 1.6, 7.6, 9.2), thigh))                 # feathered thighs
        e.append(box((x0 + 0.3, 2.0, 7.4), (x0 + 1.3, 4.8, 8.4), leg))             # legs
        e.append(box((x0 - 0.3, 1.2, 5.2), (x0 + 1.9, 2.2, 9.0), foot))            # feet
        e.append(box((x0 - 0.1, 1.25, 4.5), (x0 + 1.7, 1.9, 5.2), talon))          # talons
    return e


def held(paper, ends=None, ends_uv=None):
    """A letter held crosswise in the talons, on the toes in front of the legs (nothing below the soles: the perch lift
    stays 0.31 blocks); ends = caps on a tube, None for a scroll."""
    if ends is None:
        return [box((5.0, 1.5, 5.8), (11.0, 2.9, 7.2), paper)]
    return [box((5.2, 1.45, 5.9), (10.8, 2.65, 7.1), paper),
            box((4.9, 1.38, 5.8), (5.25, 2.72, 7.2), ends, uv=ends_uv),
            box((10.75, 1.38, 5.8), (11.1, 2.72, 7.2), ends, uv=ends_uv)]


def ribbon_on_scroll(ribbon):
    """The ribbon round the middle of the held scroll, between the feet, its two ends hanging in front, apart."""
    return [box((7.6, 1.4, 5.7), (8.4, 3.0, 7.3), ribbon),
            box((7.65, 1.3, 5.45), (7.9, 2.5, 5.7), ribbon, ("z", -22.5, (7.9, 2.5, 5.6))),
            box((8.1, 1.35, 5.45), (8.35, 2.5, 5.7), ribbon, ("z", 22.5, (8.1, 2.5, 5.6)))]


def eagle_country(up):
    """Golden eagle: dark brown, a golden crown and nape over a dark face, grey-horn bill on a yellow cere, amber eye under
    a dark brow, tawny feathered legs, yellow feet, black-brown fingers, grey tail with a dark end; a leather letter tube
    with copper caps in its talons."""
    body, dark, cap, face, thigh = "brown_terracotta", "gray_terracotta", "stripped_oak_log", "brown_terracotta", "terracotta"
    wingtex = ("brown_concrete", "brown_terracotta", "gray_terracotta", "black_terracotta")
    tail = ("light_gray_terracotta", "black_terracotta", "black_terracotta")
    e = []
    e.append(box((5.0, 5.6, 4.6), (11.0, 10.6, 13.6), body))                       # body
    e.append(box((5.6, 5.2, 3.8), (10.4, 9.8, 6.4), body))                         # chest
    e.append(box((5.2, 6.2, 12.6), (10.8, 9.4, 13.9), dark))                       # darker back
    e.append(box((5.8, 9.4, 3.6), (10.2, 11.4, 6.0), cap))                         # golden nape
    e.append(box((6.1, 10.8, 1.6), (9.9, 13.8, 5.0), face))                        # head, the face dark
    e.append(box((6.0, 12.65, 2.5), (10.0, 13.95, 5.15), cap))                     # golden crown, over the top and back
    e.append(box((7.2, 10.75, -0.8), (8.8, 12.4, 1.8), "cyan_terracotta"))         # bill, grey horn
    e.append(box((7.1, 11.5, 0.9), (8.9, 12.55, 1.9), "yellow_concrete"))          # yellow cere
    e.append(box((7.4, 10.0, -0.9), (8.6, 11.2, 0.4), "gray_concrete"))            # the hook
    e.append(box((7.5, 9.7, -1.0), (8.5, 10.3, -0.1), "black_concrete"))           # its tip
    e += lboth([box((5.95, 12.35, 1.9), (6.3, 13.15, 3.1), "orange_terracotta"),   # amber eyes
                box((5.9, 12.55, 2.2), (6.35, 12.95, 2.7), "black_concrete"),
                box((5.85, 13.15, 1.4), (6.9, 13.55, 3.2), dark)])                 # the brow over each
    e += look_eagle_tail(*tail)
    e += look_eagle_legs(thigh, thigh, "yellow_concrete", "black_concrete")
    e += held(LEATHER, "copper_block", [4, 4, 8, 8])
    e += look_eagle_wings(up, wingtex)
    return e


def eagle_painted(up, ribbon="red_terracotta"):
    """Steller's sea eagle: blackish brown with white shoulders, white thighs and a white wedge tail, the huge orange bill,
    pale eye, yellow feet, a gold ring on the right leg; a parchment scroll in its talons tied with the painted wagon's red."""
    BODY, DARK, WHITE = "gray_terracotta", "black_terracotta", "white_concrete"
    e = []
    e.append(box((5.0, 5.6, 4.6), (11.0, 10.6, 13.6), BODY))
    e.append(box((5.6, 5.2, 3.8), (10.4, 9.8, 6.4), BODY))
    e.append(box((5.2, 6.2, 12.6), (10.8, 9.4, 13.9), DARK))
    e.append(box((5.8, 9.4, 3.6), (10.2, 11.4, 6.0), BODY))                        # neck
    e.append(box((6.1, 10.8, 1.6), (9.9, 13.8, 5.0), BODY))                        # head
    e.append(box((7.0, 10.6, -1.2), (9.0, 12.7, 1.8), "orange_concrete_powder"))   # the big bill
    e.append(box((7.3, 9.6, -1.35), (8.7, 11.0, 0.2), "orange_concrete_powder"))   # its deep hook
    e.append(box((7.45, 9.3, -1.45), (8.55, 9.9, -0.5), "orange_concrete"))        # the tip
    e += lboth([box((5.95, 12.35, 2.0), (6.3, 13.15, 3.2), "yellow_concrete"),     # pale eyes
                box((5.9, 12.55, 2.3), (6.35, 12.95, 2.8), "black_concrete"),
                box((5.85, 13.15, 1.5), (6.9, 13.55, 3.3), DARK)])                 # brow
    e += look_eagle_tail(WHITE, WHITE, WHITE)
    e += look_eagle_legs(WHITE, "yellow_concrete", "yellow_concrete", "black_concrete")
    e.append(box((9.0, 3.3, 7.3), (10.2, 3.8, 8.5), "gold_block", uv=[4, 4, 8, 8]))   # gold ring on the right leg
    e += held(PARCHMENT)
    e += ribbon_on_scroll(ribbon)
    e += look_eagle_wings(up, (DARK, BODY, DARK, DARK), lambda a: [patch(ESH, 5.4, 1.3, 4.45, 8.2, a, WHITE)])
    return e


def eagle_mantle(up):
    """Ink-black eagle in a black cloth hood: the cowl rises behind the head and its brim hangs over the face, so only the
    two pale mint eyes show from the shadow; slate bill and feet, deep-teal band on the wing; a slate letter in its talons
    with a mint wax seal. Glow: both eyes and the seal."""
    INK, CLOTH, TEAL, SLATE, HOOD = "black_concrete", "black_wool", "dark_prismarine", "gray_concrete", "sculk"
    e = []
    e.append(box((5.0, 5.6, 4.6), (11.0, 10.6, 13.6), INK))
    e.append(box((5.6, 5.2, 3.8), (10.4, 9.8, 6.4), CLOTH))
    e.append(box((5.2, 6.2, 12.6), (10.8, 9.4, 13.9), INK))
    e.append(box((5.7, 9.4, 3.4), (10.3, 14.3, 6.2), HOOD))                        # the cowl, round the back of the head
    e.append(box((6.1, 10.8, 1.6), (9.9, 13.8, 5.0), INK))                         # head
    e.append(box((5.8, 13.6, 1.2), (10.2, 14.25, 3.45), HOOD))                     # the brim over the face
    e.append(box((7.2, 10.75, -0.8), (8.8, 12.4, 1.8), "cyan_terracotta"))         # bill
    e.append(box((7.4, 10.0, -0.9), (8.6, 11.2, 0.4), SLATE))                      # hook
    e.append(box((7.5, 9.7, -1.0), (8.5, 10.3, -0.1), INK))                        # tip
    e += look_eagle_tail(INK, INK, CLOTH)
    e += look_eagle_legs(CLOTH, SLATE, SLATE, INK)
    e += held(SLATE)
    e += look_eagle_wings(up, (INK, CLOTH, INK, INK), lambda a: [patch(ESH, 5.4, 1.3, 4.5, 5.5, a, TEAL)])
    e += lboth([box((5.95, 12.3, 1.45), (6.9, 12.95, 3.3), GLOW, uv=GLOW_UV, glow=True)])          # the eyes, round the corner
    e.append(box((7.55, 1.6, 5.65), (8.45, 2.5, 5.95), SEAL, uv=SEAL_UV, glow=True))               # the wax seal
    return e


LOOKS = {"country": (pigeon_country, eagle_country),
         "painted": (pigeon_painted, eagle_painted),
         "mantle": (pigeon_mantle, eagle_mantle)}


# ---------------------------------------------------------------------------------------------- writing

# The size of each bird in the world: the model is drawn at full detail and shrunk by this much.
PIGEON_SCALE = 0.5
EAGLE_SCALE = 0.72

# The custom model data of every look and pose: read from the one place they live, BirdLooks.java, which the flight uses.
LOOKS_JAVA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "me", "lovkar", "war", "campaign",
                          "BirdLooks.java")


def numbers():
    """{constant name: value} of the int constants in BirdLooks.java (MERCHANT_DOWN, COUNTRY_UP, ... MANTLE_WHOLE_DOWN)."""
    import re
    with open(LOOKS_JAVA, encoding="utf-8") as f:
        text = f.read()
    return {k: int(v) for k, v in re.findall(r"public static final int (\w+_(?:UP|DOWN|GLOW)) = (\d+);", text)}


def display(scale):
    return {
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [scale] * 3},
        "gui": {"rotation": [28, 215, 0], "translation": [0, -0.5, 0], "scale": [scale * 0.9] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [scale * 0.6] * 3},
        "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [scale * 0.6] * 3},
        "firstperson_righthand": {"rotation": [0, 160, 0], "translation": [0, 3, 1], "scale": [scale * 0.6] * 3},
    }


def look_model(elements, scale):
    """A look's model: the vanilla block textures it uses, by their own names; the marks (_uv, _glow) left out."""
    used = sorted({f["texture"][1:] for el in elements for f in el["faces"].values()})
    particle = elements[0]["faces"]["north"]["texture"][1:]
    return {
        "credit": "Cubes on vanilla textures, written by tools/make_birds.py",
        "textures": {"particle": "minecraft:block/" + particle, **{t: "minecraft:block/" + t for t in used}},
        "elements": [{k: v for k, v in el.items() if not k.startswith("_")} for el in elements],
        "display": display(scale),
    }


def look_models():
    """[(file name, model, custom model data key)] of every look's bird: <look>_<bird>[_down], and for mantle the
    body (mantle_<bird>_body[_down]), the glow (mantle_<bird>_glow) and the whole bird (mantle_<bird>[_down])."""
    out = []
    for look, fns in LOOKS.items():
        for bird, fn in zip(("pigeon", "eagle"), fns):
            scale = PIGEON_SCALE if bird == "pigeon" else EAGLE_SCALE
            for up in (True, False):
                els = fn(up)
                pose = "UP" if up else "DOWN"
                tail = "" if up else "_down"
                if look == "mantle":
                    out.append((f"mantle_{bird}_body{tail}", look_model([e for e in els if not e.get("_glow")], scale),
                                f"MANTLE_{pose}"))
                    out.append((f"mantle_{bird}{tail}", look_model(els, scale), f"MANTLE_WHOLE_{pose}"))
                    if up:
                        out.append((f"mantle_{bird}_glow", look_model([e for e in els if e.get("_glow")], scale),
                                    "MANTLE_GLOW"))
                else:
                    out.append((f"{look}_{bird}{tail}", look_model(els, scale), f"{look.upper()}_{pose}"))
    return out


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
    cmd = numbers()
    looks = look_models()
    for kind, body, wings, scale in (("pigeon", pigeon_body, pigeon_wings, PIGEON_SCALE),
                                     ("eagle", eagle_body, eagle_wings, EAGLE_SCALE)):
        # the item's own model is the Merchant bird with wings up (custom model data 0, or none); every other pose and look is
        # an override, in ascending order of its number (the game takes the last one whose number the stack reaches)
        pairs = [(cmd["MERCHANT_DOWN"], kind + "_down")]
        pairs += [(cmd[key], name) for name, _, key in looks if name.split("_")[1] == kind]
        pairs.sort()
        if len({n for n, _ in pairs}) != len(pairs) or pairs[0][0] <= cmd["MERCHANT_UP"]:
            raise SystemExit("BirdLooks.java: two poses share a number, or one is not above Merchant wings up")
        up = model(body() + wings(True), scale, kind)
        up["overrides"] = [{"predicate": {"custom_model_data": n}, "model": "colonies_at_war:item/" + name} for n, name in pairs]
        write(kind, up)
        write(kind + "_down", model(body() + wings(False), scale, kind))
    for name, data, _ in looks:
        write(name, data)
    print("written to", os.path.normpath(OUT), "with", len(looks), "look models")


if __name__ == "__main__":
    main()
