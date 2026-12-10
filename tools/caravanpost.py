"""The Caravan Post - the trading post (design B, picked by the owner, copper caps on the bird towers).

x east, z south. The hall's counter faces SOUTH (+z) into the yard and the road runs out through the
south edge. y = 0 is the ground course; a citizen stands at y = 1. Box (-12,0,-12)..(12,22,12), hut
block at (-2,1,-4), the same at every level.

THE PICTURE. A timber-framed warehouse hall on a stone plinth (the north range, deepslate roof) with
a striped awning over the clerk's counter. On its east end the DOVECOTE tower, on its west end (from
level 4) the taller EAGLE MEWS with a falconer's platform; both carry copper caps and the colony
windsock. In front a cobbled yard: covered wagons parked on the east side, market stalls under striped
wool awnings and a stable range on the west, a weighing crane, crates, barrels, hay. The road leaves
through the south edge, framed by posts and a lantern lintel; at level 5 the yard is walled and the
road passes under a steep-gabled gatehouse with a balcony.

THE LEVELS.
  1  waystation: hall, one market stall, one covered wagon, hitching rail and trough, a framed gate,
     a small dovecote loft with one perch, an oak tree where the stable will grow.
  2  second stall, the first stable stall, hoist crane and gablet, a falconer's stand where the mews
     will rise (second perch), brick inlay in the yard.
  3  second wagon, the tall dovecote with nest holes on all four faces and a louvre cupola, a well,
     second stable stall, gravel yard.
  4  the eagle mews tower with its falconer's platform and perch arm, third stall, brick-paved yard.
  5  gatehouse over the road, stone yard wall with fire baskets, handcart bay, full stable.

Racks (minecolonies:blockminecoloniesrack) 2/3/4/6/8; tags loading, stable, road, perch and the
name tag are listed per level by `python tools/caravanpost.py`, checked by tools/check_post.py.
"""
from voxel import Structure

from pieces import RACK, door, ladder, lantern, chain, speck, candle

HUT = "colonies_at_war:blockhutcaravanpost[facing=south]"
HUT_POS = (-2, 1, -4)
BOX = ((-12, 0, -12), (12, 22, 12))

CARTERS = {1: 1, 2: 1, 3: 2, 4: 2, 5: 3}
PIGEONS = {1: 1, 2: 1, 3: 2, 4: 2, 5: 3}
EAGLES = {1: 0, 2: 1, 3: 1, 4: 1, 5: 2}
# RACKS is copied by hand into tools/postprintgate/PostPrintGate.java (RACKS there): change both together
RACKS = {1: 2, 2: 3, 3: 4, 4: 6, 5: 8}
# parked covered wagons: (centre x, first z, accent, the end the tongue points to); see wagon()
WAGONS = {lv: [(8, -3, "red", "south")] + ([(8, 6, "blue", "north")] if lv >= 3 else []) for lv in range(1, 6)}

HALL = (-6, -11, 6, -5)          # outer walls x0, z0, x1, z1
ROAD = (0, 1, 12)
STABLE_CELL = (10, 1, 1)

# tools/isorender.py --docs caravanpost: the flat set. The textured Blender renders own the plain
# docs/renders/caravanpost-level<N>.png names, so the flat ones carry a suffix.
RENDER_LEVELS = (1, 5)
RENDER_CELL = 9
RENDER_SUFFIX = "-flat"
ROOM_TOP = {1: 4, 2: 4, 3: 4, 4: 4, 5: 4}      # the cutaway keeps the courses up to the hall's eaves

P = {
    "stone": "minecraft:stone_bricks", "stone2": "minecraft:mossy_stone_bricks", "stone3": "minecraft:cracked_stone_bricks",
    "cobble": "minecraft:cobblestone", "cobble2": "minecraft:mossy_cobblestone",
    "plaster": "minecraft:smooth_sandstone", "rplank": "minecraft:spruce_planks",
    "beam": "minecraft:dark_oak_log", "plank": "minecraft:dark_oak_planks", "oak": "minecraft:oak_planks",
    "spruce": "minecraft:spruce_planks", "glass": "minecraft:glass_pane",
    "roof": "minecraft:deepslate_tiles", "m_sup": "minecraft:spruce_planks",
    "shingle": "domum_ornamentum:shingle",
    "floor": "minecraft:spruce_planks", "floor2": "minecraft:dark_oak_planks",
}


# ------------------------------------------------------------------ block-state helpers
def st(block, facing, half="bottom", shape="straight"):
    return f"{block}[facing={facing},half={half},shape={shape},waterlogged=false]"


def sl(block, kind="bottom"):
    return f"{block}[type={kind},waterlogged=false]"


def lg(kind, axis="y"):
    return f"minecraft:{kind}[axis={axis}]"


def wool(c):
    return f"minecraft:{c}_wool"


def trap(kind, facing, half="bottom", open_=True):
    return (f"minecraft:{kind}_trapdoor[facing={facing},half={half},open={'true' if open_ else 'false'},"
            f"powered=false,waterlogged=false]")


def fence(kind):
    return f"minecraft:{kind}_fence[north=false,south=false,east=false,west=false,waterlogged=false]"


def pane():
    return "minecraft:glass_pane[north=false,south=false,east=false,west=false,waterlogged=false]"


def wallb(kind):
    return f"minecraft:{kind}_wall[north=none,south=none,east=none,west=none,up=true,waterlogged=false]"


def lamp(hanging=False):
    return lantern("minecraft:lantern", hanging)


def barrel(facing="up"):
    return f"minecraft:barrel[facing={facing},open=false]"


def crate():
    return "minecraft:composter[level=0]"


HAY = "minecraft:hay_block[axis=y]"


def gate_(kind, facing, open_=False):
    return f"minecraft:{kind}_fence_gate[facing={facing},in_wall=false,open={'true' if open_ else 'false'},powered=false]"


# ------------------------------------------------------------------ roofs
def roof_stair(s, x, y, z, facing, rough, shape="straight", half="bottom"):
    if rough == "brick":
        s.set(x, y, z, st("minecraft:brick_stairs", facing, half, shape))
    elif rough == "copper":
        s.set(x, y, z, st("minecraft:oxidized_cut_copper_stairs", facing, half, shape))
    elif rough:
        s.set(x, y, z, st("minecraft:spruce_stairs", facing, half, shape))
    else:
        s.mixed(x, y, z, st(P["shingle"], facing, half, shape), P["roof"], P["m_sup"])


def roof_cap(s, x, y, z, rough):
    if rough == "brick":
        s.set(x, y, z, sl("minecraft:brick_slab", "bottom"))
    elif rough == "copper":
        s.set(x, y, z, sl("minecraft:oxidized_cut_copper_slab", "bottom"))
    elif rough:
        s.set(x, y, z - 0, sl("minecraft:spruce_slab", "bottom"))
    else:
        s.mixed(x, y, z, sl("domum_ornamentum:vanilla_slab_compat", "bottom"), P["roof"])


def roof_solid(s, x, y, z, rough):
    s.set(x, y, z, {"brick": "minecraft:bricks", "copper": "minecraft:oxidized_cut_copper"}.get(rough)
          or ("minecraft:spruce_planks" if rough else P["roof"]))


def cap_rough():
    """The two bird-tower caps are copper (the owner's pick); every other roof is deepslate."""
    return "copper"


def ry_of(c, b0, b1, base):
    return base + min(c - b0, b1 - c)


def gable_roof(s, axis, a0, a1, b0, b1, base, rough):
    """Ridge along `axis`; rows across it are b0..b1 (odd count); rising one course per row."""
    mid = (b0 + b1) // 2
    for c in range(b0, b1 + 1):
        ry = ry_of(c, b0, b1, base)
        for a in range(a0, a1 + 1):
            x, z = (a, c) if axis == "x" else (c, a)
            if c == mid:
                roof_solid(s, x, ry - 1, z, rough)
                roof_cap(s, x, ry, z, rough)
            else:
                if axis == "x":
                    f = "south" if c < mid else "north"
                else:
                    f = "east" if c < mid else "west"
                roof_stair(s, x, ry, z, f, rough)


def gable_end(s, axis, a, b0, b1, base, fill, trim=None, y_from=None):
    """Fill the triangle under the roof at the end plane `a`."""
    mid = (b0 + b1) // 2
    for c in range(b0, b1 + 1):
        ry = ry_of(c, b0, b1, base)
        for y in range(y_from if y_from is not None else base, ry):
            x, z = (a, c) if axis == "x" else (c, a)
            top = (y == ry - 1)
            blk = trim if (trim and top and c != mid) else fill
            s.set(x, y, z, blk)


def hip_pyramid(s, x0, z0, x1, z1, y, rough, cap=None):
    """A hipped pyramid on the rectangle (inclusive): rings of stairs, inner rings one higher."""
    while x0 <= x1 and z0 <= z1:
        if x0 == x1 or z0 == z1:                       # a ridge strip is left: solid + slabs
            for x in range(x0, x1 + 1):
                for z in range(z0, z1 + 1):
                    roof_solid(s, x, y, z, rough)
                    roof_cap(s, x, y + 1, z, rough)
            return y + 1
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if not (x in (x0, x1) or z in (z0, z1)):
                    continue
                n, so, w, e = z == z0, z == z1, x == x0, x == x1
                if (n or so) and (w or e):
                    f = ("south" if n else "north")
                    # outer corner whose tall quarter points at the centre
                    if n and w:
                        shape = "outer_left"
                    elif n and e:
                        shape = "outer_right"
                    elif so and w:
                        shape = "outer_right"
                    else:
                        shape = "outer_left"
                    roof_stair(s, x, y, z, f, rough, shape)
                elif n:
                    roof_stair(s, x, y, z, "south", rough)
                elif so:
                    roof_stair(s, x, y, z, "north", rough)
                elif w:
                    roof_stair(s, x, y, z, "east", rough)
                else:
                    roof_stair(s, x, y, z, "west", rough)
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                roof_solid(s, x, y, z, rough)
        x0 += 1; z0 += 1; x1 -= 1; z1 -= 1; y += 1
    return y


# ------------------------------------------------------------------ small props
def stone(x, y, z, rough=False):
    if rough:
        return P["cobble2"] if speck(x, y, z, 5) else P["cobble"]
    if speck(x, y, z, 11):
        return P["stone2"]
    return P["stone3"] if speck(x, y, z, 7) else P["stone"]


def rnd(x, z, n, salt=0):
    """A stable pseudo-random scatter (not a stripe pattern)."""
    h = (x * 73856093) ^ (z * 19349663) ^ (salt * 83492791)
    return (h >> 3) % n


def ground(x, z, kind):
    r = rnd(x, z, 10)
    if kind == "cobble":
        return P["cobble2"] if r == 0 else ("minecraft:andesite" if r == 1 else P["cobble"])
    if kind == "brick":
        return P["stone2"] if r == 0 else (P["stone3"] if r == 1 else P["stone"])
    if kind == "gravel":
        return "minecraft:gravel" if r < 6 else ("minecraft:coarse_dirt" if r < 8 else "minecraft:dirt_path")
    return "minecraft:dirt_path"


def shutter_pair(s, x, y, z, side_dir, facing):
    """Open trapdoor shutters left and right of a window in an east-west wall."""
    s.set(x - 1, y, z + side_dir, trap("dark_oak", facing))
    s.set(x + 1, y, z + side_dir, trap("dark_oak", facing))


def lantern_post(s, x, z, h=3, kind="dark_oak"):
    for y in range(1, h + 1):
        s.set(x, y, z, fence(kind))
    s.set(x, h + 1, z, lamp())


def hanging_lamp(s, x, y, z):
    s.set(x, y, z, lamp(hanging=True))


def awning_x(s, x0, x1, zwall, step, ytop, c1, c2, drop=2, post_kind="dark_oak"):
    """A stepped striped awning on the south side of a wall running east-west (`step` = +1).
    It leaves the wall at ytop and falls one course per row for `drop` rows; the stripes run
    away from the wall; a rafter under each step ties it back and fence posts carry the front."""
    for i in range(1, drop + 2):
        z = zwall + step * i
        y = ytop - (i - 1)
        for x in range(x0, x1 + 1):
            s.set(x, y, z, wool(c1 if (x - x0) % 2 == 0 else c2))
    # front posts under the last row
    zf = zwall + step * (drop + 1)
    yf = ytop - drop
    for x in (x0, x1):
        for y in range(1, yf - 1):
            s.set(x, y, zf, fence(post_kind))
        s.set(x, yf - 1, zf, fence(post_kind))
    # rafters at the ends tie the steps to the wall
    for i in range(1, drop + 1):
        z = zwall + step * i
        y = ytop - i
        for x in (x0, x1):
            s.set(x, y, z, P["plank"])


# ------------------------------------------------------------------ the pieces
def yard(s, level):
    """Paving grows with the level: a cobbled apron and avenue, then the whole yard."""
    for x in range(-12, 13):
        for z in range(-4, 13):
            avenue = -4 <= x <= 3
            apron = z <= -2 and -8 <= x <= 8
            lane = (4 <= x <= 12) or (-12 <= x <= -5)
            if level >= 4:
                k = "brick" if (avenue or apron) else "cobble"
            elif level == 3:
                k = "cobble" if (avenue or apron) else ("gravel" if -11 <= x <= 12 else None)
            elif level == 2:
                k = "cobble" if (avenue or apron) else ("gravel" if (x >= 4 or x <= -5) and z < 8 else None)
            else:
                k = "cobble" if (abs(x) <= 1 or apron) else ("gravel" if rnd(x, z, 5, 3) == 0 and z < 6 else None)
            if k:
                s.set(x, 0, z, ground(x, z, k))
    for x in range(-6, 7):
        for z in range(-4, -1):
            s.set(x, 0, z, ground(x, z, "brick" if level > 1 else "cobble"))
    # warm inlay: a red-brick road edge and a diamond pattern in front of the hall
    if level >= 2:
        for z in range(-1, 12):
            s.set(-3, 0, z, "minecraft:bricks"); s.set(2, 0, z, "minecraft:bricks")
            s.set(0, 0, z, "minecraft:polished_andesite" if z % 2 == 0 else P["stone"])
        for x in range(-6, 7):
            for z in range(-4, -1):
                if (x + z) % 4 == 0:
                    s.set(x, 0, z, "minecraft:bricks")


def hall(s, level):
    rough = level == 1
    x0, z0, x1, z1 = HALL
    base = 7
    # floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x0 < x < x1 and z0 < z < z1:
                s.set(x, 0, z, (P["floor"] if (x + z) % 2 == 0 or rough else P["floor2"]) if abs(x) > 1 else P["stone"])
            else:
                s.set(x, 0, z, stone(x, 0, z, rough))
    # walls y1..3 stone, y4 girt, y5..6 plaster, y7 plate
    infill = P["rplank"] if rough else P["plaster"]
    for y in range(1, 7):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if not (x in (x0, x1) or z in (z0, z1)):
                    continue
                if y <= 3:
                    b = stone(x, y, z, rough)
                elif y == 4:
                    b = lg("dark_oak_log", "x" if z in (z0, z1) else "z")
                else:
                    b = infill
                s.set(x, y, z, b)
    # corner + pier posts, full height
    posts_front = [-6, -2, 2, 6]
    for x in posts_front:
        for z in (z0, z1):
            for y in range(1, 7):
                s.set(x, y, z, lg("dark_oak_log", "y"))
    for x in (-3, 0, 3) :
        for y in range(5, 7):
            s.set(x, y, z0, lg("dark_oak_log", "y"))
    for z in (z0, z1, -8):
        for x in (x0, x1):
            for y in range(1, 7):
                s.set(x, y, z, lg("dark_oak_log", "y"))
    # plate on top
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            s.set(x, 7, z, lg("dark_oak_log", "x"))
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            s.set(x, 7, z, lg("dark_oak_log", "z"))

    # ---- front bays (south wall z1)
    bays = {"L": (-5, -3), "C": (-1, 1), "R": (3, 5)}
    open_bays = {"C"}
    if level >= 3:
        open_bays.add("L")
    if level >= 5:
        open_bays.add("R")
    for name, (a, b) in bays.items():
        for x in range(a, b + 1):
            for y in range(1, 4):
                if name in open_bays:
                    s.set(x, y, z1, None)
                else:
                    # closed barn doors: plank leaves with a cross bar and iron-ish handles
                    s.set(x, y, z1, P["plank"])
                    if y == 2:
                        s.set(x, y, z1, lg("dark_oak_log", "x"))
        if name in open_bays:
            # chamfered arch corners
            s.set(a, 3, z1, st("minecraft:stone_brick_stairs", "west", "top"))
            s.set(b, 3, z1, st("minecraft:stone_brick_stairs", "east", "top"))
            # lintel keystone
            s.set((a + b) // 2, 4, z1, "minecraft:chiseled_stone_bricks")
        else:
            # closed bay: vertical battens and a lantern above
            s.set((a + b) // 2, 3, z1, P["plank"])
    # windows in the upper floor: y5..6 panes with shutters, over each bay
    for wx in (-4, 0, 4):
        s.set(wx, 6, z1, pane())
        s.set(wx, 5, z1, pane())
        shutter_pair(s, wx, 5, z1 + 1, 0, "south")
        shutter_pair(s, wx, 6, z1 + 1, 0, "south")
        # timber arch frame: chamfered brackets beside the head of every window
        s.set(wx - 1, 6, z1, st("minecraft:dark_oak_stairs", "west", "top"))
        s.set(wx + 1, 6, z1, st("minecraft:dark_oak_stairs", "east", "top"))
        s.set(wx - 1, 5, z1, st("minecraft:dark_oak_stairs", "west", "bottom"))
        s.set(wx + 1, 5, z1, st("minecraft:dark_oak_stairs", "east", "bottom"))
        if wx != -4:                                   # flower box on a slab under the sill
            s.set(wx, 4, z1 + 1, sl("minecraft:dark_oak_slab", "top"))
            s.set(wx, 5, z1 + 1, "minecraft:potted_red_tulip" if wx == 0 else "minecraft:potted_azure_bluet")
    # windows in the plinth, side bays: small barred slits on the long north wall
    for x in (-4, -1, 2, 5):
        s.set(x, 2, z0, pane())
        s.set(x, 3, z0, pane())
    # north wall: stone buttresses, and the upper floor jettied one block out on dark-oak brackets
    for x in range(x0, x1 + 1):
        s.set(x, 4, z0 - 1, st("minecraft:dark_oak_stairs", "south", "top"))
        for y in (5, 6):
            if x in (x0, x1) or x in (-3, 0, 3):
                s.set(x, y, z0 - 1, lg("dark_oak_log", "y"))
            else:
                s.set(x, y, z0 - 1, infill)
    for x in (-4, -1, 2, 5):
        s.set(x, 5, z0 - 1, pane()); s.set(x, 6, z0 - 1, pane())
    for bx in (-3, 3):
        for y in range(1, 4):
            s.set(bx, y, z0 - 1, stone(bx, y, z0 - 1))
            s.set(bx, y, z0, stone(bx, y, z0))
        s.set(bx, 4, z0 - 1, st("minecraft:stone_brick_stairs", "south", "top"))

    # gable ends (x = +-6): plaster with timber trim and a round-ish window
    for xe in (x0, x1):
        gable_end(s, "x", xe, z0 - 1, z1 + 1, base, infill, trim=lg("dark_oak_log", "z"))
        s.set(xe, base + 1, -8, pane())
        s.set(xe, base + 2, -8, pane())
        s.set(xe, base + 3, -8, lg("dark_oak_log", "y"))
    # the roof: ridge along x, rows z0-1 .. z1+1
    gable_roof(s, "x", x0, x1, z0 - 1, z1 + 1, base, False)
    # eave plates under the roof at the gable ends need nothing more.
    # trusses inside: tie beams every 3 blocks and hanging lamps
    for x in (-4, -1, 2, 5):
        for z in range(z0 + 1, z1):
            s.set(x, 7, z, lg("dark_oak_log", "z"))
    for x in (-4, -1, 2, 5):
        for z in (-9, -7):
            hanging_lamp(s, x, 6, z)
    for lx in (-6, 2, 5):
        hanging_lamp(s, lx, 6, z1 + 1)
    # a chimney through the north slope, with a campfire for smoke
    for cx in (-4, -3):
        for y in range(9, 13):
            s.set(cx, y, -10, stone(cx, y, -10))
        s.set(cx, 13, -10, sl("minecraft:stone_brick_slab", "bottom"))
    s.set(-4, 13, -10, "minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]")
    # roof dormer: loading-hoist gablet over the central bay (level 2+)
    if level >= 2:
        hoist_gablet(s, level)


def hoist_gablet(s, level):
    """A small gabled hoist dormer on the front slope over the central bay: the warehouse
    silhouette. Walls x=-2..2 rise from the plate at z=-5 to meet a cross gable."""
    z = -5
    # front wall of the dormer continues the facade: y8..10
    for x in range(-2, 3):
        for y in range(8, 10):
            s.set(x, y, z, P["plaster"])
    for x in (-2, 2):
        for y in range(8, 10):
            s.set(x, y, z, lg("dark_oak_log", "y"))
    # loading hatch: opening 1 wide, 2 tall with doors
    s.set(0, 8, z, None)
    s.set(0, 9, z, None)
    s.set(0, 7, z, lg("dark_oak_log", "x"))
    # roof of the dormer: cross gable (ridge along z, rows x=-3..3), z from -8 .. -4
    for c in range(-3, 4):
        ry = 10 + min(c + 3, 3 - c)
        for zz in range(-7, -3):
            if c == 0:
                roof_solid(s, c, ry - 1, zz, False)
                roof_cap(s, c, ry, zz, False)
            else:
                roof_stair(s, c, ry, zz, "east" if c < 0 else "west", False)
    # front gable triangle at z=-5 plane above y9
    for c in range(-2, 3):
        ry = 10 + min(c + 3, 3 - c)
        for y in range(10, ry):
            s.set(c, y, z, P["plaster"])
    # the cross gable roof overruns to z=-4 (overhang): first row
    # beam projecting with a pulley + hanging lamp
    for dz in range(1, 3):
        s.set(0, 9, z + dz, lg("dark_oak_log", "z"))
    s.set(0, 8, z + 2, chain())
    s.set(0, 7, z + 2, chain())
    s.set(0, 6, z + 2, barrel("up"))
    # underside brace of the beam
    s.set(0, 8, z + 1, st("minecraft:dark_oak_stairs", "south", "top"))


def hut_counter(s, level):
    hx, hy, hz = HUT_POS
    s.set_anchor(hx, hy, hz, HUT)
    s.tag(hx, hy, hz, "name=Caravan Post")
    # counter to the west of the hut with ware on it, a candle-lit corner, plant pots
    s.set(hx - 1, 1, hz, barrel("up"))
    s.set(hx - 1, 2, hz, "minecraft:potted_blue_orchid")
    s.set(hx - 2, 1, hz, crate())
    s.set(hx - 2, 2, hz, "minecraft:potted_red_tulip")
    s.set(hx + 1, 1, hz, barrel("north"))
    s.set(hx + 1, 2, hz, candle(candles=2))
    # an awning over it: stepped red/white, left of the central door (x -5..-2)
    awning_x(s, -5, -2, -5, 1, 5, "red", "white", drop=1)
    for x in range(-5, -1):                           # dark-oak edge valance
        s.set(x, 4, -2, trap("dark_oak", "south"))
    # remove awning post that would stand on the hut's south cell
    s.set(-2, 1, -3, None)
    s.set(-2, 2, -3, None)
    s.set(-2, 3, -3, None)
    s.set(-5, 1, -3, fence("dark_oak"))


def interior(s, level):
    # racks along the back wall and sides
    spots = [(-4, -10), (4, -10), (-2, -10), (2, -10), (0, -10), (-5, -8), (5, -8), (-5, -7)]
    for (x, z) in spots[:RACKS[level]]:
        s.set(x, 1, z, RACK)
    # cargo piles to make it busy
    s.set(-3, 1, -10, crate()); s.set(-3, 2, -10, crate()); s.set(3, 1, -10, barrel("up")); s.set(3, 2, -10, barrel("up"))
    s.set(1, 1, -10, HAY); s.set(-1, 1, -10, barrel("up")); s.set(5, 1, -10, HAY); s.set(-5, 1, -10, barrel("up"))
    s.set(-5, 1, -9, crate()); s.set(5, 1, -9, crate()); s.set(5, 2, -9, barrel("up")); s.set(4, 1, -7, crate())
    s.set(-4, 1, -6, barrel("up")); s.set(3, 1, -6, HAY)
    # a table and the ledger
    s.set(-4, 1, -7, "minecraft:spruce_slab[type=top,waterlogged=false]")
    # tower doors (to the dovecote on the east, and the mews on the west from level 4)
    door_to(s, 6, 1, -9, "east")
    if level >= 4:
        door_to(s, -6, 1, -9, "west")


def door_to(s, x, y, z, facing):
    s.set(x, y, z, door("minecraft:dark_oak_door", facing, "lower", "left"))
    s.set(x, y + 1, z, door("minecraft:dark_oak_door", facing, "upper", "left"))
    xx = x + (1 if facing == "east" else -1)
    s.set(xx, y, z, None); s.set(xx, y + 1, z, None)


# ------------------------------------------------------------------ the towers
def tower_shell(s, x0, z0, x1, z1, y0, y1, rough_until, plaster, sym=None):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if not (x in (x0, x1) or z in (z0, z1)):
                    continue
                corner = x in (x0, x1) and z in (z0, z1)
                if corner:
                    b = lg("dark_oak_log", "y")
                elif y <= rough_until:
                    b = stone(x, y, z)
                else:
                    b = plaster
                s.set(x, y, z, b)


DIRS = {"east": (1, 0), "west": (-1, 0), "south": (0, 1), "north": (0, -1)}


def nest_hole(s, x, y, z, out):
    """A pigeon hole: a dark open trapdoor lying on the inner face of the hole, a slab ledge
    below it outside. `out` is the direction the wall faces."""
    s.set(x, y, z, trap("dark_oak", out, "bottom", True))
    dx, dz = DIRS[out]
    s.set(x + dx, y - 1, z + dz, sl("minecraft:spruce_slab", "top"))
    if rnd(x, z + y, 3, 7) == 0:                       # a pigeon on the ledge
        s.set(x + dx, y, z + dz, candle("white", 1, lit=False))


def loft_ring(s, x0, z0, x1, z1, y0, y1, fill):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if not (x in (x0, x1) or z in (z0, z1)):
                    continue
                corner = x in (x0, x1) and z in (z0, z1)
                s.set(x, y, z, lg("dark_oak_log", "y") if corner else fill)


def tower_panels(s, x0, z0, x1, z1, rows, skip=()):
    """Brace and window the plaster panels of a square shaft. Every face is two cells wide
    between the corner posts: a stair chevron (the brace) over twin slit windows, open shutters
    on the corner posts beside them. `rows` is a list of (y_bottom, y_top) panels."""
    faces = {
        "south": ([(x, z1) for x in range(x0 + 1, x1)], (0, 1)),
        "north": ([(x, z0) for x in range(x0 + 1, x1)], (0, -1)),
        "east": ([(x1, z) for z in range(z0 + 1, z1)], (1, 0)),
        "west": ([(x0, z) for z in range(z0 + 1, z1)], (-1, 0)),
    }
    for name, (cells, (dx, dz)) in faces.items():
        if name in skip:
            continue
        for (yb, yt) in rows:
            h = yt - yb + 1
            if h < 2:
                continue
            for i, (x, z) in enumerate(cells):
                if h >= 3:
                    along = "east" if (name in ("south", "north")) else "south"
                    ward = along if i == 0 else {"east": "west", "south": "north"}[along]
                    s.set(x, yb, z, st("minecraft:dark_oak_stairs", ward, "bottom"))
                    ys = range(yb + 1, yt + 1)
                else:
                    ys = range(yb, yt + 1)
                for y in ys:
                    s.set(x, y, z, pane())
            # shutters on the corner posts, level with the slits
            first, last = cells[0], cells[-1]
            for y in range(yb + (1 if h >= 3 else 0), yt + 1):
                if name in ("south", "north"):
                    for cx in (x0, x1):
                        s.set(cx, y, first[1] + dz, trap("spruce", name))
                else:
                    for cz in (z0, z1):
                        s.set(first[0] + dx, y, cz, trap("spruce", name))


def tower_plinth(s, x0, z0, x1, z1, skip=()):
    """A stepped stone-brick plinth one block out from the shaft at y=1."""
    SB = "minecraft:stone_brick_stairs"
    for x in range(x0, x1 + 1):
        if "south" not in skip:
            s.set(x, 1, z1 + 1, st(SB, "north"))
        if "north" not in skip:
            s.set(x, 1, z0 - 1, st(SB, "south"))
    for z in range(z0, z1 + 1):
        if "east" not in skip:
            s.set(x1 + 1, 1, z, st(SB, "west"))
        if "west" not in skip:
            s.set(x0 - 1, 1, z, st(SB, "east"))


def cupola(s, x, y, z):
    """A louvred pigeon cupola: stripped log, four open trapdoors, a slab hat."""
    s.set(x, y, z, lg("stripped_dark_oak_log", "y"))
    for (dx, dz, f) in ((-1, 0, "west"), (1, 0, "east"), (0, -1, "north"), (0, 1, "south")):
        s.set(x + dx, y, z + dz, trap("dark_oak", f))
    s.set(x, y + 1, z, sl("minecraft:oxidized_cut_copper_slab", "bottom"))


def dovecote(s, level):
    """The pigeon tower on the hall's east end. Levels 1-2: a stout stone-based shaft with a
    four-row checker of dark nest holes; level 3+: taller, with an overhanging loft, a copper
    cap and a louvre cupola."""
    plaster = P["plaster"]
    small = level <= 2
    cap = cap_rough()
    x0, x1, z0, z1 = 7, 10, -11, -8
    T = 7 if small else 9
    tower_shell(s, x0, z0, x1, z1, 1, T, 3, plaster)
    for y in (4, T):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    s.set(x, y, z, lg("dark_oak_log", "x" if z in (z0, z1) else "z"))
    tower_panels(s, x0, z0, x1, z1, [(5, 6)] if small else [(5, 8)], skip=("west",))
    tower_plinth(s, x0, z0, x1, z1, skip=("west",))
    if small:
        lx0, lx1, lz0, lz1 = x0, x1, z0, z1
        fy = T
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                s.set(x, T, z, P["floor"])
    else:
        lx0, lx1, lz0, lz1 = 7, 11, -12, -7           # the loft overhangs north, east and south
        fy = T + 1
        for x in range(lx0, lx1 + 1):
            for z in range(lz0, lz1 + 1):
                inside = x0 <= x <= x1 and z0 <= z <= z1
                if not inside:
                    f = "west" if x == lx1 else ("south" if z == lz0 else "north")
                    s.set(x, T, z, st("minecraft:dark_oak_stairs", f, "top"))
                s.set(x, fy, z, P["floor2"] if (x in (lx0, lx1) or z in (lz0, lz1)) else P["floor"])
    r0 = fy + 1
    loft_ring(s, lx0, lz0, lx1, lz1, r0, r0 + 2, plaster)
    for x in range(lx0, lx1 + 1):                          # beam course under the cap
        for z in range(lz0, lz1 + 1):
            if x in (lx0, lx1) or z in (lz0, lz1):
                s.set(x, r0 + 3, z, lg("dark_oak_log", "x" if z in (lz0, lz1) else "z"))
    # nest holes: dark mouths in a staggered checker on all four faces at every level, so the tower says
    # "pigeons" from every side. A mouth is a flush blackstone block (a void would show the pale plaster
    # beside it from any oblique angle); a stone-brick slab ledge sits below it outside, where there is
    # room: on the south, east and north faces (not on the box edge, where the tall loft's north face
    # stands from level 3) and on the west where the hall's roof leaves a gap.
    north_ledges = lz0 > BOX[0][2]
    def mouth(x, y, z, dx, dz, ledge=True):
        s.set(x, y, z, "minecraft:blackstone")
        if ledge and s.get(x + dx, y - 1, z + dz) is None:
            s.set(x + dx, y - 1, z + dz, sl("minecraft:stone_brick_slab", "top"))
            if rnd(x + z, y, 3, 5) == 0 and s.get(x + dx, y, z + dz) is None:   # a pigeon on the ledge
                s.set(x + dx, y, z + dz, candle("white", 1, lit=False))
    for i, x in enumerate(range(lx0 + 1, lx1)):
        for r in range(3):
            if (i + r) % 2 == 0:
                mouth(x, r0 + r, lz1, 0, 1)                 # south
                mouth(x, r0 + r, lz0, 0, -1, ledge=north_ledges)   # north
    for i, z in enumerate(range(lz0 + 1, lz1)):
        for r in range(3):
            if (i + r) % 2 == 0:
                mouth(lx1, r0 + r, z, 1, 0)                 # east
                mouth(lx0, r0 + r, z, -1, 0)                # west
    top = hip_pyramid(s, lx0, lz0, lx1, lz1, r0 + 4, cap)
    if small:
        fx, fz = 8, -10
        for y in range(top, top + 2):
            s.set(fx, y, fz, fence("dark_oak"))
        s.set(fx, top + 2, fz, lamp())
        for i in range(1, 4):
            s.set(fx + i, top + 1, fz, wool("red" if i % 2 else "white"))
    else:
        cupola(s, 9, top, -9)
        s.set(9, top + 2, -9, fence("dark_oak"))
        for i in range(1, 4):
            s.set(9 + i, top + 2, -9, wool("red" if i % 2 else "white"))
        s.set(9, top + 3, -9, lamp())
    ladder_top, perch_y = fy, fy + 1
    for y in range(1, ladder_top + 1):
        s.set(9, y, -10, ladder("west"))
    for c in [(8, perch_y, -10), (8, perch_y, -9), (9, perch_y, -9)][:3 if level >= 3 else 1]:
        s.tag(*c, "perch")


def mews(s, level):
    if level < 4:
        # levels 2-3: a falconer's stand where the mews will rise, hay and wood to look lived-in
        sx, sz = -8, -9
        for y in range(1, 4):
            s.set(sx, y, sz, lg("dark_oak_log", "y"))
        s.set(sx, 4, sz, lg("stripped_dark_oak_log", "x"))
        s.set(sx - 1, 4, sz, lg("stripped_dark_oak_log", "x"))
        s.set(sx + 1, 4, sz, lg("stripped_dark_oak_log", "x"))
        s.set(sx, 1, sz + 1, barrel("up")); s.set(sx + 1, 1, sz - 1, HAY); s.set(sx - 1, 1, sz - 1, HAY)
        s.set(sx - 2, 1, sz + 0, HAY); s.set(sx - 2, 2, sz, HAY); s.set(sx - 1, 1, sz + 1, crate())
        s.set(sx + 1, 5, sz, lamp())
        if level >= 2:
            s.tag(sx, 5, sz, "perch")
        return
    x0, x1, z0, z1 = -10, -7, -11, -8
    T = 12
    tower_shell(s, x0, z0, x1, z1, 1, T, 4, P["plaster"])
    for y in (5, 9):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    s.set(x, y, z, lg("dark_oak_log", "x" if z in (z0, z1) else "z"))
    tower_panels(s, x0, z0, x1, z1, [(2, 4), (6, 8), (10, 11)], skip=("east",))
    tower_plinth(s, x0, z0, x1, z1, skip=("east",))

    # the falconer's platform at y=13: a ring one block out from the shaft, on corbels
    px0, px1, pz0, pz1 = -11, -6, -12, -7
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            ring = x in (px0, px1) or z in (pz0, pz1)
            if ring:
                f = "east" if x == px0 else ("west" if x == px1 else ("south" if z == pz0 else "north"))
                s.set(x, T, z, st("minecraft:dark_oak_stairs", f, "top"))
                s.set(x, 13, z, P["plank"])
            else:
                s.set(x, 13, z, P["spruce"])
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            if x in (px0, px1) or z in (pz0, pz1):
                if (x, z) in ((px0, pz0), (px1, pz0), (px0, pz1), (px1, pz1)):
                    s.set(x, 14, z, lg("dark_oak_log", "y")); s.set(x, 15, z, lamp())
                else:
                    s.set(x, 14, z, fence("birch"))
    s.set(-11, 14, -10, None); s.set(-11, 14, -9, None)        # the launch gap in the rail
    # open pavilion on the shaft top: four posts and a beam, plaster half-wall on the north
    for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        for y in range(14, 16):
            s.set(x, y, z, lg("dark_oak_log", "y"))
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                s.set(x, 16, z, lg("dark_oak_log", "x" if z in (z0, z1) else "z"))
    for i, x in enumerate(range(x0 + 1, x1)):          # pavilion walls: chevron brace over a slit window
        s.set(x, 14, z0, st("minecraft:dark_oak_stairs", "east" if i == 0 else "west", "bottom")); s.set(x, 15, z0, pane())
    for i, z in enumerate(range(z0 + 1, z1)):
        s.set(x1, 14, z, st("minecraft:dark_oak_stairs", "south" if i == 0 else "north", "bottom")); s.set(x1, 15, z, pane())
    # perch blocks inside, a chain lamp
    s.set(-9, 14, -9, lg("stripped_dark_oak_log", "x")); s.set(-8, 14, -9, lg("stripped_dark_oak_log", "x"))
    s.set(-9, 15, -10, None)
    s.set(-8, 15, -10, None)
    top = hip_pyramid(s, x0 - 1, z0 - 1, x1 + 1, z1 + 1, 17, cap_rough())
    for y in range(1, 14):
        s.set(-9, y, -10, ladder("east"))
    for y in range(top, top + 2):
        s.set(-9, y, -10, fence("dark_oak"))
    for i in range(1, 4):
        s.set(-9 + i, top + 1, -10, wool("red" if i % 2 else "white"))
    s.set(-9, top + 2, -10, lamp())
    # a stripped-log perch arm beside the launch gap
    s.set(-12, 13, -10, lg("stripped_dark_oak_log", "x"))
    s.set(-12, 13, -9, lg("stripped_dark_oak_log", "x"))
    for c in [(-9, 15, -9), (-8, 15, -9), (-12, 14, -10)][:2 if level < 5 else 3]:
        s.tag(*c, "perch")


def tack_stable(s, level):
    """The stable range along the edge, drawn on the east and mirrored to the west by build(): tack room first, then stalls; grows south."""
    rough = False
    xa, xb = 8, 12
    nst = {1: 0, 2: 1, 3: 2, 4: 3, 5: 4}[level]
    if level == 1:
        # a hitching rail and a trough where the stalls will be
        for z in (0, 1, 2, 3):
            s.set(9, 1, z, fence("dark_oak")) if z in (0, 3) else None
        for z in range(0, 4):
            s.set(9, 2, z, fence("dark_oak")) if z in (0, 3) else None
        s.set(9, 2, 1, None)
        s.set(10, 1, 0, fence("dark_oak"))
        # rail
        for z in range(0, 4):
            s.set(9, 3, z, None)
        for z in range(0, 4):
            s.set(9, 2, z, fence("dark_oak"))
        s.set(9, 1, 0, fence("dark_oak")); s.set(9, 1, 3, fence("dark_oak"))
        s.set(9, 2, 0, fence("dark_oak")); s.set(9, 2, 3, fence("dark_oak"))
        s.set(9, 2, 1, fence("dark_oak")); s.set(9, 2, 2, fence("dark_oak"))
        s.set(11, 1, 2, barrel("up")); s.set(11, 1, 1, HAY); s.set(11, 2, 1, HAY)
        s.tag(*STABLE_CELL, "stable")
        return
    zlast = -3 + 3 * (nst + 1)  # end wall z
    # floor
    for x in range(xa, xb + 1):
        for z in range(-3, zlast + 1):
            s.set(x, 0, z, "minecraft:coarse_dirt" if (x + z) % 3 else "minecraft:dirt_path")
    # walls: back x=12 stone-brick plinth + planks; front x=8 posts + half walls; dividers
    for z in range(-3, zlast + 1):
        for y in range(1, 5):
            b = stone(12, y, z) if y <= 1 else P["plaster"] if y <= 3 else lg("dark_oak_log", "z")
            s.set(12, y, z, b)
    # dividers at z = -3, 0, 3, ... end
    divs = [-3 + 3 * i for i in range(nst + 2)]
    for dz in divs:                                   # timber posts on the back wall
        for y in range(1, 5):
            s.set(12, y, dz, lg("dark_oak_log", "y"))
    for i in range(nst):                              # a slit window per stall
        s.set(12, 2, 1 + 3 * i, pane()); s.set(12, 3, 1 + 3 * i, pane())
        s.set(12, 2, 2 + 3 * i, pane()); s.set(12, 3, 2 + 3 * i, pane())
    for dz in divs:
        for x in range(xa, xb + 1):
            for y in range(1, 4):
                if x == xa and y <= 3:
                    s.set(x, y, dz, lg("dark_oak_log", "y"))
                else:
                    s.set(x, y, dz, P["plank"] if y <= 3 else None) if x != xb else s.set(x, y, dz, lg("dark_oak_log", "y"))
        for x in range(xa, xb + 1):
            s.set(x, 4, dz, lg("dark_oak_log", "x"))
    # front plane x=8: beam y4 and half doors
    for z in range(-3, zlast + 1):
        s.set(xa, 4, z, lg("dark_oak_log", "z"))
    # tack room first: z -3..0 closed with door
    for z in (-2, -1):
        for y in range(1, 4):
            s.set(xa, y, z, P["plaster"] if y > 1 else stone(xa, y, z))
    s.set(xa, 2, -2, None); s.set(xa, 1, -2, None); s.set(xa, 3, -2, None)
    s.set(xa, 1, -2, door("minecraft:dark_oak_door", "west", "lower", "left"))
    s.set(xa, 2, -2, door("minecraft:dark_oak_door", "west", "upper", "left"))
    s.set(xa, 3, -2, P["plaster"])
    # tack contents: saddle racks (stairs), a bench
    s.set(11, 1, -2, "minecraft:dark_oak_slab[type=top,waterlogged=false]")
    s.set(10, 1, -2, barrel("up")); s.set(11, 1, -1, crate())
    s.set(11, 2, -1, lamp())
    for x in range(9, 12):
        s.set(x, 4, -1, lg("dark_oak_log", "x"))
    s.set(10, 3, -1, lamp(hanging=True))
    # stalls: interiors at z = 1..2, 4..5, ...
    for i in range(nst):
        z0 = 1 + 3 * i
        for z in (z0, z0 + 1):
            # half door: fence gate
            s.set(xa, 1, z, gate_("dark_oak", "east", i == 0))
            s.set(xa, 3, z, P["plank"])
        s.set(xa, 2, z0, fence("dark_oak"))
        # hay, trough, lamp
        s.set(11, 1, z0, HAY); s.set(11, 1, z0 + 1, HAY) if i % 2 == 0 else s.set(11, 2, z0, HAY)
        s.set(10, 1, z0 + 1, "minecraft:spruce_slab[type=bottom,waterlogged=false]")
        for x in range(9, 12):
            s.set(x, 4, z0 + 1, lg("dark_oak_log", "x"))
        s.set(10, 3, z0 + 1, lamp(hanging=True))
    # roof: ridge along z at x=10, rows x=8..12, base 5
    gable_roof(s, "z", -3, zlast, 8, 12, 5, False)
    # gable end at the south end (z=zlast) is a wall: plaster; north end similarly
    for zend in (-3, zlast):
        for c in range(8, 13):
            ry = ry_of(c, 8, 12, 5)
            for y in range(5, ry):
                s.set(c, y, zend, P["plaster"])
    s.tag(*STABLE_CELL, "stable")


def wagon_yard(s, level):
    """The east side of the yard: covered wagons parked in the open, hitching posts, a trough.

    The red wagon (every level) stands with its tail to the hall and its tongue towards the gate. The
    blue one (level 3+) is turned round, nose to nose with it: the two tongues and yokes meet across
    a one-cell lane, which is the blue wagon's loading cell, and its open tail with the cargo and the
    lantern faces the gate."""
    for cx, zt, accent, front in WAGONS[level]:
        wagon(s, cx, zt, accent, level, front)
    s.tag(8, 1, -4, "loading")                     # behind the red wagon's tail
    if level >= 3:
        s.tag(8, 1, 4, "loading")                  # the lane between the two yokes
    # hitching rails and a trough along the east edge
    for z in (0, 1, 2, 3) if level < 3 else (0, 3, 7, 10):
        s.set(11, 1, z, fence("dark_oak")); s.set(11, 2, z, fence("dark_oak"))
    for z in range(0, 4):
        s.set(11, 2, z, fence("dark_oak"))
    s.set(11, 1, 4, barrel("up"))
    if level >= 2:
        s.set(12, 1, 1, HAY); s.set(12, 2, 1, HAY); s.set(12, 1, 2, HAY); s.set(12, 1, 3, barrel("up"))


def wagon(s, cx, zt, accent, level, front="south"):
    """A covered wagon (prairie schooner) in the cells zt..zt+5 along z, five wide.

    A spruce bed three wide with a dark-oak trim line and a low rail, a white canvas bonnet over it,
    and four big wheels standing out on both sides: each wheel is a 3x3 ring of dark-oak trapdoors
    round a light hub, so the eye counts four wheels. The bonnet is white wool with the accent stripes,
    rounded at the shoulders with stairs and one block lower than a barn; both ends are OPEN: a thin
    canvas rim round a dark opening (black wool set in behind the cargo at the tail and behind the
    driver's bench at the front). A lantern hangs inside the tail, the tongue is a line of spruce
    slabs ending in a stripped-log yoke one cell beyond the hood.
    `front` is the end the tongue points to: "south" (tail at zt) or "north" (tail at zt + 5)."""

    def Z(d):                                 # d = 0 at the tail .. 5 at the front, 6 the yoke
        return zt + d if front == "south" else zt + 5 - d
    behind = "north" if front == "south" else "south"      # towards the tail
    for x in range(cx - 1, cx + 2):                       # the bed: planks with a dark-oak trim line
        for d in range(1, 6):
            s.set(x, 3, Z(d), P["spruce"])
    for x in (cx - 1, cx + 1):
        for d in range(1, 6):
            s.set(x, 3, Z(d), lg("dark_oak_log", "z"))
    for d in (2, 3, 4):                                   # low side rails
        for x in (cx - 1, cx + 1):
            s.set(x, 4, Z(d), sl("minecraft:spruce_slab", "bottom"))
    for zc in (Z(1), Z(5)):                               # axles and the four wheels, one block apart
        for x in range(cx - 1, cx + 2):                   # the axle
            s.set(x, 2, zc, lg("stripped_spruce_log", "x") if x != cx else lg("dark_oak_log", "x"))
        for xw in (cx - 2, cx + 2):                       # a wheel: a round-cornered ring round a light hub
            for dy in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    if dy == 0 and dz == 0:
                        s.set(xw, 2, zc, lg("stripped_spruce_log", "x"))
                    elif dy != 0 and dz != 0:             # corners: stairs with the outer quarter cut away
                        s.set(xw, 2 + dy, zc + dz,
                              st("minecraft:dark_oak_stairs", "south" if dz < 0 else "north",
                                 "bottom" if dy > 0 else "top"))
                    else:
                        s.set(xw, 2 + dy, zc + dz, P["plank"])
    # the bonnet, a half-round arch: side walls, shoulder stairs, stairs again, a one-block crown.
    # A stair's facing is the side of its tall back, so these face inward and the outer top corners
    # are cut away.
    shell = {
        (-2, 4): "a", (2, 4): "a",
        (-2, 5): ("s", "east"), (2, 5): ("s", "west"),
        (-1, 6): ("s", "east"), (1, 6): ("s", "west"), (0, 6): "c",
    }
    for d in range(0, 6):
        z = Z(d)
        for (dx, y), k in shell.items():
            x = cx + dx
            if k == "a":
                s.set(x, y, z, wool(accent) if 0 < d < 5 else wool("white"))
            elif k == "c":
                s.set(x, y, z, wool(accent))
            else:
                s.set(x, y, z, st("minecraft:smooth_quartz_stairs", k[1]))
    # the dark of the opening: black wool set in behind the cargo (tail) and the bench (front)
    for d in (2, 3):
        s.set(cx, 4, Z(d), wool("black"))
        for dx in (-1, 0, 1):
            s.set(cx + dx, 5, Z(d), wool("black"))
    # open tail: cargo on the bed, a lantern hung under the rear lintel, a tail step
    s.set(cx - 1, 4, Z(1), barrel("up")); s.set(cx, 4, Z(1), crate()); s.set(cx + 1, 4, Z(1), barrel("up"))
    s.set(cx, 3, Z(0), P["spruce"])
    s.set(cx, 5, Z(0), lamp(hanging=True))
    # driver's bench in front of the dark, the driver facing the tongue
    s.set(cx, 4, Z(4), st("minecraft:spruce_stairs", behind))
    # the tongue: a pole on the ground from under the front axle to under the front, and a yoke
    for d in (4, 5):
        s.set(cx, 1, Z(d), sl("minecraft:spruce_slab", "bottom"))
    for x in (cx - 1, cx, cx + 1):
        s.set(x, 1, Z(6), lg("stripped_spruce_log", "x"))


def stalls(s, level):
    n = {1: 1, 2: 2, 3: 2, 4: 3, 5: 3}[level]
    wares_by = [
        ["minecraft:melon", "minecraft:pumpkin", "minecraft:melon", HAY, "minecraft:pumpkin"],
        [barrel("up"), wool("red"), barrel("up"), wool("white"), barrel("up")],
        [HAY, crate(), HAY, crate(), HAY],
    ]
    plan = [(-1, 4, "red"), (4, 4, "blue"), (9, 3, "red")]
    for i in range(n):
        zs0, width, c1 = plan[i]
        market_stall(s, 4, zs0, width, c1, "white", wares_by[i], level)


def market_stall(s, xa, zs, width, c1, c2, wares, level):
    xc = xa + 2
    z1 = zs + width - 1
    for x in range(xa, xc + 1):
        for z in range(zs, z1 + 1):
            s.set(x, 0, z, ground(x, z, "brick"))
    for z in (zs, z1):
        for y in range(1, 5):
            s.set(xc, y, z, lg("dark_oak_log", "y"))
        for y in range(1, 3):
            s.set(xa, y, z, fence("dark_oak"))
        s.set(xa, 3, z, lg("dark_oak_log", "x"))
    for z in range(zs, z1 + 1):
        c = c1 if (z - zs) % 2 == 0 else c2
        s.set(xc, 5, z, wool(c))
        s.set(xc - 1, 4, z, wool(c))
        if z not in (zs, z1):
            s.set(xa, 3, z, wool(c))
        # dark-oak open-trapdoor valance along the front edge
        s.set(xa - 1, 3, z, trap("dark_oak", "west"))
    for z in (zs, z1):
        s.set(xc - 1, 3, z, None)
    s.set(xa + 1, 3, (zs + z1) // 2, lamp(hanging=True))
    s.set(xa + 1, 4, (zs + z1) // 2, wool(c1))
    for i, z in enumerate(range(zs + 1, z1)):
        s.set(xa, 1, z, P["spruce"])
        s.set(xa, 2, z, wares[i % len(wares)])
    for i, z in enumerate(range(zs + 1, z1)):
        s.set(xc, 1, z, crate() if i % 2 else barrel("up"))
    s.set(xa + 1, 1, zs + 1, None)


def crane(s, level):
    """The weighing crane at the east bay: a post, an arm under the eave, chain and a barrel."""
    if level < 2:
        return
    px = 7
    for y in range(1, 7):
        s.set(px, y, -4, lg("dark_oak_log", "y"))
    for x in range(3, px):
        s.set(x, 6, -4, lg("dark_oak_log", "x"))
    s.set(px - 1, 5, -4, st("minecraft:dark_oak_stairs", "west", "top"))
    s.set(px - 2, 5, -4, None)
    s.set(4, 5, -4, chain()); s.set(4, 4, -4, chain()); s.set(4, 3, -4, chain())
    s.set(4, 2, -4, barrel("up"))
    # counterweight
    s.set(px, 7, -4, None)


def handcart(s, level):
    if level < 5:
        return
    # a small two-wheeled cart under the crane: bed, wheels, crates
    for x in (3, 4, 5):
        for z in (-3, -2):
            s.set(x, 2, z, P["spruce"])
    for z in (-3, -2):
        s.set(2, 2, z, trap("spruce", "west", "bottom", True)); s.set(6, 2, z, trap("spruce", "east", "bottom", True))
    s.set(3, 1, -3, lg("dark_oak_log", "z")); s.set(5, 1, -3, lg("dark_oak_log", "z"))
    s.set(3, 1, -2, lg("dark_oak_log", "z")); s.set(5, 1, -2, lg("dark_oak_log", "z"))
    s.set(3, 3, -3, crate()); s.set(4, 3, -3, barrel("up")); s.set(5, 3, -2, crate()); s.set(4, 3, -2, HAY)
    s.tag(5, 1, -1, "loading")


def edge_fence(s, level):
    """A dark-oak post-and-rail fence with lanterns round the yard (levels 1-4; level 5 has walls)."""
    cells = [(12, z) for z in range(-12, 13)] + [(x, 12) for x in range(-12, 12) if not -3 <= x <= 3]         + [(-12, z) for z in range(-12, 13)]
    for (x, z) in cells:
        if s.get(x, 1, z) is not None or s.get(x, 2, z) is not None:
            continue
        s.set(x, 1, z, fence("dark_oak"))
        if (z % 4 == 0 and x in (-12, 12)) or (x % 4 == 0 and z == 12):
            s.set(x, 2, z, fence("dark_oak"))
            s.set(x, 3, z, lamp())


def tree(s, cx, cz, base=1, h=4):
    for y in range(base, base + h):
        s.set(cx, y, cz, lg("oak_log", "y"))
    top = base + h
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(-1, 3):
                d = dx * dx + dz * dz + dy * dy
                if d <= 5 + (1 if dy == 0 else 0) and not (dx == 0 and dz == 0 and dy <= 0)                         and abs(cx + dx) <= 11 and s.get(cx + dx, top + dy - 1, cz + dz) is None:
                    s.set(cx + dx, top + dy - 1, cz + dz,
                          "minecraft:oak_leaves[distance=1,persistent=true,waterlogged=false]")


def gate(s, level):
    if level < 5:
        edge_fence(s, level)
        # a framed way out: stone footings, dark-oak posts, a lintel, chamfer braces, lanterns and a sign
        for x in (-3, 3):
            s.set(x, 0, 12, P["stone"])
            for y in range(1, 6):
                s.set(x, y, 12, lg("dark_oak_log", "y"))
            s.set(x, 6, 12, lamp())
        for x in range(-3, 4):
            s.set(x, 5, 12, lg("dark_oak_log", "x"))
        s.set(-2, 4, 12, st("minecraft:dark_oak_stairs", "west", "top"))
        s.set(2, 4, 12, st("minecraft:dark_oak_stairs", "east", "top"))
        s.set(0, 5, 12, "minecraft:chiseled_stone_bricks")
        s.set(-1, 4, 12, lamp(hanging=True)); s.set(1, 4, 12, lamp(hanging=True))
        for x in (-1, 0, 1):                               # the sign board over the lintel
            s.set(x, 6, 12, P["spruce"])
        s.set(-2, 6, 12, fence("dark_oak")); s.set(2, 6, 12, fence("dark_oak"))
        # signpost to the right of the road mouth
        for y in range(1, 5):
            s.set(4, y, 10, fence("dark_oak"))
        s.set(4, 5, 10, lamp())
        s.set(5, 4, 10, P["spruce"]); s.set(3, 3, 10, P["spruce"])
        s.set(5, 3, 10, st("minecraft:spruce_stairs", "east"))
        if level <= 2:
            tree(s, -10, 8)
    else:
        gatehouse(s)
        for z in range(-7, -3):
            s.set(-12, 1, z, P["stone"]); s.set(-12, 2, z, wallb("stone_brick"))
        for z in range(-7, 13):
            s.set(12, 1, z, P["stone"]); s.set(12, 2, z, wallb("stone_brick"))
        for x in range(-12, -4):
            s.set(x, 1, 12, P["stone"]); s.set(x, 2, 12, wallb("stone_brick"))
        for x in range(5, 13):
            s.set(x, 1, 12, P["stone"]); s.set(x, 2, 12, wallb("stone_brick"))
        for x, z in ((-12, -4), (12, -4), (12, 3), (12, 8), (12, 12), (-12, 12)):
            s.set(x, 1, z, P["stone"]); s.set(x, 2, z, P["stone"]); s.set(x, 3, z, P["stone"])
            s.set(x, 4, z, lamp())
        for x in (-6, 6):                                  # fire baskets by the road
            s.set(x, 1, 12, P["stone"])
            s.set(x, 2, 12, "minecraft:campfire[facing=south,lit=true,signal_fire=false,waterlogged=false]")


def gatehouse(s):
    """The twin-pier gatehouse: a 5-wide, 4-tall passage with stair-chamfered corners, a keystone and a
    raised portcullis; a gallery above it with an open balcony (rail, red and white hangings, hanging
    lanterns) under a steep gable that faces the road; the colony windsock on the ridge."""
    z0, z1 = 10, 12
    SB = "minecraft:stone_brick_stairs"
    for z in range(z0, z1 + 1):
        for x in (-4, -3, 3, 4):
            for y in range(1, 5):
                s.set(x, y, z, stone(x, y, z))
        for x in range(-4, 5):                             # the floor course of the gallery
            s.set(x, 5, z, stone(x, 5, z))
        s.set(-2, 4, z, st(SB, "west", "top")); s.set(2, 4, z, st(SB, "east", "top"))
        for x in (-2, 2):
            for y in (1, 2, 3):
                s.set(x, y, z, None)
    s.set(0, 5, z1, "minecraft:chiseled_stone_bricks")
    for z in range(z0, z1 + 1):                            # passage floor
        for x in range(-2, 3):
            s.set(x, 0, z, stone(x, 0, z))
    s.set(-4, 4, z1, stone(-4, 4, z1))
    for x in (-1, 0, 1):                                   # a raised portcullis: the iron teeth hang in the arch
        s.set(x, 4, z0 + 1, "minecraft:iron_bars[east=false,north=false,south=false,waterlogged=false,west=false]")
    # the gallery, y6..9: plaster walls, dark-oak corner posts, a tie beam under the roof
    for y in (6, 7, 8, 9):
        for x in range(-4, 5):
            s.set(x, y, z0, P["plaster"])                   # back wall
        for z in range(z0, z1 + 1):
            for x in (-4, 4):
                s.set(x, y, z, P["plaster"])
    for x in (-4, 4):
        for y in (6, 7, 8, 9):
            s.set(x, y, z1, lg("dark_oak_log", "y"))
            s.set(x, y, z0, lg("dark_oak_log", "y"))
    for x in range(-3, 4):                                 # a plaster band above the balcony, between the corner posts
        s.set(x, 9, z1, P["plaster"])
    for x in range(-3, 4):                                 # balcony rail across the whole opening
        s.set(x, 6, z1, fence("dark_oak"))
    for x in (-3, 3):                                      # red-over-white hangings either side of the balcony
        s.set(x, 7, z1, wool("red")); s.set(x, 8, z1, wool("white"))
    for x in (-1, 1):
        s.set(x, 8, z1, lamp(hanging=True))
    for x in (-2, 2):                                      # slit windows in the back wall
        s.set(x, 7, z0, pane()); s.set(x, 8, z0, pane())
    for x in range(-3, 4):
        for z in range(z0 + 1, z1):
            s.set(x, 6, z, None)
    s.set(0, 6, 11, barrel("up")); s.set(1, 6, 11, crate())
    # the roof: a steep gable with its end towards the road, 11 wide, deepslate
    gable_roof(s, "z", z0 - 1, z1, -5, 5, 10, False)
    gable_end(s, "z", z0, -5, 5, 10, P["plaster"])
    gable_end(s, "z", z1, -5, 5, 10, P["plaster"])
    for zz, out in ((z1, "south"), (z0, "north")):         # both gable faces: tie beam, king post, braces, shuttered windows
        for x in range(-4, 5):
            s.set(x, 10, zz, lg("dark_oak_log", "x"))
        for y in (11, 12, 13):
            s.set(0, y, zz, lg("dark_oak_log", "y"))
        for x in (-2, 2):
            s.set(x, 11, zz, pane()); s.set(x, 12, zz, pane())
        for x in (-3, 3):
            s.set(x, 11, zz, trap("dark_oak", out))                                   # open shutters
        s.set(-1, 11, zz, st("minecraft:dark_oak_stairs", "east", "bottom"))          # braces to the king post
        s.set(1, 11, zz, st("minecraft:dark_oak_stairs", "west", "bottom"))
        for x in (-1, 1):
            s.set(x, 12, zz, pane())
    # windsock on the ridge, at the front
    for y in range(16, 19):
        s.set(0, y, z1 - 1, fence("dark_oak"))
    for i in (1, 2, 3):
        s.set(i, 18, z1 - 1, wool("red" if i % 2 else "white"))
    s.set(0, 19, z1 - 1, lamp())
    # banners hang from the piers' outer faces
    for x in (-5, 5):
        for y in (3, 4):
            s.set(x, y, z1, wool("red" if y == 3 else "white"))


def props(s, level):
    # lantern posts along the avenue
    for z in (2, 7):
        for x in (-4, 3):
            if level >= 2:
                lantern_post(s, x, z, 3)
    # cart-wheel board at the yard corner, haystacks
    s.set(11, 1, -6, HAY); s.set(11, 2, -6, HAY); s.set(10, 1, -6, HAY); s.set(11, 1, -5, barrel("up")); s.set(10, 1, -5, crate())
    # barrels and crates by the central door
    s.set(-1, 1, -4, crate())
    s.set(1, 1, -4, barrel("up")); s.set(2, 1, -4, crate()); s.set(2, 2, -4, barrel("up")); s.set(1, 2, -4, None)
    s.set(5, 1, -4, crate()) if level < 5 else None
    # a well at the avenue in level 3+
    if level >= 3:
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                if (dx, dz) != (0, 0):
                    s.set(dx, 1, 5 + dz, P["stone"] if level >= 2 else P["cobble"])
        s.set(0, 1, 5, "minecraft:blue_stained_glass")
        s.set(0, 0, 5, P["stone"])
        for dx in (-1, 1):
            for y in range(2, 5):
                s.set(dx, y, 4, fence("dark_oak"))
        for dx in range(-1, 2):
            s.set(dx, 5, 4, lg("dark_oak_log", "x"))
        s.set(0, 4, 4, chain()); s.set(0, 3, 4, barrel("up"))


def mirror_into(s, sub):
    """Copy `sub` into `s` mirrored east-west (x -> -x), turning every east/west property."""
    from voxel import parse_state
    flip = {"east": "west", "west": "east"}
    swap = {"outer_left": "outer_right", "outer_right": "outer_left", "inner_left": "inner_right",
            "inner_right": "inner_left", "left": "right", "right": "left"}
    for (x, y, z), b in sub.blocks.items():
        name, props = parse_state(b)
        if props.get("facing") in flip:
            props["facing"] = flip[props["facing"]]
        if name.endswith("_stairs") and props.get("shape") in swap:
            props["shape"] = swap[props["shape"]]
        if "hinge" in props:
            props["hinge"] = swap[props["hinge"]]
        txt = name + ("[" + ",".join(f"{k}={v}" for k, v in props.items()) + "]" if props else "")
        s.set(-x, y, z, txt)
        mats = sub.materials.get((x, y, z))
        if mats:
            s.materials[(-x, y, z)] = dict(mats)
    for (x, y, z), names in sub.tags.items():
        s.tag(-x, y, z, *names)


def build(level):
    s = Structure(f"caravanpost{level}")
    yard(s, level)
    hall(s, level)
    interior(s, level)
    hut_counter(s, level)
    dovecote(s, level)
    mews(s, level)
    sub = Structure("sub")
    tack_stable(sub, level)
    stalls(sub, level)
    mirror_into(s, sub)
    wagon_yard(s, level)
    crane(s, level)
    handcart(s, level)
    gate(s, level)
    props(s, level)
    s.tag(*ROAD, "road")
    for x in range(-12, 13):
        for z in range(-12, 13):
            if s.get(x, 0, z) is None:
                r = rnd(x, z, 12, 5)
                s.set(x, 0, z, "minecraft:coarse_dirt" if r == 0 else ("minecraft:dirt_path" if r == 1 else "minecraft:grass_block"))
    autoconnect(s)
    return s


def autoconnect(s):
    """Set fence/pane/wall connection flags from the neighbours, the way the game would."""
    from voxel import parse_state
    D = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}

    def kind(b):
        n = parse_state(b)[0].split(":")[1]
        if n.endswith("_fence"):
            return "fence"
        if n.endswith("_pane"):
            return "pane"
        if n.endswith("_wall"):
            return "wall"
        return None

    def solid(b):
        n = parse_state(b)[0].split(":")[1]
        if any(w in n for w in ("stairs", "slab", "trapdoor", "lantern", "carpet", "chain", "ladder", "door",
                                "candle", "potted", "banner", "gate", "fence", "pane", "wall", "air")):
            return False
        return True
    out = {}
    for (x, y, z), b in list(s.blocks.items()):
        k = kind(b)
        if not k:
            continue
        name, props = parse_state(b)
        for d, (dx, dz) in D.items():
            nb = s.get(x + dx, y, z + dz)
            c = False
            if nb is not None:
                nk = kind(nb)
                if k == "fence":
                    c = (nk == "fence") or solid(nb) or "fence_gate" in nb
                elif k == "pane":
                    c = nk == "pane" or solid(nb)
                else:
                    c = nk == "wall" or solid(nb)
            if k == "wall":
                props[d] = "low" if c else "none"
            else:
                props[d] = "true" if c else "false"
        if k == "wall":
            conn = [d for d in D if props[d] != "none"]
            props["up"] = "false" if (len(conn) == 2 and (set(conn) in ({"north", "south"}, {"east", "west"}))) else "true"
        out[(x, y, z)] = name + "[" + ",".join(f"{a}={v}" for a, v in props.items()) + "]"
    for p, b in out.items():
        s.blocks[p] = b


if __name__ == "__main__":
    for lv in range(1, 6):
        st_ = build(lv)
        from collections import Counter
        c = Counter(n for ns in st_.tags.values() for n in ns)
        racks = sum(1 for b in st_.blocks.values() if b.startswith("minecolonies:blockminecoloniesrack"))
        print(f"{st_.name:14s} {str(st_.size()):14s} {len(st_.blocks):5d} blocks racks {racks}/{RACKS[lv]} anchor {st_.anchor} tags {dict(c)}")
