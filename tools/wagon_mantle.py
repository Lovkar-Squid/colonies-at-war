#!/usr/bin/env python3
"""Style 3 "Mantle" of the caravan wagons (Colonies at War 0.4.1): the wagon is Mantle's cloak - concept 1 "The Hood" with the
screens of concept 2 on levels 4 and 5 and dark wheels, as approved (wagon-design/mantle-final). The designer's generator,
carried over as it was drawn, with three additions for the game:

  * the wheels have a second pose (spokes, glints and hub turned 22.5 degrees, `wheel(..., phase)`), for the still model;
  * every level records where its screens, hood and parts are (`Level.screens`, `Level.hood`), for the server's particles;
  * `still(level, pose)` puts every part together in its resting pose (the still model, caravanWagonEffects=off), and
    `part(level, name)` gives one moving part drawn round its own pivot (see make_wagons.py: the pivot is moved to the
    model centre, so the item display's transformation turns the part about it without a wobble).

    python tools/wagon_mantle.py --textures   rewrites the six textures (and the screen's .mcmeta) under
                                              resources/assets/colonies_at_war/textures/block/ (needs Pillow)

Everything else (the item models, MantleLayout.java) is written by make_wagons.py.

Coordinates: 16 units = 1 block, x = across (centre 8), y = up (ground 0), z = along, FRONT (shafts, hood face) at +z.
Everything stays inside -16..32. Rotated parts use only 22.5-degree steps on one axis.
Parts per level: body (static), glow (static, drawn full bright), eye_l / eye_r, tentacles, wheel_big / wheel_small
(each wheel model exists once and is instanced; centre at (8, R, 8)), and at level 5 the two eyes-on-a-screen panes.
"""
import json
import math
import os
import random

HERE = os.path.dirname(os.path.abspath(__file__))
TEXTURES = os.path.join(HERE, "..", "resources", "assets", "colonies_at_war", "textures", "block")
CX = 8.0
NS = "colonies_at_war:block/"

TEX = dict(
    doak="minecraft:block/blackstone",
    dlog="minecraft:block/smooth_basalt", dlog_t="minecraft:block/smooth_basalt",
    iron="minecraft:block/polished_blackstone", void="minecraft:block/black_concrete",
    cd=NS + "mantle_cloth_dark", ct=NS + "mantle_cloth_teal", eye=NS + "mantle_eye", glow=NS + "mantle_glow",
    skin=NS + "mantle_skin", scr=NS + "mantle_screen",
)
FACES = ("north", "south", "east", "west", "up", "down")
NORMALS = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0),
           "down": (0, -1, 0)}


# ------------------------------------------------------------------------------------------------
# textures (six own ones, 16x16, brand colours; screen is an animated strip)
# ------------------------------------------------------------------------------------------------
def _cloth(base, light, dark, thread, tp, seed):
    from PIL import Image
    r = random.Random(seed)
    im = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            c = base
            if (x + y) % 2 == 0:
                c = tuple((a * 2 + b) // 3 for a, b in zip(base, light))
            if (x * 5 + 3) % 16 < 2 or (x * 7 + y // 5) % 11 == 0:
                c = tuple((a + b) // 2 for a, b in zip(c, dark))      # fold streaks
            j = r.randint(-2, 2)
            c = tuple(max(0, min(255, v + j)) for v in c)
            if r.random() < tp:
                c = thread
            im.putpixel((x, y), c)
    return im


def make_textures(d=TEXTURES):
    """The six textures, 16x16 in the house palette (the screen an animated strip of 20 frames). Needs Pillow."""
    from PIL import Image
    os.makedirs(d, exist_ok=True)
    _cloth((5, 15, 13), (9, 26, 22), (2, 7, 6), (14, 44, 36), 0.025, 1).save(os.path.join(d, "mantle_cloth_dark.png"))
    _cloth((7, 29, 24), (11, 41, 34), (4, 19, 16), (24, 78, 62), 0.025, 2).save(os.path.join(d, "mantle_cloth_teal.png"))
    # eyes on a screen (also the source of the solid mint core used by the 3D eyes: pixels 3-4 x 7-8)
    im = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), (10, 42, 34) if y % 2 == 0 else (6, 28, 23))
    for cxe in (4.0, 12.0):
        for y in range(16):
            for x in range(16):
                dd = math.hypot(x + 0.5 - cxe, y + 0.5 - 8.0)
                if 2.3 <= dd <= 3.5:
                    im.putpixel((x, y), (63, 209, 168))
                elif dd < 2.3:
                    im.putpixel((x, y), (212, 238, 206) if dd < 1.6 else (126, 226, 186))
    im.save(os.path.join(d, "mantle_eye.png"))
    # glow: glow green with a light dither
    r = random.Random(3)
    im = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (63, 209, 168) if (x + y) % 2 else (86, 220, 180)
            if r.random() < 0.06:
                c = (184, 255, 217)
            im.putpixel((x, y), c)
    im.save(os.path.join(d, "mantle_glow.png"))
    # tentacle skin: dark teal, mint suckers
    r = random.Random(4)
    im = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (13, 50, 40)
            if y % 4 == 0:
                c = (9, 38, 31)
            if x in (0, 15):
                c = (6, 30, 25)
            if (x + y) % 5 == 0:
                c = (19, 68, 55)
            im.putpixel((x, y), tuple(max(0, v + r.randint(-3, 3)) for v in c))
    for (sx, sy) in ((2, 1), (10, 5), (2, 9), (10, 13), (6, 13), (6, 5)):
        for dx in (0, 1):
            for dy in (0, 1):
                im.putpixel((sx + dx, sy + dy), (126, 226, 186) if dx == dy == 0 else (44, 120, 96))
    im.save(os.path.join(d, "mantle_skin.png"))
    # CRT code screen: animated strip of 20 frames (scroll, scan band, two glitches, a dim flicker), 60-tick loop
    NB, DT, GL, TM, LM, MN = (4, 14, 12), (10, 42, 34), (63, 209, 168), (126, 226, 186), (184, 255, 217), (212, 238, 206)
    mx = lambda a_, b_, t_: tuple(int(round(a_[i] + (b_[i] - a_[i]) * t_)) for i in range(3))
    r = random.Random(314)
    lines = []
    for _ in range(8):
        segs, x = [], r.choice([1, 1, 2, 3])
        while x < 14:
            ln = min(r.choice([2, 2, 3, 3, 4, 5, 6]), 15 - x)
            if ln <= 0:
                break
            segs.append((x, ln, r.choices([TM, GL, LM], [5, 3, 3])[0]))
            x += ln + r.choice([1, 1, 2])
        lines.append(segs)

    def frame(step, roll=None, glitch=None, dim=False):
        f = Image.new("RGB", (16, 16))
        px = f.load()
        for y in range(16):
            for x in range(16):
                px[x, y] = DT if y % 2 == 0 else mx(DT, NB, 0.4)
        for slot in range(5):
            y = 3 * slot + 1
            for (x, ln, col) in lines[(slot + step // 2) % 8]:
                for dx in range(ln):
                    if slot == 4 and step % 2 == 0 and dx >= max(1, ln // 2):
                        continue
                    px[x + dx, y] = col
                    px[x + dx, y + 1] = mx(col, DT, 0.35)
        if step % 4 < 2:
            px[14, 14] = px[14, 15] = MN
        if roll is not None:
            for y in (roll, roll + 1):
                for x in range(16):
                    px[x, y] = mx(px[x, y], LM, 0.4)
        if glitch:
            y0, y1, sh = glitch
            sp = f.copy().load()
            for y in range(y0, y1):
                for x in range(16):
                    px[x, y] = sp[(x - sh) % 16, y]
            for x in range(16):
                px[x, y0] = mx(px[x, y0], LM, 0.55)
        if dim:
            for y in range(16):
                for x in range(16):
                    px[x, y] = mx(px[x, y], NB, 0.55)
        return f
    frs = [frame(i) for i in range(16)] + [frame(5, glitch=(3, 7, 3)), frame(5, glitch=(8, 11, -4)), frame(10, roll=9), frame(12, dim=True)]
    strip = Image.new("RGB", (16, 16 * 20))
    for i, f in enumerate(frs):
        strip.paste(f, (0, 16 * i))
    strip.save(os.path.join(d, "mantle_screen.png"))
    seq = [{"index": 0, "time": 5}] + [{"index": i, "time": 3} for i in range(1, 8)] + [{"index": 16, "time": 3}, {"index": 17, "time": 2}]
    seq += [{"index": i, "time": 3} for i in range(8, 12)] + [{"index": 18, "time": 3}, {"index": 19, "time": 2}]
    seq += [{"index": i, "time": 3} for i in range(12, 16)]
    with open(os.path.join(d, "mantle_screen.png.mcmeta"), "w", encoding="utf-8", newline=chr(10)) as fh:
        json.dump({"animation": {"interpolate": False, "frametime": 3, "frames": seq}}, fh, indent=1)


# ------------------------------------------------------------------------------------------------
# core model
# ------------------------------------------------------------------------------------------------
def _rng(lo, hi):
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

    def box(self, a, b, tex, rot=None, faces=None, frot=None, uv=None):
        a, b = [min(a[i], b[i]) for i in range(3)], [max(a[i], b[i]) for i in range(3)]
        spec = {}
        if isinstance(tex, str):
            tex = {"all": tex}
        for f in FACES:
            t = tex.get(f)
            if t is None and f in ("north", "south", "east", "west"):
                t = tex.get("side")
            if t is None and f == "up":
                t = tex.get("top")
            if t is None and f == "down":
                t = tex.get("bottom", tex.get("top"))
            if t is None:
                t = tex.get("all")
            if t is None or (faces is not None and f not in faces):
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
        erot = rot
        f, rot = {}, {}
        for fc in FACES:
            ax = {"north": "z", "south": "z", "east": "x", "west": "x", "up": "y", "down": "y"}[fc]
            if ax == axis:
                f[fc] = end
            else:
                f[fc] = side
                if axis != "y":
                    rot[fc] = 90
        ln = {"x": abs(b[0] - a[0]), "y": abs(b[1] - a[1]), "z": abs(b[2] - a[2])}[axis]
        uv = {}
        for fc in rot:
            ax = {"north": "z", "south": "z", "east": "x", "west": "x", "up": "y", "down": "y"}[fc]
            dims = [d for d in "xyz" if d != ax and d != axis]
            w = abs({"x": b[0] - a[0], "y": b[1] - a[1], "z": b[2] - a[2]}[dims[0]])
            uv[fc] = [0, 0, min(16, max(w, 0.5)), min(16, max(ln, 0.5))]
        return self.box(a, b, f, frot=rot, uv=uv, rot=erot)

    def used(self):
        return {fs["texture"][1:] for e in self.el for fs in e["faces"].values()}

    def to_json(self, name):
        tex = {n: TEX[n] for n in sorted(self.used())}
        tex["particle"] = TEX["doak"]
        for e in self.el:
            for k in ("from", "to"):
                assert all(-16 <= v <= 32 for v in e[k]), (name, k, e[k])
        return {"credit": "Colonies at War wagon, Mantle concept 1 The Hood: " + name, "textures": tex, "elements": self.el}


def _rot_normal(n, axis, ang):
    x, y, z = n
    c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    if axis == "x":
        y, z = y * c - z * s, y * s + z * c
    elif axis == "y":
        x, z = x * c + z * s, -x * s + z * c
    else:
        x, y = x * c - y * s, x * s + y * c
    return (x, y, z)


def rbar(m, plane, cu, cv, length, thick, e0, e1, direction, out, inn=None, side=None, outward=None):
    """Bar in a plane like B's bar2d (22.5-degree steps); `out` texture goes on the face pointing along `outward`
    (du, dv), `inn` on the opposite face, `side` (default out) elsewhere."""
    d = direction % 180.0
    if d > 90.0:
        d -= 180.0
    if abs(d) <= 45.0:
        horiz, ang = True, d
    else:
        horiz, ang = False, (d - 90.0 if d > 0 else d + 90.0)
    hu, hv = (length / 2, thick / 2) if horiz else (thick / 2, length / 2)
    ang = round(ang / 22.5) * 22.5
    if plane == "xy":
        a, b = (cu - hu, cv - hv, e0), (cu + hu, cv + hv, e1)
        rot = ("z", ang) if ang else None
        o3, skip = (outward[0], outward[1], 0) if outward else None, ("north", "south")
    else:
        a, b = (e0, cv - hv, cu - hu), (e1, cv + hv, cu + hu)
        rot = ("x", -ang) if ang else None
        o3, skip = (0, outward[1], outward[0]) if outward else None, ("east", "west")
    side = side or out
    tex = {f: side for f in FACES}
    if outward and (inn or out != side):
        sc = {}
        for f in FACES:
            if f in skip:
                continue
            n = NORMALS[f]
            if rot:
                n = _rot_normal(n, rot[0], rot[1])
            sc[f] = n[0] * o3[0] + n[1] * o3[1] + n[2] * o3[2]
        fo = max(sc, key=sc.get)
        fi = min(sc, key=sc.get)
        tex[fo] = out
        tex[fi] = inn or side
    elif not outward:
        tex = {f: out for f in FACES}
    return m.box(a, b, tex, rot=rot)


def ngon_apothem_len(R):
    return 2 * R * math.tan(math.radians(11.25))


def arch_shell(m, yc, R, z0, z1, out, inn, thick=1.6, ks=range(0, 9), side=None):
    """Half 16-gon arch (x-y plane), outer apothem R, shell `thick`; `inn` texture faces the inside."""
    a = R - thick / 2
    L = ngon_apothem_len(R) + 0.3
    for k in ks:
        ph = math.radians(22.5 * k)
        rbar(m, "xy", CX + a * math.cos(ph), yc + a * math.sin(ph), L, thick, z0, z1, 22.5 * k + 90, out, inn, side,
             outward=(math.cos(ph), math.sin(ph)))
    return L


def fill_plate(m, z0, z1, R, yc, yb, tex, rows=5):
    """Stepped fill of the arch interior (a flat plate), like B's gable fill."""
    top = yc + R
    m.box((CX - R, yb, z0), (CX + R, yc, z1), tex)
    prev = yc
    for i in range(1, rows + 1):
        y1 = yc + (top - yc) * i / rows
        hw = max(math.sqrt(max(R * R - (y1 - yc) ** 2, 0.0)), R * 0.25)
        m.box((CX - hw, prev, z0), (CX + hw, y1, z1), tex)
        prev = y1


def wheel(m, R, nseg=16, w=3.0, glint=False, hubtex="dlog", phase=0.0):
    """Spoked wheel around (8, R, 8), axle along x. Dark oak rim with an iron tread, 8 spokes, octagonal hub.
    phase 22.5 is the second pose of the still model: rim, spokes, glints, hub and studs turned 22.5 degrees about the axle."""
    xc, zc = CX, 8.0
    t = 2.0
    a = R - t / 2
    step = 360.0 / nseg
    L = 2 * R * math.tan(math.radians(step / 2)) + 0.5
    x0, x1 = xc - w / 2, xc + w / 2
    for k in range(nseg):
        ph = math.radians(step * k + phase)
        rbar(m, "yz", zc + a * math.cos(ph), R + a * math.sin(ph), L, t, x0, x1, step * k + phase + 90, "iron", "doak", "doak",
             outward=(math.cos(ph), math.sin(ph)))
    if glint:     # thin mint glint on the rim: a lit band in the middle of the tread, 8 short pieces
        ga = R + 0.12
        GL = 2 * R * math.tan(math.radians(11.25)) + 0.2
        for k in range(8):
            ph = math.radians(45.0 * k + 22.5 + phase)
            rbar(m, "yz", zc + ga * math.cos(ph), R + ga * math.sin(ph), GL, 0.5, xc - 0.45, xc + 0.45, 45.0 * k + 22.5 + phase + 90,
                 "glow", outward=None)
    sw = [1.3, 1.5, 1.7, 1.9]
    for i, psi in enumerate((0, 45, 90, 135)):
        rbar(m, "yz", zc, R, 2 * (a - 0.4), 1.5, xc - sw[i] / 2, xc + sw[i] / 2, psi + phase, "doak")
    hw = 4.4
    # the hub: a square log and the same square turned 45 degrees (turned once more by the phase; 67.5 is -22.5 for a square)
    turn = ("x", phase) if phase else None
    m.log((xc - hw / 2, R - 2.0, zc - 2.0), (xc + hw / 2, R + 2.0, zc + 2.0), "x", hubtex, hubtex + "_t", rot=turn)
    m.box((xc - hw / 2 + 0.25, R - 1.9, zc - 1.9), (xc + hw / 2 - 0.25, R + 1.9, zc + 1.9), hubtex,
          rot=("x", 45 if not phase else phase - 45.0))
    for sgn in (-1, 1):       # hub studs: iron, or mint at the top level
        xo = xc + sgn * hw / 2
        xa, xb = sorted((xo - sgn * 0.2, xo + sgn * 0.9))
        m.box((xa, R - 1.3, zc - 1.3), (xb, R + 1.3, zc + 1.3), "glow" if glint else "iron", rot=turn)


# ------------------------------------------------------------------------------------------------
# parts
# ------------------------------------------------------------------------------------------------
BEND = [0, 0, 0, -22.5, -22.5, 0, 22.5, 45, 45]


def tentacle(m, rx, ry, rz, n, sl, w0, w1, sign=1, k0=0, k1=None, lit_tip=False):
    """Segments k0..k1-1 of a tentacle hanging from its root (rx, ry, rz): tapering cubes of skin turned in 22.5-degree
    steps (slow S-bend, hook at the tip; sign mirrors it). Returns the joint (top centre of segment k1) for a second part.
    lit_tip puts a small mint glow cap round the end of the hook (the reaching tentacle, so it reads against the dark)."""
    k1 = n if k1 is None else k1
    pat = BEND[len(BEND) - n:]
    px, py = rx, ry
    joint = None
    for i in range(n):
        th = pat[i] * sign
        w = w0 + (w1 - w0) * i / max(n - 1, 1)
        if k0 <= i < k1:
            rot = ("z", th, [px, py, rz]) if th else None
            m.box((px - w / 2, py - sl - 0.15, rz - w / 2), (px + w / 2, py, rz + w / 2), "skin", rot=rot)
            if lit_tip and i == n - 1:
                c = w / 2 + 0.1
                m.box((px - c, py - sl - 0.3, rz - c), (px + c, py - sl + 0.7, rz + c), "glow", rot=rot)
        if i == k1 - 1 or i == k1:
            pass
        r = math.radians(th)
        px, py = px + sl * math.sin(r), py - sl * math.cos(r)
        if i + 1 == k1:
            joint = (px, py, rz)
    return joint


def eye(m, x, y, z, w, h=1.8, depth=0.7):
    """Two pale mint eyes: a stepped almond (core + two caps) with a dim halo behind it. Centre at (x, y), front face at z+depth."""
    core = {f: [3, 7, 5, 9] for f in FACES}          # solid pale-mint corner of mantle_eye.png
    m.box((x - w / 2, y - h / 2, z), (x + w / 2, y + h / 2, z + depth), "eye", uv=core)
    m.box((x - w * 0.32, y + h / 2, z), (x + w * 0.32, y + h / 2 + 0.8, z + depth - 0.1), "eye", uv=core)
    m.box((x - w * 0.32, y - h / 2 - 0.8, z), (x + w * 0.32, y - h / 2, z + depth - 0.1), "eye", uv=core)


def crt(body, glow, x, y, z, sgn, s=1.0):
    """Small CRT monitor lamp: iron case with a tapering back, code screen (full bright) on the front (+z)."""
    w, h, d = 4.6 * s, 4.2 * s, 3.2 * s
    body.box((x - w / 2, y, z - d / 2), (x + w / 2, y + h, z + d / 2), "cd")
    body.box((x - w / 2 + 0.7, y + 0.6, z - d / 2 - 1.6), (x + w / 2 - 0.7, y + h - 0.6, z - d / 2), "cd")
    glow.box((x - w / 2 + 0.55, y + 0.55, z + d / 2), (x + w / 2 - 0.55, y + h - 0.55, z + d / 2 + 0.12), {"south": "scr"},
             faces=("south",), uv={"south": [0, 0, 16, 16]})
    # the lit screen, for the server's sparks: centre, half sizes, outward normal (x, z)
    return (x, y + h / 2, z + d / 2 + 0.12, w / 2 - 0.55, h / 2 - 0.55, 0.0, 0.0, 1.0)


def shelf_crt(body, glow, sgn, edge, y, z, s=1.0):
    """CRT lamp on an iron shelf that grows out of the cloak's cheek (edge = half-width of the cloak there)."""
    w = 4.6 * s
    cxm = CX + sgn * (edge + 2.4)
    xa, xb = sorted((CX + sgn * (edge - 0.3), cxm + sgn * (w / 2 + 0.3)))
    body.box((xa, y - 1.0, z - 2.3), (xb, y, z + 2.3), "iron")
    return crt(body, glow, cxm, y, z, sgn, s)


def screen_panel(lv, sgn, xin, xout, z0, z1, y0, y1, cols, rows, skip=(), eyes=None):
    """A panel of small flat code screens on the side of the cloak (full bright glow part), dark frame in the body.
    eyes=(col,row): returns the info for a thin eyes pane over that screen."""
    m, g = lv.part("body"), lv.part("glow")
    xa, xb = sorted((CX + sgn * xin, CX + sgn * xout))
    m.box((xa, y0, z0), (xb, y1, z1), "cd")
    face = "east" if sgn > 0 else "west"
    cw, ch, mg = (z1 - z0) / cols, (y1 - y0) / rows, 0.4
    xs = CX + sgn * (xout + 0.1)
    info = None
    # the whole panel, for the server's glyphs and sparks: centre, half sizes, outward normal (x, z)
    lv.screens.append((xs, (y0 + y1) / 2, (z0 + z1) / 2, 0.0, (y1 - y0) / 2 - mg, (z1 - z0) / 2 - mg, float(sgn), 0.0))
    for r in range(rows):
        for c in range(cols):
            if (c, r) in skip:
                continue
            za, zb = z0 + c * cw + mg, z0 + (c + 1) * cw - mg
            ya, yb_ = y0 + r * ch + mg, y0 + (r + 1) * ch - mg
            xa2, xb2 = sorted((CX + sgn * xout, xs))
            uv = [16, 0, 0, 16] if (c + r) % 2 else [0, 0, 16, 16]
            g.box((xa2, ya, za), (xb2, yb_, zb), {face: "scr"}, faces=(face,), uv={face: uv})
            if eyes == (c, r):
                info = (face, xs, ya, yb_, za, zb)
    return info


def eyes_pane(lv, name, info, sgn):
    face, xs, ya, yb_, za, zb = info
    p = lv.part(name)
    xa, xb = sorted((xs, xs + sgn * 0.06))
    p.box((xa, ya, za), (xb, yb_, zb), {face: "eye"}, faces=(face,), uv={face: [0, 0, 16, 16]})
    lv.add(name, pivot=[xs, (ya + yb_) / 2, (za + zb) / 2], hidden=True)


def hem_strips(m, side, z0, z1, n, ybot, ytop, xo_fn, thick=1.15, varied=(0.0, 1.0, 0.4, 1.4, 0.2, 0.9, 0.6)):
    """Scalloped hem of the cloak along a side (side +1/-1) from z0 to z1: n strips of dark/teal cloth, uneven length."""
    dz = (z1 - z0) / n
    for i in range(n):
        za, zb = z0 + i * dz, z0 + (i + 1) * dz - 0.15
        zm = (za + zb) / 2
        xo = xo_fn(zm)
        yb = ybot + varied[i % len(varied)]
        t = "ct" if i % 2 else "cd"
        xa, xbb = sorted((CX + side * (xo - thick), CX + side * (xo + 0.25)))
        m.box((xa, yb, za), (xbb, ytop, zb), t)


# ------------------------------------------------------------------------------------------------
# a level
# ------------------------------------------------------------------------------------------------
def chassis2(m, bw, wz):
    """Two-wheel cart running gear (floor top at y=17)."""
    L, R = CX - bw, CX + bw
    wx = 7.3
    m.log((CX - wx - 1.2, 7.0, wz - 1), (CX + wx + 1.2, 9.0, wz + 1), "x", "dlog", "dlog_t")
    for xo in (L, R - 2.0):
        m.log((xo, 13.5, -9), (xo + 2.0, 16.0, 19), "z", "dlog", "dlog_t")
        m.box((xo, 9.0, wz - 1.2), (xo + 2.0, 13.5, wz + 1.2), "doak")
        for z in (-6.5, 1.0, 9.0, 16.0):
            m.box((xo - 0.25, 13.3, z - 0.5), (xo + 2.25, 16.2, z + 0.5), "iron")
    m.box((L, 13.6, -4.5), (R, 15.4, -3.0), "doak")
    m.box((L, 13.6, 11.5), (R, 15.4, 13.0), "doak")
    m.box((L + 0.25, 16.0, -8.0), (R - 0.25, 17.0, 16.0), "doak")
    return wx


def chassis4(m, bw, rear_z, front_z, Rr, Rf, z0, z1, w):
    L, R = CX - bw, CX + bw
    wx = bw + 0.8 + w / 2
    m.log((CX - wx, Rr - 1.0, rear_z - 1), (CX + wx, Rr + 1.0, rear_z + 1), "x", "dlog", "dlog_t")
    m.log((CX - wx, Rf - 1.0, front_z - 1), (CX + wx, Rf + 1.0, front_z + 1), "x", "dlog", "dlog_t")
    for xo in (L, R - 2.0):
        m.log((xo, 13.5, z0), (xo + 2.0, 16.0, z1), "z", "dlog", "dlog_t")
        for z in (z0 + 2.0, (z0 + z1) / 2 - 1, z1 - 1.5):
            m.box((xo - 0.25, 13.3, z - 0.5), (xo + 2.25, 16.2, z + 0.5), "iron")
    m.log((CX - 1.0, 11.0, rear_z + 1), (CX + 1.0, 13.0, front_z - 1), "z", "dlog", "dlog_t")
    for z, ybot in ((rear_z, Rr + 1.0), (front_z, Rf + 1.0)):
        m.box((L + 0.5, ybot, z - 1.4), (R - 0.5, ybot + 1.5, z + 1.4), "doak")
        for xo in (L, R - 2.0):
            m.box((xo, ybot + 1.5, z - 1.3), (xo + 2.0, 13.5, z + 1.3), "doak")
    m.box((L + 0.25, 16.0, z0), (R - 0.25, 17.0, z1), "doak")
    return wx


def shaft_pair(m, y, z0, z1, xs=(5.2, 10.8), w=1.7):
    for x in xs:
        m.log((x - w / 2, y, z0), (x + w / 2, y + 1.9, z1), "z", "dlog", "dlog_t")
        m.box((x - w / 2 - 0.25, y - 0.25, z1 - 1.0), (x + w / 2 + 0.25, y + 2.15, z1), "iron")
    zc = z1 - 5
    m.log((xs[0], y + 0.1, zc), (xs[1], y + 1.8, zc + 1.6), "x", "doak", "doak")


def pole_pair(m, y, z0, z1, w=1.9):
    m.log((CX - w / 2, y, z0), (CX + w / 2, y + 1.9, z1), "z", "dlog", "dlog_t")
    zb = z1 - 4.5
    m.log((CX - 7.5, y + 0.15, zb), (CX + 7.5, y + 1.75, zb + 1.6), "x", "doak", "doak")
    for sgn in (-1, 1):
        m.box((CX + sgn * 7.5 - (0.5 if sgn > 0 else -0.5), y - 0.2, zb - 0.2),
              (CX + sgn * 7.5 + (0.6 if sgn > 0 else -0.6), y + 2.0, zb + 1.8), "iron")
    m.box((CX - w / 2 - 0.3, y - 0.3, z1 - 3.0), (CX + w / 2 + 0.3, y + 2.2, z1 - 1.8), "iron")
    m.box((CX - w / 2 - 0.25, y - 0.25, z1 - 1.0), (CX + w / 2 + 0.25, y + 2.15, z1), "iron")


class Level:
    def __init__(self, n):
        self.n = n
        self.parts = {}           # name -> Model
        self.inst = []            # manifest entries
        self.screens = []         # lit screens: (cx, cy, cz, hx, hy, hz, nx, nz), drawing units
        self.hood = None          # (z0, z1, yc, R, top): the cloak's length, the centre and radius of its widest arch, its top

    def part(self, name):
        if name not in self.parts:
            self.parts[name] = Model()
        return self.parts[name]

    def add(self, name, **kw):
        d = {"name": name, "file": f"level{self.n}" + ("" if name == "body" else "_" + kw.pop("file", name)) + ".json"}
        d.update(kw)
        self.inst.append(d)


def hood(lv, slices, yb, thick, rim_thick, eye_w, eye_dy, eye_x, visor=0.0, ridge=True, ridge_wh=(2.2, 1.6), seam="none", plate_gap=2.5, eye_h=1.8):
    """The cloak: arch slices (z0, z1, R, yc, colour), a deep front rim with a void behind it, the two eyes on the void
    plate, ridge seam on top. Returns (R_at function, front rim R, yc, plate z)."""
    m, g = lv.part("body"), lv.part("glow")
    for (z0, z1, R, yc, col) in slices[:-1]:
        arch_shell(m, yc, R, z0, z1, col, "cd", thick)
        L = ngon_apothem_len(R) + 0.3
        for sgn in (-1, 1):
            xa, xb = sorted((CX + sgn * (R - thick), CX + sgn * R))
            if yc - L / 2 > yb + 0.05:
                m.box((xa, yb, z0), (xb, yc - L / 2 + 0.05, z1), {"all": col, "west" if sgn > 0 else "east": "cd"})
    R_at = lambda z: next((s_[2] for s_ in slices if s_[0] - 1e-6 <= z <= s_[1] + 1e-6), slices[-1][2])
    z0, z1, Rr_, ycr, col = slices[-1]
    arch_shell(m, ycr, Rr_, z0, z1, col, "void", rim_thick)
    L = ngon_apothem_len(Rr_) + 0.3
    for sgn in (-1, 1):
        xa, xb = sorted((CX + sgn * (Rr_ - rim_thick), CX + sgn * Rr_))
        m.box((xa, yb, z0), (xb, ycr - L / 2 + 0.05, z1), {"all": col, "west" if sgn > 0 else "east": "void"})
    zp = z1 - plate_gap
    fill_plate(m, zp - 0.6, zp, Rr_ - rim_thick + 0.1, ycr, yb, "void")
    if visor:
        arch_shell(m, ycr, Rr_ + 0.1, z1, z1 + visor, "ct", "void", rim_thick, ks=range(2, 7))
    # stand-up collar of the cloak under the face
    wi = Rr_ - rim_thick + 0.05
    ytop = ycr - 2.7
    m.box((CX - wi, yb, zp), (CX + wi, ytop, zp + 1.3), "cd")
    m.box((CX - wi, ytop, zp), (CX + wi, ytop + 0.7, zp + 1.5), "ct")
    zr = slices[0][0]
    fill_plate(m, zr, zr + 0.8, slices[0][2] - 0.1, slices[0][3], yb, "cd")
    for nm, sgn in (("eye_l", -1), ("eye_r", 1)):
        e = lv.part(nm)
        ye = ycr + eye_dy
        eye(e, CX + sgn * eye_x, ye, zp, eye_w, h=eye_h)
        lv.add(nm, pivot=[CX + sgn * eye_x, ye, zp + 0.3])
    if ridge:
        for (z0_, z1_, R_, yc_, c_) in slices[1:]:
            t = yc_ + R_
            rw, rh = ridge_wh
            m.box((CX - rw / 2, t - 0.3 - rh, z0_), (CX + rw / 2, t - 0.3, z1_), "ct", rot=("z", 45))
    if seam == "full":
        for (z0_, z1_, R_, yc_, c_) in slices[1:]:
            t = yc_ + R_
            g.box((CX - 0.22, t + 0.3, z0_ + 0.5), (CX + 0.22, t + 0.5, z1_ - 0.5), "glow")
    widest = max(slices, key=lambda s_: s_[2])
    lv.hood = (slices[0][0], slices[-1][1], widest[3], widest[2], max(s_[3] + s_[2] for s_ in slices))
    if seam != "none":
        ks = range(0, 9) if seam == "full" else range(2, 7)
        zf = z1 + (visor if visor else 0.0)
        a = Rr_ + 0.1 - 0.3
        Ls = ngon_apothem_len(Rr_) + 0.2
        for k in ks:
            ph = math.radians(22.5 * k)
            rbar(g, "xy", CX + a * math.cos(ph), ycr + a * math.sin(ph), Ls, 0.4, zf, zf + 0.15, 22.5 * k + 90, "glow")
        if seam == "full":
            for sgn in (-1, 1):
                xa, xb = sorted((CX + sgn * (Rr_ - 0.45), CX + sgn * (Rr_ - 0.05)))
                g.box((xa, yb, z1), (xb, ycr - Ls / 2, z1 + 0.15), "glow")
    return R_at, Rr_, ycr, zp


def tentacles(lv, defs, ry, rz, reach=False):
    """defs: (name, x offset, n, seg length, w0, w1, sign). With reach, 'tent_a' is cut in two (joint at segment 5)."""
    for (nm, dx, nn, sl, w0, w1, sg) in defs:
        x = CX + dx
        if nm == "tent_a" and reach:
            t1, t2 = lv.part("tent_a"), lv.part("tent_a_tip")
            joint = tentacle(t1, x, ry, rz, nn, sl, w0, w1, sg, k0=0, k1=5)
            tentacle(t2, x, ry, rz, nn, sl, w0, w1, sg, k0=5, k1=nn, lit_tip=True)
            lv.add("tent_a", pivot=[x, ry, rz])
            lv.add("tent_a_tip", file="tent_a_tip", pivot=[round(v, 3) for v in joint], parent="tent_a")
        else:
            tentacle(lv.part(nm), x, ry, rz, nn, sl, w0, w1, sg)
            lv.add(nm, pivot=[x, ry, rz])


def build(n):
    lv = Level(n)
    m, g = lv.part("body"), lv.part("glow")
    lv.lamps = []
    yb = 16.6
    if n == 2:
        wx = chassis2(m, 5.0, 4.0)
        shaft_pair(m, 11.6, 0.0, 32.0)
        m.box((5.0, 13.5, -1.0), (11.0, 14.5, 2.0), "doak")
        slices = [(-8, -4, 3.9, 19.2, "cd"), (-4, 0, 4.7, 20.4, "ct"), (0, 5, 5.2, 21.2, "cd"), (5, 10, 5.5, 21.2, "ct"),
                  (10, 16.2, 5.5, 20.8, "cd")]
        R_at, Rr, yc, zp = hood(lv, slices, yb, 1.4, 2.0, eye_w=2.6, eye_dy=-0.4, eye_x=1.9, eye_h=1.6, plate_gap=1.3)
        lv.wheels = [("wheel_big", CX + sx * wx, 4.0) for sx in (-1, 1)]
        m.box((5.0, 17.0, -8.8), (11.0, 21.6, -3.8), "doak")        # strapped crate at the tail
        m.box((4.8, 18.0, -9.0), (11.2, 18.9, -3.6), "iron")
        m.box((4.8, 20.2, -9.0), (11.2, 21.0, -3.6), "iron")
        for sgn in (-1, 1):
            hem_strips(m, sgn, -6.0, 14.0, 6, 14.6, 18.2, lambda z: R_at(z))
        for i, x in enumerate((-3.4, -1.1, 1.1, 3.4)):
            m.box((CX + x - 1.1, 14.9 + (0.5 if i in (1, 2) else 0), 15.0), (CX + x + 1.1, 17.9, 16.3), "ct" if i % 2 else "cd")
        tentacles(lv, (("tent_a", 4.2, 7, 1.5, 2.3, 0.9, 1), ("tent_c", -4.2, 7, 1.5, 2.3, 0.9, -1)), 16.2, 16.3)
        lv.hem = [(CX + dx, 16.3) for dx in (-4, -2, 0, 2, 4)] + [(CX + 5.6, 8.0), (CX - 5.6, 8.0)]
    elif n == 3:
        wx = chassis4(m, 6.0, -7.0, 8.0, 8.0, 6.0, -15.0, 13.0, 3.0)
        shaft_pair(m, 11.6, 4.0, 32.0)
        slices = [(-15, -11, 3.6, 18.6, "cd"), (-11, -6.5, 5.0, 20.4, "ct"), (-6.5, -2, 6.0, 22.0, "cd"), (-2, 2.5, 6.3, 22.4, "ct"),
                  (2.5, 7, 6.1, 22.0, "cd"), (7, 11.5, 6.3, 21.4, "ct"), (11.5, 16.3, 6.3, 21.0, "cd")]
        R_at, Rr, yc, zp = hood(lv, slices, yb, 1.5, 2.2, eye_w=3.0, eye_dy=-0.4, eye_x=2.3, plate_gap=1.4)
        lv.wheels = [("wheel_big", CX + sx * wx, -7.0) for sx in (-1, 1)] + [("wheel_small", CX + sx * wx, 8.0) for sx in (-1, 1)]
        m.box((5.4, 17.0, -14.6), (10.6, 21.2, -10.0), "doak")
        m.box((5.2, 18.0, -14.8), (10.8, 18.8, -9.8), "iron")
        for sgn in (-1, 1):
            hem_strips(m, sgn, -12.5, 14.5, 8, 14.5, 18.2, lambda z: R_at(z))
        for i, x in enumerate((-4.2, -1.4, 1.4, 4.2)):
            m.box((CX + x - 1.3, 14.7 + (0.6 if i in (1, 2) else 0), 15.2), (CX + x + 1.3, 17.9, 16.5), "ct" if i % 2 else "cd")
        lv.screens.append(shelf_crt(m, g, 1, R_at(12.5), 17.4, 12.5))
        lv.lamps = [(CX + 6.3 + 2.4, 19.5, 17.0)]
        tentacles(lv, (("tent_a", 5.0, 8, 1.6, 2.5, 0.9, 1), ("tent_c", -5.0, 8, 1.6, 2.5, 0.9, -1)), 16.2, 16.5)
        lv.hem = [(CX + dx, 16.5) for dx in (-4, -2, 0, 2, 4)] + [(CX + 6.3, 4.0), (CX - 6.3, 4.0)]
    else:
        wx = chassis4(m, 7.0, -7.0, 9.0, 8.0, 6.0, -15.0, 15.0, 3.4)
        pole_pair(m, 11.4, 6.0, 32.0)
        if n == 4:
            slices = [(-15, -11, 4.2, 18.6, "cd"), (-11, -6.5, 5.8, 20.4, "ct"), (-6.5, -1.5, 6.8, 22.2, "cd"), (-1.5, 3.5, 7.2, 22.2, "ct"),
                      (3.5, 8.5, 7.0, 21.6, "cd"), (8.5, 12.4, 7.2, 21.0, "ct"), (12.4, 16.6, 7.2, 20.4, "cd")]
            R_at, Rr, yc, zp = hood(lv, slices, yb, 1.6, 2.4, eye_w=3.2, eye_dy=-0.4, eye_x=2.6, seam="top", plate_gap=1.4)
        else:
            slices = [(-15, -11, 4.6, 19.6, "cd"), (-11, -6.5, 6.2, 21.8, "ct"), (-6.5, -2, 7.2, 23.9, "cd"), (-2, 2.5, 7.4, 23.9, "ct"),
                      (2.5, 7, 7.3, 23.4, "cd"), (7, 11.5, 7.4, 22.6, "ct"), (11.5, 16.4, 7.4, 22.0, "cd")]
            R_at, Rr, yc, zp = hood(lv, slices, yb, 1.6, 2.5, eye_w=3.4, eye_dy=-0.4, eye_x=2.9, seam="full", plate_gap=1.4, ridge_wh=(3.0, 2.0))
        lv.wheels = [("wheel_big", CX + sx * wx, -7.0) for sx in (-1, 1)] + [("wheel_small", CX + sx * wx, 9.0) for sx in (-1, 1)]
        for sgn in (-1, 1):
            hem_strips(m, sgn, -12.5, 14.5, 7 if n == 5 else 9, 14.3, 18.2, lambda z: R_at(z))
        for i, x in enumerate((-5.0, -2.5, 0.0, 2.5, 5.0)):
            m.box((CX + x - 1.4, 14.6 + (0.6 if i in (1, 3) else 0), 15.2), (CX + x + 1.4, 17.9, 16.6), "ct" if i % 2 else "cd")
        if n == 4:      # a row of four small screens under the hood's side edge
            for sgn in (-1, 1):
                screen_panel(lv, sgn, 6.9, 7.45, -1.0, 12.0, 17.8, 20.6, 4, 1)
            lv.lamps += [(CX + sgn * 8.6, 19.2, zz) for sgn in (-1, 1) for zz in (2.0, 9.0)]
        else:           # L5: a wall of screens on each side, two rows of five; eyes now and then on one of them
            for sgn in (-1, 1):
                info = screen_panel(lv, sgn, 7.0, 7.75, -6.5, 14.5, 17.6, 23.4, 5, 2, eyes=(2, 1))
                eyes_pane(lv, "eyes_screen_r" if sgn > 0 else "eyes_screen_l", info, sgn)
            lv.lamps += [(CX + sgn * 9.0, yy, zz) for sgn in (-1, 1) for zz in (-3.0, 4.0, 11.0) for yy in (19.2, 22.0)]
            lv.screens.append(crt(m, g, CX, 14.7, 18.0, 1, 0.8))       # the chest clasp: a dark case with a lit screen
            lv.lamps.append((CX, 17.0, 21.0))
        tl = [("tent_a", 5.6, 9, 1.7, 2.7, 1.0, 1), ("tent_c", -5.6, 9, 1.7, 2.7, 1.0, -1)]
        if n == 5:
            tl += [("tent_b", 3.2, 6, 1.7, 2.3, 0.9, 1), ("tent_d", -3.2, 6, 1.7, 2.3, 0.9, -1)]
        tentacles(lv, tl, 16.2, 16.6, reach=True)
        lv.hem = [(CX + dx, 16.6) for dx in (-5, -2.5, 0, 2.5, 5)] + [(CX + 7.4, 2.0), (CX - 7.4, 2.0), (CX + 7.4, -8.0)]
    big = lv.part("wheel_big")
    wheel(big, 8.0, 16, w=3.4 if n >= 4 else 3.0, glint=(n == 5))
    if n >= 3:
        wheel(lv.part("wheel_small"), 6.0, 8, w=3.4 if n >= 4 else 3.0, glint=(n == 5))
    return lv


# ------------------------------------------------------------------------------------------------
# for the game: the parts, the still model, where things are
# ------------------------------------------------------------------------------------------------
# Every moving part's number (MantleLayout.java and the part item's custom model data use the same ones).
PARTS = ["glow", "eye_l", "eye_r", "tent_a", "tent_a_tip", "tent_b", "tent_c", "tent_d", "wheel_big", "wheel_small",
         "eyes_screen_l", "eyes_screen_r"]
PART_ID = {n: i + 1 for i, n in enumerate(PARTS)}
WHEEL_R = {"wheel_big": 8.0, "wheel_small": 6.0}
_BUILT = {}


def level(n):
    """The level as drawn (built once)."""
    if n not in _BUILT:
        _BUILT[n] = build(n)
    return _BUILT[n]


def wheel_model(n, kind, phase=0.0):
    m = Model()
    if kind == "wheel_big":
        wheel(m, 8.0, 16, w=3.4 if n >= 4 else 3.0, glint=(n == 5), phase=phase)
    else:
        wheel(m, 6.0, 8, w=3.4 if n >= 4 else 3.0, glint=(n == 5), phase=phase)
    return m


def shifted(els, d):
    """Elements moved by d (from, to and rotation origin)."""
    out = []
    for e in els:
        e = json.loads(json.dumps(e))
        for k in ("from", "to"):
            e[k] = [round(e[k][i] + d[i], 3) for i in range(3)]
        if "rotation" in e:
            e["rotation"]["origin"] = [round(e["rotation"]["origin"][i] + d[i], 3) for i in range(3)]
        out.append(e)
    return out


def instances(n):
    """Every moving part of a level as it is placed: (name, pivot in drawing units, parent or None). A wheel model is placed
    once per wheel (wheel_big twice, wheel_small twice from level 3), centred on its axle."""
    lv = level(n)
    out = [("glow", [CX, 8.0, 8.0], None)] if lv.part("glow").el else []
    for d in lv.inst:
        out.append((d["name"], [round(v, 3) for v in d["pivot"]], d.get("parent")))
    for (kind, x, z) in lv.wheels:
        out.append((kind, [round(x, 3), WHEEL_R[kind], round(z, 3)], None))
    return out


def tex():
    return dict(TEX)


def body(n):
    """The cloak, the cart and everything that never moves or glows: the wagon display's own model when the parts ride on it."""
    return list(level(n).part("body").el)


def part(n, name):
    """One moving part, drawn round its pivot: the pivot moved to the model centre (8, 8, 8). The glow is not moved (it never
    turns: its display has no transformation but the full brightness)."""
    lv = level(n)
    if name == "glow":
        return list(lv.part("glow").el)
    if name in WHEEL_R:
        R = WHEEL_R[name]
        return shifted(lv.part(name).el, (0.0, 8.0 - R, 0.0))
    pv = next(p for (nm, p, _) in instances(n) if nm == name)
    return shifted(lv.part(name).el, (8.0 - pv[0], 8.0 - pv[1], 8.0 - pv[2]))


def still(n, pose):
    """The whole wagon in its resting pose (tentacles hanging, eyes open, no eyes on the screens), with the wheels in pose 0 or 1:
    the model a Mantle wagon wears with caravanWagonEffects=off, and its icon in the Wagon tab."""
    lv = level(n)
    els = list(lv.part("body").el) + list(lv.part("glow").el)
    for d in lv.inst:
        if d.get("hidden"):
            continue
        els += lv.part(d["name"]).el
    for (kind, x, z) in lv.wheels:
        els += shifted(wheel_model(n, kind, 22.5 * pose).el, (x - CX, 0.0, z - 8.0))
    return els


def screens(n):
    return list(level(n).screens)


def hood_of(n):
    return level(n).hood


def main():
    import sys
    if "--textures" in sys.argv:
        make_textures()
        print("textures written to", os.path.normpath(TEXTURES))
        return
    for n in (2, 3, 4, 5):
        print(f"level{n}: still {len(still(n, 0))} elements, body {len(body(n))}, parts " +
              ", ".join(f"{nm} {len(part(n, nm))}" for nm in PARTS if nm in level(n).parts))


if __name__ == "__main__":
    main()
