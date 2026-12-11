"""Style C "Painted" of the caravan wagons (Colonies at War 0.4.1): the designer's generator (wagon-design/c), carried over
as it was drawn, with one addition: the wheel pose (the spokes and the hub turned 22.5 degrees, see Model.wheel).

Axes as the designer drew it: x = width (centre x=8), y = up, z = length. The FRONT (where the animals are harnessed) is -z,
which is how the finished model has to face (see make_wagons.py: the item display turns a model half a round), so make_wagons.py
takes the pieces back half a round into the frame it draws in and turns them out again once, with everything else:
levels(pose, turn) does the first half, `turn` being make_wagons.turned.
Units: 16 = one block, every cube inside -16..32.
"""
import math

FACE_AX = {"north": ("x", "y"), "south": ("x", "y"), "west": ("z", "y"),
           "east": ("z", "y"), "up": ("x", "z"), "down": ("x", "z")}
AX = {"x": 0, "y": 1, "z": 2}
NORMAL_AX = {"north": "z", "south": "z", "west": "x", "east": "x", "up": "y", "down": "y"}

# palette ---------------------------------------------------------------
RED = "red_terracotta"          # painted deep red
GREEN = "green_terracotta"      # painted deep green
OCHRE = "yellow_terracotta"     # painted ochre / yellow
CREAM = "sandstone_top"         # cream plaster / linen
TIM = "dark_oak_planks"         # dark timber, as on the Caravan Post
WOOD = "spruce_planks"          # lighter boards
GOLD = "gold_block"
CANVAS = "sandstone_top"


def rnd(v):
    return round(v + 0.0, 3)


class Model:
    def __init__(self, name):
        self.name = name
        self.els = []
        self.tex = {}

    def T(self, t):
        self.tex[t] = "minecraft:block/" + t
        return "#" + t

    # ---- primitives ----------------------------------------------------
    def box(self, a, b, tex, grain=None, rot=None, skip=(), faces=None, fit=()):
        """a, b: opposite corners. tex: texture name or dict (face names, 'sides', 'ends', 'all').
        grain: axis the wood grain runs along ('x','y','z') for log-like textures.
        rot: (axis, angle[, origin]). faces: explicit face dict overriding everything."""
        lo = [min(p, q) for p, q in zip(a, b)]
        hi = [max(p, q) for p, q in zip(a, b)]
        a, b = lo, hi
        el = {"from": [rnd(v) for v in a], "to": [rnd(v) for v in b]}
        for v in a + b:
            assert -16 <= v <= 32, ("out of range", a, b)
        if rot:
            axis, ang = rot[0], rot[1]
            assert ang in (-45, -22.5, 0, 22.5, 45), ang
            origin = rot[2] if len(rot) > 2 else [(a[i] + b[i]) / 2 for i in range(3)]
            el["rotation"] = {"origin": [rnd(v) for v in origin], "axis": axis, "angle": ang}
        if faces is None:
            faces = {}
            for f in ("north", "south", "east", "west", "up", "down"):
                if f in skip:
                    continue
                ft = self._face_tex(tex, f, grain)
                ua, va = FACE_AX[f]
                su = b[AX[ua]] - a[AX[ua]]
                sv = b[AX[va]] - a[AX[va]]
                rotq = 0
                if grain and grain == ua and grain != va:
                    rotq = 90
                    su, sv = sv, su
                su, sv = min(su, 16), min(sv, 16)
                if su <= 0 or sv <= 0:
                    continue
                u0 = 0.0
                v0 = 0.0
                if f in fit:
                    su = sv = 16
                fd = {"uv": [rnd(u0), rnd(v0), rnd(u0 + su), rnd(v0 + sv)], "texture": self.T(ft)}
                if rotq:
                    fd["rotation"] = rotq
                faces[f] = fd
        else:
            faces = {f: {"uv": d["uv"], "texture": self.T(d["tex"])} for f, d in faces.items()}
        el["faces"] = faces
        self.els.append(el)
        return el

    def _face_tex(self, tex, face, grain):
        if isinstance(tex, str):
            return tex
        if face in tex:
            return tex[face]
        if grain and NORMAL_AX[face] == grain and "ends" in tex:
            return tex["ends"]
        if "sides" in tex:
            return tex["sides"]
        if "all" in tex:
            return tex["all"]
        raise KeyError((tex, face))

    def seg(self, axis, ca, cb, alpha, L, t, e0, e1, tex, grain=None):
        """A slab in the plane perpendicular to `axis`, centre (ca, cb), long side at angle alpha
        (degrees from the +a axis towards +b), length L, thickness t, spanning e0..e1 along `axis`.
        axis 'x': plane (a, b) = (z, y).  axis 'z': plane (a, b) = (x, y)."""
        al = alpha % 180
        if al > 90:
            al -= 180
        if abs(al) <= 45:
            dA, dB, delta = L, t, al
        else:
            dA, dB = t, L
            delta = al - 90 if al > 0 else al + 90
        theta = -delta if axis == "x" else delta
        a0, a1 = ca - dA / 2, ca + dA / 2
        b0, b1 = cb - dB / 2, cb + dB / 2
        if axis == "x":
            lo, hi = (e0, b0, a0), (e1, b1, a1)
            origin = ((e0 + e1) / 2, cb, ca)
        else:
            lo, hi = (a0, b0, e0), (a1, b1, e1)
            origin = (ca, cb, (e0 + e1) / 2)
        rot = (axis, theta, origin) if theta else None
        return self.box(lo, hi, tex, grain=grain, rot=rot)

    def path(self, axis, start, segs, t, e0, e1, tex, overlap=0.6, grain=None):
        a, b = start
        for alpha, L in segs:
            c, s = math.cos(math.radians(alpha)), math.sin(math.radians(alpha))
            self.seg(axis, a + L / 2 * c, b + L / 2 * s, alpha, L + overlap, t, e0, e1, tex, grain)
            a += L * c
            b += L * s
        return (a, b)

    # ---- composite parts -----------------------------------------------
    def wheel(self, x0, x1, yc, zc, R, rim=OCHRE, spokes=GREEN, hub=TIM, cap=GOLD, rim_t=2.0, spoke_t=1.3, outer=None, diag=True, pose=0):
        """A wheel standing in the y-z plane, thickness x0..x1, outer radius R (axle at yc, zc):
        16 rim slabs (every 22.5 deg), 8 spokes, a square hub and a gold cap. Pose 1 is the same wheel turned 22.5 degrees:
        the spokes, the hub and the cap turn with it (the sixteen rim slabs look the same under that turn)."""
        th = x1 - x0
        rr = R - rim_t / 2
        edge = 2 * rr * math.tan(math.pi / 16)
        for i in range(16):
            phi = i * 22.5
            ca = zc + rr * math.cos(math.radians(phi))
            cb = yc + rr * math.sin(math.radians(phi))
            self.seg("x", ca, cb, phi + 90, edge + rim_t * 0.5, rim_t, x0, x1, rim)
        sx0, sx1 = x0 + th * 0.22, x1 - th * 0.22
        turn = 22.5 * pose
        for al in ((0, 45, 90, 135) if diag else (0, 90)):
            self.seg("x", zc, yc, al + turn, 2 * (rr - rim_t * 0.3), spoke_t, sx0, sx1, spokes)
        hs = max(2.6, R * 0.36)
        hx0, hx1 = x0 - 0.5, x1 + 0.5
        self.seg("x", zc, yc, 22.5 + turn, hs, hs, hx0, hx1, hub)
        cs = hs * 0.5
        rcap = ("x", turn) if pose else None
        if outer == "w":
            self.box((x0 - 0.9, yc - cs / 2, zc - cs / 2), (x0 - 0.45, yc + cs / 2, zc + cs / 2), cap, rot=rcap)
        else:
            self.box((x1 + 0.45, yc - cs / 2, zc - cs / 2), (x1 + 0.9, yc + cs / 2, zc + cs / 2), cap, rot=rcap)

    def lantern(self, cx, y0, cz, s=1.0, chain=0.0):
        """Vanilla lantern drawn at scale s, base at y0; an optional chain of that length above it."""
        L = "lantern"
        bx0, bx1 = cx - 3 * s, cx + 3 * s
        bz0, bz1 = cz - 3 * s, cz + 3 * s
        f = lambda uv: {"tex": L, "uv": uv}
        self.box((bx0, y0, bz0), (bx1, y0 + 7 * s, bz1), None, faces={
            "down": f([0, 9, 6, 15]), "up": f([0, 9, 6, 15]),
            "north": f([0, 2, 6, 9]), "south": f([0, 2, 6, 9]),
            "west": f([0, 2, 6, 9]), "east": f([0, 2, 6, 9])})
        cx0, cx1 = cx - 2 * s, cx + 2 * s
        cz0, cz1 = cz - 2 * s, cz + 2 * s
        self.box((cx0, y0 + 7 * s, cz0), (cx1, y0 + 9 * s, cz1), None, faces={
            "up": f([1, 10, 5, 14]),
            "north": f([1, 0, 5, 2]), "south": f([1, 0, 5, 2]),
            "west": f([1, 0, 5, 2]), "east": f([1, 0, 5, 2])})
        ytop = y0 + 9 * s
        # handle ring: two crossing planes
        for ang, fa, fb in ((45, "north", "south"), (-45, "north", "south")):
            self.box((cx - 1.5 * s, ytop, cz), (cx + 1.5 * s, ytop + 2 * s, cz), None, rot=("y", ang), faces={
                "north": f([14, 1, 11, 3]), "south": f([11, 1, 14, 3])})
        if chain:
            self.hang_chain(cx, ytop + 1.0, cz, chain)

    def hang_chain(self, cx, y0, cz, length):
        f = lambda uv: {"tex": "chain", "uv": uv}
        self.box((cx - 1.5, y0, cz), (cx + 1.5, y0 + length, cz), None, rot=("y", 45), faces={
            "north": f([0, 0, 3, 16]), "south": f([0, 0, 3, 16])})
        self.box((cx, y0, cz - 1.5), (cx, y0 + length, cz + 1.5), None, rot=("y", 45), faces={
            "west": f([3, 0, 6, 16]), "east": f([3, 0, 6, 16])})

    def barrel(self, x0, z0, x1, z1, y0, y1):
        self.box((x0, y0, z0), (x1, y1, z1), {"sides": "barrel_side", "up": "barrel_top", "down": "barrel_top"}, grain="y")

    def sack(self, x0, z0, x1, z1, y0, y1, ang=0, tie="brown_terracotta", wool="sandstone_top"):
        cx, cz = (x0 + x1) / 2, (z0 + z1) / 2
        rot = ("y", ang, (cx, 0, cz)) if ang else None
        self.box((x0, y0, z0), (x1, y1 - 1.2, z1), wool, rot=rot)
        self.box((x0 + 0.9, y1 - 1.2, z0 + 0.9), (x1 - 0.9, y1, z1 - 0.9), wool, rot=rot)
        self.box((x0 + 0.7, y1 - 1.7, z0 + 0.7), (x1 - 0.7, y1 - 1.2, z1 - 0.7), tie, rot=rot)

    def crate(self, x0, z0, x1, z1, y0, y1, ang=0):
        cx, cz = (x0 + x1) / 2, (z0 + z1) / 2
        rot = ("y", ang, (cx, 0, cz)) if ang else None
        self.box((x0, y0, z0), (x1, y1, z1), "composter_side", rot=rot, grain=None)


# ----------------------------------------------------------------------------
# helpers shared by the levels
# ----------------------------------------------------------------------------
LOGD = {"sides": "stripped_dark_oak_log", "ends": "stripped_dark_oak_log_top"}
LOGS = {"sides": "stripped_spruce_log", "ends": "stripped_spruce_log_top"}


def arch_prof(side, half):
    """symmetric arch polyline: `side` = rising segments [(angle, length)], total half width `half`."""
    dx = sum(L * math.cos(math.radians(a)) for a, L in side)
    flat = 2 * (half - dx)
    assert flat >= -0.01, flat
    up = list(side)
    down = [(-a, L) for a, L in reversed(side)]
    segs = up + ([(0, flat)] if flat > 0.01 else []) + down
    rise = sum(L * math.sin(math.radians(a)) for a, L in side)
    return segs, rise


def arch_y_at(segs, start, x):
    a, b = start
    for alpha, L in segs:
        c, s = math.cos(math.radians(alpha)), math.sin(math.radians(alpha))
        if c > 1e-6 and a <= x <= a + L * c + 1e-9:
            return b + (x - a) * s / c
        a += L * c
        b += L * s
    return b


def lunette(m, segs, start, xc, half, ybase, z0, z1, t, tex, step=1.2):
    """infill under an arch (the gable end): vertical slabs up to the roof underside."""
    n = int(round(2 * half / step))
    w = 2 * half / n
    for i in range(n):
        x0 = xc - half + i * w
        xm = x0 + w / 2
        top = min(arch_y_at(segs, start, x0 + 0.05), arch_y_at(segs, start, x0 + w - 0.05)) - t / 2 + 0.25
        if top > ybase + 0.3:
            m.box((x0, ybase, z0), (x0 + w, top, z1), tex)


def side_wall(m, x_in, x_out, z0, z1, y0, y1, tex, holes=()):
    """a wall plate in the y-z plane with rectangular holes (za, zb, ya, yb)."""
    zc = z0
    for za, zb, ya, yb in sorted(holes):
        if za > zc:
            m.box((x_in, y0, zc), (x_out, y1, za), tex)
        if ya > y0:
            m.box((x_in, y0, za), (x_out, ya, zb), tex)
        if yb < y1:
            m.box((x_in, yb, za), (x_out, y1, zb), tex)
        zc = zb
    if zc < z1:
        m.box((x_in, y0, zc), (x_out, y1, z1), tex)


def front_wall(m, z_in, z_out, x0, x1, y0, y1, tex, holes=()):
    """a wall plate in the x-y plane with holes (xa, xb, ya, yb)."""
    xc = x0
    for xa, xb, ya, yb in sorted(holes):
        if xa > xc:
            m.box((xc, y0, z_in), (xa, y1, z_out), tex)
        if ya > y0:
            m.box((xa, y0, z_in), (xb, ya, z_out), tex)
        if yb < y1:
            m.box((xa, yb, z_in), (xb, y1, z_out), tex)
        xc = xb
    if xc < x1:
        m.box((xc, y0, z_in), (x1, y1, z_out), tex)


def frame_x(m, xo, sgn, za, zb, ya, yb, tex=OCHRE, t=0.9, prot=0.5, inner=0.3):
    """window frame on a side wall (outer plane xo, outward direction sgn)."""
    xa, xb = xo - sgn * inner, xo + sgn * prot
    m.box((xa, yb, za - t), (xb, yb + t, zb + t), tex)                     # lintel
    m.box((xa, ya - t, za - t - 0.25), (xb + sgn * 0.15, ya, zb + t + 0.25), tex)   # sill
    m.box((xa, ya, za - t), (xb, yb, za), tex)
    m.box((xa, ya, zb), (xb, yb, zb + t), tex)


def frame_z(m, zo, sgn, xa_, xb_, ya, yb, tex=OCHRE, t=0.9, prot=0.5, inner=0.3):
    za, zb = zo - sgn * inner, zo + sgn * prot
    m.box((xa_ - t, yb, za), (xb_ + t, yb + t, zb), tex)
    m.box((xa_ - t - 0.25, ya - t, za), (xb_ + t + 0.25, ya, zb + sgn * 0.15), tex)
    m.box((xa_ - t, ya, za), (xa_, yb, zb), tex)
    m.box((xb_, ya, za), (xb_ + t, yb, zb), tex)


def glass_x(m, xc, za, zb, ya, yb):
    m.box((xc - 0.15, ya, za), (xc + 0.15, yb, zb), "glass")


def glass_z(m, zc, xa_, xb_, ya, yb):
    m.box((xa_, ya, zc - 0.15), (xb_, yb, zc + 0.15), "glass")


def plain_wheels(m, specs, spokes, thick=2.2, pose=0):
    for (x0, yc, zc, R) in specs:
        m.wheel(x0, x0 + thick, yc, zc, R, spokes=spokes, rim_t=1.9 if R > 7 else 1.7, spoke_t=1.3 if R > 7 else 1.15, outer="w" if x0 + thick / 2 < 8 else "e", diag=R > 6.5, pose=pose)


# ----------------------------------------------------------------------------
def build_l2(pose=0):
    m = Model("L2 painted cart")
    R, yc, zc = 8.0, 8.0, 13.0
    plain_wheels(m, [(-3.2, yc, zc, R), (17.0, yc, zc, R)], RED, pose=pose)
    m.box((-1.0, 7.0, zc - 1), (17.0, 9.0, zc + 1), TIM, grain="x")
    for x0 in (2.0, 12.0):
        m.box((x0, 9.0, zc - 1.8), (x0 + 2, 11.6, zc + 1.8), TIM)
    for x0 in (2.0, 12.0):
        m.box((x0, 11.4, -16), (x0 + 2, 13.6, 24), LOGS, grain="z")
        m.box((x0 - 0.2, 11.2, -16.0), (x0 + 2.2, 13.8, -14.2), OCHRE)
    m.box((1.0, 11.4, -9.0), (15.0, 12.6, -7.6), TIM)
    m.box((0, 13.5, 0), (16, 15.5, 26), {"up": WOOD, "sides": TIM, "down": TIM})
    # low painted sides: red board, ochre rails, a green plaque
    for xi, xo, sgn in ((1.5, 0.0, -1), (14.5, 16.0, 1)):
        m.box((min(xi, xo), 15.5, 0), (max(xi, xo), 20.0, 26), RED)
        xa, xb = xo + sgn * 0.45, xi - sgn * 0.3
        m.box((xa, 20.0, -0.45), (xb, 21.0, 26.45), OCHRE)
        m.box((xa, 15.2, -0.45), (xb, 16.2, 26.45), OCHRE)
        m.box((xo - sgn * 0.1, 16.9, 4.6), (xo + sgn * 0.2, 19.5, 21.4), OCHRE)
        m.box((xo - sgn * 0.1, 17.3, 5.2), (xo + sgn * 0.4, 19.1, 20.8), GREEN)
    m.box((1.5, 15.5, 0), (14.5, 20, 1.5), RED)
    m.box((0.5, 20, -0.45), (15.5, 21.0, 1.95), OCHRE)
    m.box((1.5, 15.5, 24.5), (14.5, 20, 26), RED)
    for x0 in (-0.6, 14.6):
        m.box((x0, 15.5, -0.6), (x0 + 2.0, 23.4, 1.4), LOGD, grain="y")
        m.box((x0 + 0.3, 23.4, -0.3), (x0 + 1.7, 24.8, 1.1), GOLD)
        m.box((x0, 15.5, 24.6), (x0 + 2.0, 21.2, 26.6), LOGD, grain="y")
    # load: chest, sack, barrel
    m.box((4.2, 15.5, 15.5), (11.8, 20.4, 23.5), TIM)
    m.box((4.2, 20.4, 15.5), (11.8, 21.9, 23.5), WOOD)
    m.box((5.0, 21.9, 15.9), (11.0, 22.8, 23.1), WOOD)
    for z0 in (17.0, 21.2):
        m.box((4.0, 15.5, z0), (12.0, 21.9, z0 + 1.3), GOLD)
    m.box((7.0, 18.2, 15.2), (9.0, 20.8, 15.5), GOLD)
    m.barrel(2.0, 3.4, 7.0, 8.4, 15.5, 24.0)
    m.sack(8.4, 4.0, 13.4, 9.0, 15.5, 23.4, ang=22.5)
    return m


def build_l3(pose=0):
    m = Model("L3 painted wagon")
    Rr, Rf = 8.0, 6.0
    zr, zf = 24.0, 8.0
    plain_wheels(m, [(-4.2, Rr, zr, Rr), (17.8, Rr, zr, Rr), (-4.2, Rf, zf, Rf), (17.8, Rf, zf, Rf)], GREEN, thick=2.2, pose=pose)
    m.box((-2.0, Rr - 1, zr - 1), (18.0, Rr + 1, zr + 1), TIM, grain="x")
    m.box((-2.0, Rf - 1, zf - 1), (18.0, Rf + 1, zf + 1), TIM, grain="x")
    for x0 in (0.0, 14.0):
        m.box((x0, Rr + 1, zr - 1.6), (x0 + 2, 12.4, zr + 1.6), TIM)
    m.box((4.0, Rf + 1, zf - 1.6), (12.0, 12.4, zf + 1.6), TIM)
    for x0 in (0.0, 14.0):
        m.box((x0, 12.0, 1.0), (x0 + 2, 14.2, 31.0), LOGD, grain="z")
    for x0 in (3.0, 11.0):
        m.box((x0, 10.2, -16), (x0 + 2, 12.4, 12), LOGS, grain="z")
        m.box((x0 - 0.2, 10.0, -16.0), (x0 + 2.2, 12.6, -14.2), OCHRE)
    m.box((2.0, 10.2, -9.0), (14.0, 11.4, -7.6), TIM)
    m.box((-1, 14.0, 1), (17, 16.0, 31), {"up": WOOD, "sides": TIM, "down": TIM})
    # painted sides: red panels with a green plaque, dark stiles, ochre rails
    for xo, sgn in ((-1.0, -1), (17.0, 1)):
        xi = xo - sgn * 1.6
        m.box((min(xo, xi), 16, 1), (max(xo, xi), 22, 31), RED)
        xa, xb = xo + sgn * 0.5, xi - sgn * 0.25
        m.box((xa, 21.2, 0.6), (xb, 22.3, 31.4), OCHRE)
        m.box((xa, 16.0, 0.6), (xb, 17.0, 31.4), OCHRE)
        for z0 in (0.6, 29.8):
            m.box((xa, 17.0, z0), (xb, 21.2, z0 + 1.6), TIM)
        for z0, z1 in ((3.4, 9.6), (12.0, 18.2), (20.6, 26.8)):
            m.box((xo - sgn * 0.1, 17.6, z0 - 0.5), (xo + sgn * 0.2, 20.6, z1 + 0.5), OCHRE)
            m.box((xo - sgn * 0.1, 18.1, z0), (xo + sgn * 0.4, 20.1, z1), GREEN)
    m.box((0.5, 16, 1), (15.5, 22, 2.6), RED)
    m.box((-0.5, 21.2, 0.4), (16.5, 22.3, 2.6), OCHRE)
    m.box((3.0, 17.6, 0.9), (13.0, 20.6, 1.2), OCHRE)
    m.box((3.5, 18.1, 0.75), (12.5, 20.1, 1.4), GREEN)
    m.box((0.5, 16, 29.4), (15.5, 22, 31), RED)
    # load in the open front part
    m.sack(1.0, 4.2, 5.8, 9.0, 16.0, 22.0, ang=22.5)
    m.barrel(6.6, 4.0, 11.2, 8.6, 16.0, 22.4)
    m.crate(11.6, 3.6, 15.4, 7.4, 16.0, 20.2, ang=22.5)
    m.sack(1.4, 10.4, 5.6, 14.4, 16.0, 21.0, ang=-22.5)
    m.crate(10.6, 10.6, 15.0, 14.8, 16.0, 21.2)
    # curved canvas over the rear part, with wooden bows
    cz0, cz1 = 16.0, 31.0
    segs, rise = arch_prof([(67.5, 2.0), (45, 3.0), (22.5, 3.6)], 9.0)
    st = (-1.0, 22.4)
    m.path("z", st, segs, 1.0, cz0, cz1, CANVAS, overlap=0.5)
    for zb0, zb1 in ((cz0 - 0.6, cz0 + 0.8), (22.4, 23.6), (cz1 - 1.0, cz1 + 0.6)):
        m.path("z", st, segs, 1.9, zb0, zb1, WOOD, overlap=0.5)
    # lantern on a side bracket at the front right (the side the camera sees)
    m.box((15.4, 22.4, 0.4), (17.0, 29.2, 2.2), LOGD, grain="y")
    m.box((15.4, 28.0, 0.4), (21.8, 29.4, 2.2), LOGD, grain="x")
    m.path("z", (16.8, 23.6), [(45, 4.6)], 1.3, 0.7, 1.9, OCHRE, overlap=0.4)
    m.lantern(20.8, 19.0, 1.3, s=0.7, chain=2.0)
    return m


def wheels_and_chassis(m, Rr, Rf, zr, zf, wx, spokes, sill_top, front_block_top, thick=2.2, pose=0):
    """rear + front wheel pairs, axles, bolsters and sills. wx = (west x0, east x0) of the wheels."""
    specs = [(wx[0], Rr, zr, Rr), (wx[1], Rr, zr, Rr), (wx[0], Rf, zf, Rf), (wx[1], Rf, zf, Rf)]
    plain_wheels(m, specs, spokes, thick=thick, pose=pose)
    xa, xb = wx[0] + 0.7, wx[1] + thick - 0.7
    m.box((xa, Rr - 0.9, zr - 0.9), (xb, Rr + 0.9, zr + 0.9), TIM, grain="x")
    m.box((xa, Rf - 0.9, zf - 0.9), (xb, Rf + 0.9, zf + 0.9), TIM, grain="x")


def build_l4(pose=0):
    m = Model("L4 painted covered wagon")
    Rr, Rf = 8.5, 7.0
    zr, zf = 22.0, 10.0
    wheels_and_chassis(m, Rr, Rf, zr, zf, (-4.6, 18.4), GREEN, 13.0, 13.4, pose=pose)
    for x0 in (0.5, 13.5):
        m.box((x0, Rr + 0.9, zr - 1.6), (x0 + 2, 13.0, zr + 1.6), TIM)
    m.box((4.0, Rf + 0.9, zf - 1.6), (12.0, 13.0, zf + 1.6), TIM)
    for x0 in (0.0, 14.0):
        m.box((x0, 12.8, 1.0), (x0 + 2, 15.2, 31.0), LOGD, grain="z")
    # shafts
    for x0 in (3.0, 11.0):
        m.box((x0, 11.0, -16), (x0 + 2, 13.2, 14), LOGS, grain="z")
        m.box((x0 - 0.2, 10.8, -16.0), (x0 + 2.2, 13.4, -14.2), OCHRE)
    m.box((2.0, 11.0, -9.0), (14.0, 12.2, -7.6), TIM)
    # floor
    m.box((-1, 15.0, 1), (17, 17.0, 31), {"up": WOOD, "sides": TIM, "down": TIM})
    # driver's box: low red locker with an ochre cap, a dash board with gold knobs
    m.box((-0.5, 17.0, 2.4), (16.5, 19.4, 9.0), RED)
    m.box((-1.0, 19.4, 2.0), (17.0, 20.4, 9.4), OCHRE)
    m.box((-0.5, 17.0, 1.0), (16.5, 20.6, 2.4), RED)
    m.box((-1.2, 20.6, 0.6), (17.2, 21.6, 2.8), OCHRE)
    for x0 in (-1.2, 15.2):
        m.box((x0, 17.0, 0.4), (x0 + 2.0, 22.8, 2.6), LOGD, grain="y")
        m.box((x0 + 0.3, 22.8, 0.7), (x0 + 1.7, 24.0, 2.3), GOLD)
    # cabin walls (x -1..0.5 west, 15.5..17 east), z 9..31, y 17..24.5
    WY0, WY1 = 17.0, 24.5
    win = (18.8, 23.8, 19.6, 23.0)
    for xo, sgn in ((-1.0, -1), (17.0, 1)):
        xi = xo - sgn * 1.5
        side_wall(m, xi, xo, 9.0, 31.0, WY0, WY1, RED, holes=[win])
        glass_x(m, (xo + xi) / 2, win[0], win[1], win[2], win[3])
        frame_x(m, xo, sgn, *win)
        xa, xb = xo + sgn * 0.5, xi - sgn * 0.25
        m.box((xa, WY0, 9.0), (xb, WY0 + 1.2, 31.0), TIM)                    # base rail
        for z0 in (9.0, 29.4):
            m.box((xa, WY0 + 1.2, z0), (xb, WY1, z0 + 1.6), TIM)             # corner stiles
        for z0, z1 in ((11.4, 17.2), (25.2, 29.0)):                          # painted plaques
            m.box((xo - sgn * 0.1, 18.7, z0 - 0.5), (xo + sgn * 0.2, 23.7, z1 + 0.5), OCHRE)
            m.box((xo - sgn * 0.1, 19.2, z0), (xo + sgn * 0.4, 23.2, z1), GREEN)
    # front wall with a small window
    fwin = (5.6, 10.4, 19.6, 23.0)
    front_wall(m, 9.0, 10.5, 0.5, 15.5, WY0, WY1, RED, holes=[fwin])
    glass_z(m, 9.75, fwin[0], fwin[1], fwin[2], fwin[3])
    frame_z(m, 9.0, -1, *fwin)
    # back wall with a door
    door = (4.5, 11.5, 17.0, 23.2)
    front_wall(m, 29.5, 31.0, 0.5, 15.5, WY0, WY1, RED, holes=[door])
    m.box((door[0], door[2], 29.9), (door[1], 20.1, 30.9), "dark_oak_door_bottom", fit=("north", "south"))
    m.box((door[0], 20.1, 29.9), (door[1], door[3], 30.9), "dark_oak_door_top", fit=("north", "south"))
    frame_z(m, 31.0, 1, door[0], door[1], door[2] + 0.0, door[3], t=0.9, prot=0.5)
    m.box((door[1] - 1.3, 19.4, 30.9), (door[1] - 0.5, 20.2, 31.5), GOLD)
    # roof: wooden arch with ribs, painted gable
    plate_y = WY1 + 1.2
    m.box((-1.6, WY1, 8.6), (17.6, plate_y, 31.4), TIM)
    segs, rise = arch_prof([(67.5, 1.8), (45, 2.8), (22.5, 3.4)], 9.2)
    st = (8.0 - 9.2, plate_y)
    rt = 1.4
    m.path("z", st, segs, rt, 8.8, 31.2, WOOD, overlap=0.5)
    for z0, z1 in ((8.5, 9.8), (15.6, 16.9), (22.6, 23.9), (30.3, 31.5)):
        m.path("z", st, segs, 2.0, z0, z1, OCHRE, overlap=0.5, grain=None)
    lunette(m, segs, st, 8.0, 9.2, plate_y, 9.0, 10.4, rt, GREEN)
    lunette(m, segs, st, 8.0, 9.2, plate_y, 29.8, 31.0, rt, GREEN, step=1.5)
    # lantern on a side bracket at the rear east corner, by the back door
    m.box((17.0, 23.1, 28.8), (22.6, 24.4, 30.4), LOGD, grain="x")
    m.path("z", (17.5, 19.6), [(45, 4.9)], 1.3, 29.0, 30.2, OCHRE, overlap=0.4)
    m.lantern(21.6, 14.8, 29.6, s=0.7, chain=1.0)
    return m


def build_l5(pose=0):
    m = Model("L5 painted vardo")
    Rr, Rf = 7.5, 6.0
    zr, zf = 21.0, 10.5
    XW, XE = -2.0, 18.0                      # outer faces of the west / east wall
    wheels_and_chassis(m, Rr, Rf, zr, zf, (-5.4, 19.2), GREEN, 12.0, 12.2, pose=pose)
    for x0 in (0.0, 14.0):
        m.box((x0, Rr + 0.8, zr - 1.6), (x0 + 2, 12.2, zr + 1.6), TIM)
    m.box((4.5, Rf + 0.8, zf - 1.6), (11.5, 12.2, zf + 1.6), TIM)
    for x0 in (0.0, 14.0):
        m.box((x0, 12.0, 1.0), (x0 + 2, 14.4, 28.5), LOGD, grain="z")
    # pole for a pair, with a swingle bar and gold ends
    m.box((6.8, 8.4, -16), (9.2, 10.8, 10.0), LOGS, grain="z")
    m.box((6.6, 8.2, -16.0), (9.4, 11.0, -14.6), GOLD)
    m.box((-1.0, 8.9, -13.6), (17.0, 10.3, -12.0), LOGD, grain="x")
    for x0, x1 in ((-1.9, -1.0), (17.0, 17.9)):
        m.box((x0, 8.6, -14.0), (x1, 10.6, -11.6), GOLD)
    # floor, driver's box and dash
    m.box((XW - 0.7, 14.4, 1), (XE + 0.7, 16.2, 28.5), {"up": WOOD, "sides": TIM, "down": TIM})
    m.box((XW + 0.5, 16.2, 2.2), (XE - 0.5, 19.0, 7.0), RED)
    m.box((XW, 19.0, 2.0), (XE, 20.0, 7.4), OCHRE)
    m.box((XW + 0.5, 16.2, 1.0), (XE - 0.5, 20.4, 2.2), RED)
    m.box((XW - 0.2, 20.4, 0.6), (XE + 0.2, 21.4, 2.8), OCHRE)
    for x0 in (XW - 0.2, XE - 1.8):
        m.box((x0, 16.2, 0.4), (x0 + 2.0, 21.4, 2.6), LOGD, grain="y")
        m.box((x0 - 0.2, 21.4, 0.2), (x0 + 2.2, 22.2, 2.8), GOLD)
        m.box((x0 + 0.4, 22.2, 0.8), (x0 + 1.6, 23.4, 2.0), GOLD)
    # cabin
    WY0, WY1 = 16.2, 26.2
    Z0, Z1 = 7.0, 28.5
    win_a = (11.3, 14.5, 20.6, 24.4)
    win_b = (19.7, 22.9, 20.6, 24.4)
    for xo, sgn in ((XW, -1), (XE, 1)):
        xi = xo - sgn * 1.5
        side_wall(m, xi, xo, Z0, Z1, WY0, WY1, RED, holes=[win_a, win_b])
        m.box((xo, WY0, Z0), (xo + sgn * 0.45, 19.2, Z1), GREEN)                # green skirt (proud)
        for w in (win_a, win_b):
            glass_x(m, (xo + xi) / 2, w[0], w[1], w[2], w[3])
            frame_x(m, xo, sgn, *w, tex=OCHRE, t=0.55, prot=0.45)
            for za, zb in ((w[0] - 0.85 - 1.5, w[0] - 0.85), (w[1] + 0.85, w[1] + 0.85 + 1.5)):
                m.box((xo, w[2] - 0.4, za), (xo + sgn * 0.7, w[3] + 0.4, zb), GREEN)
        # gold dentils on the eave plate
        z = Z0 + 1.0
        while z + 1.2 <= Z1 - 0.8:
            m.box((xo + sgn * 0.7, 26.3, z), (xo + sgn * 1.2, 27.1, z + 1.2), GOLD)
            z += 3.4
    # corner pilasters with gold feet and capitals
    for x0 in (XW - 0.5, XE - 1.3):
        for z0 in (Z0 - 0.4, Z1 - 1.4):
            m.box((x0, WY0, z0), (x0 + 1.8, WY1, z0 + 1.8), LOGD, grain="y")
            m.box((x0 - 0.15, WY1 - 0.8, z0 - 0.15), (x0 + 1.95, WY1, z0 + 1.95), GOLD)
    # front wall with a window and shutters
    fwin = (5.9, 10.1, 20.6, 24.4)
    front_wall(m, Z0, Z0 + 1.5, XW + 1.0, XE - 1.0, WY0, WY1, RED, holes=[fwin])
    glass_z(m, Z0 + 0.75, fwin[0], fwin[1], fwin[2], fwin[3])
    frame_z(m, Z0, -1, *fwin, tex=OCHRE, t=0.55, prot=0.45)
    for xa_, xb_ in ((fwin[0] - 0.85 - 1.5, fwin[0] - 0.85), (fwin[1] + 0.85, fwin[1] + 0.85 + 1.5)):
        m.box((xa_, fwin[2] - 0.4, Z0 - 0.7), (xb_, fwin[3] + 0.4, Z0), GREEN)
    m.box((XW + 1.0, WY0, Z0 - 0.45), (XE - 1.0, 19.2, Z0), GREEN)
    # back wall with door, gold lintel and steps
    door = (4.5, 11.5, 16.2, 23.4)
    front_wall(m, Z1 - 1.5, Z1, XW + 1.0, XE - 1.0, WY0, WY1, RED, holes=[door])
    m.box((door[0], door[2], Z1 - 1.3), (door[1], 19.7, Z1 - 0.3), "dark_oak_door_bottom", fit=("north", "south"))
    m.box((door[0], 19.7, Z1 - 1.3), (door[1], door[3], Z1 - 0.3), "dark_oak_door_top", fit=("north", "south"))
    frame_z(m, Z1, 1, door[0], door[1], door[2], door[3], tex=OCHRE, t=0.8, prot=0.5)
    m.box((door[0] - 1.2, door[3] + 0.9, Z1 - 0.2), (door[1] + 1.2, door[3] + 1.6, Z1 + 0.6), GOLD)
    m.box((4.0, 0.0, Z1 + 0.2), (12.0, 10.6, Z1 + 1.8), {"up": WOOD, "sides": TIM, "down": TIM})
    m.box((4.0, 0.0, Z1 + 1.8), (12.0, 5.2, Z1 + 3.5), {"up": WOOD, "sides": TIM, "down": TIM})
    # roof: green painted arch, ochre ribs, gold ridge and inlay, cream gable, chimney
    plate_y = WY1 + 1.0
    m.box((XW - 0.7, WY1, Z0 - 1.6), (XE + 0.7, plate_y, Z1 + 0.8), TIM)
    half = 9.9
    segs, rise = arch_prof([(67.5, 1.0), (45, 1.8), (22.5, 3.0)], half)
    st = (8.0 - half, plate_y)
    rt = 1.4
    zr0, zr1 = Z0 - 1.2, Z1 + 0.5
    m.path("z", st, segs, rt, zr0, zr1, GREEN, overlap=0.5)
    for z0, z1 in ((zr0 - 0.2, zr0 + 1.0), (zr1 - 1.0, zr1 + 0.2)):
        m.path("z", st, segs, 2.0, z0, z1, OCHRE, overlap=0.5)
    m.path("z", st, segs, 0.9, zr0 - 0.5, zr0 - 0.1, GOLD, overlap=0.5)          # gold inlay line on the front edge
    top = plate_y + rise
    m.box((7.0, top + 0.3, zr0 - 0.2), (9.0, top + 1.0, zr1 + 0.2), GOLD)
    lunette(m, segs, st, 8.0, half, plate_y, Z0 - 0.4, Z0 + 1.0, rt, CREAM, step=1.98)
    lunette(m, segs, st, 8.0, half, plate_y, Z1 - 1.0, Z1 + 0.3, rt, CREAM, step=2.475)
    m.box((7.4, plate_y, Z0 - 0.45), (8.6, plate_y + 3.6, Z0 + 1.0), TIM)       # timber in the gable
    # chimney by the east eave
    m.box((14.4, 26.6, 16.2), (17.8, 31.2, 19.6), "bricks")
    m.box((14.1, 31.2, 15.9), (18.1, 32.0, 19.9), GOLD)
    # two lanterns on brackets at the front corners
    for sgn in (1, -1):
        xc = 8.0 + sgn * 10.0          # pilaster face
        xo = 8.0 + sgn * 10.4
        xl = 8.0 + sgn * 14.2          # lantern x
        m.box((min(xo, xl + sgn * 1.0), 24.6, Z0 - 0.4), (max(xo, xl + sgn * 1.0), 25.9, Z0 + 1.2), LOGD, grain="x")
        m.path("z", (xo, 20.4) if sgn > 0 else (xo, 20.4), [(45 if sgn > 0 else 135, 5.4)], 1.2, Z0 - 0.1, Z0 + 0.9, OCHRE, overlap=0.4)
        m.lantern(xl, 16.9, Z0 + 0.4, s=0.62, chain=1.5)
    return m


LEVELS = {2: build_l2, 3: build_l3, 4: build_l4, 5: build_l5}


def levels(pose, turn):
    """{level: (elements in make_wagons.py's drawing frame, {texture name: texture})} for one wheel pose."""
    out = {}
    for lv, fn in LEVELS.items():
        m = fn(pose)
        out[lv] = ([turn(e) for e in m.els], dict(m.tex))
    return out
