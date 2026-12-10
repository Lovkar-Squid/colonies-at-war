# The Caravan Post: how its look was decided

Chunk C2 of `docs/PLAN-0.4.0.md`. The owner's words for the building: really cool and beautiful.
This note keeps the brief, what the three designers made, the judge's verdict, the owner's pick and what the
builder did with it. The look lives in `tools/caravanpost.py`; the blueprints `caravanpost1..5` are
written from it by `python tools/build_war.py`.

## The brief

- **Footprint.** At most 25 x 25 at level 5, the same box and anchor at every level, at most 24 tall.
  The hut block faces the yard.
- **Level 1.** A small roadside waystation: a timber-framed stone ground floor, a covered wagon bay with a
  parked covered wagon (wool canopy, wheels and shafts from vanilla blocks), a hitching post, a signpost
  with lanterns, and a small dovecote loft with one perch (pigeons from level 1).
- **Growing.** More bays, a second wagon, a tack room and stable stalls. The loft grows into a dovecote
  tower with nest holes. From level 4 an eagle mews: a taller tower with a falconer's platform. At level 5
  a gatehouse arch over the road out.
- **Racks.** `minecolonies:blockminecoloniesrack` per level: 2, 3, 4, 6, 8, where couriers can reach them.
- **Tags** (read in Java with `IBuilding.getLocationsFromTag`): `loading` 1, 1, 2, 2, 3 standable cells by
  the wagons; `stable` one cell with two free blocks of headroom; `road` exactly one standable cell on the
  box edge, open to the outside; `perch` at least pigeons + eagles of that level, air cells over a solid
  block in the loft; `name=Caravan Post` at the anchor.
- **Blocks.** Vanilla, MineColonies, Structurize and Domum Ornamentum ids only. Nothing floating. Nothing a
  citizen cannot walk through on the way from the hut block to every tag.
- **Look.** Warm and lived-in, not a box. Palette and roof language of the War Room and the Wall Tower, a
  step above them. No flat wall longer than five blocks without depth.

## The three candidates (design panel, three Sonnet designers, one worktree each)

- **A, the coaching inn.** Stone ground floor, timber-framed plaster upper storey over a jettied arcade,
  red brick-tile roofs, an inn yard with covered wagons, a 7 x 7 dovecote tower. The warmest level 1 and the
  best-reading nest holes (real holes with stone ledges). Weak: brick roof planes fill half the picture, the
  wagons are white lumps, the wings hide the yard at level 5.
- **B, the trading post.** A timber-and-plaster hall wrapped round a cobbled yard, market stalls under
  striped awnings, covered wagons in the open yard, two copper-capped towers (dovecote and mews) with
  windsocks. The only one where caravans read at once. Weak: level 1 was a plank barn on a lawn, a busy
  palette, blank tower panels, tiny nest holes, a gatehouse that read as a cottage on the wall.
- **C, the fortified waystation.** A stone curtain with timber hoarding, a twin-arched gatehouse with a
  balcony, striped wagons in a cobbled yard. The closest to the War Room and the best single piece (the
  gatehouse). Weak: a grey mass, the wagons walled in and like gift boxes, L2 and L4 only blocked out.

Their level 1 and level 5 pictures are `docs/renders/caravanpost-candidate-a|b|c-level1|level5.png`. B is
shown as the owner saw it when he picked: after the improvement pass on the judge's fix notes.

## The judge's verdict (Opus)

| | A | B | C |
|---|---|---|---|
| Beauty and wow | 6 | 7 | 6 |
| Reads as caravans and birds | 6 | 8 | 5 |
| Family, a step above | 6 | 5 | 8 |
| Upgrade story | 7 | 6 | 7 |
| Buildability | 8 | 8 | 7 |
| Total | 33 | 34 | 33 |

B wins because it is the only design that says "caravans leave from here" without a cutaway, and it has the
best skyline. Its faults are on the surface (palette, blank panels, level 1 dressing, the gate) and can be
fixed; A's and C's are structural. Fix notes for B, in priority order: the gatehouse must read from the road
(a 5-wide, 4-tall passage with stair chamfers and a keystone, a balcony chamber, hangings, a hip or gable
roof, fire baskets); level 1 must charm (deepslate roof, stone-based dovecote with a copper cap, fence,
track, a tree); braced tower panels with shutters and a stepped plinth; real nest holes in a staggered
checker with slab ledges and a louvre cupola; one roof family (deepslate, copper only on the bird towers,
red/white and blue/white wool only); the two towers a pair with the mews the tallest; wagons with an overhanging
hood, a tongue and a yoke; separated awnings; no flat walls over five blocks. Ideas borrowed from A and C:
the chamfered arch mouths and corbelled balcony, the staggered hole checker, slab ledges, trees and a timber
entry arch from level 1.

## The owner's pick (10 Dec 2026, about 18:20)

**B, the trading post, with copper caps on the two bird towers**, chosen from side-by-side textured renders of
A, B and C. The copper is the one oxidised-copper roof on the post (`oxidized_cut_copper` stairs, slabs and
blocks): it shows as a verdigris green. A variant with deepslate caps was rendered for comparison and not
taken; the build has no switch for it.

## What the builder made of it

The improvement pass after the verdict is in the first commit of the design (gatehouse, charm at level 1,
panels, nest holes, one roof family, mews arm, wagons, awnings, walls). The final pass for the release:

- **Wagons.** The hood is a five-wide round-backed canvas: walls two high, a shoulder of smooth-quartz stairs,
  wool, a second shoulder and a one-block crown in the wagon's accent colour (red or blue), a coloured band
  along each side. Spruce hoops (the full outline) stand at both ends, a lantern hangs from the rear hoop
  over the open tail and its cargo, and there is a driver's bench under the front. Both wagons have the
  same tongue: a line of spruce slabs on the ground from under the front axle to under the front hoop,
  ending in a stripped-log yoke across the nose. The red wagon stands with its tail to the hall and its tongue towards
  the gate; the blue one (level 3+) is turned round, nose to nose with it, so its open tail and lantern face
  the gate and the two yokes meet across a one-cell lane, the blue wagon's loading cell. Wheels are open
  spruce trapdoors on dark-oak axles. `check_post.py` finds every wagon by its hood and insists on its tongue
  and yoke inside the box.
- **Dovecote.** At every level the loft's north and west faces carry the same staggered checker of dark nest
  mouths as the south and east. A mouth is a flush blackstone block (a hollow would show the pale plaster
  beside it from oblique angles); a stone-brick slab ledge sits under it outside wherever there is room
  (south, east, north at levels 1 and 2, and the west where the hall roof leaves a gap; from level 3 the
  overhanging loft's north face is the box edge), and now and then a candle pigeon.
- **Gatehouse (level 5).** A gallery over the arch, four courses tall, with an open balcony (rail, red and
  white hangings, hanging lanterns) under a steep deepslate gable that faces the road, with tie beam, king
  post and shuttered windows on both gable faces (road side and yard side), and the colony windsock on the
  ridge. The arch is one 5-wide, 4-tall passage between two stone piers (a single arch; the "twin" of the brief is the pair of piers, not two arches) with stair
  chamfers, a keystone and a raised portcullis; fire baskets by the road, banners on the piers.
- **Levels.** All five levels carry the same grammar; every level has a framed way out, a loft with a perch
  and a signed gate. Level 1 and 2 are 17 high, level 3 is 22, levels 4 and 5 are 23 (the mews top).

## What each level has

| Level | Blocks | Racks | Loading | Stable | Road | Perch (birds) | Carters |
|---|---|---|---|---|---|---|---|
| 1 | 1738 | 2 | 1 | 1 | 1 | 1 (1) | 1 |
| 2 | 1977 | 3 | 1 | 1 | 1 | 2 (2) | 1 |
| 3 | 2258 | 4 | 2 | 1 | 1 | 4 (3) | 2 |
| 4 | 2706 | 6 | 2 | 1 | 1 | 5 (3) | 2 |
| 5 | 2993 | 8 | 3 | 1 | 1 | 6 (5) | 3 |

Every blueprint is 25 x 23 x 25 (the shared box; levels 1 and 2 simply have air above the roofs), the hut block is at
(-2, 1, -4) facing south into the yard, the road cell is (0, 1, 12) on the south edge.

## For the changelog (the docs pass moves this paragraph)

The Caravan Post is a trading post: a timber-framed hall with a clerk's counter, covered wagons in a cobbled
yard, market stalls under striped awnings and a stable range, with a copper-capped dovecote tower for the
pigeons and, from level 4, an eagle mews with a falconer's platform. At level 5 a gatehouse with a balcony
spans the road out. Five levels upgrade in place on the same footprint.

## Checks

`python tools/build_war.py` (ALL OK), `python tools/floatcheck.py caravanpost 1 2 3 4 5`,
`python tools/walkcheck.py` (hut block to every loading, stable and road tag), `python tools/check_post.py`
(tags, counts, loft, perches, road edge, box and anchor, racks, wagon tongues, plus eight deliberate breaks it
must catch), `bash check-all.sh`, and the rig probe `tools/postprintgate` (reads the five blueprints out of the jar the
way Structurize does). Pictures: `docs/renders/caravanpost-*.png`: levels 1-5 (angle 45), level 1 and 5
from the back, level 5 from the road (angle 340, pitch 20), the level 3 and 5 cutaways, close-ups of the gate,
wagons and dovecote, the hut block's model, the flat set (`-flat`) and the candidates. The textured ones come
from `render/render_post.sh` (Blender), the flat ones from `python tools/isorender.py --docs caravanpost`.
