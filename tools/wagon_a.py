"""Style A "Country" of the caravan wagons (Colonies at War 0.4.1): the designer's generator (wagon-design/a), carried over
as it was drawn, with two additions: the wheel pose (the spokes and the hub turned 22.5 degrees, see wheel) and the way out
(to_draw), which turns the drawing into the frame make_wagons.py works in.

Axes as the designer drew it: x = length (the front / hitch is +x), y = up, z = width (the camera side of the renders is +z).
16 units = one block, every box lies inside -16..32, rotations are 22.5-degree steps on one axis. make_wagons.py asks for
levels(pose) and gets four finished models in ITS frame (x across, front at +z, see its header) as level -> (elements, textures).
"""
import math

# ---------------------------------------------------------------- palette (vanilla block textures)
OAK = "oak_planks"            # body boards
SPR = "spruce_planks"         # frames, rails, shafts
DARK = "dark_oak_planks"      # trim
IRON = "cut_copper"           # brass-capped hubs, fittings
TIRE = "polished_blackstone"  # blackened iron tyres
CANVAS = "quartz_block_bottom"
RED = "red_wool"
SACK = "sandstone_top"        # burlap
SACKTIE = "brown_wool"
ROPE = "packed_mud"
CRATE = "composter_side"
PLASTER = "sandstone_top"


class Model:
    def __init__(self):
        self.els = []
        self.tex = {}

    def t(self, name):
        self.tex[name] = "minecraft:block/" + name
        return "#" + name


def _uvrange(lo, hi, rotated_span):
    pass


def face_uv(face, a, b, rotated):
    x0, y0, z0 = a
    x1, y1, z1 = b
    if face == "up":
        u0, u1, v0, v1 = x0, x1, z0, z1
    elif face == "down":
        u0, u1, v0, v1 = x0, x1, -z1, -z0
    elif face == "north":
        u0, u1, v0, v1 = -x1, -x0, -y1, -y0
    elif face == "south":
        u0, u1, v0, v1 = x0, x1, -y1, -y0
    elif face == "west":
        u0, u1, v0, v1 = z0, z1, -y1, -y0
    else:  # east
        u0, u1, v0, v1 = -z1, -z0, -y1, -y0
    w, h = u1 - u0, v1 - v0
    if rotated:
        us, vs = min(h, 16.0), min(w, 16.0)
    else:
        us, vs = min(w, 16.0), min(h, 16.0)
    us, vs = max(us, 0.5), max(vs, 0.5)
    uo = u0 % 16.0
    vo = v0 % 16.0
    if uo + us > 16.0:
        uo = 16.0 - us
    if vo + vs > 16.0:
        vo = 16.0 - vs
    return [round(uo, 3), round(vo, 3), round(uo + us, 3), round(vo + vs, 3)]


def r3(v):
    return [round(float(c), 3) for c in v]


def box(m, a, b, side, top=None, bottom=None, grain="x", rot=None, skip=(), ends=None):
    """a, b: (x0,y0,z0), (x1,y1,z1). side/top/bottom: block texture names.
    grain: direction the plank lines run on a plank texture: 'x', 'y' or 'z' (None = leave the texture alone).
    rot: (axis, angle, origin).  skip: faces left out (never seen)."""
    a, b = [min(p, q) for p, q in zip(a, b)], [max(p, q) for p, q in zip(a, b)]
    top = top or side
    bottom = bottom or top
    faces = {}
    for f in ("north", "south", "east", "west", "up", "down"):
        if f in skip:
            continue
        tex = top if f == "up" else bottom if f == "down" else (ends if (ends and f in ("east", "west")) else side)
        rotated = False
        if grain == "y" and f in ("north", "south", "east", "west"):
            rotated = True
        if grain == "z" and f in ("up", "down"):
            rotated = True
        spec = {"uv": face_uv(f, a, b, rotated), "texture": m.t(tex)}
        if rotated:
            spec["rotation"] = 90
        faces[f] = spec
    el = {"from": r3(a), "to": r3(b), "faces": faces}
    if rot:
        axis, ang, org = rot
        if ang != 0:
            el["rotation"] = {"origin": r3(org), "axis": axis, "angle": ang}
    m.els.append(el)
    return el


def B(m, x0, y0, z0, x1, y1, z1, side, **kw):
    box(m, (x0, y0, z0), (x1, y1, z1), side, **kw)


def ring_boxes(n, A, d, cx, cy):
    """segments of a regular n-gon ring in a plane: yields (angle_of_normal, base_q, residual) for each side."""
    step = 360.0 / n
    for k in range(n):
        phi = k * step
        q = int(round(phi / 90.0)) * 90
        r = phi - q
        yield phi, q % 360, r


def plane_seg(q, A, d, L, c1, c2):
    """base box of a ring segment whose outward normal is q (0=+u, 90=+v, 180=-u, 270=-v) in a (u,v) plane
    centred at (c1,c2). returns (u0,v0,u1,v1)."""
    if q == 90:
        return (c1 - L / 2, c2 + A - d, c1 + L / 2, c2 + A)
    if q == 270:
        return (c1 - L / 2, c2 - A, c1 + L / 2, c2 - A + d)
    if q == 0:
        return (c1 + A - d, c2 - L / 2, c1 + A, c2 + L / 2)
    return (c1 - A, c2 - L / 2, c1 - A + d, c2 + L / 2)


def wheel(m, cx, cy, zc, A, n=16, thick=3.0, felloe=SPR, spoke=OAK, tire_d=1.0, fel_d=2.2, pose=0):
    """wheel in the x-y plane, axle along z at (cx, cy, zc); A = outer apothem (radius).

    Pose 1 is the same wheel turned 22.5 degrees: the eight spokes and the brass hub turn with it (the tyre and the
    felloe, sixteen pieces each, look the same under that turn), so two swapped poses read as a wheel that rolled."""
    ang = 360.0 / n
    tn = math.tan(math.radians(ang / 2))
    zt = (zc - thick / 2 - 0.25, zc + thick / 2 + 0.25)          # tyre a little wider than the felloe
    zf = (zc - thick / 2, zc + thick / 2)
    org = (cx, cy, zc)
    for phi, q, r in ring_boxes(n, A, tire_d, cx, cy):
        # tyre
        L = 2 * A * tn + 0.1
        u0, v0, u1, v1 = plane_seg(q, A, tire_d, L, cx, cy)
        box(m, (u0, v0, zt[0]), (u1, v1, zt[1]), TIRE, rot=("z", r, org), grain=None, skip=())
        # felloe
        Af = A - tire_d + 0.15
        L2 = 2 * Af * tn + 0.1
        u0, v0, u1, v1 = plane_seg(q, Af, fel_d + 0.15, L2, cx, cy)
        box(m, (u0, v0, zf[0]), (u1, v1, zf[1]), felloe, rot=("z", r, org), grain=None,
            skip=())
    H = A - tire_d - fel_d * 0.5 - 0.1
    # four bars across the hub = eight spokes; pose 1: a horizontal and a vertical bar turned either way
    bars = ((0, "h"), (45, "h"), (90, "v"), (-45, "h")) if not pose else ((22.5, "h"), (-22.5, "v"), (22.5, "v"), (-22.5, "h"))
    for i, (a, kind) in enumerate(bars):
        hz = 0.75 - 0.08 * i
        r = ("z", a, org) if a % 90 else None
        if kind == "v":
            box(m, (cx - 0.8, cy - H, zc - hz), (cx + 0.8, cy + H, zc + hz), spoke, rot=r, grain=None)
        else:
            box(m, (cx - H, cy - 0.8, zc - hz), (cx + H, cy + 0.8, zc + hz), spoke, rot=r, grain=None)
    hz = thick / 2 + 0.7
    box(m, (cx - 1.9, cy - 1.9, zc - hz), (cx + 1.9, cy + 1.9, zc + hz), IRON, grain=None,
        rot=("z", 22.5 * pose, org) if pose else None)


def arch(m, x0, x1, cz, yc, A, t, tex, extra=0.0, grain=None, ends=None):
    """half-round cover cross-section (16-gon top half) running along x. outer apothem A, thickness t."""
    ang = 22.5
    tn = math.tan(math.radians(ang / 2))
    org = (x0, yc, cz)
    for k in range(9):
        alpha = -90 + k * ang                   # 0 = top, +90 = +z wall, -90 = -z wall
        q = int(round(alpha / 90.0)) * 90
        r = alpha - q
        L = 2 * A * tn + 0.15
        # (u, v) = (z, y): rotation about x moves +y towards +z -> base normals: 0 = +y (top), 90 = +z, -90 = -z
        if q == 0:
            z0_, y0_, z1_, y1_ = cz - L / 2, yc + A - t, cz + L / 2, yc + A
        elif q == 90:
            z0_, y0_, z1_, y1_ = cz + A - t, yc - L / 2, cz + A, yc + L / 2
        else:
            z0_, y0_, z1_, y1_ = cz - A, yc - L / 2, cz - A + t, yc + L / 2
        box(m, (x0 - extra, y0_, z0_), (x1 + extra, y1_, z1_), tex, rot=("x", r, (x0, yc, cz)), grain=None, ends=ends)


def sack(m, x, y, z, rot=0, w=6.0, h=6.0, d=4.5):
    """burlap sack: body, gathered neck, tie."""
    c = (x + w / 2, y, z + d / 2)
    rr = ("y", rot, (x + w / 2, y, z + d / 2)) if rot else None
    box(m, (x, y, z), (x + w, y + h, z + d), SACK, grain=None, rot=rr)
    box(m, (x + w / 2 - 1.5, y + h, z + d / 2 - 1.2), (x + w / 2 + 1.5, y + h + 1.6, z + d / 2 + 1.2), SACK, grain=None, rot=rr)
    box(m, (x + w / 2 - 1.7, y + h - 0.1, z + d / 2 - 1.4), (x + w / 2 + 1.7, y + h + 0.55, z + d / 2 + 1.4), SACKTIE, grain=None, rot=rr)


def barrel(m, x, y, z, dia, h):
    """round-looking barrel: four boards-wide rectangles turned 45 degrees apart make a regular octagon; (x, z) is the centre."""
    a = dia / 2
    k = 0.4142 * a
    kw = dict(top="barrel_top", bottom="barrel_bottom", grain=None)
    box(m, (x - a, y, z - k), (x + a, y + h, z + k), "barrel_side", skip=("north", "south"), **kw)
    box(m, (x - k, y, z - a), (x + k, y + h - 0.06, z + a), "barrel_side", skip=("east", "west"), **kw)
    box(m, (x - a, y, z - k), (x + a, y + h - 0.12, z + k), "barrel_side", skip=("north", "south"), rot=("y", 45, (x, y, z)), **kw)
    box(m, (x - a, y, z - k), (x + a, y + h - 0.18, z + k), "barrel_side", skip=("north", "south"), rot=("y", -45, (x, y, z)), **kw)


def crate(m, x, y, z, w=7, h=6, d=6):
    box(m, (x, y, z), (x + w, y + h, z + d), CRATE, top=SPR, bottom=SPR, grain=None)


def hay(m, x, y, z, w=9, h=6, d=6):
    box(m, (x, y, z), (x + w, y + h, z + d), "hay_block_side", top="hay_block_top", grain=None)


def lantern(m, x, y, z, s=0.8):
    """vanilla lantern look scaled by s: 6 wide, 7 + 2 tall (+2 handle); (x, z) centre, y = bottom."""
    lt = "lantern"
    def face(u):
        return {"uv": u, "texture": m.t(lt)}
    body = {"from": r3((x - 3 * s, y, z - 3 * s)), "to": r3((x + 3 * s, y + 7 * s, z + 3 * s)), "faces": {
        "down": face([0, 9, 6, 15]), "up": face([0, 9, 6, 15]), "north": face([0, 2, 6, 9]), "south": face([0, 2, 6, 9]),
        "west": face([0, 2, 6, 9]), "east": face([0, 2, 6, 9])}}
    cap = {"from": r3((x - 2 * s, y + 7 * s, z - 2 * s)), "to": r3((x + 2 * s, y + 9 * s, z + 2 * s)), "faces": {
        "up": face([1, 10, 5, 14]), "north": face([1, 0, 5, 2]), "south": face([1, 0, 5, 2]), "west": face([1, 0, 5, 2]),
        "east": face([1, 0, 5, 2])}}
    handle = {"from": r3((x - 1.5 * s, y + 9 * s, z)), "to": r3((x + 1.5 * s, y + 11 * s, z)),
              "rotation": {"origin": r3((x, y + 9 * s, z)), "axis": "y", "angle": 45}, "shade": False,
              "faces": {"north": face([14, 1, 11, 3]), "south": face([11, 1, 14, 3])}}
    m.els += [body, cap, handle]


def chain(m, x, y0, y1, z, w=1.8):
    """a hanging chain: one box, the chain strip (3 px) of the texture on every side"""
    h = (y1 - y0)
    a, b = (x - w / 2, y0, z - w / 2), (x + w / 2, y1, z + w / 2)
    faces = {}
    for f, u in (("north", [0, 0, 3, 16]), ("south", [0, 0, 3, 16]), ("east", [3, 0, 6, 16]), ("west", [3, 0, 6, 16])):
        faces[f] = {"uv": u, "texture": m.t("chain")}
    m.els.append({"from": r3(a), "to": r3(b), "faces": faces})


def strap(m, x0, y0, z0, x1, y1, z1):
    box(m, (x0, y0, z0), (x1, y1, z1), TIRE, grain=None)


# ---------------------------------------------------------------- shared parts
def front_dash(m, x, h):
    pass


def finish(m, name):
    for el in m.els:
        for p in el["from"] + el["to"]:
            assert -16 <= p <= 32, (name, el["from"], el["to"])
        if "rotation" in el:
            assert el["rotation"]["angle"] in (-45, -22.5, 22.5, 45), (name, el["rotation"])
    return m


# ================================================================ LEVEL 2: two-wheeled cart
def level2(pose=0):
    m = Model()
    R = 10.0
    ax = 7.0
    zl, zr = -1.6, 17.6                       # wheel centre planes
    # axle and hubs
    B(m, ax - 1, R - 1, -1.5, ax + 1, R + 1, 17.5, SPR, grain="z")
    wheel(m, ax, R, zl, R, pose=pose)
    wheel(m, ax, R, zr, R, pose=pose)
    # sills that carry on as the shafts
    for z in (1.8, 12.2):
        B(m, -7, 11, z, 32, 13, z + 2, SPR, grain="x")
        B(m, 30.5, 11, z - 0.2, 32, 13.4, z + 2.2, IRON, grain=None)           # iron shoes on the shaft tips
    B(m, -4, 11, 1.5, -2, 13, 14.5, SPR, grain="z")
    B(m, 16, 11, 1.5, 18, 13, 14.5, SPR, grain="z")
    B(m, 20, 11.2, 3.8, 21.4, 12.8, 12.2, SPR, grain="z")                     # swingle bar at the shaft ends
    # bed
    B(m, -7, 13, 0.5, 21, 14.5, 15.5, OAK, grain="x")
    # sides: board, post, rail
    for z0, z1 in ((0.5, 1.7), (14.3, 15.5)):
        B(m, -7, 14.5, z0, 21, 20.5, z1, OAK, grain="x", skip=("up",))
        B(m, -7.6, 20.5, z0 - 0.5, 21.6, 22.2, z1 + 0.5, SPR, grain="x")
    # end boards
    B(m, -7.2, 14.5, 0.5, -6, 21, 15.5, OAK, grain="y", skip=("up",))       # tail board
    B(m, 20, 14.5, 0.5, 21.2, 21.0, 15.5, OAK, grain="y")                    # front board
    B(m, 19.7, 21.0, 0.2, 21.5, 22.4, 15.8, SPR, grain="z")                  # front board cap
    # corner posts
    for x in (-7.2, 19.6):
        for z in (0.1, 14.5):
            B(m, x, 14.5, z, x + 1.6, 22.2, z + 1.4, SPR, grain="y")
    # iron straps on the sides
    for xs in (-3.5, 3.0, 11.0, 17.5):
        strap(m, xs, 14.5, 0.1, xs + 1.5, 22.2, 0.5)
        strap(m, xs, 14.5, 15.5, xs + 1.5, 22.2, 15.9)
    # load: sacks, barrel, rope
    sack(m, -5.8, 14.5, 2.0, 0, 6.2, 6.2, 5.0)
    sack(m, -5.8, 14.5, 8.4, 0, 6.2, 6.0, 5.2)
    sack(m, 0.3, 14.5, 2.2, 0, 6.0, 5.8, 5.2)
    sack(m, -3.6, 20.7, 4.2, 22.5, 6.2, 5.2, 5.0)                          # top sack
    barrel(m, 14.0, 14.5, 8.0, 8.5, 11.0)
    # a coil of rope and a lashing over the load
    B(m, -6.2, 20.5, 1.6, -5.5, 22.9, 14.4, ROPE, grain=None, skip=("down",))
    B(m, 0.5, 20.9, 1.6, 1.2, 22.4, 14.4, ROPE, grain=None)
    B(m, 12.4, 14.5, 3.6, 13.0, 26.6, 4.2, ROPE, grain=None, skip=("down",))
    return finish(m, "level2")



# ================================================================ shared four-wheel running gear
def post_xs(x0, x1, n=5, w=1.6):
    return [x0 + (x1 - x0 - w) * i / (n - 1) for i in range(n)]


def mz(z):
    """mirror across the middle of the 16-wide body"""
    return 16.0 - z


def gear(m, x0, x1, rax, fax, Rr=9.0, Rf=7.5, hitch="shafts", pose=0):
    zl, zr = -2.4, 18.4
    # axles + bolsters
    B(m, rax - 1, Rr - 1, zl, rax + 1, Rr + 1, zr, SPR, grain="z")
    B(m, rax - 2.6, Rr + 1, 1.5, rax + 2.6, 11, 14.5, SPR, grain="z")
    B(m, fax - 1, Rf - 1, zl, fax + 1, Rf + 1, zr, SPR, grain="z")
    B(m, fax - 2.6, Rf + 1, 1.5, fax + 2.6, 11, 14.5, SPR, grain="z")
    wheel(m, rax, Rr, zl, Rr, n=16, pose=pose)
    wheel(m, rax, Rr, zr, Rr, n=16, pose=pose)
    wheel(m, fax, Rf, zl, Rf, n=16, pose=pose)
    wheel(m, fax, Rf, zr, Rf, n=16, pose=pose)
    # sills and bed
    for z in (2.0, 12.0):
        B(m, x0, 11, z, x1, 13, z + 2, SPR, grain="x")
    B(m, x0, 13, 0, x1, 14.5, 16, OAK, grain="x")
    # kingpin turntable ring
    B(m, fax - 1.6, 10.7, 6.4, fax + 1.6, 11.3, 9.6, IRON, grain=None)
    if hitch == "shafts":
        for z in (1.4, 12.6):
            B(m, fax - 1, Rf - 0.2, z, 32, Rf + 1.8, z + 2, SPR, grain="x")
            B(m, 30.5, Rf - 0.4, z - 0.2, 32, Rf + 2.0, z + 2.2, IRON, grain=None)
        B(m, 24.5, Rf - 0.1, 3.4, 26, Rf + 1.7, 12.6, SPR, grain="z")             # stay between the shafts
    else:                                                                          # centre pole for a pair
        B(m, fax - 1, Rf - 0.2, 7.0, 32, Rf + 1.8, 9.0, SPR, grain="x")
        B(m, fax - 3, Rf - 0.4, 3.2, fax + 3, Rf + 1.4, 12.8, SPR, grain="z")      # splinter bar
        B(m, 29.0, Rf - 0.9, -0.5, 31.0, Rf + 1.1, 16.5, SPR, grain="z")           # yoke bar for the pair
        B(m, 29.9, Rf - 0.9, 6.4, 31.1, Rf + 1.1, 9.6, IRON, grain=None)
        for z in (-0.9, 16.2):
            B(m, 29.0 - 0.1, Rf - 1.1, z, 31.1, Rf + 1.3, z + 0.7, IRON, grain=None)
        B(m, 22.0, Rf + 1.8, 7.3, 24.0, Rf + 2.8, 8.7, TIRE, grain=None)           # pole strap


def side_frame_posts(m, xs, y0, y1, w=1.6):
    for x in xs:
        B(m, x, y0, 15.4, x + w, y1, 16.5, SPR, grain="y")
        B(m, x, y0, -0.5, x + w, y1, 0.6, SPR, grain="y")


def lantern_post(m, x, side, ybase, ytop=31.2, reach=5.0, s=0.75):
    """a corner post carried up as a pole with a braced arm pointing forward; the lantern hangs in front of the wagon."""
    za, zb = (15.4, 16.5) if side > 0 else (-0.5, 0.6)
    zm = (za + zb) / 2
    B(m, x, ybase, za, x + 1.5, ytop, zb, DARK, grain="y")
    B(m, x - 0.15, ytop, za - 0.15, x + 1.65, ytop + 0.7, zb + 0.15, IRON, grain=None)                # brass cap
    B(m, x + 1.5, ytop - 1.2, zm - 0.55, x + 1.5 + reach, ytop, zm + 0.55, DARK, grain="x")
    cx, cy = x + 1.5 + 1.5, ytop - 2.7
    B(m, cx - 1.7, cy - 0.45, zm - 0.45, cx + 1.7, cy + 0.45, zm + 0.45, DARK, grain="x", rot=("z", 45, (cx, cy, zm)))
    xl = x + 1.5 + reach - 0.9
    chain(m, xl, ytop - 3.0, ytop - 1.2, zm)
    lantern(m, xl, ytop - 3.0 - 11 * s, zm, s)


# ================================================================ LEVEL 3: farm wagon
def level3(pose=0):
    m = Model()
    x0, x1 = -10.0, 21.0
    gear(m, x0, x1, -2.5, 14.5, hitch="shafts", pose=pose)
    xs = post_xs(x0, x1, 5)
    ys = [(14.5, 18.2), (19.4, 22.0), (23.2, 25.4)]
    for (za, zb) in ((0.6, 1.7), (14.3, 15.4)):
        for (ya, yb) in ys:
            B(m, x0, ya, za, x1, yb, zb, OAK, grain="x", skip=("up",) if yb == 25.4 else ())
        B(m, x0 - 0.3, 25.4, za - 1.1 if za < 5 else za - 0.9, x1 + 0.3, 26.9, zb + (0.9 if za < 5 else 1.1), SPR, grain="x")
    side_frame_posts(m, xs, 14.5, 25.4)
    # end boards (rear, front)
    for xa, xb in ((x0 + 0.2, x0 + 1.3), (x1 - 1.3, x1 - 0.2)):
        for (ya, yb) in ys:
            B(m, xa, ya, 1.7, xb, yb, 14.3, OAK, grain="z")
    B(m, x0 - 0.4, 25.0, 0.0, x0 + 1.6, 26.7, 16.0, SPR, grain="z")
    B(m, x1 - 1.6, 25.0, 0.0, x1 + 0.4, 26.7, 16.0, SPR, grain="z")
    # iron corner brackets
    for x in (x0 - 0.1, x1 - 1.5):
        for z in (-0.6, 16.4):
            pass
    # cargo: crates behind, hay in the middle, sacks in front
    crate(m, x0 + 1.5, 14.5, 1.8, 7, 6.5, 6)
    crate(m, x0 + 1.5, 14.5, 8.2, 7, 6.5, 6)
    crate(m, x0 + 2.0, 21.0, 4.0, 6.5, 6.0, 6.5)
    hay(m, x0 + 9.5, 14.5, 2.0, 9.5, 6.5, 6.0)
    hay(m, x0 + 9.5, 14.5, 8.2, 9.5, 6.5, 6.0)
    hay(m, x0 + 10.5, 21.0, 4.6, 9.0, 6.0, 6.8)
    B(m, x0 + 13.6, 14.5, 1.7, x0 + 14.3, 27.3, 2.4, ROPE, grain=None)            # rope round the stack
    B(m, x0 + 13.6, 27.0, 2.4, x0 + 14.3, 27.7, 13.6, ROPE, grain=None)
    B(m, x0 + 13.6, 14.5, 13.6, x0 + 14.3, 27.3, 14.3, ROPE, grain=None)
    sack(m, x0 + 20.4, 14.5, 2.2, 0, 6.0, 6.0, 5.0)
    sack(m, x0 + 20.4, 14.5, 8.4, 0, 6.0, 5.8, 5.2)
    sack(m, x0 + 21.6, 20.5, 4.6, 22.5, 6.0, 5.2, 5.0)
    lantern_post(m, x1 - 1.6, +1, 25.4)
    return finish(m, "level3")


# ================================================================ LEVEL 4: covered wagon
def canvas_cover(m, x0, x1, yc=21.0, a_out=9.0, t=1.3, tex=None, ribs=()):
    """canvas on hoops: the thick canvas shell shows wooden hoop ends at the open front and back;
    ribs = x positions of hoops that stand proud of the canvas"""
    arch(m, x0, x1, 8.0, yc, a_out, t, tex or CANVAS, ends=SPR)
    for xr in ribs:
        arch(m, xr, xr + 1.2, 8.0, yc, a_out + 0.35, t + 0.35, SPR)


def level4(pose=0):
    m = Model()
    x0, x1 = -12.0, 22.0
    gear(m, x0, x1, -4.0, 15.0, hitch="shafts", pose=pose)
    cx1 = 11.0
    # sides: solid boards, posts, rail
    for (za, zb) in ((0.6, 1.7), (14.3, 15.4)):
        B(m, x0, 14.5, za, x1, 21.0, zb, OAK, grain="x", skip=("up",))
        B(m, x0 - 0.3, 21.0, za - 1.1 if za < 5 else za - 0.9, x1 + 0.3, 22.4, zb + (0.9 if za < 5 else 1.1), SPR, grain="x")
    side_frame_posts(m, post_xs(x0, x1, 5), 14.5, 21.0)
    # rear board and front board
    B(m, x0 + 0.2, 14.5, 1.7, x0 + 1.3, 21.0, 14.3, OAK, grain="y", skip=("up",))
    B(m, x1 - 1.3, 14.5, 1.7, x1 - 0.2, 20.0, 14.3, OAK, grain="y")
    B(m, x0 - 0.4, 20.6, 0.0, x0 + 1.6, 22.2, 16.0, SPR, grain="z")
    B(m, x1 - 1.6, 20.6, 0.0, x1 + 0.4, 22.2, 16.0, SPR, grain="z")
    # canvas on hoops
    canvas_cover(m, x0 + 0.5, cx1, ribs=(x0 + 8.0, x0 + 16.0))
    # tail: a sack and a crate peeping out under the cover
    sack(m, x0 + 2.0, 14.5, 2.2, 0, 6.0, 6.0, 5.0)
    crate(m, x0 + 2.0, 14.5, 8.0, 7, 6.5, 6)
    sack(m, x0 + 9.0, 14.5, 2.4, 0, 6.0, 5.8, 5.0)
    crate(m, x0 + 9.0, 14.5, 8.4, 6.5, 5.5, 5.5)
    # driver's bench: a coach box with a padded seat and a backrest
    B(m, 13.2, 14.5, 1.0, 20.2, 19.6, 15.0, OAK, grain="x", skip=("up", "down"))
    B(m, 12.9, 19.6, 0.6, 20.6, 20.7, 15.4, SPR, grain="x")
    B(m, 13.4, 20.7, 1.6, 19.9, 21.5, 14.4, RED, grain=None)
    B(m, 12.6, 21.0, 1.2, 13.6, 25.8, 14.8, OAK, grain="y")
    B(m, 12.3, 25.8, 0.8, 13.9, 26.9, 15.2, SPR, grain="z")
    for z in (0.8, 14.0):
        B(m, 12.4, 20.7, z, 13.8, 26.0, z + 1.2, SPR, grain="y")
    # water barrel strapped to the camera side, on a bracketed ledge
    bx, bz = 6.0, 22.4
    B(m, bx - 3.9, 13.4, 16.5, bx + 3.9, 14.5, 25.8, SPR, grain="z")
    for xx in (bx - 3.1, bx + 2.1):
        B(m, xx, 11.2, 16.5, xx + 1.0, 13.4, 17.5, SPR, grain="y")
        B(m, xx, 11.5, 17.4, xx + 1.0, 13.5, 25.2, SPR, grain="z", rot=None) if False else None
    barrel(m, bx, 14.5, bz, 6.6, 10.0)
    B(m, bx - 3.0, 24.5, bz - 3.0, bx + 3.0, 25.1, bz + 3.0, SPR, grain="x")      # lid
    for yy in (17.0, 21.0):
        B(m, bx - 1.6, yy, 16.5, bx - 0.6, yy + 0.9, bz - 2.6, TIRE, grain=None)
        B(m, bx + 1.2, yy, 16.5, bx + 2.2, yy + 0.9, bz - 2.6, TIRE, grain=None)
    B(m, bx + 3.2, 16.6, bz - 0.8, bx + 5.0, 17.6, bz + 0.8, IRON, grain=None)    # tap
    lantern_post(m, x1 - 1.6, +1, 22.2)
    return finish(m, "level4")


# ================================================================ LEVEL 5: market wagon
def timber_side(m, x0, x1, south=True):
    """half-timbered side: plaster panel, dark-oak frame, braces. south = the camera side."""
    za, zb = (14.3, 15.5) if south else (0.5, 1.7)             # plaster
    sgn = 1 if south else -1
    zf0, zf1 = (14.6, 16.2) if south else (-0.2, 1.4)           # rails
    B(m, x0, 15.4, za, x1, 20.2, zb, PLASTER, grain=None, skip=("up", "down"))
    B(m, x0 - 0.3, 14.5, zf0, x1 + 0.3, 15.6, zf1, DARK, grain="x")
    B(m, x0 - 0.4, 20.0, zf0 - (0.2 if south else 0.6), x1 + 0.4, 21.4, zf1 + (0.6 if south else 0.2), DARK, grain="x")
    xs = post_xs(x0, x1, 5)
    for x in xs:
        B(m, x, 14.5, 15.4 if south else -0.5, x + 1.6, 21.0, 16.5 if south else 0.6, DARK, grain="y")
    # braces in the first and third bays (a lean the other way on the other side)
    for bay in (0, 2):
        xa = xs[bay] + 1.6
        xb = xs[bay + 1]
        cxm, cym = (xa + xb) / 2, 17.8
        ang = 22.5 if (bay == 0) == south else -22.5
        L = (xb - xa) / math.cos(math.radians(22.5)) * 0.5 + 0.2
        B(m, cxm - L, cym - 0.5, 14.9 if south else 0.0, cxm + L, cym + 0.5, 16.0 if south else 1.1, DARK, grain="x",
          rot=("z", ang, (cxm, cym, 8)))


def level5(pose=0):
    m = Model()
    x0, x1 = -15.4, 22.0
    gear(m, x0, x1, -6.4, 14.0, hitch="pole", pose=pose)
    for south in (True, False):
        timber_side(m, x0, x1, south)
    # end boards
    B(m, x0 + 0.1, 14.5, 1.7, x0 + 1.3, 21.0, 14.3, OAK, grain="y", skip=("up",))
    B(m, x1 - 1.3, 14.5, 1.7, x1 - 0.1, 20.0, 14.3, OAK, grain="y")
    B(m, x0 - 0.4, 20.6, -0.3, x0 + 1.6, 22.0, 16.3, DARK, grain="z")
    B(m, x1 - 1.6, 20.6, -0.3, x1 + 0.4, 22.0, 16.3, DARK, grain="z")
    # canvas cover with a red hem
    cx0, cx1 = x0 + 1.6, 10.5
    canvas_cover(m, cx0, cx1, yc=21.0, ribs=(x0 + 17.5,))
    for zz in (16.95, -0.95 - 0.35):
        B(m, cx0 + 1.5, 19.3, zz, cx1 - 1.5, 20.9, zz + 0.35, RED, grain=None, skip=("up", "down") if False else ())
    # striped awning on the camera side, high enough to leave the counter and the timber work in view
    ay, az = 27.0, 14.7
    B(m, -13.0, ay - 1.0, az - 0.6, 8.4, ay + 0.5, az + 0.9, SPR, grain="x")                 # awning rail
    xa = -12.5
    for i in range(5):
        tex = RED if i % 2 == 0 else "white_wool"
        B(m, xa + i * 4, ay - 0.35, az, xa + (i + 1) * 4, ay + 0.35, az + 8.6, tex, grain=None, rot=("x", 22.5, (0, ay, az)))
        hh = 3.0 if i % 2 == 0 else 2.4
        B(m, xa + i * 4, 24.3 - hh, 22.2, xa + (i + 1) * 4, 24.3, 22.9, tex, grain=None)
    for xs_ in (-11.6, 6.9):
        B(m, xs_, 19.95, 16.4, xs_ + 1.0, 20.85, 16.4 + 5.4, SPR, grain="x", rot=("x", -22.5, (0, 20.4, 16.4)))
    # a hinged counter under the awning with market goods
    B(m, -9.0, 17.6, 16.0, 3.0, 18.4, 22.8, OAK, grain="x")
    for xb in (-8.0, 1.6):
        B(m, xb, 15.0, 16.3, xb + 1.0, 16.0, 20.2, SPR, grain="z", rot=("x", -22.5, (0, 16.0, 16.3)))
    B(m, -7.6, 18.4, 17.2, -3.0, 22.4, 21.6, "pumpkin_side", top="pumpkin_top", grain=None)
    B(m, -2.4, 18.4, 17.4, 1.8, 21.4, 21.6, "melon_side", top="melon_top", grain=None)
    # driver's coach box, seat and backrest
    B(m, 12.8, 14.5, 1.0, 19.6, 19.4, 15.0, OAK, grain="x", skip=("up", "down"))
    B(m, 12.5, 19.4, 0.5, 20.0, 20.5, 15.5, DARK, grain="x")
    B(m, 13.0, 20.5, 1.4, 19.4, 21.3, 14.6, RED, grain=None)
    B(m, 12.1, 20.8, 1.2, 13.1, 25.4, 14.8, OAK, grain="y")
    B(m, 11.8, 25.4, 0.8, 13.4, 26.6, 15.2, DARK, grain="z")
    for z in (0.8, 14.0):
        B(m, 11.9, 20.5, z, 13.3, 25.8, z + 1.2, DARK, grain="y")
    # two lanterns at the front corners, a pennant at the rear
    lantern_post(m, x1 - 1.6, +1, 22.0)
    lantern_post(m, x1 - 1.6, -1, 22.0)
    B(m, x0 + 0.1, 22.0, 14.9, x0 + 1.5, 31.4, 16.3, DARK, grain="y")
    B(m, x0 - 0.05, 31.4, 14.75, x0 + 1.65, 32.0, 16.45, IRON, grain=None)
    for i, (tex, hgt) in enumerate(((RED, 2.8), ("white_wool", 2.3), (RED, 1.7))):
        B(m, x0 + 0.45, 31.0 - hgt, 16.3 + i * 2.7, x0 + 1.15, 31.0, 16.3 + (i + 1) * 2.7, tex, grain=None)
    return finish(m, "level5")


LEVELS = {2: level2, 3: level3, 4: level4, 5: level5}

# the designer's frame -> make_wagons.py's frame: a quarter turn about the vertical (x, z) -> (16 - z, x), so the front,
# which was +x, is +z, and the side the camera saw (+z) is -x. A true turn, not a mirror: nothing changes sides.
NEW_FACE = {"north": "east", "south": "west", "east": "south", "west": "north", "up": "up", "down": "down"}


def to_draw(el):
    """One element of the designer's frame in make_wagons.py's frame. The pieces the texture runs along (the top and the
    bottom) turn a quarter with the solid, so planks keep running along the wagon; the sides need nothing."""
    a, b = el["from"], el["to"]
    out = {"from": [round(16 - b[2], 3), a[1], round(a[0], 3)], "to": [round(16 - a[2], 3), b[1], round(b[0], 3)]}
    faces = {}
    for f, spec in el["faces"].items():
        spec = dict(spec)
        if f in ("up", "down"):
            spec["rotation"] = (spec.get("rotation", 0) + (90 if f == "up" else 270)) % 360
            if spec["rotation"] == 0:
                del spec["rotation"]
        faces[NEW_FACE[f]] = spec
    out["faces"] = {f: faces[f] for f in ("north", "south", "east", "west", "up", "down") if f in faces}
    rot = el.get("rotation")
    if rot:
        o = rot["origin"]
        # an axis that was along z is now along -x (its angle changes sign), x is now z, y stays
        axis, ang = {"x": ("z", rot["angle"]), "y": ("y", rot["angle"]), "z": ("x", -rot["angle"])}[rot["axis"]]
        out["rotation"] = {"origin": [round(16 - o[2], 3), o[1], round(o[0], 3)], "axis": axis, "angle": ang}
    if "shade" in el:
        out["shade"] = el["shade"]
    return out


def levels(pose):
    """{level: (elements in make_wagons.py's frame, {texture name: texture})} for one wheel pose."""
    out = {}
    for lv, fn in LEVELS.items():
        m = fn(pose)
        out[lv] = ([to_draw(e) for e in m.els], dict(m.tex))
    return out
