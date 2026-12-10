"""The Caravan Post's blueprints, checked against what the Java side will ask of them.

Every level of tools/caravanpost.py has to hold up the contract the Carter, the caravan code and
the bird code read out of the blueprint:

  * the same box and the same anchor at every level, nothing outside the box, at most 25 x 24 x 25;
  * exactly one hut block, at the anchor, and the "name=Caravan Post" tag on it;
  * `loading` 1/1/2/2/3 cells, `stable` 1 cell, `road` 1 cell, `perch` at least pigeons + eagles
    (all four counts come from caravanpost.py), every one standable or - for a perch - an air cell
    over a solid block;
  * the loft exists from level 1: a perch up in the dovecote, under a roof;
  * the `road` cell is on the box edge, its way out leaves the box, and the run just inside it has two
    blocks of head room too (what lies outside the box is the world's: the blueprint holds nothing there);
  * every `stable` cell has two free blocks of head room (a horse walks in);
  * `minecolonies:blockminecoloniesrack` as many as RACKS says, each one with a reachable cell to
    stand beside it (a courier has to be able to get at it);
  * a citizen can walk from the hut block to every loading, stable and road cell;
  * every parked covered wagon (as many as WAGONS lists) has its tongue: a slab pole on the ground
    at one end of the hood and a yoke of three stripped logs across its tip, inside the box.

Then it breaks the building in nine ways and insists that each break is caught, so the check cannot
go quiet without anyone noticing.

  python tools/check_post.py
"""
import sys

import caravanpost as cp
import voxel
from build_war import pad_ground
from walkcheck import reachable, standable

RACK = "minecolonies:blockminecoloniesrack"
MAX_SIZE = (25, 24, 25)


def tagged(s, name):
    return sorted(p for p, ts in s.tags.items() if name in ts)


def is_air(s, p):
    return s.get(*p) is None


def solid_below(s, p):
    return s.get(p[0], p[1] - 1, p[2]) is not None


def on_box_edge(p):
    (x0, y0, z0), (x1, y1, z1) = cp.BOX
    return p[0] in (x0, x1) or p[2] in (z0, z1)


def outward(p):
    """The cell just outside the box beside an edge cell (the road leaves through the south edge).
    The blueprint holds nothing out there, so it cannot be tested for air; see inward()."""
    (x0, _, z0), (x1, _, z1) = cp.BOX
    if p[2] == z1:
        return (p[0], p[1], p[2] + 1)
    if p[2] == z0:
        return (p[0], p[1], p[2] - 1)
    if p[0] == x1:
        return (p[0] + 1, p[1], p[2])
    return (p[0] - 1, p[1], p[2])


def inward(p):
    """The cell beside an edge cell on the other side from outward(): the first step of the way in."""
    o = outward(p)
    return (2 * p[0] - o[0], p[1], 2 * p[2] - o[2])


def inside_box(p):
    (x0, y0, z0), (x1, y1, z1) = cp.BOX
    return x0 <= p[0] <= x1 and y0 <= p[1] <= y1 and z0 <= p[2] <= z1


def block_name(s, p):
    b = s.get(*p)
    return None if b is None else voxel.parse_state(b)[0]


def wagon_hoods(s):
    """The covered wagons in a level, found by their hood crowns: a run along z of wool cells, each
    with a smooth-quartz stair on both sides. One (centre x, first z, last z) per hood."""
    Q = "minecraft:smooth_quartz_stairs"
    crown = sorted((x, y, z) for (x, y, z), b in s.blocks.items()
                   if voxel.parse_state(b)[0].endswith("_wool")
                   and block_name(s, (x - 1, y, z)) == Q and block_name(s, (x + 1, y, z)) == Q)
    hoods = []
    for x, y, z in crown:
        if hoods and hoods[-1][0] == x and hoods[-1][1] == y and hoods[-1][3] == z - 1:
            hoods[-1][3] = z
        else:
            hoods.append([x, y, z, z])
    return [(x, z0, z1) for x, _, z0, z1 in hoods]


def has_tongue(s, cx, z0, z1):
    """A spruce-slab pole on the ground at one end of the hood (under the hood's last cell, under
    the end hoop or one cell out) and a yoke of three stripped spruce logs across its tip, every
    piece inside the box."""
    (bx0, _, bz0), (bx1, _, bz1) = cp.BOX
    for hoop, d in ((z0 - 1, -1), (z1 + 1, 1)):
        for k in (-1, 0, 1):
            pole = (cx, 1, hoop + k * d)
            yoke = [(x, 1, hoop + (k + 1) * d) for x in (cx - 1, cx, cx + 1)]
            inside = all(bx0 <= x <= bx1 and bz0 <= z <= bz1 for x, _, z in [pole] + yoke)
            if (inside and block_name(s, pole) == "minecraft:spruce_slab"
                    and all(block_name(s, c) == "minecraft:stripped_spruce_log" for c in yoke)):
                return True
    return False


def problems(s, level, other_anchor=None):
    """Everything wrong with one level, as readable lines."""
    bad = []
    (bx0, by0, bz0), (bx1, by1, bz1) = cp.BOX
    (x0, y0, z0), (x1, y1, z1) = s.bounds()
    if not (bx0 <= x0 and x1 <= bx1 and by0 <= y0 and y1 <= by1 and bz0 <= z0 and z1 <= bz1):
        bad.append(f"outside the box {cp.BOX}: x[{x0},{x1}] y[{y0},{y1}] z[{z0},{z1}]")
    size = s.size()
    if any(a > b for a, b in zip(size, MAX_SIZE)):
        bad.append(f"size {size} is over {MAX_SIZE}")
    if s.anchor != cp.HUT_POS:
        bad.append(f"anchor {s.anchor} is not HUT_POS {cp.HUT_POS}")
    if other_anchor is not None and s.anchor != other_anchor:
        bad.append(f"anchor {s.anchor} differs from level 1's {other_anchor}")
    huts = [p for p, b in s.blocks.items() if voxel.parse_state(b)[0] == "colonies_at_war:blockhutcaravanpost"]
    if huts != [cp.HUT_POS]:
        bad.append(f"hut block(s) at {huts}, want exactly one at {cp.HUT_POS}")
    names = [t for t in s.tags.get(cp.HUT_POS, []) if t.startswith("name=")]
    if names != ["name=Caravan Post"]:
        bad.append(f"the anchor's name tag is {names}, want ['name=Caravan Post']")

    # --- counts per tag
    want = {"loading": (1, 1, 2, 2, 3)[level - 1], "stable": 1, "road": 1}
    for tag, n in want.items():
        got = tagged(s, tag)
        if len(got) != n:
            bad.append(f"{len(got)} '{tag}' cells, want {n}")
    birds = cp.PIGEONS[level] + cp.EAGLES[level]
    perches = tagged(s, "perch")
    if len(perches) < birds:
        bad.append(f"{len(perches)} 'perch' cells for {birds} birds (pigeons {cp.PIGEONS[level]} + eagles {cp.EAGLES[level]})")
    if len(perches) < 1:
        bad.append("no loft: no perch at all (pigeons come from level 1)")

    # --- the cells themselves
    for p in tagged(s, "loading") + tagged(s, "stable") + tagged(s, "road"):
        if not (standable(s, *p) and is_air(s, p)):
            bad.append(f"{p} is tagged but a citizen cannot stand there")
    for p in tagged(s, "stable"):
        if not (is_air(s, (p[0], p[1] + 1, p[2])) and is_air(s, (p[0], p[1] + 2, p[2]))):
            bad.append(f"stable cell {p} has less than 2 free blocks of head room")
    for p in perches:
        if not (is_air(s, p) and solid_below(s, p)):
            bad.append(f"perch {p} is not an air cell over a solid block")
        if p[1] < 4:
            bad.append(f"perch {p} is not up in a loft")
    if perches and not any(any(s.get(p[0], y, p[2]) is not None for y in range(p[1] + 1, p[1] + 8)) for p in perches):
        bad.append("no perch has a roof over it: that is not a loft")
    for p in tagged(s, "road"):
        if not on_box_edge(p):
            bad.append(f"road cell {p} is not on the box edge")
        else:
            o = outward(p)
            if inside_box(o):
                bad.append(f"road cell {p}: the cell outward {o} is still inside the box, so it is not an edge cell")
            i = inward(p)
            if not (is_air(s, i) and is_air(s, (i[0], i[1] + 1, i[2]))):
                bad.append(f"road cell {p}: the first step in, {i}, is blocked or has less than 2 free blocks of head room")
        if p[1] != cp.HUT_POS[1]:
            bad.append(f"road cell {p} is not at ground level")

    # --- racks
    racks = sorted(p for p, b in s.blocks.items() if voxel.parse_state(b)[0] == RACK)
    if len(racks) != cp.RACKS[level]:
        bad.append(f"{len(racks)} racks, RACKS says {cp.RACKS[level]}")

    # --- wagons: each one a covered wagon with its tongue and yoke
    hoods = wagon_hoods(s)
    if len(hoods) != len(cp.WAGONS[level]):
        bad.append(f"{len(hoods)} covered wagons, WAGONS lists {len(cp.WAGONS[level])}")
    for cx, z0, z1 in hoods:
        if not has_tongue(s, cx, z0, z1):
            bad.append(f"the wagon at x {cx}, z {z0 - 1}..{z1 + 1} has no tongue and yoke inside the box")

    # --- walking (on the padded ground, like the builder's world)
    w = s.translated(0, 0, 0)
    pad_ground(w, cp.BOX)
    x, y, z = w.anchor
    start = next(((x + dx, y, z + dz) for dx, dz in ((0, 1), (0, -1), (1, 0), (-1, 0))
                  if standable(w, x + dx, y, z + dz)), None)
    if start is None:
        bad.append("nowhere to stand beside the hut block")
        return bad
    # every cell a citizen can walk to from the hut block (a goal that is never reached makes
    # reachable() walk them all); a tag must be ON one of them, not merely next to one
    _, seen = reachable(w, start, (10 ** 6, start[1], 10 ** 6))
    for tag in ("loading", "stable", "road"):
        for p in tagged(w, tag):
            if p not in seen:
                bad.append(f"'{tag}' cell {p} cannot be walked to from {start}")
    for r in racks:
        beside = [(r[0] + dx, r[1], r[2] + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))]
        if not any(c in seen for c in beside):
            bad.append(f"rack {r} has no reachable cell beside it")
    return bad


# ------------------------------------------------------------------ the breaks (the check's own test)
def _no_perch(s):
    s.tags = {p: [t for t in ts if t != "perch"] for p, ts in s.tags.items()}


def _road_inside(s):
    (p,) = tagged(s, "road")
    s.tags[p] = [t for t in s.tags[p] if t != "road"]
    s.tag(p[0], p[1], p[2] - 6, "road")


def _road_mouth_blocked(s):
    (p,) = tagged(s, "road")
    s.set(p[0], p[1] + 1, p[2], "minecraft:stone_bricks")     # a lintel at head height: no way out


def _road_run_blocked(s):
    (p,) = tagged(s, "road")
    i = inward(p)
    s.set(i[0], i[1] + 1, i[2], "minecraft:stone_bricks")     # a lintel one step in: the cell stands but no way in


def _rack_gone(s):
    r = next(p for p, b in s.blocks.items() if voxel.parse_state(b)[0] == RACK)
    s.set(*r, None)


def _rack_walled_in(s):
    r = min(p for p, b in s.blocks.items() if voxel.parse_state(b)[0] == RACK)
    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        if s.get(r[0] + dx, r[1], r[2] + dz) is None:
            s.set(r[0] + dx, r[1], r[2] + dz, "minecraft:barrel[facing=up,open=false]")


def _second_hut(s):
    s.set(cp.HUT_POS[0] + 3, cp.HUT_POS[1], cp.HUT_POS[2], cp.HUT)


def _loading_walled_in(s):
    (x, y, z) = tagged(s, "loading")[0]
    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        for dy in (0, 1):
            s.set(x + dx, y + dy, z + dz, "minecraft:stone")
    s.set(x, y + 1, z, "minecraft:stone")       # and a lid, so that no cell above is open either


def _tongue_gone(s):
    for (x, y, z), b in list(s.blocks.items()):
        if (y == 1 and 6 <= x <= 10 and z >= 4
                and voxel.parse_state(b)[0] in ("minecraft:spruce_slab", "minecraft:stripped_spruce_log")):
            s.set(x, y, z, None)        # the blue wagon's pole and yoke


MUTANTS = (
    ("no perch (no loft)", 1, _no_perch),
    ("road tag moved inside the box", 3, _road_inside),
    ("road mouth blocked at head height", 5, _road_mouth_blocked),
    ("the first step in from the road lintelled", 3, _road_run_blocked),
    ("a rack removed", 4, _rack_gone),
    ("a rack walled in by cargo", 5, _rack_walled_in),
    ("a second hut block", 2, _second_hut),
    ("a loading cell walled in", 3, _loading_walled_in),
    ("the second wagon without its tongue", 3, _tongue_gone),
)


def main():
    ok = True
    anchor = None
    for level in range(1, 6):
        s = cp.build(level)
        anchor = anchor or s.anchor
        bad = problems(s, level, anchor)
        print(f"caravanpost{level}: {'ok' if not bad else 'FAIL'}  size {s.size()}  racks {cp.RACKS[level]}  "
              f"perches {len(tagged(s, 'perch'))}/{cp.PIGEONS[level] + cp.EAGLES[level]}  loading {len(tagged(s, 'loading'))}")
        for line in bad:
            print("   !!", line)
            ok = False
    caught = 0
    for label, level, mutate in MUTANTS:
        s = cp.build(level)
        mutate(s)
        if problems(s, level, anchor):
            caught += 1
        else:
            print(f"!! the check missed a break: {label} (level {level})")
            ok = False
    print(f"breaks caught: {caught}/{len(MUTANTS)}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
