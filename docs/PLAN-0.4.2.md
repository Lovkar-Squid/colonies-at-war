# Colonies at War 0.4.2: the wagon keeps to the road

0.4.1 was published on 12 Dec 2026. 0.4.2 fixes one thing the owner saw on a test server: a level 5 caravan left
its post through a gap between a guard tower and the post wall, and the wagon slid through the tower.

## The owner's words (12 Dec 2026)

"Sledi poti, prah": the wagon follows the path the animals really walked, and where it still does not fit it vanishes
in a puff of dust and comes back in another once there is room. Everything else stays as in 0.4.1 (looks, speeds,
guards, researches).

## What happens today (read from dev-0.4.1)

- The carter walks to the post's road tag (`EntityAIWorkCarter.java` ~331-332), then to a point 48 blocks straight
  towards the destination (`walkOutFrom` ~382-401; the destination from `Caravans.java` ~345-348), with MineColonies'
  ordinary citizen pathing (~353): one person wide, no rule to keep off walls, so he hugs walls and corners.
- The animals follow 2.4 blocks behind him, 1.5 apart, with vanilla pathing (`CaravanBeast.java` `BACK`, `ABREAST`,
  ~300-330). Past 7 blocks (`HEEL`) they are teleported to him with no check that the spot is free.
- The wagon is an item display with no collision, about 1.6 to 2.0 blocks wide and about 3 long at level 5
  (`CaravanWagon.java` ~185-200, models `wagon_s*_l5_*`). Every tick `CaravanWagon.step` puts it a fixed distance
  (`link = TIP + anchor.behind`) behind the animals' midpoint, turning at most 7 degrees a tick (`TURN`), so it cuts
  the inside of every turn and slides through walls and corners. Nothing in `CaravanWagon`, `CaravanBeast` or
  `MantleWagon` looks at blocks or at the width of a passage.

## Chunks

### W10 The wagon follows the animals' trail, and vanishes in dust where it does not fit

Builder Sonnet, rigor normal, weight normal. Files: `CaravanWagon.java`, `CaravanBeast.java`, `MantleWagon.java` (only
what hiding the Mantle wagon as one piece needs), `tools/make_wagons.py` if the wagon boxes are generated there, a new
rig probe `tools/trailgate/`, `docs/CHANGELOG-0.4.2.md`.

1. **The trail.** While a wagon is out, record the animals' midpoint (the same anchor `step` uses today) as a trail
   of points, a new point every time the anchor has moved about 0.25 block, kept in memory on the `Haul` only (no save
   key; a wagon made after a restart starts a new trail). Put the wagon on the trail, not on a straight link: its
   centre at the trail point that lies `link` blocks behind the anchor measured ALONG the trail, and its yaw along the
   trail at that point (for example from its centre towards the trail point about one wagon length ahead), so it takes
   the same corners the animals took. Keep the trail no longer than it needs to be. While the trail is still shorter
   than `link` (the first ticks after the wagon is made, or right after it is hitched up again), keep today's
   behaviour. Keep the existing "brought to heel across the yard" re-hitch (`dist > link + 4.5`): it starts a new
   trail. The wheels, the standing animals turning to face the wagon, the lift and the settle stay as they are.
2. **The wagon's box.** Give every look and level a box: half width, front and back from the display's centre, and
   height above the wheels' foot, from the models (the way `FRONT_Z` is kept in step with `tools/make_wagons.py`; if
   make_wagons writes the numbers, extend its `--check` so check-all still compares them). A block is in the way when
   its collision shape (not air, not grass, not a carpet-thin shape below the wheels' foot) intersects that box turned
   to the wagon's yaw, shrunk by about 0.1 block on every side so a wagon that only touches a wall does not count. Keep
   the test cheap: only the blocks the box can touch, once a tick per wagon.
3. **Vanish in a puff of dust.** When the box at the wagon's new place would intersect a block in the way, the wagon
   is hidden before it is drawn there: the display shows nothing (for example its item set to empty), and a puff of
   dust is sent where it stood (server-side `sendParticles`: about 12 to 20 block-dust particles of the block under the
   wheels, dirt when that is air, spread over the box, plus a few small poof particles; no sound). While hidden it
   keeps moving along the trail so it comes back in the right place. It comes back, with the same puff, when its box
   is clear of blocks in the way AND the ground under it is solid (a sturdy top face under the front and the back of
   the box) for 10 ticks in a row; it then shows the right level, look and wheel pose. The Mantle wagon (the rigged
   one) does the same as ONE piece: its riding displays (eyes, tentacles, wheels, glow) vanish and come back together
   with it, nothing of it is left behind or doubled, and its own Mantle particles are not sent while it is hidden. A
   wagon that is taken away while hidden is taken away as today (no stray pieces). Keep a counter of puffs sent (like
   the Mantle counters) so a probe can read it.
4. **The animals' catch-up teleport gets a free spot.** When an animal is brought to heel (`HEEL`), put it on a spot
   where its own bounding box is free of collisions and it has solid ground under it: first the spot used today, then
   the nearest free one around it within a few blocks (behind the carter first, then beside him); if there is none,
   do not teleport it this tick and let it walk. Never into a wall, never on a roof.
5. **Unchanged:** looks, speeds, guards, researches, how and where the carter walks, when the wagon is made and taken
   away, `caravanWagons`, `caravanBeast`, `caravanWagonEffects`, the WarBridge, every save key.
6. **Rig probe `tools/trailgate/`** (copy the setup of `tools/wagongate/`: Oakford's Caravan Post, a carter, a real
   caravan sent by the bay and walked out by the carter's own AI, watched every tick). Pass conditions are positions
   and states, never timings:
   - **Trail, level 5 Merchant:** walls force the walk-out round a corner (for example an L-shaped lane about 5 blocks
     wide and 3 high). While the wagon is visible, its centre is never more than 0.6 block from the polyline of the
     animals' recorded midpoints, and its box never intersects a block in the way.
   - **Open ground:** the same caravan on flat open ground (no blocks above the ground near the path): the wagon never
     vanishes and no puff is sent.
   - **A low beam:** a lane the animals and the carter fit through but the wagon does not (for example a solid beam
     across the lane with its underside 2 blocks above the road; a horse is 1.6 tall, the carter 1.95, the level 5
     wagon taller). The wagon vanishes before its box reaches the beam (never visible while intersecting), at least one
     puff is sent, and after the lane it shows again on open ground with a second puff, on the trail, with the right
     level and look.
   - **The Mantle wagon through the low beam** (a Mantle-tier owner, as `tools/mantlegate/` sets one up): every riding
     piece is hidden while the wagon is hidden (no visible piece of it in the lane) and all of them are back after it,
     the same number as before, none left behind.
   - **Catch-up:** an animal moved about 12 blocks from the carter while the carter stands where the spot behind him is
     inside a wall: after it is brought to heel its bounding box is free of collisions, it has ground under it, and it
     is within `HEEL` of the carter.
7. **Docs:** `docs/CHANGELOG-0.4.2.md` in the voice of the earlier changelogs (title "# Colonies at War 0.4.2
   (unreleased)", one short section: the wagon keeps to the path its animals took, vanishes in a puff of dust where a
   passage is too narrow or too low for it and comes back once there is room; the Mantle wagon too; an animal brought to
   heel lands on a free spot). No README change unless a sentence there says the wagon cuts corners.

Done when: the build is green, `check-all` passes, `trailgate`, `wagongate`, `mantlegate` and `nightgate` pass on the
rig, and no added line holds a private name.

Out of scope: wider passages for the carter's own pathing, collision for the wagon, the frozen landing bird, visible
caravans on the road, anything in Colonist Thieves.

## Ground rules (every chunk)
- NeoForge 1.21.1, Java 21, plain javac via `build-addon.ps1`; no Gradle, no new libraries, no client-side Java beyond module windows (the wagon is server-driven item displays).
- The one exception (W6, the owner asked for custom particles above the Mantle wagon): a small client-only particle provider for the mod's own particle types, registered only on the client side (a dedicated server never loads that class).
- `WarBridge` method signatures never change (Colonist Thieves calls them by reflection); new methods only.
- Every save key is read with a default so 0.4.1, 0.4.0 and 0.3.0 worlds load; never rename a key.
- Every window action is checked on the server with `Rights` and has a `/caravan` command twin.
- Every player-facing text is a lang key in `en_us.json` and fits its pane.
- No private names in any file (see the run's privateTerms); commit messages from a file with `git commit -F`.
