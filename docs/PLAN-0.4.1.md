# Colonies at War 0.4.1: wagons by post level, guards for caravans, supporter looks

Base: branch `dev-0.4.1` (from 0.4.0, commit adbd4dc; `main` stays 0.4.0 so 0.4.0 can still be released as it is). Version 0.4.1 is already set in `resources/META-INF/neoforge.mods.toml`.
Facts about today's code (file:line): `D:/Claude/caw-040/scout-041.md` (read it first; it is the map of the caravan code, the escort, the bridge to Colonist Thieves, the post's modules and MineColonies' mine-guard pattern).

## The owner's words (11 Dec 2026)
- "Pa za karavan naj bo za vsaki level boljši in lepši (pri levelu 2 dalje je potem prava kočija) in da lahko zaposliš guarde ki čuvajo karavan ko je na poti": every post level's caravan better and nicer; from level 2 a real carriage; guards you can employ who guard the caravan on the road.
- "Pa da lahko zaposliš stražarje tako kot jih lahko za mine da jih assignaš na caravan (za vsaki level 1-2 več)" and "Lahko je tako (1/2/4/5/8)": guards are assigned to the caravan post the way MineColonies assigns guards to a mine; slots per post level **L1 1, L2 2, L3 4, L4 5, L5 8**.
- Wagon look: "B, supporterji pa lahko izberejo še med drugima dvema stiloma": style B "Merchant" (matches the post) for everyone, with style A's iron-tyred wheels and smaller, warmer lanterns; supporters may switch their colony's wagons to A "Country" or C "Painted". Cosmetic only.
- Quality: "mora biti vse zares zelo lepo, kul in funkcionalno".

Designs (pictures and generators, approved as the look): `D:/Claude/caw-040/wagon-design/b/` (make_wagon.py, models/level2-5.json, sheet.png, NOTES.md), `a/` (its wheels), `c/`, comparison `primerjava-ABC.png`.

## Chunks

### W1 Wagons by post level (style B), the walk-out
Goal: from post level 2 the caravan leaves town as a real wagon pulled by vanilla animals; level 1 stays the carter with the pack llama.
- Models: copy B's generator into `tools/make_wagons.py` (with a `--check` mode for check-all if cheap) and make the production models: B's four levels with A's iron-tyred wheels (`a/make_wagon.py`) and smaller, warmer lanterns (vanilla `minecraft:block/lantern`, a little smaller than B's; no blue/soul light). Each level has two wheel poses (wheels turned 22.5 degrees apart, so swapping them reads as turning wheels; remember element rotation is limited to -45..45 in 22.5 steps: a rim bar turned 67.5 is the same bar with its two cross dimensions swapped turned -22.5). Write them as item models of a new plain item `colonies_at_war:wagon` (stacksTo 1, not in a creative tab, like the bird items), selected by custom model data through the 1.21.1 `overrides` list. Encoding, documented in the generator and the item class: `cmd = style*100 + level*10 + pose` (style 0 = B merchant; 1 = A, 2 = C and 3 = a later style are reserved for W4 and later; pose 0/1). Model facing: follow the bird convention (`tools/make_birds.py`: the display's own 180-degree turn) so the wagon's front faces the way the entity faces. Keep every element inside -16..32.
- Animals: L2 a donkey pulls the two-wheel cart, L3 one horse, L4 and L5 a pair of horses side by side (the pair the same coat; at L5 they may wear red-dyed leather horse armour to match the post's awnings). They are spawned, marked, made invulnerable, leashed to the carter, kept at heel and taken away exactly like today's pack llama (`CaravanBeast`: TAG mark, transient map, `heel`, `discard` on leave with a poof, `sweep` in the slow pass, `onJoin` cancelling strays, `caravanBeast=false` and `spawn-animals=false` respected). Generalise `CaravanBeast` to several animals per trip rather than copying it.
- Wagon: one `item_display` per trip (same technique as `BirdFlight`: `teleport_duration`, fixed display, invulnerable, own TAG distinct from the birds', persistent-data trip id, transient ACTIVE map, `sweep` + `onJoin` for strays, cleanup on leave). Every tick it is moved to stand behind the animal(s) (the shaft reaching the harness: offset per level from the model bounds), at their ground height, its yaw following theirs smoothly (`Mth.approachDegrees`, as the bird does), wheels swapping pose at a rate that grows with speed and stopping when it stands. With `spawn-animals=false` the wagon follows the carter himself (a hand-drawn cart); with `caravanBeast=false` there is no animal and no wagon (as today).
- Config: `caravanWagons` (default true): false keeps the 0.4.0 pack llama at every level. README config table updated in W5, but the key and its comment go in now.
- Probe `tools/wagongate`: posts at L1..L5 send caravans; L1 makes a llama and no wagon; L2 one donkey, L3 one horse, L4/L5 two horses, each with one wagon display carrying `colonies_at_war:wagon` with the right custom model data; the display stays within a few blocks behind the animals over the walk and its yaw follows; the wheel pose changes while it moves; at leave every animal and display is gone; a stray marked display or animal is removed on join and by the sweep; `caravanWagons=false` gives the llama; `spawn-animals=false` gives a wagon and no animal. Update `postgate` check 13 (its post is level 3, so the "one llama per trip" check becomes "one horse and one wagon per trip"; keep a level-1 llama check).
- Renders for the look lens: render the four production models with the designers' renderer (copy `D:/Claude/caw-040/wagon-design/b/render_wagon.py`/`.sh` into `tools/render/`; Blender off-screen, one Blender at a time with the lock `mkdir D:/Claude/caw-040/wagon-design/render.lock` ... `rmdir`) to `docs/renders/wagon-level2.png` ... `wagon-level5.png` and `docs/renders/wagon-sheet.png`.
- Done when: build green, check-all green, `gate.sh wagongate`, `gate.sh postgate`, `gate.sh birdgate` pass, Thieves `tgate.sh caravangate` passes, renders written.
- Out of scope: guards (W2), supporter styles (W4), any arrival or homecoming scene.

### W2 Guards assigned to the Caravan Post (slots 1/2/4/5/8)
Goal: like MineColonies' mine, the post gets a **Guards** tab where the player assigns colony guards to it; the assigned guards do their own job between trips and go with the post's caravans as their escort.
- Slots: `slots(level)` from a new config list `caravanGuardSlots` (default `[1, 2, 4, 5, 8]`, five whole numbers 0..16; a broken value falls back to the default). It replaces `escortMax` everywhere (send, the bay window, `/caravan` texts, PostGate). `caravanEscortPerLevel` stays readable in old config files but is no longer used (its comment says so).
- Who can be assigned: any citizen with a guard job (`AbstractJobGuard`) working in any `AbstractBuildingGuards` (guard tower, barracks tower, War Room, wall towers) of the same colony. Assignment is **per guard** (a slot is one guard), unlike the mine, which assigns whole huts. A guard belongs to at most one post: assigning him to another post moves him. Server-side checks: rights (`Rights.canAct`), same colony, guard job, free slot for the post's level. Saved in a new `IPersistentModule` of the post (its own NBT key, e.g. `caravanGuards`: citizen ids); a guard who is no longer a guard, has left or died is dropped lazily (on read and in the slow pass). When the post is levelled down below its count, nobody is dropped but no new one fits until there is room (say so in the tab).
- The tab (new module + view + window + `gui/caravanguards.xml`, icon from the existing set or a new one in the same style): "Guards x/y" for the slots, the list of the colony's guards (name, job, hut and level, state: at home, on a caravan, wounded) with Assign/Unassign; assigned ones first. Every window verb has a `/caravan` command twin (`tools/twins.json`, `check_twins.py`); text through lang keys and fitting its pane (`check_fit.py`, `check_packets.py`, `check_views.py`).
- Escort source: when a caravan of this post is sent (send and the market's dispatch: trades, asks, builder help), its escort is the **assigned guards who are fit** (as `fitGuards` defines fit), up to the player's "how many" choice where the bay offers one. **If the post has no guard assigned at all**, the War Room lends its guards as in 0.4.0, capped at the slots (so 0.4.0 worlds keep working). Market caravans take assigned guards too (0.4.0 sent them alone; this is the owner's assignment, so they now go guarded; listed for the owner as built).
- Remove the four "War Room only" assumptions (scout report section 8.1): `Campaigns.fitGuards` cast, `Caravans.leave` release rule (accept any guard still a guard of this colony; ids from a 0.4.0 trip still leaving are accepted), `CaravanEscort.Walk.leads`, and the visibility/away sweep (`Campaigns.sweep` walks only the War Room: guards of other huts away on a caravan must be kept invisible while away and made visible again at home or if their trip is gone).
- Away and home: assigned guards leave the world with the carter at `leave` and come back at `home` exactly as War Room escorts do today; `Standing.setOnCampaign` true while away and false at home, so Colonist Thieves' `isOnCampaign` and its garrison count stay right; `WarBridge.convoyEscort` and `travellersNear` keep returning the number of escort guards (no signature change).
- Probe `tools/escortgate` (or new checks in `postgate`, whichever is cleaner): assign guards from a guard tower to a L2 post (2 fit; a third refused on the server), unassign, move to another post; send: escort = the assigned fit guards, they leave the world, `isOnCampaign` true, bridge escort count right; home: back, visible, not on campaign; no guard assigned: War Room guards as before, capped; a 0.4.0 save with a leaving trip of War Room guards loads and completes; the assignment survives save and load; a market caravan takes the assigned guards.
- Done when: build and check-all green; `gate.sh postgate`, `gate.sh escortgate` (if a new probe), `gate.sh marketgate`, `gate.sh roadgate` pass; Thieves `tgate.sh caravangate` and `tgate.sh convoygate` pass.
- Out of scope: ambushes and wounds (W3), the wagon (W1).

### W3 Bandit ambushes on long roads, wounded guards
Goal: the guards matter even without Colonist Thieves: on long routes a caravan is rarely ambushed by bandits; the escort decides how it ends.
- When: only trips whose one-way travel is at least `caravanAmbushMinMinutes` (default 6.0, 0..60; 0 turns ambushes off) can be ambushed; chance `caravanAmbushChance` percent per such trip (default 8, 0..100). Decided once per trip at `leave` (keep the result in the Trip, saved; missing in old saves = no ambush) and it happens at a point on the way out (between `departed` and `arrive`), handled in the clock tick. Never for birds or War Room convoys.
- Fight, abstract (no entities): bandit strength 2..5 at random (one more for every full 1,000 blocks of route); escort strength = number of escort guards, each counting a little more with his guard level (e.g. 1 + level/10; document the formula). Escort at least as strong: the bandits are driven off, nothing is lost; each guard has a small chance (20 %) to come home wounded. Weaker or no escort: the bandits take goods by the same rule as a robbery (`Caravans.rob`: at most half of what it set out with, from the end of the list), and every guard comes home wounded.
- Wounded: at home the guard comes back with about 40 % of his health (applied when his entity is there; if it is not yet, at the next chance in the slow pass); the Guards tab shows "wounded" until he has healed. `caravanGuardsCanDie` (default false): when true, a guard of a lost fight dies with 25 % chance and the colony gets MineColonies' usual death handling (no guard ever dies with the default).
- Letters and the war log: one letter to the post's owner about the ambush (driven off / goods lost, who was wounded) and a war-log line of a new kind `ambush`; texts through lang keys, in the mod's letter style.
- Probe `tools/ambushgate`: with test hooks (like `WarConfig.*ForTests`) force an ambush: strong escort drives it off and keeps the goods; weak or no escort loses at most half; guards come home wounded (health below max) and not dead by default; with `caravanGuardsCanDie` and a forced roll a guard dies cleanly; a short trip is never ambushed; the decision survives save and load; letters and log line written.
- Done when: build and check-all green; `gate.sh ambushgate`, `gate.sh postgate` pass; Thieves `tgate.sh caravangate` passes.
- Out of scope: visible bandits in the world.

### W4 Supporter looks: wagon styles A and C
Goal: a supporter may switch their colony's wagons to A "Country" or C "Painted"; everyone else sees B. Cosmetic only. Full design: `D:/Claude/supporter-perks-plan-2026-11-20.md`, section "Colonies at War 0.4.1: wagon styles for supporters".
- Models: A and C production models for L2-L5 with two wheel poses each (from `a/` and `c/` generators into `tools/make_wagons.py`), custom model data style 1 = A, 2 = C.
- Who is a supporter: copy the Lovkar Hub's reader (`D:/Claude/lovkar-hub-033/src/me/lovkar/hub/Supporters.java`: `supporters.json` from `https://supporters.lovkarsquid.com`, salted SHA-256 of the UUID, tiers waker/colossus/titan, `tag: booster` = waker; fetched off the game thread at start and every 10 minutes, every failure swallowed). Only the server reads it; nothing about it is sent to clients except the display's custom model data. Server config `supporterLooks` (default true): false stops all fetching and shows B everywhere.
- Whose tier counts: the colony owner's. Tier table in one constant, one row per style, so W6 adds style 3 = Mantle with one line (owner decision pending; built default: A and C need `waker` or higher, boosters included).
- Choice: a "Wagon" row or small tab in the post window: B always; A and C shown, locked with a tooltip for colonies whose owner's tier does not unlock them; saved per post (new NBT key, default B). The server checks the tier on every change and again when a wagon is made: if the owner's tier no longer unlocks the chosen style, the wagon is B and the choice is kept.
- Probe `tools/stylegate`: injected listing (test hook, no network): an owner listed as waker can choose A and C and the wagon display carries style 1/2; a non-supporter's request is refused and the wagon is B; a lapsed supporter's kept choice shows B; `supporterLooks=false` shows B; save/load of the choice.
- Done when: build and check-all green; `gate.sh stylegate`, `gate.sh wagongate` pass.

### W5 Docs and release notes (light)
`docs/CHANGELOG-0.4.1.md` (wagons, guards tab and slots, ambushes and wounds, supporter looks, config keys), README (Caravans: the wagon per level, the Guards tab, ambushes; Supporter looks: what is read from supporters.lovkarsquid.com and that it is cosmetic only; the config table with every new key and `caravanEscortPerLevel` marked as replaced), the three new caravan researches (Escort Drill, Field Medicine, Lookouts: parents, costs, effects), the Mantle wagon (style 3: who unlocks it, its moving parts and particles, `caravanWagonEffects`), `docs/renders/` pictures referenced (wagon sheets of B, A, C and Mantle, the Mantle animation). English, the mod's existing tone.

### W6 The Mantle wagon (style 3) for higher-tier supporters
The owner's words: "Pa naredi še en stil za supporterje višje stopnje da lahko imajo stil voza ki je v stilu mantla in je zelo kul in dobro zanimiran in ima zelo kul efekte." His pick of the concepts: "1 z zasloni iz 2" (concept 1 "The Hood" with concept 2's screens on L4-L5, dark wheels).
Final design (the look to build): `D:/Claude/caw-040/wagon-design/mantle-final/` (make_wagon.py, models/, textures/, EFFECTS.md with every moving part and its pivot, day and night renders, anim5.gif). Canon and house style: vault `Projekti/Mantle.md`, `Projekti/Mantle – slog.md`, `D:/Claude/LovkarBrand/mantle/GEMINI-STYLE.md`.
- Models: port the final generator into `tools/make_wagons.py` as style 3 (custom model data `300 + level*10 + pose`), the static body as the wagon display's model and every moving part (eyes, tentacles with tips, wheels, screen-eyes) as its own item model; the mod's own textures (at most six, from mantle-final/textures, with their .mcmeta for animated screens) go under `resources/assets/colonies_at_war/textures/`.
- Motion, server-driven (no client code): each moving part is an `item_display` riding as a passenger of the wagon display, with `interpolation_duration` and a new transformation about its pivot every so often (tentacle sway, the reaching tentacle every ~20 s, eye blinks one after the other, eyes shown on a screen for ~1 s, wheels turning with speed); eyes and screens at full brightness through the display's `brightness` override; particles are the custom ones of the next item plus a rare vanilla electric spark at a screen (at most 6 per second per wagon in total; only players near see them); optional quiet vanilla sound when the tentacle reaches. All parts are marked, cleaned up and swept exactly like the wagon display (W1).
- Custom particles above the wagon (his wish 11 Dec: "Pa mogoče da je nad vozom še kaki custom particles?"): the mod's own particle types with its own pixel sprites (16x16 or smaller, house-style palette), registered as ParticleTypes, sprites in `particles/*.json` + `textures/particle/`, drawn by a small client-only ParticleProvider (the only new client code; registered on the client side only, so a dedicated server never loads it), full-bright, slow, fading. Three: (1) `mantle_mote`: soft mint dust motes drifting and twinkling around and above the hood (all levels); (2) `mantle_glyph`: tiny green code glyphs rising from the screens and fading (L4-L5); (3) `mantle_signal`: a thin mint ring that rises and widens slowly above the hood every 6-8 s, like a signal going out (L5). Spawned by the server with `sendParticles`; at most 6 per second per wagon in total; `calm` and `off` turn them off. If the custom types are missing on a client (should not happen: clients have the mod), fall back to vanilla mint dust.
- Config `caravanWagonEffects`: `all` (default), `calm` (moving parts, no particles or sounds), `off` (the still model only).
- Unlock: the style table of W4 gets style 3 = Mantle at the tier the owner chooses (built default: `colossus` and up); the post window shows it as a fourth choice, locked with its tier in the tooltip for others.
- Probe: extend `tools/stylegate` (or `tools/mantlegate`): a colossus owner can choose style 3, the wagon display carries style 3, its part displays exist as passengers, a blink and a sway change their transformation over time, `calm` sends no particles, `off` makes no parts, everything is gone after leave and strays are swept.
- Renders from the production models (same renderer as W1): `docs/renders/wagon-mantle-level2..5.png`, a night sheet and a short animation (GIF) for the owner.
- Done when: build and check-all green; the style probe and `gate.sh wagongate` pass; renders and GIF written.

### W7 Three caravan researches: Escort Drill, Field Medicine, Lookouts
The owner's yes (11 Dec): "In ja dodaj vse tri" (Escort Drill after Roadcraft at Caravan Post 3: guards stronger in an ambush; Field Medicine after Escort Drill: wounded guards heal faster; Lookouts after Axles at Caravan Post 3: fewer ambushes on long roads).
- Research files next to the existing four (`technology/roadcraft`, `axles`, `falconry`, `waystations` and their `effects/*`), same branch (`minecolonies:technology`), same JSON shape, vanilla item costs in the same range as the existing ones:
  - `technology/escort_drill`: parent `roadcraft`, research level 2, needs `colonies_at_war:caravanpost` level 3, cost 4 shields and 32 arrows, icon a shield; effect `effects/escort_drill`, one level: each guard counts 25 % more in an ambush (W3's strength `1 + combat/10` times 1.25).
  - `technology/field_medicine`: parent `escort_drill`, research level 3, needs caravanpost level 3, cost 16 paper and 8 glistering melon slices, icon a glistering melon slice; effect `effects/field_medicine`: a wounded guard assigned to a Caravan Post heals twice as fast while he rests at home (W3's rest rule unchanged; extra healing on the same clock CaW already ticks, never above max health, never while on a trip).
  - `technology/lookouts`: parent `axles`, research level 3, sortOrder after Waystations, needs caravanpost level 3, cost 2 spyglasses and 16 torches, icon a spyglass; effect `effects/lookouts`: the ambush chance of a trip is 30 % lower (the chance W3 rolls, times 0.7; nothing else about the ambush changes).
- Effects are read from the sending colony's research, the same way Axles and Roadcraft are read (`Caravans`), at the moment they apply (ambush roll at leave, fight at the ambush, healing while resting); a research finished while a caravan is on the road counts from the next roll.
- Lang keys: name, subtitle (short, in the voice of the existing four: "A road is a path somebody meant.") and effect description for each, in `en_us.json`; fit checked by `check_fit.py`.
- Probe `tools/researchgate` (or extend `tools/ambushgate`): the three research files load in MineColonies' research tree with the right parents and requirements; with each effect set on a test colony, the ambush chance is 0.7 times, a guard's strength 1.25 times, and a resting wounded guard heals twice as fast as without; without the research nothing changes (W3's numbers stay).
- Done when: build and check-all green; the probe, `gate.sh ambushgate` and `gate.sh postgate` pass; `tgate.sh caravangate` passes.

### W8 In-game fixes: night walk-outs, the wagon at the post, colony-colour horses
The in-game test of 11 Dec 2026 (all rig probes green) found that the walk-out, the part players see, often does not happen.
The owner decided two things: a carter stays awake while his caravan is leaving ("Voznik ostane buden"), and the Mantle
wagon's horses show the colony's colour ("Naj bojo iste barve kot je barva kolonije").
- D1 Night: a caravan sent at night walks out at night. From the send until the walk-out ends (the procession has left and the
  trip is on the road), the carter does not go to bed; it may sleep again only after he is home. No trip may leave "on paper"
  only because the carter slept. Today the carter sleeps and `Caravans.java:1128` releases the trip at `LEAVE_TIMEOUT` with
  no wagon, beast or escort in the world (`colony/JobCarter.java`, `EntityAIWorkCarter`).
- D2 Night falling during a walk-out never turns the procession round toward the carter's bed: the wagon follows the beasts
  (`CaravanWagon.java:249`) and `depart()` stops when the sleep AI takes over (`EntityAIWorkCarter.java:211-258`).
- D3 The wagon appears at the post (its loading spot or the post's road tag), never where the carter stood when his walk to
  the loading spot gave up (`CaravanWagon.ensure`, `EntityAIWorkCarter.java:188-191` and `:218`); seen 110 blocks off.
- D4 A daytime trip whose carter cannot reach the loading spot still gets its walk-out: find why some trips left at the
  timeout with no wagon and fix the cause; as the last fallback the procession forms at the post's road tag, it never leaves
  on paper while the carter is alive and in the colony.
- D5 Goods loaded for a trip stay in the post until it leaves: the colony's couriers must not carry them away ("Nothing for X
  has reached the post yet" after a load). Find how they leave (request system, rack pickup) and stop it for loaded goods only.
- D6 The robbery and ambush letters read "32 of 64 items taken", not "32 items of 64 items taken" (`en_us.json` about 496-497).
- D7 `Ambush.java:234` and any other log or text number formatting use `Locale.ROOT` (a Slovenian PC printed "0,0").
- Horses: the beasts that pull a Mantle wagon wear leather horse armour dyed in the colony's team colour (the colony's
  `ChatFormatting` colour as RGB); their coat stays as today. Built default: the Mantle look only; whether all looks should do
  it is an owner question. Llamas stay as they are.
- Probe `tools/nightgate`: at night a sent caravan's carter stays awake, the wagon appears within 8 blocks of the post's
  loading spot or road tag, the procession walks out and the trip goes on the road with its wagon; night falling mid walk-out
  keeps it going away from the colony; the carter sleeps again after he is home; loaded goods are still in the post after
  the couriers have had a few minutes; Mantle horses carry dyed armour of the colony colour. Existing probes stay green.
Done when: the build and `check-all.sh` are green; `gate.sh nightgate`, `wagongate`, `mantlegate`, `escortgate`, `postgate`,
`ambushgate` pass; `tgate.sh caravangate` passes. Out of scope: wagon models, new looks, docs beyond one CHANGELOG-0.4.1 line
per fix.

### W9 Messenger birds follow the caravan look (owner, 12 Dec 2026)

The owner: "Kaj pa še kaki posebni skini za golobe in orle?", then "Vse zdaj ... In ja sledijo videzu vozu." The pigeon and the
eagle a Caravan Post sends take that post's caravan look (merchant / country / painted / mantle). The designs are approved
(12 Dec: golden eagle for country, Steller's sea eagle for painted, red ribbon): D:/Claude/caw-040/bird-design/ (sheet.png,
NOTES.md, make_bird_looks.py, models/; alternatives in models/alt/ are NOT used).

- Models: one generator in tools/ (make_birds.py extended with the looks of make_bird_looks.py) writes every bird model into
  resources/assets/colonies_at_war/models/item/; the merchant pigeon/eagle files stay byte-identical to today's. No new items,
  no new textures (vanilla block textures only), no client code.
- Pose and look by custom model data on the existing pigeon/eagle items: merchant keeps 0 (wings up) and 1 (wings down), so a
  bird saved in flight by 0.4.0 still shows; each look adds its own pair, the mantle glow model its own value; item model
  overrides in ascending order. The numbers live in one place (a small BirdLooks class) and BirdFlight uses it.
- Which look: the sending post's CaravanLookModule.styleOf(post), the same function the wagon uses, so bird and wagon always
  agree (tier lock and fail-quiet to merchant included). The flight that lands at the receiving post and the way back show the
  sender's look. No new menu. Prefer no change to the saved trip format; if one is needed, an absent value reads as merchant.
- Mantle: ink-black body models; the eyes and the wax seal are a second item_display carrying the glow model at brightness 15
  that follows the bird exactly (flight, perch, both poses) and is removed with it, also on the start-up sweep of orphaned bird
  displays. A short trail of the W6 mantle particles in the first second of the climb, only when caravanWagonEffects = "all".
- birdgate extended: per look the take-off and perch stacks carry the right numbers; merchant numbers unchanged; a mantle flight
  has exactly one glow display, gone with the bird; an owner whose tier does not open the look, or an unreadable supporter
  list, gets merchant; the landing at the receiving post uses the sender's look.
- Docs: CHANGELOG-0.4.1 entry, one README sentence in the supporter looks part.
- Builder: Opus (one item and two display entities kept in step; save compatibility of birds in flight). Rigor normal.

## Ground rules (every chunk)
- NeoForge 1.21.1, Java 21, plain javac via `build-addon.ps1`; no Gradle, no new libraries, no client-side Java beyond module windows (the wagon is server-driven item displays).
- The one exception (W6, the owner asked for custom particles above the Mantle wagon): a small client-only particle provider for the mod's own particle types, registered only on the client side (a dedicated server never loads that class).
- `WarBridge` method signatures never change (Colonist Thieves calls them by reflection); new methods only.
- Every save key is read with a default so 0.4.0 and 0.3.0 worlds load; never rename a key.
- Every window action is checked on the server with `Rights` and has a `/caravan` command twin.
- Every player-facing text is a lang key in `en_us.json` and fits its pane.
- No private names in any file (see the run's privateTerms); commit messages from a file with `git commit -F`.
