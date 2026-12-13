#!/usr/bin/env python3
"""The caravan wagons of Colonies at War 0.4.1: item models for the four looks - B "Merchant", A "Country", C "Painted" and
"Mantle" - at levels 2..5, two wheel poses each, and the Mantle wagon's moving parts.

    python tools/make_wagons.py            rewrites resources/assets/colonies_at_war/models/item/wagon*.json
    python tools/make_wagons.py --check    exits 1 if the files on disk are not what this script writes now (check-all runs it)

Built from the approved designs: style B (wagon-design/b) is drawn here, with the iron-tyred wheels of wagon-design/a and a
smaller vanilla lantern; style A is wagon-design/a and style C wagon-design/c, carried over into wagon_a.py and wagon_c.py as
they were drawn (plus the wheel poses) and turned into the frame below. Every cube of B, A and C sits on a vanilla block
texture. The Mantle wagon (style 3) is wagon-design/mantle-final, carried over into wagon_mantle.py; it has six textures of its
own (textures/block/mantle_*.png, written by `python tools/wagon_mantle.py --textures`) and three particle types whose sprites
are textures/particle/mantle_*.png (`python tools/make_mantle_sprites.py`); this script writes the particle definitions and
checks that the textures are there.

The item is the plain item `colonies_at_war:wagon`; a wagon in the world is an item_display showing it. The model is
chosen by the stack's custom model data through the overrides list of `item/wagon.json`:

    cmd = style * 100 + level * 10 + pose
    style  0 = B "Merchant" (everyone), 1 = A "Country", 2 = C "Painted" and 3 = "Mantle" (supporters)
    level  2..5, the level of the Caravan Post
    pose   0 or 1: the wheels turned 22.5 degrees apart, so swapping the two reads as turning wheels;
           2 (Mantle only): the body alone, worn while the moving parts ride on the wagon as displays of their own

so B at level 4 with the wheels in the second pose is 0*100 + 4*10 + 1 = 41. The models are written to
item/wagon_s<style>_l<level>_p<pose>.json. Poses 0 and 1 of the Mantle wagon are the whole wagon standing still (its look with
caravanWagonEffects=off, and its icon); pose 2 is its body, and every moving part is a model of the plain item
`colonies_at_war:wagon_part`, chosen the same way:

    part cmd = style * 1000 + level * 100 + part      (part: wagon_mantle.PARTS, 1 = glow ... 12 = eyes_screen_r)

written to item/wagon_part_s3_l<level>_<part>.json and drawn round its own pivot, which is moved to the model centre so that
the display's transformation turns it about the pivot (CaravanWagon.java places the parts; the pivots, the screens and the
hood are written for it into MantleLayout.java, which --check compares like the numbers below).

Facing: the designers drew the wagon with its front (the shafts) at +z. An item display turns its model half a round about
the vertical on its own, so (as with the birds, tools/make_birds.py) a model has to face north, -z, to face the way the entity
faces. The designs are therefore turned half a round about the vertical axis here, once, when they are written: x -> 16 - x,
z -> 16 - z. After that the front of the wagon is at -z, the shaft tips at z = -16 and the tail at about z = 31.

Where the pieces are, for the code that places the display (CaravanWagon.java keeps the same numbers; --check compares):
the display sits at the model centre (8, 8, 8), so the ground under it is 8 units below, and a point at z (before the turn)
is (z - 8) / 16 blocks in front of the entity. TIP_Z is the end of the shafts or the pole, FRONT_Z the foremost part of the
wagon itself (the footboard), so the bare shaft is (TIP_Z - FRONT_Z) / 16 blocks long.

The wagon's box (CaravanWagon.BOX, used by WagonBox.java to keep it off walls): the same drawing's units, {x from, x to, z from,
top y} of every element of a model, by style and level, rounded outwards to a quarter unit; its front is FRONT_Z. A drawn +x is
the entity's left (the half turn above and the display's own half turn cancel). --check compares the table.

Coordinates while drawing: 16 units = 1 block, x = across (centre 8), y = up (ground 0), z = along, FRONT (shafts) at +z.
Everything stays inside -16..32. Rotated parts use only 22.5-degree steps on one axis.
"""
import json
import math
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
OUT = os.path.join(HERE, "..", "resources", "assets", "colonies_at_war", "models", "item")
CX = 8.0

TEX = dict(
    doak="minecraft:block/dark_oak_planks", spr="minecraft:block/spruce_planks",
    dlog="minecraft:block/stripped_dark_oak_log", dlog_t="minecraft:block/stripped_dark_oak_log_top",
    slog="minecraft:block/stripped_spruce_log", slog_t="minecraft:block/stripped_spruce_log_top",
    cream="minecraft:block/sandstone_top", canvas="minecraft:block/sandstone_top", red="minecraft:block/red_wool", white="minecraft:block/white_wool",
    crate="minecraft:block/barrel_side", crate_t="minecraft:block/barrel_top", crate_b="minecraft:block/barrel_bottom",
    cu0="minecraft:block/copper_block", cu1="minecraft:block/exposed_copper", cu2="minecraft:block/weathered_copper",
    cu3="minecraft:block/oxidized_copper", cu3c="minecraft:block/oxidized_cut_copper",
    cu2c="minecraft:block/weathered_cut_copper",
    iron="minecraft:block/iron_block", tyre="minecraft:block/polished_blackstone", lantern="minecraft:block/lantern", chain="minecraft:block/chain",
    glass="minecraft:block/glass", oak="minecraft:block/oak_planks", dark="minecraft:block/blackstone",
    hay="minecraft:block/hay_block_side", hay_t="minecraft:block/hay_block_top",
)
FACES = ("north", "south", "east", "west", "up", "down")


def _rng(lo, hi):
    """uv range inside 0..16 that keeps the texture scale (like vanilla's automatic uv)."""
    ext = hi - lo
    if ext >= 16:
        return 0.0, 16.0
    lo = lo % 16
    if lo + ext > 16:
        lo = 0.0
    return round(lo, 3), round(lo + ext, 3)


def _auto_uv(face, a, b):
    if face in ("north", "south"):
        u, v = (a[0], b[0]), (16 - b[1], 16 - a[1])
    elif face in ("east", "west"):
        u, v = (a[2], b[2]), (16 - b[1], 16 - a[1])
    else:
        u, v = (a[0], b[0]), (a[2], b[2])
    u0, u1 = _rng(*u)
    v0, v1 = _rng(*v)
    return [u0, v0, u1, v1]


class Model:
    def __init__(self):
        self.el = []

    # ---- core -----------------------------------------------------------------------------
    def box(self, a, b, tex, rot=None, faces=None, frot=None, uv=None):
        """tex: alias or dict face->alias ('all','side','top','bottom' accepted). rot=(axis, angle[, origin])."""
        a = [min(a[i], b[i]) for i in range(3)], [max(a[i], b[i]) for i in range(3)]
        a, b = a
        assert all(b[i] - a[i] >= 0 for i in range(3))
        spec = {}
        if isinstance(tex, str):
            tex = {"all": tex}
        for f in FACES:
            t = tex.get(f)
            if t is None:
                t = tex.get("side") if f in ("north", "south", "east", "west") else None
            if t is None and f == "up":
                t = tex.get("top")
            if t is None and f == "down":
                t = tex.get("bottom", tex.get("top"))
            if t is None:
                t = tex.get("all")
            if t is None:
                continue
            if faces is not None and f not in faces:
                continue
            fs = {"texture": "#" + t, "uv": (uv or {}).get(f) or _auto_uv(f, a, b)}
            if frot and frot.get(f):
                fs["rotation"] = frot[f]
            spec[f] = fs
        e = {"from": [round(v, 3) for v in a], "to": [round(v, 3) for v in b], "faces": spec}
        if rot:
            axis, ang = rot[0], rot[1]
            org = rot[2] if len(rot) > 2 else [(a[i] + b[i]) / 2 for i in range(3)]
            e["rotation"] = {"origin": [round(v, 3) for v in org], "axis": axis, "angle": ang}
        self.el.append(e)
        return e

    def log(self, a, b, axis, side, end, rot=None):
        """Log-like beam along `axis` (grain runs along the beam)."""
        f = {}
        frot = {}
        for fc in FACES:
            ax = {"north": "z", "south": "z", "east": "x", "west": "x", "up": "y", "down": "y"}[fc]
            if ax == axis:
                f[fc] = end
            else:
                f[fc] = side
                if axis != "y":
                    frot[fc] = 90
        # texture rect for rotated faces: width of face x length of the beam
        ln = {"x": abs(b[0] - a[0]), "y": abs(b[1] - a[1]), "z": abs(b[2] - a[2])}[axis]
        uv = {}
        for fc in frot:
            ax = {"north": "z", "south": "z", "east": "x", "west": "x", "up": "y", "down": "y"}[fc]
            dims = [d for d in "xyz" if d != ax and d != axis]
            w = abs({"x": b[0] - a[0], "y": b[1] - a[1], "z": b[2] - a[2]}[dims[0]])
            uv[fc] = [0, 0, min(16, max(w, 0.5)), min(16, max(ln, 0.5))]
        return self.box(a, b, f, frot=frot, uv=uv, rot=rot)

    def used(self):
        names = set()
        for e in self.el:
            for fs in e["faces"].values():
                names.add(fs["texture"][1:])
        return names

    def textures(self):
        """The textures the elements use: texture name -> vanilla block texture, and the particle."""
        tex = {n: TEX[n] for n in sorted(self.used())}
        tex["particle"] = TEX["doak"]
        return tex

    def to_json(self, name):
        """The item model: the drawing turned half a round about the vertical (see the header), checked against the limits."""
        tex = self.textures()
        els = [turned(e) for e in self.el]
        for e in els:
            for k in ("from", "to"):
                assert all(-16 <= v <= 32 for v in e[k]), (name, k, e[k])
            assert all(a <= b for a, b in zip(e["from"], e["to"])), (name, e)
            rot = e.get("rotation")
            if rot:
                assert rot["angle"] in (-45, -22.5, 22.5, 45), (name, rot)
        return {"credit": "Colonies at War wagon, written by tools/make_wagons.py: " + name,
                "textures": tex, "elements": els, "display": FIXED}


class RawModel(Model):
    """A model whose elements are already drawn, in this frame, with their own texture names: styles A and C."""

    def __init__(self, elements, tex):
        super().__init__()
        self.el = elements
        self.tex = tex

    def textures(self):
        tex = {n: self.tex[n] for n in sorted(self.used())}
        tex["particle"] = TEX["doak"]
        return tex


FIXED = {"fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
         "gui": {"rotation": [28, 215, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
         "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.3, 0.3, 0.3]},
         "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.3, 0.3, 0.3]},
         "firstperson_righthand": {"rotation": [0, 160, 0], "translation": [0, 3, 1], "scale": [0.3, 0.3, 0.3]}}
SWAP = {"north": "south", "south": "north", "east": "west", "west": "east", "up": "up", "down": "down"}


def turned(e):
    """One element turned half a round about the vertical through the model centre: x -> 16 - x, z -> 16 - z."""
    a, b = e["from"], e["to"]
    out = {"from": [round(16 - b[0], 3), a[1], round(16 - b[2], 3)], "to": [round(16 - a[0], 3), b[1], round(16 - a[2], 3)]}
    faces = {}
    for f, spec in e["faces"].items():
        spec = dict(spec)
        if f in ("up", "down"):
            spec["rotation"] = (spec.get("rotation", 0) + 180) % 360     # both texture axes turned with the solid
            if spec["rotation"] == 0:
                del spec["rotation"]
        faces[SWAP[f]] = spec
    out["faces"] = {f: faces[f] for f in FACES if f in faces}
    rot = e.get("rotation")
    if rot:
        ang = rot["angle"] if rot["axis"] == "y" else -rot["angle"]
        out["rotation"] = {"origin": [round(16 - rot["origin"][0], 3), rot["origin"][1], round(16 - rot["origin"][2], 3)],
                           "axis": rot["axis"], "angle": ang}
    if "shade" in e:
        out["shade"] = e["shade"]
    return out



# ------------------------------------------------------------------------------------------------
# bars in a plane (rim segments, spokes, arch segments), direction in 22.5-degree steps
# ------------------------------------------------------------------------------------------------
def bar2d(m, plane, cu, cv, length, thick, e0, e1, direction, tex):
    """A bar centred on (cu, cv) of the plane, long axis at `direction` degrees (counter-clockwise from u).
    plane 'xy': u=x, v=y, extruded along z from e0 to e1 (rotation about z).
    plane 'yz': u=z, v=y, extruded along x from e0 to e1 (rotation about x)."""
    d = direction % 180.0
    if d > 90.0:
        d -= 180.0                       # (-90, 90]
    if abs(d) <= 45.0:
        horiz, ang = True, d
    else:
        horiz, ang = False, (d - 90.0 if d > 0 else d + 90.0)
    hu, hv = (length / 2, thick / 2) if horiz else (thick / 2, length / 2)
    ang = round(ang / 22.5) * 22.5
    if plane == "xy":
        a, b = (cu - hu, cv - hv, e0), (cu + hu, cv + hv, e1)
        rot = ("z", ang) if ang else None
    else:
        a, b = (e0, cv - hv, cu - hu), (e1, cv + hv, cu + hu)
        rot = ("x", -ang) if ang else None
    if rot:
        rot = (rot[0], rot[1])
    return m.box(a, b, tex, rot=rot)


def ngon_apothem_len(R):
    """Side length of a regular 16-gon with apothem R (normals at multiples of 22.5 degrees)."""
    return 2 * R * math.tan(math.radians(11.25))


# ------------------------------------------------------------------------------------------------
# parts
# ------------------------------------------------------------------------------------------------
def wheel(m, xc, zc, R, rim="doak", spoke="spr", w=3.0, cap=None, cap_dir=1, hub="dlog", tyre="tyre", pose=0):
    """Iron-tyred spoked wheel in the y-z plane, axle along x at height R, R the outer radius (the tyre touches the ground).

    From the outside in: a blackened iron tyre (16 bars, a little wider than the wheel), a 16-piece wooden felloe,
    eight spokes, an octagonal hub with a copper cap. Pose 1 is the same wheel turned 22.5 degrees: the spokes and the hub
    turn with it, and the row of iron rivets on the outer face moves on to the segments in between, so two swapped
    poses read as a wheel that rolled. (The felloe and the tyre look the same under that turn; only the parts that
    differ are drawn differently.)"""
    nseg = 16
    step = 360.0 / nseg
    turn = 22.5 * pose
    t_tyre, t_rim = 1.0, 2.2
    at = R - t_tyre / 2                                   # centre line of the tyre
    ar = R - t_tyre + 0.15 - t_rim / 2                    # centre line of the felloe, tucked 0.15 under the tyre
    x0, x1 = xc - w / 2, xc + w / 2
    L = ngon_apothem_len(R) + 0.3
    Lr = ngon_apothem_len(R - t_tyre + 0.15) + 0.4
    for k in range(nseg):
        ph = math.radians(step * k)
        cz, cy = zc + ar * math.cos(ph), R + ar * math.sin(ph)
        bar2d(m, "yz", cz, cy, Lr, t_rim, x0, x1, step * k + 90, rim)
    for k in range(nseg):
        ph = math.radians(step * k)
        cz, cy = zc + at * math.cos(ph), R + at * math.sin(ph)
        bar2d(m, "yz", cz, cy, L, t_tyre, x0 - 0.25, x1 + 0.25, step * k + 90, tyre)
    # rivets on the outer face of the tyre, on every second segment (the other segments in the other pose)
    xo = xc + cap_dir * (w / 2 + 0.25)
    for k in range(nseg):
        if k % 2 != pose:
            continue
        ph = math.radians(step * k)
        cz, cy = zc + at * math.cos(ph), R + at * math.sin(ph)
        ea, eb = sorted((xo - cap_dir * 0.05, xo + cap_dir * 0.35))
        bar2d(m, "yz", cz, cy, 1.4, 0.8, ea, eb, step * k + 90, cap or "iron")
    aw = ar - 0.2
    sw = [1.3, 1.5, 1.7, 1.9]
    for i, psi in enumerate((0, 45, 90, 135)):
        bar2d(m, "yz", zc, R, 2 * aw, 1.5, xc - sw[i] / 2, xc + sw[i] / 2, psi + turn, spoke)
    # hub: two squares, one turned 45 degrees = octagon (both turn with the pose)
    hw = 4.4
    m.log((xc - hw / 2, R - 2.0, zc - 2.0), (xc + hw / 2, R + 2.0, zc + 2.0), "x", hub, hub + "_t",
          rot=("x", turn) if turn else None)
    m.box((xc - hw / 2 + 0.25, R - 2.0 + 0.1, zc - 2.0 + 0.1), (xc + hw / 2 - 0.25, R + 2.0 - 0.1, zc + 2.0 - 0.1), hub,
          rot=("x", turn + 45 if turn + 45 <= 45 else turn - 45))
    if cap:
        xh = xc + cap_dir * (hw / 2)
        xa, xb = sorted((xh - cap_dir * 0.2, xh + cap_dir * 0.9))
        m.box((xa, R - 1.4, zc - 1.4), (xb, R + 1.4, zc + 1.4), cap, rot=("x", turn) if turn else None)
        xa2, xb2 = sorted((xh - cap_dir * 0.1, xh + cap_dir * 0.7))
        m.box((xa2, R - 1.4, zc - 1.4), (xb2, R + 1.4, zc + 1.4), cap, rot=("x", turn + 45 if turn + 45 <= 45 else turn - 45))


def wb(m, axis, outer, ins, d0, d1, a0, a1, y0, y1, tex):
    """Wall-aligned box: axis 'x' => wall plane normal is x (spans z a0..a1); inward depth d0..d1 from `outer`."""
    p0, p1 = outer + ins * d0, outer + ins * d1
    if axis == "x":
        return m.box((min(p0, p1), y0, a0), (max(p0, p1), y1, a1), tex)
    return m.box((a0, y0, min(p0, p1)), (a1, y1, max(p0, p1)), tex)


def half_timber_wall(m, axis, outer, ins, a0, a1, y0, y1, posts, pw=2.0, panel="cream", post="doak", rail="dlog",
                     rail_h=1.5, braces=False, panel_tex_sides=True, skip_bays=()):
    """Cream panels with dark oak battens and top/bottom rails. posts = centres along the wall."""
    along = "z" if axis == "x" else "x"
    # rails (logs) slightly slimmer than the battens so nothing is co-planar
    ra, rb = (a0, y0, 0), (a1, y0 + rail_h, 0)
    for (ya, yb) in ((y0, y0 + rail_h), (y1 - rail_h, y1)):
        p0, p1 = outer + ins * 0.25, outer + ins * (pw - 0.25)
        lo, hi = min(p0, p1), max(p0, p1)
        if axis == "x":
            m.log((lo, ya, a0), (hi, yb, a1), "z", rail, rail + "_t")
        else:
            m.log((a0, ya, lo), (a1, yb, hi), "x", rail, rail + "_t")
    for p in posts:
        wb(m, axis, outer, ins, 0, pw, p - pw / 2, p + pw / 2, y0, y1, post)
    pts = sorted(posts)
    for bi, (p, q) in enumerate(zip(pts[:-1], pts[1:])):
        if bi in skip_bays:
            continue
        wb(m, axis, outer, ins, pw / 2 - 0.5 + 0.1, pw / 2 + 0.5 - 0.1 + 0.0, p + pw / 2, q - pw / 2,
           y0 + rail_h, y1 - rail_h, panel)
        if braces:
            wa, wc = p + pw / 2, q - pw / 2
            ya, yb = y0 + rail_h, y1 - rail_h
            sp = wc - wa
            hh = yb - ya
            ang = math.degrees(math.atan2(hh, sp))
            if abs(ang - 45) < 1.0:
                for sgn in (1,):
                    cu, cv = (wa + wc) / 2, (ya + yb) / 2
                    ln = math.hypot(sp, hh) - 0.6
                    depth = (outer + ins * 0.45, outer + ins * 1.55)
                    lo, hi = min(depth), max(depth)
                    if axis == "x":
                        bar2d(m, "yz", cu, cv, ln, 1.0, lo, hi, 45 * sgn, post)
                    else:
                        bar2d(m, "xy", cu, cv, ln, 1.0, lo, hi, 45 * sgn, post)


def crate(m, x, y, z, sx, sy, sz):
    m.box((x, y, z), (x + sx, y + sy, z + sz), {"side": "crate", "top": "crate_t", "bottom": "crate_b"})


def barrel(m, cx, y, cz, s=5.5, h=7.0):
    m.box((cx - s / 2, y, cz - s / 2), (cx + s / 2, y + h, cz + s / 2), {"side": "crate", "top": "crate_t", "bottom": "crate_b"})
    m.box((cx - s / 2, y + 0.1, cz - s / 2), (cx + s / 2, y + h - 0.1, cz + s / 2), {"side": "crate", "top": "crate_t"},
          rot=("y", 45))


def sack(m, cx, y, cz, s=4.5, h=5.0, col="white"):
    m.box((cx - s / 2, y, cz - s / 2), (cx + s / 2, y + h * 0.7, cz + s / 2), col)
    m.box((cx - s / 3.2, y + h * 0.7, cz - s / 3.2), (cx + s / 3.2, y + h, cz + s / 3.2), col)
    m.box((cx - s / 3.0, y + h * 0.66, cz - s / 3.0), (cx + s / 3.0, y + h * 0.78, cz + s / 3.0), "doak")


def lamp(m, cx, y, cz, s=0.6):
    """The vanilla lantern, a little smaller than the design's coach lamp (scale s: 0.6 = 3.6 x 4.2 body, 6.6 high with its
    cap and handle, against the design's 4 x 5 body), its bottom at y; (cx, cz) the centre.

    Drawn from the vanilla block/lantern model, the same faces of the same texture (warm yellow glow in a dark iron frame),
    with its cap and the two crossed handle planes. The lit variant only: no soul lantern, no blue light."""
    face = lambda uv: {"uv": uv, "texture": "#lantern"}
    body = {"from": [cx - 3 * s, y, cz - 3 * s], "to": [cx + 3 * s, y + 7 * s, cz + 3 * s], "faces": {
        "north": face([0, 2, 6, 9]), "south": face([0, 2, 6, 9]), "east": face([0, 2, 6, 9]), "west": face([0, 2, 6, 9]),
        "up": face([0, 9, 6, 15]), "down": face([0, 9, 6, 15])}}
    cap = {"from": [cx - 2 * s, y + 7 * s, cz - 2 * s], "to": [cx + 2 * s, y + 9 * s, cz + 2 * s], "faces": {
        "north": face([1, 0, 5, 2]), "south": face([1, 0, 5, 2]), "east": face([1, 0, 5, 2]), "west": face([1, 0, 5, 2]),
        "up": face([1, 10, 5, 14])}}
    yh = y + 9 * s
    h1 = {"from": [cx - 1.5 * s, yh, cz], "to": [cx + 1.5 * s, yh + 2 * s, cz],
          "rotation": {"origin": [cx, yh, cz], "axis": "y", "angle": 45}, "shade": False,
          "faces": {"north": face([14, 1, 11, 3]), "south": face([11, 1, 14, 3])}}
    h2 = {"from": [cx, yh, cz - 1.5 * s], "to": [cx, yh + 2 * s, cz + 1.5 * s],
          "rotation": {"origin": [cx, yh, cz], "axis": "y", "angle": 45}, "shade": False,
          "faces": {"west": face([14, 10, 11, 12]), "east": face([11, 10, 14, 12])}}
    for e in (body, cap, h1, h2):
        e["from"] = [round(v, 3) for v in e["from"]]
        e["to"] = [round(v, 3) for v in e["to"]]
        if "rotation" in e:
            e["rotation"]["origin"] = [round(v, 3) for v in e["rotation"]["origin"]]
        m.el.append(e)


def awning_slope(m, x_high, y_high, run, angle, side, z0, z1, dz, cols=("red", "white"), valance=2.5, thick=0.8):
    """Striped canvas sloping away from its high edge; stripes run down the slope, alternating along z."""
    rad = math.radians(angle)
    ls = run / math.cos(rad)
    cxm = x_high + side * run / 2
    cym = y_high - run * math.tan(rad) / 2
    ang = -angle * side if side > 0 else angle     # side +1: falls to +x => rotate clockwise about z
    if side < 0:
        ang = angle
    n = int(round((z1 - z0) / dz))
    for i in range(n):
        za, zb = z0 + i * dz, z0 + (i + 1) * dz
        c = cols[i % 2]
        m.box((cxm - ls / 2, cym - thick / 2, za), (cxm + ls / 2, cym + thick / 2, zb), c, rot=("z", ang))
        # valance flap at the low edge, scalloped (white flaps a little shorter)
        xl = x_high + side * run + (side * 0.2)
        yl = y_high - run * math.tan(rad) - thick * 0.5
        hgt = valance if i % 2 == 0 else valance - 1.0
        m.box((xl - 0.4, yl - hgt, za), (xl + 0.4, yl + 0.3, zb), c)


def arch(m, cx, yc, R, z0, z1, tex, thick=1.0, ks=range(0, 9), skip=()):
    """Barrel-vault arch (half of a 16-gon) in the x-y plane, outer apothem R, extruded z0..z1."""
    a = R - thick / 2
    L = ngon_apothem_len(R) + 0.3
    for k in ks:
        if k in skip:
            continue
        ph = math.radians(22.5 * k)
        t = tex(k) if callable(tex) else tex
        bar2d(m, "xy", cx + a * math.cos(ph), yc + a * math.sin(ph), L, thick, z0, z1, 22.5 * k + 90, t)


def cap(m, x, y, z, tex, s=3.0, h=2.0):
    """Stepped copper cap sitting on y: wide foot, narrower top."""
    m.box((x - s / 2, y, z - s / 2), (x + s / 2, y + h * 0.5, z + s / 2), tex)
    m.box((x - s / 2 + 0.55, y + h * 0.5, z - s / 2 + 0.55), (x + s / 2 - 0.55, y + h, z + s / 2 - 0.55), tex)


def post(m, x, z, y0, y1, w=2.0, side="slog", end="slog_t"):
    m.log((x - w / 2, y0, z - w / 2), (x + w / 2, y1, z + w / 2), "y", side, end)


def shaft_pair(m, y, z0, z1, xs=(3.6, 12.4), cap="cu1", w=1.9):
    for x in xs:
        m.log((x - w / 2, y, z0), (x + w / 2, y + 1.9, z1), "z", "dlog", "dlog_t")
        m.box((x - w / 2 - 0.25, y - 0.25, z1 - 1.0), (x + w / 2 + 0.25, y + 2.15, z1 + 0.0), cap)
    # cross-bar
    zc = z1 - 5
    m.log((xs[0], y + 0.1, zc), (xs[1], y + 1.8, zc + 1.6), "x", "doak", "doak")


# ------------------------------------------------------------------------------------------------
# the levels
# ------------------------------------------------------------------------------------------------
def level2(pose=0):
    m = Model()
    bw = 5.0
    L, R = CX - bw, CX + bw
    R_w = 8.0
    zc = 4.0
    wx = bw + 0.8 + 1.5
    WT = 21.5          # top of the low side walls
    for sgn in (-1, 1):
        wheel(m, CX + sgn * wx, zc, R_w, cap="cu0", cap_dir=sgn, pose=pose)
    # axle + sills + risers
    m.log((0, 7.0, zc - 1), (16, 9.0, zc + 1), "x", "dlog", "dlog_t")
    for xo in (L, R - 2.0):
        m.log((xo, 13.5, -9), (xo + 2.0, 16.0, 19), "z", "dlog", "dlog_t")
        m.box((xo, 9.0, zc - 1.2), (xo + 2.0, 13.5, zc + 1.2), "doak")
    m.box((L, 13.6, -4.5), (R, 15.4, -3.0), "doak")      # cross beams
    m.box((L, 13.6, 11.5), (R, 15.4, 13.0), "doak")
    m.box((L + 0.25, 16.0, -8.0), (R - 0.25, 17.0, 16.0), "spr")
    zs = [-7.0, -0.5, 8.0, 15.0]
    for outer, ins in ((L, 1), (R, -1)):
        half_timber_wall(m, "x", outer, ins, -8.0, 16.0, 17.0, WT, zs, rail_h=1.2)
    half_timber_wall(m, "z", -8.0, 1, L, R, 17.0, WT, [L + 1, CX, R - 1], rail_h=1.2)
    half_timber_wall(m, "z", 16.0, -1, L, R, 17.0, 25.0, [L + 1, R - 1], rail_h=1.2)
    # awning posts (rear + middle) with copper collars, front corner posts with caps
    for x in (L + 1, R - 1):
        for z in (-7.0, 8.0):
            post(m, x, z, WT, 27.4, w=1.6)
            m.box((x - 1.3, WT, z - 1.3), (x + 1.3, WT + 1.0, z + 1.3), "cu0")
        cap(m, x, 25.0, 15.0, "cu0", s=2.8, h=2.2)
    for side in (-1, 1):
        awning_slope(m, CX, 31.0, 7.5, 22.5, side, -10.0, 10.0, 2.5)
    m.log((CX - 0.9, 30.6, -10.0), (CX + 0.9, 31.9, 10.0), "z", "dlog", "dlog_t")
    for z in (-10.0, 10.0):
        pass
    # load
    crate(m, 4.4, 17.0, -6.2, 6.0, 6.0, 6.0)
    crate(m, 5.2, 23.0, -5.4, 4.0, 3.5, 4.0)
    barrel(m, 11.0, 17.0, -3.6, s=5.2, h=7.5)
    barrel(m, 10.9, 17.0, 3.4, s=5.0, h=6.0)
    sack(m, 6.4, 17.0, 2.3, col="white")
    sack(m, 5.8, 17.0, 6.4, col="white")
    shaft_pair(m, 11.6, 0.0, 32.0, xs=(5.2, 10.8), cap="cu0", w=1.7)
    m.box((5.0, 13.5, -1.0), (11.0, 14.5, 2.0), "doak")
    return m


def chassis(m, bw, rear_z, front_z, Rr, Rf, z0, z1, cap, w=3.0, pose=0):
    """Four-wheel running gear: wheels, axles, sills, reach, bolsters and the floor (top at y=17)."""
    L, R = CX - bw, CX + bw
    wx = bw + 0.8 + w / 2
    for sgn in (-1, 1):
        wheel(m, CX + sgn * wx, rear_z, Rr, cap=cap, cap_dir=sgn, w=w, pose=pose)
        wheel(m, CX + sgn * wx, front_z, Rf, cap=cap, cap_dir=sgn, w=w, pose=pose)
    m.log((CX - wx, Rr - 1.0, rear_z - 1), (CX + wx, Rr + 1.0, rear_z + 1), "x", "dlog", "dlog_t")
    m.log((CX - wx, Rf - 1.0, front_z - 1), (CX + wx, Rf + 1.0, front_z + 1), "x", "dlog", "dlog_t")
    for xo in (L, R - 2.0):
        m.log((xo, 13.5, z0), (xo + 2.0, 16.0, z1), "z", "dlog", "dlog_t")
    m.log((CX - 1.0, 11.0, rear_z + 1), (CX + 1.0, 13.0, front_z - 1), "z", "dlog", "dlog_t")
    for z, ybot in ((rear_z, Rr + 1.0), (front_z, Rf + 1.0)):
        m.box((L + 0.5, ybot, z - 1.4), (R - 0.5, ybot + 1.5, z + 1.4), "doak")
        for xo in (L, R - 2.0):
            m.box((xo, ybot + 1.5, z - 1.3), (xo + 2.0, 13.5, z + 1.3), "doak")
    m.box((L + 0.25, 16.0, z0), (R - 0.25, 17.0, z1), "spr")
    return L, R


def coach_lamp(m, x, z, outward, cap_tex, ypost=24.0):
    """Lamp post on the footboard: dark oak post, copper plate, small lantern on top."""
    post(m, x, z, 17.0, ypost, w=1.6, side="dlog", end="dlog_t")
    m.box((x - 1.6, ypost, z - 1.6), (x + 1.6, ypost + 0.9, z + 1.6), cap_tex)
    lamp(m, x, ypost + 0.9, z)


def pole_pair(m, y, z0, z1, cap_tex, w=1.9):
    """Centre pole with a swingletree for two animals."""
    m.log((CX - w / 2, y, z0), (CX + w / 2, y + 1.9, z1), "z", "dlog", "dlog_t")
    zb = z1 - 4.5
    m.log((CX - 7.5, y + 0.15, zb), (CX + 7.5, y + 1.75, zb + 1.6), "x", "doak", "doak")
    for sgn in (-1, 1):
        m.box((CX + sgn * 7.5 - (0.5 if sgn > 0 else -0.5) - 0.9 * 0, y - 0.2, zb - 0.2),
              (CX + sgn * 7.5 + (0.6 if sgn > 0 else -0.6), y + 2.0, zb + 1.8), cap_tex)
    m.box((CX - w / 2 - 0.3, y - 0.3, z1 - 3.0), (CX + w / 2 + 0.3, y + 2.2, z1 - 1.8), cap_tex)     # collar
    m.box((CX - w / 2 - 0.25, y - 0.25, z1 - 1.0), (CX + w / 2 + 0.25, y + 2.15, z1), cap_tex)      # tip cap
    m.box((CX - w / 2 - 0.3, y - 0.3, 0 + z0 + 6), (CX + w / 2 + 0.3, y + 2.2, z0 + 7.2), cap_tex)


def seat(m, L, R, z0, z1, ytop=22.4, cushion=None):
    for xo in (L + 0.8, R - 2.8):
        m.box((xo, 17.0, z0 + 1.0), (xo + 2.0, ytop - 1.4, z1 - 1.0), "doak")
    m.box((L + 0.3, ytop - 1.4, z0), (R - 0.3, ytop, z1), "spr")
    if cushion:
        m.box((L + 1.4, ytop, z0 + 0.8), (R - 1.4, ytop + 1.0, z1 - 0.8), cushion)


def hoops(m, yc, Rc, zs, cap_tex=None, tex="dlog", w=1.4):
    for z in zs:
        arch(m, CX, yc, Rc + 0.9, z - w / 2, z + w / 2, tex, thick=1.0, ks=range(0, 9))
        if cap_tex:
            for sgn in (-1, 1):
                m.box((CX + sgn * (Rc + 0.9) - 1.0 - (0.0), yc - 1.6, z - w / 2 - 0.2),
                      (CX + sgn * (Rc + 0.9) + 1.0, yc - 0.1, z + w / 2 + 0.2), cap_tex)
            m.box((CX - 1.2, yc + Rc + 0.8, z - w / 2 - 0.2), (CX + 1.2, yc + Rc + 1.4 + 0.0, z + w / 2 + 0.2), cap_tex)


def level3(pose=0):
    m = Model()
    bw = 6.0
    L, R = chassis(m, bw, -7.0, 8.0, 8.0, 6.0, -15.0, 13.0, "cu1", pose=pose)
    zs = [-14.0, -7.0, 0.0, 7.0, 11.0]
    for outer, ins in ((L, 1), (R, -1)):
        half_timber_wall(m, "x", outer, ins, -15.0, 12.0, 17.0, 22.5, zs)
    half_timber_wall(m, "z", 12.0, -1, L, R, 17.0, 22.5, [L + 1, CX, R - 1])
    yc, Rc = 23.3, 6.4
    arch(m, CX, yc, Rc, -14.5, 10.0, lambda k: "red" if k in (0, 8) else "canvas", thick=1.0)
    hoops(m, yc, Rc, (-14.0, -8.0, -2.0, 4.0, 9.6))
    # driver's bench with one coach lamp
    m.box((L + 0.25, 16.0, 12.0), (R - 0.25, 17.0, 22.0), "spr")
    seat(m, L, R, 12.5, 18.5)
    coach_lamp(m, R - 1.0, 20.5, +1, "cu1")
    shaft_pair(m, 11.6, 4.0, 32.0, xs=(5.2, 10.8), cap="cu1", w=1.7)
    # a load strapped on the tail: sack and crate peeking out of the open canvas
    crate(m, 4.5, 17.0, -13.0, 5.0, 4.5, 5.0)
    sack(m, 11.0, 17.0, -12.0, s=4.2, h=4.6)
    return m


def level4(pose=0):
    m = Model()
    bw = 7.0
    L, R = chassis(m, bw, -7.0, 9.0, 8.0, 6.0, -15.0, 15.0, "cu2", w=3.4, pose=pose)
    zs = [-14.0, -7.0, 0.0, 7.0, 13.0]
    for outer, ins in ((L, 1), (R, -1)):
        half_timber_wall(m, "x", outer, ins, -15.0, 14.0, 17.0, 22.5, zs)
    half_timber_wall(m, "z", 14.0, -1, L, R, 17.0, 22.5, [L + 1, CX - 2.5, CX + 2.5, R - 1])
    yc, Rc = 23.3, 7.2
    arch(m, CX, yc, Rc, -14.5, 12.0, lambda k: "red" if k in (0, 8) else "canvas", thick=1.0)
    hoops(m, yc, Rc, (-14.0, -7.5, -1.0, 5.5, 11.5), cap_tex="cu2")
    # side boxes with half-timbered panels, between the wheels
    for sgn in (-1, 1):
        xo = CX + sgn * bw
        for (z0, z1) in ((1.0, 10.5),):
            xa, xb = sorted((xo, xo + sgn * 3.0))
            m.box((xa, 13.6, z0), (xb, 18.6, z1), "doak")
            m.box((xa - 0.0, 18.6, z0 - 0.4), (xb + sgn * 0.4 if False else xb + (0.4 * sgn), 19.6, z1 + 0.4), "spr")
            # outer face: cream panels in a dark frame
            xf0, xf1 = sorted((xo + sgn * 3.0, xo + sgn * 3.5))
            m.box((xf0, 14.1, z0 + 0.4), (xf1, 18.1, z1 - 0.4), "cream")
            for zc in (z0 + 0.4, (z0 + z1) / 2, z1 - 0.4):
                m.box((xf0, 13.8, zc - 0.5), (xf1 + sgn * 0.3, 18.4, zc + 0.5), "dlog" if False else "doak")
            m.box((xf0, 13.6, z0), (xf1 + sgn * 0.3, 14.4, z1), "doak")
            m.box((xf0, 17.8, z0), (xf1 + sgn * 0.3, 18.6, z1), "doak")
            for zc in (z0, z1):
                cap(m, xo + sgn * 1.9, 19.6, zc + (0.6 if zc == z0 else -0.6), "cu2", s=1.9, h=1.2)
    seat(m, L, R, 14.5, 20.5, cushion="red")
    m.box((L + 0.25, 16.0, 14.0), (R - 0.25, 17.0, 24.0), "spr")
    for sgn in (-1, 1):
        coach_lamp(m, CX + sgn * (bw - 1.0), 22.5, sgn, "cu2")
    pole_pair(m, 11.4, 6.0, 32.0, "cu2")
    crate(m, 4.5, 17.0, -13.0, 5.0, 4.5, 5.0)
    sack(m, 11.0, 17.0, -12.0, s=4.2, h=4.6)
    sack(m, 9.0, 17.0, -8.0, s=4.2, h=4.0)
    return m


def window(m, axis, outer, ins, a0, a1, y0, y1):
    """Small glazed window with a dark cross bar in the bay a0..a1."""
    wb(m, axis, outer, ins, 0.8, 1.2, a0, a1, y0, y1, "glass")
    am, ym = (a0 + a1) / 2, (y0 + y1) / 2
    wb(m, axis, outer, ins, 0.3, 1.7, am - 0.45, am + 0.45, y0, y1, "doak")
    wb(m, axis, outer, ins, 0.35, 1.65, a0, a1, ym - 0.45, ym + 0.45, "doak")
    wb(m, axis, outer, ins, 0.1, 1.9, a0 - 0.0, a1, y0, y0 + 0.7, "doak")


def banner(m, x, z, y0, y1, length=6.0, cols=("red", "white")):
    """Pole with an arm along +z and a striped banner hanging from it (flat in the y-z plane)."""
    m.log((x - 0.6, y0, z - 0.6), (x + 0.6, y1, z + 0.6), "y", "slog", "slog_t")
    m.box((x - 0.9, y1, z - 0.9), (x + 0.9, y1 + 0.8, z + 0.9), "cu3")
    m.log((x - 0.5, y1 - 1.3, z - 0.6), (x + 0.5, y1 - 0.3, z + length + 0.6), "z", "slog", "slog_t")
    n = 3
    d = length / n
    for i in range(n):
        za = z + 0.4 + i * (length - 0.4) / n
        h = 5.6 if i % 2 == 0 else 4.4
        m.box((x - 0.4, y1 - 1.3 - h, za), (x + 0.4, y1 - 1.3, za + (length - 0.4) / n), cols[i % 2])


def level5(pose=0):
    m = Model()
    bw = 7.0
    L, R = chassis(m, bw, -7.0, 9.0, 8.0, 6.0, -15.0, 15.0, "cu3", w=3.4, pose=pose)
    WH = 24.0
    # cabin side walls: bays of 4.7 (= panel height) get 45-degree braces, the middle bay a window
    ps = [-14.0, -7.6, -1.2, 5.2, 11.6]
    for outer, ins in ((L, 1), (R, -1)):
        half_timber_wall(m, "x", outer, ins, -15.0, 12.6, 17.0, WH, ps, rail_h=1.3, braces=True, skip_bays=(2,))
        window(m, "x", outer, ins, ps[2] + 1.0, ps[3] - 1.0, 18.5, 22.7)
    half_timber_wall(m, "z", 12.6, -1, L, R, 17.0, WH, [L + 1, CX, R - 1], rail_h=1.3)
    half_timber_wall(m, "z", -15.0, 1, L, R, 17.0, WH, [L + 1, CX, R - 1], rail_h=1.3)
    # roof: oxidized copper arch in two shades, dark rim arches at both ends, stepped fill under the arch
    yc, Rr = WH, 7.9
    arch(m, CX, yc, Rr, -14.0, -1.9, "cu3c", thick=1.4)
    arch(m, CX, yc, Rr, -1.1, 12.0, "cu3c", thick=1.4)
    for z, t in ((-14.6, "dlog"), (-1.5, "cu2c"), (12.8, "dlog")):
        arch(m, CX, yc, Rr + 0.1, z - 0.6, z + 0.6, t, thick=1.6)
    for z0, z1 in ((-14.4, -13.3), (12.0, 13.0)):
        for hw, y0, y1 in ((6.4, WH, WH + 1.6), (5.6, WH + 1.6, WH + 3.2), (4.3, WH + 3.2, WH + 4.8), (1.9, WH + 4.8, WH + 6.1)):
            m.box((CX - hw, y0, z0), (CX + hw, y1, z1), "cream")
        m.box((CX - 0.7, WH, z0 - 0.25), (CX + 0.7, WH + 6.0, z1 + 0.25), "doak")
        m.box((CX - 1.0, WH + 6.0, z0 - 0.15), (CX + 1.0, WH + 6.9, z1 + 0.15), "cu2c") if False else None
    # driver's coach box in front of the cabin
    m.box((L + 0.25, 16.0, 13.0), (R - 0.25, 17.0, 25.0), "spr")
    half_timber_wall(m, "z", 20.0, -1, L, R, 17.0, 21.4, [L + 1, CX, R - 1], rail_h=1.2)
    m.box((L + 1.3, 17.0, 13.2), (R - 1.3, 21.4, 19.2), "spr")
    seat(m, L, R, 14.8, 19.2, ytop=22.6, cushion="red")
    for sgn in (-1, 1):
        coach_lamp(m, CX + sgn * (bw - 1.0), 23.0, sgn, "cu3")
    banner(m, L + 1.2, 14.0, 22.0, 31.2, length=6.2)
    pole_pair(m, 11.4, 6.0, 32.0, "cu3")
    # striped side awning with two brackets
    awning_slope(m, R + 0.4, 23.0, 6.0, 22.5, +1, -13.0, -4.5, 2.125)
    for z in (-12.4, -5.2):
        bar2d(m, "xy", R + 2.6, 20.1, 5.2, 1.3, z - 0.6, z + 0.6, 45, "dlog")
    return m


LEVELS = {2: level2, 3: level3, 4: level4, 5: level5}
TIP_Z = 32.0                 # the end of the shafts / the pole, in the drawing (front at +z), the same in every style
# The foremost part of the wagon itself above the shafts (the footboard, the front of the cabin, the lamps), in the drawing:
# one row per style, by post level (0 and 1 have no wagon). CaravanWagon.java keeps the same table; --check compares.
# Rounded up to a quarter from what the models say (build checks both ways), so the gap the code keeps to the animals' rumps
# is kept to the lanterns of A and the cabin of C alike.
FRONT_Z = {0: [0, 0, 19.0, 22.0, 24.0, 25.0],        # B "Merchant"
           1: [0, 0, 21.75, 27.25, 28.25, 28.25],    # A "Country": its lanterns hang forward of the seat
           2: [0, 0, 16.75, 17.0, 15.75, 16.0],      # C "Painted": the cabin stands further back, the shafts show more
           3: [0, 0, 19.0, 17.75, 18.0, 19.5]}       # Mantle: the hood stands back, its tentacles hang under the brim
STYLE_NAMES = {0: "B Merchant", 1: "A Country", 2: "C Painted", 3: "Mantle"}


def box_table():
    """The wagon's box for the code that keeps it off walls (CaravanWagon.BOX, WagonBox.java): one row per style, by post level,
    {x from, x to, z from, top y} in the drawing's units (front at +z, the display at (8, 8, 8), the foot at y 0), taken from
    every element of the pose-0 model and rounded outwards to a quarter unit. The front of the box is FRONT_Z (the shafts are
    left out: they stand among the animals). Levels 0 and 1 have no wagon."""
    out = []
    for style in sorted(FRONT_Z):
        rows = [[0.0, 0.0, 0.0, 0.0], [0.0, 0.0, 0.0, 0.0]]
        made = drawn(style, 0)
        for lv in sorted(LEVELS):
            el = made[lv].el
            rows.append([math.floor(min(e["from"][0] for e in el) * 4) / 4.0, math.ceil(max(e["to"][0] for e in el) * 4) / 4.0,
                         math.floor(min(e["from"][2] for e in el) * 4) / 4.0, math.ceil(max(e["to"][1] for e in el) * 4) / 4.0])
        out.append(rows)
    return out
MANTLE = 3
ASSETS = os.path.join(HERE, "..", "resources", "assets", "colonies_at_war")
LAYOUT = os.path.join(HERE, "..", "src", "me", "lovkar", "war", "campaign", "MantleLayout.java")
MANTLE_TEXTURES = ["mantle_cloth_dark", "mantle_cloth_teal", "mantle_eye", "mantle_glow", "mantle_skin", "mantle_screen"]
SPRITES = {"mantle_mote": 4, "mantle_glyph": 6, "mantle_signal": 6}
JAVA = os.path.join(HERE, "..", "src", "me", "lovkar", "war", "campaign", "CaravanWagon.java")


class MantleModel(RawModel):
    """A Mantle model: its own texture names (wagon_mantle.TEX), blackstone for the particle."""

    def textures(self):
        tex = {n: self.tex[n] for n in sorted(self.used())}
        tex["particle"] = self.tex["doak"]
        return tex


def drawn(style, pose):
    """{level: Model} of this style and wheel pose, in this file's frame (front at +z, before the half turn)."""
    if style == 0:
        return {lv: fn(pose) for lv, fn in LEVELS.items()}
    if style == MANTLE:
        import wagon_mantle
        return {lv: MantleModel(wagon_mantle.still(lv, pose), wagon_mantle.tex()) for lv in LEVELS}
    import wagon_a
    import wagon_c
    made = wagon_a.levels(pose) if style == 1 else wagon_c.levels(pose, turned)
    return {lv: RawModel(els, tex) for lv, (els, tex) in made.items()}


def cmd(style, level, pose):
    """The custom model data of a wagon: see the header."""
    return style * 100 + level * 10 + pose


def name_of(style, level, pose):
    return f"wagon_s{style}_l{level}_p{pose}"


def part_cmd(style, level, part):
    """The custom model data of a moving part: see the header."""
    return style * 1000 + level * 100 + part


def part_name(style, level, part):
    return f"wagon_part_s{style}_l{level}_{part}"


def jnum(v):
    """A number as Java writes it (a double literal)."""
    v = round(float(v), 3)
    if v == 0:
        v = 0.0
    return repr(v)


def layout_java():
    """MantleLayout.java: the pivots, the hood and the screens of the Mantle wagon, by post level, for CaravanWagon.java."""
    import wagon_mantle as W
    parts_rows, hood_rows, screen_rows = ["{}", "{}"], ["{}", "{}"], ["{}", "{}"]
    for lv in LEVELS:
        rows = []
        for (name, pv, parent) in W.instances(lv):
            rows.append("{" + ", ".join([str(W.PART_ID[name])] + [jnum(v) for v in pv] + [str(W.PART_ID[parent]) if parent else "0"]) + "}")
        parts_rows.append("{" + ", ".join(rows) + "}")
        hood_rows.append("{" + ", ".join(jnum(v) for v in W.hood_of(lv)) + "}")
        screen_rows.append("{" + ", ".join("{" + ", ".join(jnum(v) for v in sc) + "}" for sc in W.screens(lv)) + "}")
    consts = NL.join(f"    static final int {n.upper()} = {i};" for n, i in W.PART_ID.items())
    ind = NL + "            "
    return ("package me.lovkar.war.campaign;" + NL + NL
            + "/**" + NL
            + " * Where the pieces of the Mantle wagon (style 3) are: written by tools/make_wagons.py from the drawing (tools/wagon_mantle.py)," + NL
            + " * so do not edit it by hand - change the drawing and run the script, whose --check compares this file." + NL
            + " *" + NL
            + " * <p>Drawing units: 16 to the block, x across (centre 8), y up (ground 0), z along the wagon with its front at +z; the wagon" + NL
            + " * display stands at (8, 8, 8) of the drawing, so a point p of it is (p - 8) / 16 blocks from the display, before the" + NL
            + " * display's yaw. Every moving part's model is drawn round its pivot (see the script), so a part's display only needs the" + NL
            + " * pivot and the turn or scale about it.</p>" + NL
            + " */" + NL
            + "final class MantleLayout {" + NL
            + "    private MantleLayout() {" + NL + "    }" + NL + NL
            + "    /** The parts' numbers: the custom model data of a part is style * 1000 + level * 100 + part. */" + NL
            + consts + NL + NL
            + "    /** By post level (0 and 1 have no wagon): every part as it is placed, {part, pivot x, y, z, the part it rides on or 0}. */" + NL
            + "    static final double[][][] PARTS = {" + ind + ("," + ind).join(parts_rows) + NL + "    };" + NL + NL
            + "    /** By post level: the cloak, {z from, z to, the centre height and radius of its widest arch, its top}. */" + NL
            + "    static final double[][] HOOD = {" + ind + ("," + ind).join(hood_rows) + NL + "    };" + NL + NL
            + "    /** By post level: the lit screens, {centre x, y, z, half size x, y, z, outward normal x, z}. */" + NL
            + "    static final double[][][] SCREENS = {" + ind + ("," + ind).join(screen_rows) + NL + "    };" + NL + NL
            + "    /** The wheels' radius, by part. */" + NL
            + f"    static final double WHEEL_BIG_R = {jnum(W.WHEEL_R['wheel_big'])};" + NL
            + f"    static final double WHEEL_SMALL_R = {jnum(W.WHEEL_R['wheel_small'])};" + NL
            + "}" + NL)


def extra():
    """Files outside models/item this script writes: {path: text} - the particle definitions and MantleLayout.java."""
    out = {}
    for name, n in SPRITES.items():
        out[os.path.join(ASSETS, "particles", name + ".json")] = dump({"textures": [f"colonies_at_war:{name}_{i}" for i in range(n)]})
    out[LAYOUT] = layout_java()
    return out


def png_size(path):
    """(width, height) of a PNG, read from its header, or None."""
    try:
        with open(path, "rb") as fh:
            head = fh.read(24)
        if head[:8] != bytes([137, 80, 78, 71, 13, 10, 26, 10]):
            return None
        return int.from_bytes(head[16:20], "big"), int.from_bytes(head[20:24], "big")
    except OSError:
        return None


def texture_problems():
    """The Mantle wagon's own textures and sprites: there, PNG, the right size; the screen animated."""
    bad = []
    for t in MANTLE_TEXTURES:
        size = png_size(os.path.join(ASSETS, "textures", "block", t + ".png"))
        want = (16, 320) if t == "mantle_screen" else (16, 16)
        if size != want:
            bad.append(f"textures/block/{t}.png is {size}, not {want}")
    meta = os.path.join(ASSETS, "textures", "block", "mantle_screen.png.mcmeta")
    try:
        frames = json.load(open(meta, encoding="utf-8"))["animation"]["frames"]
        if sorted({f["index"] for f in frames}) != list(range(20)):
            bad.append("mantle_screen.png.mcmeta does not show the 20 frames")
    except (OSError, ValueError, KeyError, TypeError):
        bad.append("mantle_screen.png.mcmeta is missing or broken")
    own = [f for f in os.listdir(os.path.join(ASSETS, "textures", "block")) if f.startswith("mantle") and f.endswith(".png")]
    if len(own) > 6:
        bad.append(f"more than six Mantle textures: {sorted(own)}")
    for name, n in SPRITES.items():
        for i in range(n):
            size = png_size(os.path.join(ASSETS, "textures", "particle", f"{name}_{i}.png"))
            if size is None or size[0] > 16 or size[1] > 16:
                bad.append(f"textures/particle/{name}_{i}.png is {size}")
    return bad


NL = chr(10)


def dump(data):
    """One element a line: readable diffs without a 20,000-line file."""
    head = {k: v for k, v in data.items() if k not in ("elements", "overrides")}
    lines = ["{"]
    parts = [f"  {json.dumps(k)}: {json.dumps(v, separators=(',', ':'))}" for k, v in head.items()]
    if "elements" in data:
        els = ["    " + json.dumps(e, separators=(",", ":")) for e in data["elements"]]
        parts.append('  "elements": [' + NL + ("," + NL).join(els) + NL + "  ]")
    if "overrides" in data:
        ovs = ["    " + json.dumps(o, separators=(",", ":")) for o in data["overrides"]]
        parts.append('  "overrides": [' + NL + ("," + NL).join(ovs) + NL + "  ]")
    return "{" + NL + ("," + NL).join(parts) + NL + "}" + NL


def build():
    """Every file this script writes: {file name: text}."""
    files = {}
    overrides = []
    for style in sorted(FRONT_Z):
        for pose in (0, 1):
            for lv, m in drawn(style, pose).items():
                name = name_of(style, lv, pose)
                # the shafts are what stands out in front of the wagon itself, and they are low (the check keeps it so)
                assert max(e["to"][2] for e in m.el) == TIP_Z, (name, "the shafts must end at TIP_Z")
                front = max(e["to"][2] for e in m.el if e["to"][1] > 15.0)
                table = FRONT_Z[style][lv]
                assert front - 1.0 <= table <= front + 0.5, (name, "FRONT_Z says", table, "the model says", front)
                for e in m.el:
                    if e["to"][2] > table + 1.0:
                        assert e["to"][1] <= 15.0, (name, "something above the shafts is in front of FRONT_Z", e["from"], e["to"])
                files[name + ".json"] = dump(m.to_json(name))
    import wagon_mantle
    for lv in LEVELS:
        # the Mantle body alone (pose 2), worn while its moving parts ride on the wagon
        files[name_of(MANTLE, lv, 2) + ".json"] = dump(MantleModel(wagon_mantle.body(lv), wagon_mantle.tex()).to_json(name_of(MANTLE, lv, 2)))
    for style in sorted(FRONT_Z):
        for lv in LEVELS:
            for pose in ((0, 1, 2) if style == MANTLE else (0, 1)):
                overrides.append({"predicate": {"custom_model_data": cmd(style, lv, pose)},
                                  "model": "colonies_at_war:item/" + name_of(style, lv, pose)})
    # the Mantle wagon's moving parts: one model each, drawn round its pivot, chosen by the part item's custom model data
    part_overrides = []
    for lv in LEVELS:
        for name in wagon_mantle.PARTS:
            els = wagon_mantle.part(lv, name) if name in wagon_mantle.level(lv).parts else []
            if not els:
                continue
            pn = part_name(MANTLE, lv, name)
            files[pn + ".json"] = dump(MantleModel(els, wagon_mantle.tex()).to_json(pn))
            part_overrides.append({"predicate": {"custom_model_data": part_cmd(MANTLE, lv, wagon_mantle.PART_ID[name])},
                                   "model": "colonies_at_war:item/" + pn})
    files["wagon_part.json"] = dump({"credit": "The Mantle wagon's moving parts: a token for the item displays that ride on a Mantle wagon, see tools/make_wagons.py",
                                     "parent": "colonies_at_war:item/" + part_name(MANTLE, 5, "eye_r"), "overrides": part_overrides})
    # the plain item: the level 2 cart standing still; the stack's custom model data picks every other model
    base = {"credit": "The caravan wagon item: a token for the item displays of CaravanWagon.java, see tools/make_wagons.py",
            "parent": "colonies_at_war:item/" + name_of(0, 2, 0), "overrides": overrides}
    files["wagon.json"] = dump(base)
    return files


def java_numbers():
    """TIP_Z, the FRONT_Z table and the BOX table as CaravanWagon.java states them, or None if they are not there yet."""
    if not os.path.exists(JAVA):
        return None
    src = open(JAVA, encoding="utf-8").read()
    tip = re.search(r"static final double TIP_Z = ([0-9.]+);", src)
    table = re.search(r"static final double\[\]\[\] FRONT_Z = \{(.*?)\n\s*\};", src, re.S)
    boxes = re.search(r"static final double\[\]\[\]\[\] BOX = \{(.*?)\n\s*\};", src, re.S)
    if not tip or not table or not boxes:
        return None
    rows = [[float(v) for v in row.split(",")] for row in re.findall(r"\{([^{}]*)\}", table.group(1))]
    leaves = [[float(v) for v in row.split(",")] for row in re.findall(r"\{([^{}]*)\}", boxes.group(1))]
    return float(tip.group(1)), rows, [leaves[i:i + 6] for i in range(0, len(leaves), 6)]


def main():
    files = build()
    if "--check" in sys.argv:
        bad = []
        for name, text in files.items():
            path = os.path.join(OUT, name)
            if not os.path.exists(path) or open(path, encoding="utf-8", newline="").read() != text:
                bad.append(name)
        for name in os.listdir(OUT):
            if name.startswith("wagon") and name not in files:
                bad.append(name + " (not written by this script)")
        for name in sorted(files):
            if name.startswith("wagon_s"):
                json.loads(files[name])
        for style in sorted(FRONT_Z):
            for pose in (0, 1):
                for lv, m in drawn(style, pose).items():
                    # a swap of the wheels must change only the wheels: the same number of pieces, the same bounds
                    assert len(m.el) == len(drawn(style, 0)[lv].el), (style, lv, "the two poses differ in size")
        for path, text in extra().items():
            if not os.path.exists(path) or open(path, encoding="utf-8", newline="").read() != text:
                bad.append(os.path.relpath(path, os.path.join(HERE, "..")))
        bad += texture_problems()
        nums = java_numbers()
        want = (TIP_Z, [[float(v) for v in FRONT_Z[st]] for st in sorted(FRONT_Z)], box_table())
        if nums is None:
            bad.append("CaravanWagon.java: TIP_Z / FRONT_Z / BOX not found")
        elif nums != want:
            bad.append(f"CaravanWagon.java says {nums}, the models say {want}")
        if bad:
            print("make_wagons --check: out of date or inconsistent:", ", ".join(bad))
            print("  run: python tools/make_wagons.py")
            return 1
        print(f"make_wagons --check: {len(files)} files up to date, the Java numbers agree")
        return 0
    os.makedirs(OUT, exist_ok=True)
    for name, text in files.items():
        with open(os.path.join(OUT, name), "w", encoding="utf-8", newline=NL) as fh:
            fh.write(text)
    for path, text in extra().items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline=NL) as fh:
            fh.write(text)
    for problem in texture_problems():
        print("textures:", problem)
    for style in sorted(FRONT_Z):
        print(STYLE_NAMES[style] + ": " + ", ".join(f"level{lv}: {len(m.el)} elements" for lv, m in drawn(style, 0).items()))
    print("written to", os.path.normpath(OUT))
    return 0


if __name__ == "__main__":
    sys.exit(main())
