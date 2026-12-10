# Colonies at War 0.4.0 — plan (alliances and caravans)

Round 3 of the convoy idea. On the owner's community server players should no longer move goods
between bases instantly, so sending becomes a free but slower and riskier way: caravans. The owner's
design round (two parts) settled the scope. This file turns those answers into chunks. Colonist
Thieves 0.3.0 ships with it, so a caravan on the road can be robbed.

In this update:
- **Alliances.** An alliance is an offer plus an accept, with no standing needed first and never while
  the two are at war. Leaving gives notice. Attacking, robbing or declaring on an ally is betrayal, and
  every colony that sees it trusts the betrayer less.
- **Allies help each other.** Allies can trade (both agree), send goods, ask for goods, and pass a
  waiting MineColonies builder request to their allies with one click.
- **The Caravan Post.** It is a new hut with a **Carter**. The post's level, research and the distance
  set the trip time and the load. War Room guards can ride along as an escort.
- **Birds.** A loft on the post keeps pigeons from level 1 and eagles later. Birds are faster and
  safer but carry far less.
- **Sending is free.**

Not in this update: clans, the clan room and battlefield wars (the next update), and Waking World
kingdoms as caravan partners. The design leaves room for kingdoms, but they are not built here.

Version: **0.4.0** (`resources/META-INF/neoforge.mods.toml`; C1 bumps it). Each chunk adds its part
to `docs/CHANGELOG-0.4.0.md` in the voice of the earlier changelogs: prose, no marketing. C2 is the
exception, see below. Each chunk also updates `docs/CAMPAIGNS.md` where it changes how campaigns,
terms or convoys work.

## Ground rules (every chunk, every reviewer)

- English in the repo: code, comments, docs, lang, commit messages.
- **No private names** anywhere in code, docs, renders, test data, probe names or log lines: no
  private player, colony or world name from the owner's worlds, no Windows user name, and no path that
  contains one. The list of names to grep for is in the session hand-over note outside the repo; the
  orchestrator gives it to every reviewer. It is not written here, because this file is public.
  - Test colonies are "Oakford", "Millbrook", "Ashgrove", "Farrow".
  - Fake players are "oakford_owner" and the like.
- **Custom names on MineColonies entities.** Never give one a translatable custom name: its melee AI
  turns the name into a damage type, and every blow throws.
  - Wrap every name as `Component.empty().append(name)`.
  - This covers the pack llama and anything a caravan spawns.
- **Voice lines for a new job.** A new citizen job needs the voice-line lend in
  `Warfare.lendVoiceLines`. MineColonies crashes the server tick for a job with no voice lines. The
  Carter speaks with the Courier's lines, like the Explorer.
- **A new hut block joins `Warfare.BUILDING_BE`'s block list**, or its block entity is never made.
- **Village-folk counts exclude `AbstractEntityCitizen`.** This applies to every count of mobs or folk
  near a place: the pack llama is not folk, and a colony's citizens are not a village's.
- **Saves.** Every save change reads a 0.3.0 save. New NBT keys are optional on read, with defaults
  that mean "as in 0.3.0".
  - 0.3.0 `ALLIED` pairs stay allied with no notice running.
  - War Room convoys already on the road finish exactly as in 0.3.0.
  - Never save an `ItemStack` whose count is over its max stack size: the item codec refuses counts
    over 99. A manifest line saves `kind` (count 1) and an int `count`. A list of goods saves real
    stacks, split at the max stack size.
- **`WarBridge` only grows.** The ten existing methods keep their exact names, parameter types,
  return types and row shapes. New methods use only JDK, Minecraft and MineColonies types.
- **No compile or load dependency on another mod**, as before. Colonist Thieves and The Waking World
  are reached by reflection, registry ids and tags only.
- **Player-facing text** is English and has a lang key in `en_us.json`. Letters are stored as key +
  args, so they translate when read.
- **Every GUI action has a command twin.** In-game tests cannot click windows (synthetic clicks never
  reach the game). `/caravan ...` is open to players, with rank checks. `/war ...` stays op-only
  (permission 2).
- **No Ink fee, no cost to send.** The owner said sending is free.
- **Line endings.** Both clones are checked out with LF endings (`core.autocrlf false`). Builders stage
  only the files their chunk names (`git add <path>`, never `git add -A`) and keep LF endings.

## Test rig (Windows)

- **Build:**
  `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" [-Probe <name>] [-ExtraCp <jar>]`
  - It writes `colonies_at_war-0.4.0.jar` in the repo root.
  - With `-Probe`, it also writes `D:/Claude/addon-rig-caw040/probes/<name>.jar`, built from
    `tools/<name>/*.java` + `tools/<name>/res/`.
  - The probe has its own `META-INF/neoforge.mods.toml`: modId = the probe name, depending on
    `colonies_at_war` and `minecolonies`, side SERVER.
  - It compiles against the pack's MineColonies 1.1.1445 and Structurize 1.0.840
    (`addon-rig-caw040/basemods`).
- **Run:**
  `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name <name> -Jars "<jar>,<jar>" -ErrorMatch "(?i)colonies_at_war|colonist_thieves|me\.lovkar|<name>"`
  - It starts a NeoForge 21.1.249 dedicated server: flat world, no players, a fresh world every run,
    one run at a time.
  - The probe logs `[<name>] CHECK <what>: OK|FAIL <detail>` lines, then `[<name>] RESULT PASS|FAIL`,
    then calls `server.halt(false)`.
  - Exit 0 = RIG PASS. The log is in `D:/Claude/addon-rig-caw040/riglogs/<name>-latest.log`.
  - `-Mode <word>` and `-Config <dir>` work as in 0.3.0.
- **Probes to copy from:**
  - `tools/roadgate`: two colonies, War Rooms, hired knights, a convoy, the bridge, save mid-road.
  - `tools/capgate`, `targetgate`, `revengegate`.
  - The Thieves clone's `tools/convoygate`.
  - Keep each probe self-contained. Colonies are made the roadgate way (`IColonyManager.createColony`
    with a `FakePlayer` owner, `setChunkForced` around the centre, huts by `setBlock` +
    `addNewBuilding` + `setBuildingLevel`).
- **Static checks:** `bash D:/Claude/caw-040/check-all.sh` runs every `tools/check_*.py`.
  - Run them without `python -I`: they import siblings.
  - `WAR_LIBS=D:/Claude/addon-rig-caw040/warlibs`.
  - `check_war.py` reads our block ids from the built jar, so build before you check.
- **Probe stand-ins.** A probe that needs MineColonies state it cannot reach in a headless world
  injects it through a public static test hook named `...ForTests`. Such a hook never runs outside
  the probe. Examples: a research effect strength, a forced theft outcome.

## Decisions (what the chunks build)

### Words and names

| Thing | Name in code | Id / file |
|---|---|---|
| hut | `BuildingCaravanPost`, `block/BlockHutCaravanPost` | building `colonies_at_war:caravanpost`, block `colonies_at_war:blockhutcaravanpost`, schematic folder `caravanpost`, blueprints `caravanpost1..5` |
| job | `JobCarter`, `ai/EntityAIWorkCarter` | `colonies_at_war:carter`, model `ModModelTypes.COURIER_ID` |
| caravans and birds on the road | `campaign/Caravans` (SavedData), `Caravans.Trip` | `colonies_at_war_caravans` |
| trades, asks, builder help | `campaign/Market` (SavedData) | `colonies_at_war_market` |
| letters for offline owners | `colony/Letters` (SavedData) | `colonies_at_war_letters` |
| who may do what | `colony/Rights` | — |
| commands for players | `CaravanCommands` | `/caravan` (permission 0, rank checks) |
| packet | `network/CaravanActionMessage` | `record(BlockPos post, String verb, int colony, long ref, String text, int number)` |

### Alliances (C1)

- **Offering.** `Standing.mayAlly(mine, theirs)` is true when:
  - neither colony is at WAR with the other;
  - neither is the other's lord or vassal;
  - they are not already allied;
  - the betrayal memory is not against `mine` (see below);
  - no refusal cooldown is running for `mine`.

  WARM is no longer needed. Config `allianceNeedsWarm=false` brings the old rule back for servers
  that want it. A TRUCE does not block an alliance: they made peace.
- **The offer.** It uses the existing `Offer` slot (kind `alliance`) and lasts `allyOfferHours` (48)
  of server time. Accepting calls the existing `Standing.ally` (standing becomes at least
  `allyThreshold`, as today). Refusing starts a cooldown of `allyOfferCooldownHours` (12) before the
  same colony may offer again.
- **Clock unit: hours of server time.** 1 hour = 72,000 ticks of overworld game time.
  - It runs only while the server runs and is not paused, so downtime and a closed singleplayer game
    do not use it up.
  - On the owner's 24/7 server it reads as wall-clock hours.
  - A lagging server stretches it. Say so in the config comment.
  - Game days (20 minutes on a server) are too short for players who log in once a day. War Room
    peace offers keep `offerDays` (game days) as in 0.3.0.
- **Notice.** `giveNotice(mine, theirs)` sets `noticeUntil = now + allianceNoticeHours (24) × 72000`
  and `noticeBy = mine`. Either side may give notice. While notice runs:
  - the pair stays ALLIED for the betrayal rule (attacking during notice is still betrayal);
  - no new caravans, trades, asks or help pass between them. Trips already on the road finish. Open
    trades, asks and help between them are cancelled, with returns (C4);
  - the leaver may withdraw with `withdrawNotice` ("stay").

  When the notice ends, the pair goes to PEACE with standing 0. This is today's `breakAlliance`
  result; it moves into a private `endAlliance`. Notice 0 means the alliance ends at once.
- **Betrayal.**
  - **Trigger.** `Standing.offend(mine, theirs, amount, why)` with `amount > 0` on an ALLIED pair
    (notice or not) is a betrayal by `mine`. In `WarBridge.offend` and in Colonist Thieves, `mine` is
    always the actor; `theirs` is the wronged colony. Declaring war on an ally is also betrayal. It is
    allowed only with an explicit `betray` word: `/war declare <colony> <goal> betray`. The War Table
    keeps hiding declare for allies.
  - **Effect on the pair.** The alliance ends at once, with no notice. The pair goes to TENSE with
    standing = `warThreshold()` (-40), so the victim may declare. The victim remembers: `betrayer` =
    `mine`, `betrayedUntil = now + betrayalMemoryHours (168) × 72000`. Until then `mine` cannot offer
    the victim an alliance. The victim may still offer one: forgiving is allowed.
  - **Who sees it.** The witnesses are every third colony W (not the two) for which any of these
    holds:
    - W is allied with the victim;
    - W is allied with the betrayer;
    - W's centre is within `betrayalSightBlocks` (1500, flat distance, same dimension) of the victim's
      or the betrayer's centre. 0 means every colony in that dimension.
  - **Witness cost.** Each witness loses `betrayalWitnessCost` (15) standing toward the betrayer; the
    victim's allies lose twice that. This goes through a private `lower()` that never triggers another
    betrayal. A witness that is the betrayer's own ally keeps its alliance and only loses standing.
  - **Messages and records.**
    - Victim: an IMPORTANT message and a letter.
    - Witnesses: one letter each, plus a message if a manager is online.
    - Betrayer: a letter saying who saw it.
    - War log: one line.
- **Ranks (`Rights`).**
  - **Act** means offer, accept, refuse, leave, stay, load, send, trade, ask, help, accept an ask. It
    needs `colony.getPermissions().getRank(player).isColonyManager()` (owner or officer).
  - **View** means status, lists, letters, the post's windows. It needs `Action.ACCESS_HUTS`.
  - An op (permission 2) may act for the colony they stand in. This is logged
    `[caravan] op <name> acted for <colony>`.
  - Hostile ranks can do nothing.
  - "My colony" for `/caravan` is the colony at the player's position, if they are a manager there.
    Otherwise it is the only colony in this dimension where they are a manager. Otherwise the command
    fails with "Stand in your colony".
- **Offline owners (`Letters`).**
  - Every diplomatic or caravan event writes a letter to each colony it concerns: offers, accepts,
    refusals, notice, betrayal, arrivals, robberies, asks, help, trades.
  - MineColonies messages still go to online managers as today
    (`MessageUtils...sendTo(colony).forManagers()`).
  - On `PlayerLoggedInEvent`, a player gets the unread letters of every colony where they are a
    manager: at most 8, then "and N more - /caravan letters".
  - Letters are kept per colony, at most `lettersKept` (30), and dropped after 14 × 24 hours. Read
    marks are per player UUID.
  - `/caravan letters` lists and marks them read. The post's Allies tab (C4) shows the last 10.

### The Caravan Post, the Carter and the trip (C3; birds in C5)

- **What each level gives.** One `ItemStack` up to its max size counts as one stack.

  | post level | 1 | 2 | 3 | 4 | 5 |
  |---|---|---|---|---|---|
  | carters (hiring cap) | 1 | 1 | 2 | 2 | 3 |
  | caravan load, stacks (before research) | 4 | 6 | 9 | 12 | 16 |
  | max escort (`caravanEscortPerLevel` × level) | 2 | 4 | 6 | 8 | 10 |
  | pigeons in the loft | 1 | 1 | 2 | 2 | 3 |
  | eagles (level ≥ `eagleLevel` 4, or ≥ 2 with Falconry) | 0 | 1* | 1* | 1 | 2 |

  *only with the Falconry research.
- **Load.** `stacks = round(table[L] × caravanLoadPercent/100) + axles`, where axles is 0, 2 or 4 by
  research. The cap is per trip. Lines beyond it wait for the next trip.
- **Trip time, one way.** `d` = flat distance from the sender's post to the receiver's post, or to the
  receiver's colony centre if it has no post.

      base    = max(caravanMinimumMinutes, d / 200 × caravanMinutesPer200)      (defaults 2.0, 1.0)
      level   = 1 − caravanLevelSpeedup × (L − 1)                               (0.10 → 1.0 .. 0.6)
      roads   = 0, 0.10 (Roadcraft), 0.25 (Waystations)
      minutes = max(caravanMinimumMinutes, base × level × (1 − roads));  ticks = round(minutes × 1200)

  Examples:

  | trip | minutes |
  |---|---|
  | 800 blocks, level 3, no research | 3.2 |
  | 800 blocks, level 5 + Waystations | 1.8, raised to the 2.0 minimum |
  | 3000 blocks, level 3 + Roadcraft | 10.8 |

  The return leg takes the same time. Carter and escort are home at `departed + 2 × ticks`.
- **Birds.** `birdMinutes = max(birdMinimumMinutes 0.5, minutes × pigeonSpeed 0.35 | eagleSpeed 0.25)`,
  using the caravan formula above, so the post's level and roads research help birds too.
  - A pigeon carries one stack of at most `pigeonItems` (16) items.
  - An eagle carries `eagleStacks` (2) whole stacks.
  - No escort. A bird is back at the loft after 2 × its trip.
  - In the bridge, birds are listed only by the new `travellersNear`, never by `convoysNear`. So
    Thieves 0.2.1 cannot see them, and Thieves 0.3.0 rolls against `pigeonWatch`/`eagleWatch`.
- **Who may receive a caravan.**
  - Gifts: any colony in the same dimension that is not at WAR with the sender, is not itself, and is
    not in notice with it (`caravansToNonAllies=true`, owner question 4).
  - Trades, asks and help: allies only, not during notice.
  - No crossing dimensions, no kingdoms in 0.4.0.
- **How goods are gathered.** `CaravanBayModule` (copied from `ConvoyModule`) keeps manifest lines:
  `Line{int to, ItemStack kind, int count, String purpose (send|trade|ask|help), long ref}`.
  - Each colony tick it opens one MineColonies `Stack` request per short line. Couriers bring the goods
    from the warehouse into the post (hut inventory + the racks the blueprint places). It cancels the
    request when the line is full or removed.
  - `alterItemsToBeKept` keeps line goods from being taken away.
  - A player may also drop goods in by hand.
  - `loaded(line)` shares items of one kind between lines in order of creation.
- **Sending.**
  - **Gifts: by hand.** `send(to, guards)` goes when at least one line for `to` has something loaded
    and a carter is free. It takes what is loaded, up to the cap.
  - **Trade, ask and help lines: by themselves (C4).** They go when complete, so an ally who accepted
    and logged off still delivers.
  - **Escort.** Guards come from the War Room's fit guards (`Campaigns.fitGuards`, made package-
    visible through a public `Campaigns.escortFor(colony, wanted)`), up to the max for the post's
    level. If fewer are fit, the caravan goes with fewer and the letter says so.
- **Carter AI (`EntityAIWorkCarter`).**
  - IDLE → START_WORKING (walk to the post).
  - If a trip is handed to him: LOAD. He walks to a `loading` tag, swings his arm for 60 ticks, and
    his status reads "loading for Millbrook".
  - Then DEPART:
    - If `caravanBeast` is on, the pack llama spawns at the `stable` tag (or beside him), with a chest,
      invulnerable, leashed to him, named by `Component.empty().append(...)`, and tagged in persistent
      data `colonies_at_war:caravan=<trip id>`.
    - He walks to the `road` tag, then up to `caravanWalkOut` (48) blocks along the bearing to the
      destination.
    - Then the trip leaves: `Caravans.leave(trip)`. The carter goes out of the world through
      `ITravellingManager.startTravellingTo(carter, post, 2 × ticks + 2400)`, the Nether Worker
      pattern, and the llama is discarded.
  - **Timeouts.** If DEPART is not done in 3000 ticks (1200 at first; raised after the C5 rig runs,
    because the carter's own patience adds up to about 2,300 ticks), or the carter's entity is not loaded at all,
    the trip leaves "on paper" at once. The owner is offline, so this still works.
  - Otherwise he WANDERs near the post. Status lines: "greasing the axles", "on the road to
    Millbrook". If `Standing.onCampaign`/travelling, he stays IDLE, like the Explorer.
- **Trip phases.** `leaving` (≤ 1200 ticks) → `out` (listed by the bridge while `now < arrive`) →
  arrival → `back` (until `home`) → removed.
  - At `home`, `finishTravellingFor` brings carter and escort back at the post.
  - `Campaigns.sweep` must skip every citizen `Caravans.holds(colony, citizen)`. Otherwise escort
    guards come back visible too early.
- **Where goods arrive.**
  - Gifts, asks and trade halves go into the receiver's warehouse (as `Plunder.deliver`). If that is
    full or not loaded, they go into the receiver's post. Failing both, they go on the receiver's
    **porch**: `Caravans.porch[colony]` in SavedData.
  - Every 600 ticks the clock drains each porch into a warehouse or post that is loaded.
  - Goods are never dropped on the ground.
  - Help goes to the builder (see C4).
- **Standing.** Each arrival mends receiver → sender by `caravanStanding` (2), at most once per pair
  per 24 hours (`standingAt["from->to"]`).
- **Robbery.** `Caravans.rob(level, id, maxStacks)` follows `Campaigns.rob`'s rule: at most half of
  `setOutWith` (items) over all robberies of the trip. The receiver gets the rest, and the letters and
  war log say it was robbed.

### Bridge (`WarBridge`, ids)

- **Ids.** Caravan and bird ids start at `Caravans.FIRST_ID = 1L << 40`. War Room convoy ids come from
  `Campaigns.next`, start at 1 and never get near it. Each existing convoy method dispatches on
  `id >= FIRST_ID`.
- **`convoysNear(level, at, range)`** keeps its 8-field row `{id, from, to, escort, stacks, x, y, z}`.
  It now lists War Room convoys **and caravans** on the road out. Never birds. So Thieves 0.2.1 sees
  caravans, by intent.
  - `x, y, z` is the straight-line position post → destination at `(now − departed)/(arrive − departed)`.
- **`convoyCargo`, `convoyEscort`, `robConvoy`** work for any id. For birds: escort 0, rob ≤ half.
- **New in C1:** `public static boolean allied(IColony mine, int theirs)`. True while ALLIED,
  including notice.
- **New in C3:** `public static List<long[]> travellersNear(ServerLevel level, BlockPos at, int range)`.
  It returns 9 fields, `{id, from, to, escort, stacks, x, y, z, kind}`, where kind is 0 for a War Room
  convoy, 1 a caravan, 2 a pigeon, 3 an eagle. It lists convoys, caravans and (from C5) birds.
- **New in C3:** `public static String travellerKind(ServerLevel level, long id)`. It returns
  `"convoy" | "caravan" | "pigeon" | "eagle"`, or `""` for an unknown id or a trip no longer on the
  road.
- The class Javadoc gets a 0.4.0 paragraph. `offend`'s Javadoc gains the betrayal rule.

### War Room convoys and caravans

War Room convoys stay exactly as in 0.3.0. This is owner question 8, and keeping them is the
recommended default.
- `/war convoy`, the convoy tab and the allied ×3 load are unchanged.
- They stay the only way to send to a Waking World kingdom.
- Their save is untouched, so convoys already on the road finish.

The convoy window gets one hint line: "Between colonies, a Caravan Post carries more and gets there
faster as it grows." The two never share a manifest.

### Kingdoms and clans later (design room only)

- **Kingdoms.** `Trip` carries `toKingdom` (a string, always "" in 0.4.0, saved) so that a Waking World
  kingdom destination later is a value, not a format change. `Standing`'s `"k<x>,<z>"` convoy keys
  show the pattern.
- **Clans.** Letters and alliances are keyed by colony id only. A clan later is a set of colonies plus
  players above `Standing.alliesOf`; nothing is reserved for it now.
- Nothing about battlefields is built.

### Spam limits

| What | Limit |
|---|---|
| Alliance offers | one per pair at a time (the `Offer` slot); refusal cooldown 12 h |
| Trades | at most `tradesPerPair` (3) open per pair |
| Asks + help posts | at most `asksOpen` (5) open per asking colony; a help post can be taken by one ally only (first accept wins) |
| Messages | the same lang key for the same pair is not repeated to managers within 1200 ticks (letters are still written) |
| Packets | `CaravanActionMessage` accepts at most 20 actions per player per 200 ticks; the rest are dropped with a debug log |
| Caravans | one per carter at a time |
| Birds | one trip per bird in the loft |
| Lists sent to a window | the 64 nearest colonies at most |

### Config keys (SERVER, `WarConfig`; each with an accessor that falls back to the default)

| Section | Key | Default | Range | Chunk |
|---|---|---|---|---|
| alliances | `allianceNeedsWarm` | false | bool | C1 |
| alliances | `allyOfferHours` | 48 | 1..336 | C1 |
| alliances | `allyOfferCooldownHours` | 12 | 0..168 | C1 |
| alliances | `allianceNoticeHours` | 24 | 0..336 | C1 |
| alliances | `betrayalWitnessCost` | 15 | 0..100 | C1 |
| alliances | `betrayalSightBlocks` | 1500 | 0..30000 (0 = whole dimension) | C1 |
| alliances | `betrayalMemoryHours` | 168 | 0..1440 | C1 |
| alliances | `lettersKept` | 30 | 5..100 | C1 |
| caravans | `caravans` | true | bool | C3 |
| caravans | `caravanMinutesPer200` | 1.0 | 0.1..10.0 | C3 |
| caravans | `caravanMinimumMinutes` | 2.0 | 0.5..30.0 | C3 |
| caravans | `caravanLevelSpeedup` | 0.10 | 0.0..0.18 | C3 |
| caravans | `caravanLoadPercent` | 100 | 25..400 | C3 |
| caravans | `caravanEscortPerLevel` | 2 | 0..8 | C3 |
| caravans | `caravanWalkOut` | 48 | 0..128 | C3 |
| caravans | `caravanBeast` | true | bool | C3 |
| caravans | `caravanStanding` | 2 | 0..10 | C3 |
| caravans | `caravansToNonAllies` | true | bool | C3 |
| caravans | `tradeHours` | 48 | 1..336 | C4 |
| caravans | `askHours` | 48 | 1..336 | C4 |
| caravans | `tradesPerPair` | 3 | 1..10 | C4 |
| caravans | `asksOpen` | 5 | 1..20 | C4 |
| caravans | `helpByBird` | true | bool | C5 |
| birds | `birds` | true | bool | C5 |
| birds | `pigeonItems` | 16 | 1..64 | C5 |
| birds | `eagleStacks` | 2 | 1..9 | C5 |
| birds | `pigeonSpeed` | 0.35 | 0.05..1.0 | C5 |
| birds | `eagleSpeed` | 0.25 | 0.05..1.0 | C5 |
| birds | `birdMinimumMinutes` | 0.5 | 0.1..10.0 | C5 |
| birds | `eagleLevel` | 4 | 1..5 | C5 |

### Research (C3 writes all four files; Falconry is used from C5)

Every research is in branch `minecolonies:technology`.

| File `data/colonies_at_war/researches/technology/` | parent | researchLevel | requires | costs | effects |
|---|---|---|---|---|---|
| `roadcraft.json` | — | 1 | single-building `colonies_at_war:caravanpost` level 1 | 32 cobblestone, 16 gravel | `colonies_at_war:effects/roads` level 1 |
| `axles.json` | `colonies_at_war:technology/roadcraft` | 2 | caravanpost level 2 | 16 iron ingot, 8 oak log | `effects/axles` level 1 |
| `falconry.json` | `.../roadcraft` | 2 | caravanpost level 2 | 16 feather, 8 leather | `effects/falconry` level 1 |
| `waystations.json` | `.../axles` | 3 | caravanpost level 4 | 16 lantern, 32 cobblestone slab | `effects/roads` level 2, `effects/axles` level 2 |

Effect files in `researches/effects/`:
- `roads.json`: `[0.10, 0.25]`
- `axles.json`: `[2.0, 4.0]`
- `falconry.json`: `[1.0]`

There is **no** `effects/blockhutcaravanpost.json`. The post is unlocked from the start, because it
replaces mail on the server.

Lang keys follow the existing pattern:
- `com.colonies_at_war.research.technology.<name>.name` and `.subtitle`;
- `com.colonies_at_war.research.effects.<effect>.description`.

`WarResearch` gets the `ROADS`, `AXLES` and `FALCONRY` ids.

### Commands (`/caravan`, permission 0; colony = numeric colony id)

| Command | GUI twin (verb) | Chunk |
|---|---|---|
| `/caravan ally offer\|accept\|refuse\|leave\|stay <colony>` | War Table `ALLY`/`ACCEPT`/`REFUSE`/`LEAVE`/`STAY`; post `ALLY_*` | C1 (post tab C4) |
| `/caravan ally list` | Allies tab | C1 |
| `/caravan letters` | Allies tab `LETTERS_READ` | C1 |
| `/caravan status` | Bay tab | C3 |
| `/caravan load\|unload <colony> <item> <count>` | `LOAD` / `UNLOAD` | C3 |
| `/caravan clear <colony>` | `CLEAR` | C3 |
| `/caravan send <colony> [guards] [caravan\|bird]` | `SEND` (text = caravan\|bird) | C3 (bird C5) |
| `/caravan trips` | Bay tab list | C3 |
| `/caravan trade offer <colony> <give item> <count> <want item> <count>` | `TRADE_OFFER` | C4 |
| `/caravan trade accept\|cancel <id>` | `TRADE_ACCEPT` / `TRADE_CANCEL` | C4 |
| `/caravan ask <colony> <item> <count>` | `ASK` | C4 |
| `/caravan asks` / `asks accept\|cancel <id>` | Market tab, `ASK_ACCEPT` / `ASK_CANCEL` | C4 |
| `/caravan help list` / `help post <n>` / `help accept\|cancel <id>` | `HELP_POST` / `HELP_ACCEPT` / `HELP_CANCEL` | C4 |
| `/caravan loft` | Loft tab | C5 |

Notes:
- `<item>` is `ItemArgument.item(event.getBuildContext())`.
- `/war ally|accept|break` stay as op aliases of the same `Terms` calls. `/war break` now gives notice.
- `/war declare <colony> <goal> betray` is the only way to declare on an ally.
- C1 adds `tools/check_twins.py` + `tools/twins.json`. The JSON maps every verb constant in
  `network/*Message.java` to its command path. The check fails when a verb has no row, or a row's
  literal path is not registered in `WarCommands.java`/`CaravanCommands.java`. Each later chunk adds
  its rows.

### Owner answers (10 Dec 2026, ~16:00)

The owner approved the plan with every recommended answer: 2 (a) 24 hours of server time, 3 (a), 4 (a),
5 (a) War Room guards only, 6 (a), 7 (a), 8 (a) keep both. Question 1 (the look): after the design round he picked **B, the trading post, with copper caps on the
two bird towers** (10 Dec ~18:20), from side-by-side textured renders of A, B and C. The panel's
verdict is in `tools/CARAVANPOST-DESIGN.md` (C2 copies it there). He approved the finished
look on 10 Dec ~21:00 (docs/renders/caravanpost-*.png, after the wagon fix 096860e): the single wide
gatehouse passage and the nose-to-nose wagons stay as built.

**Change to C2's process (approved with the plan):** the design panel runs *before* C2, outside the
chunk script, so the owner can pick from real pictures:
1. Three Sonnet designers, each in its own detached worktree (`D:/Claude/caw-040/design-a|b|c`), build
   candidate A (coaching inn), B (trading post with market stalls) or C (fortified waystation) as a
   `tools/caravanpost.py` with all five levels (L1 and L5 finished, L2-L4 at least blocked out), and
   render L1, L5 and an L5 cutaway with real block textures:
   `bash D:/Claude/caw-040/render/render_post.sh <worktree>/tools <level> <name> [angle] [pitch] [cut_y]`
   (Blender, the Voyager `mcrender.py`; about a minute a picture).
2. An Opus judge scores the three against the brief and picks one, with fix notes.
3. The owner sees the pictures and picks.
4. **C2 then builds the picked design**: builder Sonnet, rigor normal (the panel already ran), weight
   heavy; it starts from the chosen worktree's `tools/caravanpost.py`, finishes L2-L4, applies the
   judge's and owner's notes, and renders levels 1-5 + two cutaways (textured, and the flat
   `isorender.py` set for `docs/renders`).

### Owner questions

At most 8. Each is built with the recommended answer first; the others are a config change or a
small follow-up.

1. **The look of the Caravan Post.** C2 makes three candidates and a judge picks one; the renders go
   to the owner.
   - (a) the judge's pick (default);
   - (b) or (c), the other candidates.

   C2 merges only after his answer. Nothing else waits on it.
2. **Notice to leave an alliance.**
   - (a) 24 hours of server time (default);
   - (b) 3 game days (= 1 hour on a server);
   - (c) 7 game days (= 2 h 20 min).
3. **Who sees a betrayal.**
   - (a) both sides' allies and every colony within 1500 blocks (default);
   - (b) every colony on the server;
   - (c) only the victim's allies.
4. **Who may receive a caravan.**
   - (a) any colony not at war with you; trades, asks and help need an alliance (default);
   - (b) allies only.
5. **The escort.**
   - (a) War Room guards only (default). This keeps "tower guards defend, War Room guards campaign".
   - (b) also guards from guard towers and the Barracks. This is a follow-up of about 0.5 points.
6. **Eagles.**
   - (a) post level 4, or level 2 with the Falconry research (default);
   - (b) research only;
   - (c) level 5 only.
7. **Thieves and an ally's caravan.**
   - (a) the Hideout offers it, marked "your ally", and a theft that is seen is betrayal (default:
     `offerAlliesCaravans=true`);
   - (b) never offered.
8. **War Room convoys.**
   - (a) keep both in 0.4.0 (default);
   - (b) War Room convoys to kingdoms only;
   - (c) remove the convoy tab.

## C1 — alliances: offer and accept, notice, betrayal, letters, ranks

**Intent.**
- An alliance becomes something players do to each other on a server: offer, accept, leave with
  notice.
- Betrayal is detected wherever an ally is wronged, and the colonies that see it remember.
- Offline owners find out on login.
- Players act through `/caravan` with MineColonies ranks, not op powers.

- **id:** `c1-alliances`
- **Files:**
  - `src/me/lovkar/war/colony/Standing.java`:
    - Relation fields `noticeUntil`, `noticeBy`, `betrayer`, `betrayedUntil`, `refusedBy`,
      `refusedUntil`;
    - `mayAlly`, `giveNotice`, `withdrawNotice`, `inNotice`, `noticeUntil`, `alliesOf`, `untrusted`;
    - betrayal in `offend` and `declare`; private `lower` and `endAlliance`;
    - the clock check that ends notices; `read`/`save`.
  - `src/me/lovkar/war/campaign/Terms.java`: `cannotOfferAlliance` reasons without WARM;
    `breakAlliance` → notice; `stay`; `betrayed` messages; letters.
  - `src/me/lovkar/war/colony/Letters.java` (new SavedData) and `src/me/lovkar/war/colony/Rights.java`
    (new).
  - `src/me/lovkar/war/CaravanCommands.java` (new; `ally ...`, `letters`).
  - `src/me/lovkar/war/WarCommands.java`: `break` → notice; `declare ... betray`.
  - `src/me/lovkar/war/api/WarBridge.java`: `allied`, plus Javadoc.
  - `src/me/lovkar/war/WarConfig.java`: the `alliances` section.
  - `src/me/lovkar/war/Warfare.java`: command registration; `PlayerLoggedInEvent` → letters.
  - `src/me/lovkar/war/network/WarTableMessage.java`: verbs `LEAVE`, `STAY`; the server re-checks with
    `Rights.canAct`.
  - `src/me/lovkar/war/client/WarTableWindow.java`: the ally button shows when `mayAlly`; "Leave
    alliance" / "Stay" buttons; the notice line.
  - `resources/assets/colonies_at_war/lang/en_us.json`.
  - `resources/META-INF/neoforge.mods.toml`: version `0.4.0`.
  - `tools/check_twins.py`, `tools/twins.json` (new).
  - `docs/CHANGELOG-0.4.0.md` (new); `docs/CAMPAIGNS.md` "Terms".
  - `tools/allygate/` (probe).
- **Behaviour:** as in Decisions → Alliances.
  - **Save format.** New per-pair keys `noticeUntil` (long), `noticeBy` (int), `betrayer` (int),
    `betrayedUntil` (long), `refusedBy` (int), `refusedUntil` (long). All are absent in 0.3.0 and
    read as 0.
  - **Notice clock.** Ending notices is checked lazily in `state()` (it already "reads the clocks")
    and on a 600-tick server clock, so an alliance ends even if nobody looks.
  - **Letters NBT.** `boxes: {<colonyId>: {letters: [{t: long, from: int, key: string, args: [string],
    important: byte}], read: {<uuid>: long}}}`.
- **Rig probe `tools/allygate`.** Colonies:
  - Oakford and Millbrook, 300 apart;
  - Ashgrove, 900 from Millbrook and allied to it;
  - Farrow, 5000 away and tied to nobody.

  Fake players: `oakford_owner`; `oakford_officer` (rank officer); `oakford_friend` (rank friend).
  Checks:
  1. A 0.3.0-shaped tag (one ALLIED pair, one offer, a `convoys` entry, no new keys) read through
     `Standing.FACTORY.deserializer()` gives ALLIED, no notice, and the same offer and convoy days.
  2. Oakford offers Millbrook at standing 0 (PEACE): accepted, ALLIED, standing ≥ 40. A pair at WAR
     is refused with a reason. With `allianceNeedsWarm` forced on, PEACE at 0 is refused.
  3. `Rights.canAct`: owner yes, officer yes, friend no. An op `FakePlayer` standing in the colony
     yes. The friend's `/caravan ally offer` through `server.getCommands()` is refused and nothing
     changes.
  4. Leave: notice is set and the pair is still ALLIED. `stay` clears it. Leave again and move the
     clock past `noticeUntil` with the `nowForTests` hook: PEACE, standing 0, letters for both.
  5. Betrayal via `WarBridge.offend(Oakford, Millbrook, 10, "rob")` while allied:
     - no longer allied;
     - Millbrook's standing to Oakford is -40 and the state TENSE;
     - Ashgrove (Millbrook's ally, 900 away) is down 30 toward Oakford;
     - Farrow is unchanged;
     - a fresh Oakford → Millbrook offer is refused (`untrusted`);
     - a Millbrook → Oakford offer is allowed.
  6. `/war declare <Millbrook> conquest` on an ally is refused. With `betray`, the betrayal is applied
     and the state is WAR.
  7. Letters: written to each party; at most `lettersKept`; `Letters.unread(player)` empties after
     `/caravan letters`; the login handler delivers at most 8 lines.
  8. Save → read back through the factory with notice, betrayer and refusal set: same values.
  9. Refusal cooldown: refused, then the same offer again inside 12 hours is refused.
- **`tools/check_*.py`.** New `check_twins.py` (War Table verbs plus `/caravan ally ...`). The
  existing `check_lang`, `check_packets` and `check_views` stay green.
- **Done when:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" -Probe allygate`
    builds;
  - `bash D:/Claude/caw-040/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name allygate -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/allygate.jar" -ErrorMatch "(?i)colonies_at_war|me\.lovkar|allygate"`
    exits 0;
  - `roadgate` still passes on the new jar (regression).
- **Out of scope:**
  - the caravan post, trades, asks, help, birds;
  - the post's Allies tab (C4);
  - alliances with kingdoms;
  - clans;
  - any change to war, siege or vassal rules beyond declaring on an ally.
- **Builder:** Opus. Reason: security (multiplayer permissions on every action) and data formats
  (the `Standing` save every world has).
- **Rigor:** normal. **Weight:** normal. Reason: one existing SavedData extended, one small new one,
  commands on known patterns.
- **dependsOn:** none.

## C2 — the Caravan Post's look (blueprints, design panel)

**Intent.** The owner's words: the building must be "really cool and beautiful". Five levels that
upgrade in place.
- Style: the War Room and the Wall Tower's family, but a step above them.
- It must read at a glance as the place where caravans leave and birds fly from.
- The owner decides the look from renders.

- **id:** `c2-post-blueprints`
- **Files:**
  - `tools/caravanpost.py` (new: `build(level)`, `BOX`, `HUT`, `CARTERS`, `PIGEONS`, `EAGLES`,
    `RACKS`, `__main__` printing size, blocks, tags and anchor per level);
  - `tools/buildings.py` (`SPEC["caravanpost"]`: building `colonies_at_war:caravanpost`, hut
    `colonies_at_war:blockhutcaravanpost`, `be_type=BE_TYPE`, `crew=NO_CREW` because carters sleep at
    home, `beds_required=False`);
  - `tools/check_post.py` (new);
  - `tools/walkcheck.py`: also walks from the hut block to every `loading`, `road` and `stable` tag.
    The file is in the line-ending list, so keep its endings;
  - `resources/blueprints/colonies_at_war/colonies_at_war/caravanpost/caravanpost1..5.blueprint`
    (written by `python tools/build_war.py`);
  - `resources/assets/colonies_at_war/blockstates/blockhutcaravanpost.json` (same facing variants as
    `blockhutwarroom.json`);
  - `models/block/blockhutcaravanpost.json` (a small cube-element model: a crate with a wagon wheel
    and a signpost, vanilla textures);
  - `models/item/blockhutcaravanpost.json`;
  - `docs/renders/caravanpost-level1..5.png`, `caravanpost-level3-cut.png`, `caravanpost-level5-cut.png`,
    and the candidates `caravanpost-candidate-a|b|c-level1|level5.png`;
  - `tools/CARAVANPOST-DESIGN.md`: the brief, the panel's three notes, the judge's verdict, the
    owner's pick.

  C2 does **not** touch `en_us.json`, Java or the changelog, because C1 runs beside it. The final
  docs pass moves one paragraph from the design note into the changelog.
- **Brief for the panel:**
  - **Footprint.** At most 25×25 at level 5, the same box and anchor at every level, at most 24 tall.
    The hut block faces the yard.
  - **Level 1.** A small roadside waystation:
    - a timber-framed stone ground floor;
    - a covered wagon bay with a parked covered wagon (wool canopy, wheels and shafts from vanilla
      blocks);
    - a hitching post and a signpost with lanterns;
    - **a small dovecote loft with one perch** (pigeons from level 1).
  - **Growing.** More bays, a second wagon, a tack room and stable stalls. The loft grows into a
    dovecote tower with nest holes. **At level 4-5 there is an eagle mews**: a taller tower with a
    falconer's platform. At level 5 there is a gatehouse arch over the road out.
  - **Racks.** `minecolonies:blockminecoloniesrack` per level: 2, 3, 4, 6, 8, where couriers can reach
    them.
  - **Tags** (`s.tag()`, read in Java with `IBuilding.getLocationsFromTag`):
    - `loading`: 1, 1, 2, 2, 3 standable cells by the wagons;
    - `stable`: one cell with 2 free blocks of headroom;
    - `road`: exactly one standable cell on the box edge, open to the outside: the way out;
    - `perch`: at least pigeons + eagles of that level, as air cells above a solid block in the loft;
    - `name=Caravan Post` at the anchor.
  - **Blocks.** Vanilla, MineColonies, Structurize and Domum Ornamentum ids only (`check_war`'s set).
    No floating blocks. Nothing a citizen cannot walk through on the way from the hut block to every
    tag.
  - **Look.** Warm and lived-in, not a box. Match `warroom.py` and `walltower.py` for palette and roof
    language. Avoid flat walls longer than 5 blocks without depth.
- **Process (rigor high, design panel):**
  1. Three designer agents each make a candidate L1 + L5 with renders (`isorender.py`) and a short
     note:
     - A, the coaching inn;
     - B, the trading post with market stalls;
     - C, the fortified waystation.
  2. A judge scores against the brief and picks one, with fix notes. The scores cover beauty,
     reading as a caravan post at a glance, family style, buildability and the upgrade story.
  3. The orchestrator shows the owner the six candidate renders and the judge's pick (owner
     question 1).
  4. The builder finishes L2-L4 for the chosen design, applies the judge's and owner's notes, and
     renders level 1-5 plus two cutaways into `docs/renders`.
  5. Reviewer and auditors:
     - a style auditor compares with the War Room and Wall Tower renders;
     - a buildability auditor checks with the static tools.
- **Rig probe `tools/postprintgate`.** It reads each of the five blueprints out of the mod jar
  (`/blueprints/colonies_at_war/colonies_at_war/caravanpost/caravanpost<N>.blueprint`) with
  `NbtIo.readCompressed` + Structurize `BlueprintUtil.readBlueprintFromNBT`. Checks:
  1. All five parse.
  2. The sizes are equal and ≤ 25×24×25.
  3. Every palette entry resolves to a registered block, except `colonies_at_war:blockhutcaravanpost`
     (tolerated until C3 registers it; the probe logs whether it resolved).
  4. Exactly one hut block per level, at the same offset.
  5. The rack count per level matches `RACKS`.
- **`tools/check_*.py`.** New `check_post.py`:
  - required tags and counts per level;
  - the loft exists at L1;
  - perches ≥ birds(level);
  - the `road` tag is on the box edge with air outward;
  - the same box and anchor;
  - racks per level.

  Also `check_war.py` (ids, float, box/anchor, standable cell by the hut), `floatcheck.py caravanpost
  1 2 3 4 5` and `walkcheck.py caravanpost`.
- **Done when:**
  - `python tools/build_war.py` prints ALL OK;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" -Probe postprintgate`
    builds;
  - `bash D:/Claude/caw-040/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name postprintgate -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/postprintgate.jar" -ErrorMatch "(?i)colonies_at_war|me\.lovkar|postprintgate"`
    exits 0;
  - the owner has picked a look.
- **Out of scope:**
  - Java: the hut registration, the building class, recipe, lang (C3);
  - bird models (C5);
  - other buildings;
  - new block types.
- **Builder:** Sonnet. The work is Python voxel building on a known pipeline; no Opus reason.
  Designers are Sonnet; the judge is Opus (`judgeModel: "opus"`).
- **Rigor:** high (the owner's headline item; one of the two rigor-high chunks). **Weight:** heavy
  (three candidates, then five levels).
- **dependsOn:** none. It runs beside C1. C1 bumps the version, so the C2 build makes
  `colonies_at_war-0.4.0.jar` once C1 is merged. Before that it makes 0.3.0: use whichever jar the
  build printed.

## C3 — the Caravan Post, the Carter, and caravans on the road

**Intent.**
- The hut, its worker and the trip clock: goods gathered by couriers, loaded by the carter, walked
  out with a pack llama and an escort, carried by the clock, and delivered (or left on the porch).
- The carter and escort come home.
- Thieves can see caravans through the same bridge.

- **id:** `c3-post-and-caravans`
- **Files:**
  - `src/me/lovkar/war/Warfare.java`:
    - `CARAVAN_POST_HUT = "blockhutcaravanpost"`, `BLOCK_HUT_CARAVAN_POST`, its `ItemBlockHut`;
    - the hut **added to `BUILDING_BE`**;
    - `CARAVAN_POST` `BuildingEntry` with modules CARTERS and BAY plus MineColonies
      `BuildingModules.STATS_MODULE`;
    - `CARTER_JOB_ID`/`CARTER_JOB`;
    - **`lendVoiceLines` lends to `carter` too**;
    - the `CaravanActionMessage` payload;
    - the creative tab;
    - the Caravans clock listener.
  - `src/me/lovkar/war/block/BlockHutCaravanPost.java`.
  - `src/me/lovkar/war/colony/BuildingCaravanPost.java`:
    - `extends AbstractBuilding`, `HUT_NAME="caravanpost"`, `MAX_LEVEL=5`;
    - static `carters`, `stacks`, `escortMax`, `pigeons`, `eagles` (the bird ones return the table now,
      used in C5);
    - tag lookups with fallbacks to the hut position;
    - `View extends AbstractBuildingView`.
  - `src/me/lovkar/war/colony/JobCarter.java`, `src/me/lovkar/war/ai/EntityAIWorkCarter.java`.
  - `src/me/lovkar/war/colony/CaravanModules.java`: `CARTERS = WorkerBuildingModule(CARTER_JOB,
    Skill.Strength, Skill.Agility, false, BuildingCaravanPost::carters)` key `caravanpost_carters`;
    `BAY` key `caravanpost_bay`.
  - `src/me/lovkar/war/colony/CaravanBayModule.java` + `CaravanBayModuleView.java` (pair names as
    `check_packets` expects).
  - `src/me/lovkar/war/client/CaravanBayWindow.java` + `resources/assets/colonies_at_war/gui/caravanbay.xml`:
    destinations, manifest shelf with search (reuse `ConvoyWindow`'s rows), escort count, Send button,
    trips with ETA and "robbed", porch notice.
  - `src/me/lovkar/war/campaign/Caravans.java` (new SavedData) and `campaign/CaravanBeast.java`.
  - `src/me/lovkar/war/network/CaravanActionMessage.java`: verbs `LOAD`, `UNLOAD`, `CLEAR`, `SEND`;
    `Rights` check; rate limit; the post must be a `BuildingCaravanPost` of the player's colony.
  - `src/me/lovkar/war/CaravanCommands.java`: `status`, `load`, `unload`, `clear`, `send`, `trips`.
  - `src/me/lovkar/war/campaign/Campaigns.java`: `sweep` skips `Caravans.holds`; public
    `escortFor(colony, wanted)` over `fitGuards`. Nothing else.
  - `src/me/lovkar/war/client/ConvoyWindow.java` + `gui/convoy.xml`: the one hint line about the
    Caravan Post (lang key), nothing else.
  - `src/me/lovkar/war/api/WarBridge.java`: id dispatch in the four convoy methods; `travellersNear`;
    `travellerKind`.
  - `src/me/lovkar/war/colony/WarResearch.java`; `src/me/lovkar/war/WarConfig.java` (the `caravans`
    keys of C3).
  - Resources:
    - `resources/data/colonies_at_war/researches/technology/{roadcraft,axles,falconry,waystations}.json`;
    - `researches/effects/{roads,axles,falconry}.json`;
    - `recipe/blockhutcaravanpost.json` (shaped `XTX`/`XCX`/`XXX`: X `#minecraft:planks`, T
      `structurize:sceptergold`, C `minecraft:chest`);
    - `loot_table/blocks/blockhutcaravanpost.json`;
    - lang: block name, `com.colonies_at_war.building.caravanpost`,
      `com.minecolonies.building.caravanpost`, `.desc`, info pages `...building.caravanpost.0..5`,
      `com.colonies_at_war.job.carter`, `colonies_at_war:carter.job.desc`, the research keys, every
      message and letter key.
  - `tools/twins.json` rows; `docs/CHANGELOG-0.4.0.md`; `docs/CAMPAIGNS.md` (new "Caravans" section);
    `tools/postgate/` (probe).
- **Behaviour:** as in Decisions → the post, the carter and the trip; Bridge.
  - **Caravans NBT:**

        next: long (first 1099511627776)
        trips: [{id, kind:"caravan", from, to, toKingdom:"", dim, post:long, dest:long, carter:int,
                 guards:int[], goods:[ItemStack], setOutWith:int, robbed:int, purpose, ref:long,
                 departed, arrive, home, phase}]
        porch: {<colonyId>: [ItemStack]}
        standingAt: {"<from>-><to>": long}

    An unknown `phase` reads as `out`, with times kept.
  - **The clock.** It runs every 20 ticks on the server tick, like `Campaigns`. It handles leaving
    timeouts, arrivals, returns and porch drains.
  - **Cosmetic llama orphans.** On every 600-tick pass, a loaded llama tagged
    `colonies_at_war:caravan` whose trip is not `leaving` is discarded. So is one found on chunk load
    (`EntityJoinLevelEvent`).
  - **Shared caps.** `escortMax` and `stacks` are shared static functions, so the window, the command
    and the probe agree.
- **Rig probe `tools/postgate`.** Colonies: Oakford, with a post level 3, a War Room level 1 with 2
  knights and a warehouse; Millbrook, 800 blocks east, with a warehouse and no post. They are allied
  through the C1 API. Checks:
  1. The post registers as `BuildingCaravanPost` level 3. The hut block's entity is our
     `colonybuilding` type (in `BUILDING_BE`).
  2. Two carters hire (cap 2 at L3) with `JobCarter`. `ModSoundEvents.CITIZEN_SOUND_EVENTS` has
     `carter`.
  3. Lines are 128 iron + 32 bread for Millbrook, with the goods put into the post. `loaded` counts
     them. A line pushing past 9 stacks is refused with the cap in the reason.
  4. `Caravans.tripTicks`:
     - 800 blocks, L3, no research = 3840 ticks;
     - L5 + roads 0.25 → 2400 (the minimum);
     - 3000 blocks, L3, roads 0.10 → 12960.

     It uses the `roadsForTests` hook.
  5. Send with 2 guards:
     - the trip is `out` with id ≥ 1<<40;
     - the carter and both guards are travelling, their entities gone;
     - the goods have left the post;
     - `Campaigns.sweep(level)` leaves the guards travelling.
  6. Bridge:
     - at a quarter of the trip, `convoysNear` finds the caravan with the 8-field row (escort 2);
     - `travellersNear` finds it with kind 1, and `travellerKind` = "caravan";
     - a War Room convoy sent at the same time (roadgate way) has id < 1<<40, kind 0, "convoy";
     - `convoyCargo` returns copies;
     - `robConvoy(id, 5)` takes ≤ half, and a second call stops at the half.
  7. Save → read back mid-road through the factory: same trip, same goods, same phase.
  8. Arrival with Millbrook loaded:
     - the goods (minus the robbed part) are in Millbrook's warehouse;
     - standing +2 once;
     - a second caravan the same hour adds no standing.
  9. Arrival with Millbrook's chunks unforced: the goods are on the porch. Re-force: drained into the
     warehouse on the next pass.
  10. At `home`: the carter and guards are not travelling. `phase` is gone from the list.
  11. Departure with Oakford's chunks unforced (carter not loaded): the trip leaves on paper and the
      carter is marked travelling.
  12. Refusals, each with a reason: to a colony at WAR, to self, to another dimension (a colony made
      in the nether if the rig allows, else skip with a logged note), and in notice.
  13. The llama: spawned on a loaded departure, gone after leave. A hand-placed tagged llama with no
      trip is removed by the sweep.
  14. `CaravanActionMessage.allowed(...)`: a friend-rank fake player's `SEND` is refused; the owner's
      passes. The 21st action inside 200 ticks is dropped.
  15. Research JSON loaded: `IGlobalResearchTree.getInstance().hasResearch(...)` for all four.
- **`tools/check_*.py`.**
  - `check_packets`: `CaravanBayModule`/`View`.
  - `check_views`: `BuildingCaravanPost`/`View`.
  - `check_lang`: new keys.
  - `check_twins`: `LOAD`/`UNLOAD`/`CLEAR`/`SEND`.
  - `check_war`: the hut id is now registered.
  - `check_post` still passes.
- **Done when:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" -Probe postgate`
    builds;
  - `bash D:/Claude/caw-040/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name postgate -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/postgate.jar" -ErrorMatch "(?i)colonies_at_war|me\.lovkar|postgate"`
    exits 0;
  - `roadgate` and `allygate` still pass.
- **Out of scope:**
  - trades, asks, help, the Allies and Market tabs (C4);
  - birds and the loft (C5);
  - kingdoms;
  - drawing the caravan between the colonies (the road is a number, by design);
  - escort from towers (owner question 5).
- **Builder:** Opus. Reasons:
  - core model and data format: a new SavedData whose id range the bridge contract depends on;
  - concurrency-like lifecycle: citizens out of the world through MineColonies' travelling manager,
    with loaded and unloaded ends.
- **Rigor:** high (the second and last rigor-high chunk). **Weight:** heavy (a hut, a job, an AI, a
  module, a window, a SavedData, a clock, bridge methods).
- **dependsOn:** `c1-alliances` (Rights, Letters, `allied`, notice, the version, `CaravanCommands`).
  It does not depend on C2: tag lookups fall back to the hut position.

## C4 — Allies tab, trade, asks and builder help

**Intent.** The things allies do for each other:
- a two-sided trade that cannot be cheated (escrow);
- asking for goods;
- a waiting MineColonies builder request passed to allies in one click and answered by caravan;
- the post's Allies tab, where players run their alliances.

- **id:** `c4-market`
- **Files:**
  - `src/me/lovkar/war/campaign/Market.java` (new SavedData);
  - `src/me/lovkar/war/colony/BuilderRequests.java` (new);
  - `src/me/lovkar/war/colony/AlliesModule.java` + `AlliesModuleView.java` + `client/AlliesWindow.java`
    + `gui/allies.xml`;
  - `src/me/lovkar/war/colony/MarketModule.java` + `MarketModuleView.java` + `client/MarketWindow.java`
    + `gui/market.xml`;
  - `colony/CaravanModules.java` (ALLIES `caravanpost_allies`, MARKET `caravanpost_market`);
  - `Warfare.java` (modules on the building entry);
  - `colony/CaravanBayModule.java` (purpose and ref lines, auto-send when complete);
  - `campaign/Caravans.java` (help arrival routing; cancellation hooks);
  - `network/CaravanActionMessage.java` (verbs `ALLY_OFFER`, `ALLY_ACCEPT`, `ALLY_REFUSE`, `ALLY_LEAVE`,
    `ALLY_STAY`, `LETTERS_READ`, `TRADE_OFFER`, `TRADE_ACCEPT`, `TRADE_CANCEL`, `ASK`, `ASK_ACCEPT`,
    `ASK_CANCEL`, `HELP_POST`, `HELP_ACCEPT`, `HELP_CANCEL`);
  - `CaravanCommands.java` (`trade`, `ask`, `asks`, `help`);
  - `WarConfig.java` (`tradeHours`, `askHours`, `tradesPerPair`, `asksOpen`);
  - lang; `tools/twins.json`; `docs/CHANGELOG-0.4.0.md`; `docs/CAMPAIGNS.md`;
  - `tools/marketgate/` (probe).
- **Behaviour:**
  - **Trade.** `offer(a, b, giveKind, give, wantKind, want)`, between allies not in notice, at most
    `tradesPerPair` open. It expires `tradeHours` after the offer if not accepted. On accept:
    - Both bays get a line (purpose `trade`, ref = trade id): A's for `give` to B, B's for `want` to A.
    - When a side's line is complete, its goods are taken out of its post into the trade's escrow
      (`stagedA`/`stagedB`). The window says "packed, waiting for Millbrook".
    - When both are packed, each half becomes a trip as soon as its post has a free carter (or bird,
      C5), with no further wait.
    - Before both are packed, either side may cancel, or `tradeHours` after acceptance it expires.
      Staged goods go back to their own post, or its porch, and both get a letter.
    - Once both are packed, nobody can cancel.
  - **Ask.** `ask(a, b, kind, count)`, between allies, at most `asksOpen` open per asker. On B's
    accept, B's bay gets an `ask` line to A that sends itself when complete. It expires `askHours`
    after asking if not accepted, or after accepting if not sent.
  - **Builder help.** Most of this is `BuilderRequests`.
    - **Listing.** `BuilderRequests.open(colony)` lists, for every `AbstractBuildingStructureBuilder`
      in the colony, its open requests whose requestable is a MineColonies `Stack` (other requestables
      are not offered). Each entry has the item, the count, the builder position and the token id
      (`token.getIdentifier().toString()`).
    - **Posting.** `help post <n>` makes a help ask (to = 0, all allies) visible to every ally not in
      notice, with a letter to each. The first ally to accept takes it; the others see "taken by
      Millbrook". On accept it is an `help` line in the helper's bay. It sends itself when complete,
      by bird if it fits one and a bird is free (C5, `helpByBird`).
    - **Arrival, request still open.** If the request is still open (found again by token id among
      the builder's open requests), the goods go into the builder's hut inventory
      (`InventoryUtils.addItemStackToProvider`). Then `colony.getRequestManager().overruleRequest(token,
      stack)` is called: the same thing a player's "fulfil" does. **Fallback if the probe shows
      overrule does not leave the goods with the builder:** deliver into the warehouse and call
      `reassignRequest(token, List.of())`. The probe decides which path ships. The other path is
      removed, not left behind a flag.
    - **Arrival, request gone.** If the request is resolved, cancelled or gone, the goods go to the
      warehouse, post or porch, and the letter says so.
  - **Cancellations.** When `Standing` says a pair is no longer allied or is in notice, open trades,
    asks and help between them are cancelled on the next pass, with returns. This is checked lazily
    on a 600-tick pass, with no listener needed from C1. Trips already on the road finish.
  - **Market NBT:**

        next: long
        trades: [{id, a, b, giveKind, give, wantKind, want, state, until, stagedA:[ItemStack],
                  stagedB:[ItemStack], packedA:byte, packedB:byte}]
        asks: [{id, from, to, kind:"goods"|"help", item, count, builder:long, token:string, state,
                by, until}]

    The states are `offered | accepted | done | cancelled` and `open | accepted | sent | done |
    cancelled | expired`. A missing file reads as empty.
  - **Allies tab.** Every colony in the dimension (nearest 64) with its state:
    - allied, notice and when it ends, offers in and out, "betrayed you" with the time left;
    - the buttons offer, accept, refuse, leave, stay;
    - the last 10 letters with "mark read".
  - **Market tab.** In sections:
    - my builders' open requests, with "Ask allies";
    - my open trades, asks and help;
    - allies' asks, help and trade offers, with "Accept";
    - a propose form with two item pickers and counts (the search shelf from `ConvoyWindow`).
- **Rig probe `tools/marketgate`.** Colonies: Oakford (post L3, a builder hut with a builder citizen,
  a warehouse); Millbrook (post L2, a warehouse), allied to Oakford; Ashgrove, not allied. Goods are
  put directly into posts and warehouses. Checks:
  1. Trade 32 iron for 32 bread.
     - Offered, then accepted.
     - Oakford's half complete → packed. The iron is gone from Oakford's post and in escrow. No trip
       yet.
     - Millbrook's half packed → two trips. Both arrive. Escrow is empty.
  2. Cancel before both are packed: the staged goods are back in the post.
  3. Expiry with the `nowForTests` hook: the same returns happen.
  4. Ashgrove is refused a trade and an ask (not allied), with reasons.
  5. Ask: Oakford asks Millbrook for 32 bread; Millbrook accepts; it arrives in Oakford's warehouse.
  6. Help:
     - Oakford's builder opens `building.createRequest(citizen, new Stack(new ItemStack(OAK_PLANKS),
       20, 20), false)`;
     - `BuilderRequests.open` lists it;
     - `help post 1`, then Millbrook accepts;
     - on arrival the request is no longer open and the builder (or the warehouse, on the fallback
       path) holds 20 planks;
     - the log line names the path taken.
  7. A help post whose request was cancelled before arrival: the goods are in the warehouse and the
     letter says so.
  8. Limits:
     - the 4th trade for the pair is refused;
     - the 6th open ask is refused;
     - a second acceptor of the same help is refused.
  9. Notice given → open trades and asks between them are cancelled, with returns. Betrayal → same.
  10. Save → read back the Market with staged goods and states.
  11. Rights:
      - Millbrook's friend-rank player cannot `TRADE_ACCEPT`;
      - an op standing in Millbrook can;
      - Oakford's officer can `HELP_POST`.
- **`tools/check_*.py`.** `check_packets` (Allies, Market), `check_views`, `check_lang`, `check_twins`
  (every new verb).
- **Done when:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" -Probe marketgate`
    builds;
  - `bash D:/Claude/caw-040/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name marketgate -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/marketgate.jar" -ErrorMatch "(?i)colonies_at_war|me\.lovkar|marketgate"`
    exits 0;
  - `postgate` and `allygate` still pass.
- **Out of scope:**
  - birds (C5: until then help and asks go by caravan);
  - multi-item trades;
  - prices or currencies (free);
  - help for non-builder requests;
  - kingdoms; clans.
- **Builder:** Opus. Reasons:
  - tricky algorithm: an escrowed two-sided exchange with expiry and returns across unloaded colonies;
  - data formats: a new SavedData holding goods;
  - the MineColonies request-system handshake.
- **Rigor:** normal. **Weight:** heavy (two windows, a SavedData, three flows).
- **dependsOn:** `c3-post-and-caravans`.

## C5 — pigeons and eagles

**Intent.** The loft on the post. Small loads go faster and safer by bird:
- pigeons from level 1;
- eagles at level 4, or earlier with Falconry.

- **id:** `c5-birds`
- **Files:**
  - `src/me/lovkar/war/colony/LoftModule.java` + `LoftModuleView.java` + `client/LoftWindow.java` +
    `gui/loft.xml`;
  - `colony/CaravanModules.java` (LOFT `caravanpost_loft`);
  - `Warfare.java`: the module, and items `colonies_at_war:pigeon` and `colonies_at_war:eagle`. These
    are display tokens and not in the creative tab;
  - `campaign/Caravans.java`: kinds `pigeon`/`eagle`; `birdsAtHome(post)`; `sendBird`; bird timing and
    load;
  - `campaign/BirdFlight.java` (new);
  - `colony/CaravanBayModule.java` + `client/CaravanBayWindow.java`: the "Send by bird" button and
    bird availability;
  - `campaign/Market.java`: auto-dispatch prefers a bird when the whole line fits one and
    `helpByBird`;
  - `api/WarBridge.java`: `travellersNear` lists birds (kind 2/3); `travellerKind` "pigeon"/"eagle";
    `convoysNear` must keep excluding them;
  - `CaravanCommands.java` (`send ... bird`, `loft`); `WarConfig.java` (the birds keys and
    `helpByBird`);
  - `resources/assets/colonies_at_war/models/item/pigeon.json` and `eagle.json`: cube-element models
    on vanilla textures, e.g. light-gray and white wool body with orange terracotta beak; brown and
    white for the eagle;
  - lang; `tools/twins.json`; `docs/CHANGELOG-0.4.0.md`; `tools/birdgate/` (probe).
- **Behaviour:**
  - **Counts.** Pigeons and eagles per level, per the Decisions table. Eagles need `L ≥ eagleLevel`,
    or Falconry and `L ≥ 2`.
  - **Choosing a bird.** A bird trip goes only if the whole destination load fits:
    - a pigeon: one stack ≤ `pigeonItems`;
    - an eagle: ≤ `eagleStacks` stacks.

    `/caravan send <colony> 0 bird` picks a pigeon if one fits, else an eagle.
  - **Trip.** Bird time per the formula. No carter, no escort, no beast. Arrival and return as for
    caravans. The bird is back at the loft after 2 × trip.
  - **`BirdFlight`.** It spawns a vanilla `ItemDisplay` entity carrying the token item at a `perch`
    tag (or above the hut). It is moved up and toward the bearing over 60 ticks with teleport
    interpolation, then discarded. It is tagged `colonies_at_war:bird`, and orphans are removed like
    the llama's. On arrival, if the receiver's post is loaded, a short landing the other way. If
    display entities fail, particles and a wing sound only. Either way, no client code.
- **Rig probe `tools/birdgate`.** Colonies: Oakford (post at L1, then raised to L2 and L4) and
  Millbrook, allied. Checks:
  1. L1: 1 pigeon, 0 eagles. L2 + `falconryForTests`: 1 eagle. L4: 2 pigeons, 1 eagle.
  2. A pigeon with 16 bread: the trip time is 0.35 × the caravan time, with the 0.5-minute minimum.
     17 bread is refused for a pigeon. An eagle takes 2 stacks; 3 stacks are refused.
  3. The bird is away: `birdsAtHome` is one fewer until 2 × trip, then back.
  4. `convoysNear` never lists a bird. `travellersNear` does, with kind 2 or 3 and escort 0.
     `travellerKind` matches. `robConvoy` on a pigeon takes ≤ 8 of 16.
  5. Arrival in Millbrook's warehouse. An ask small enough for a pigeon is sent by pigeon when
     `helpByBird`, by caravan when it is off.
  6. A display entity is present during launch and removed after. An orphan is removed by the sweep.
  7. Save → read back mid-flight.
- **`tools/check_*.py`.** `check_packets` (Loft), `check_views`, `check_lang`, `check_twins`.
- **Done when:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/caw-040/repo" -Probe birdgate`
    builds;
  - `bash D:/Claude/caw-040/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name birdgate -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/birdgate.jar" -ErrorMatch "(?i)colonies_at_war|me\.lovkar|birdgate"`
    exits 0;
  - `postgate` and `marketgate` still pass.
- **Out of scope:**
  - a bird entity with its own renderer or animation (owner feedback first);
  - birds to kingdoms;
  - bird escort;
  - a separate aviary building.
- **Builder:** Sonnet. No Opus reason: it extends C3's trip model with a kind, and the save shape is
  unchanged.
- **Rigor:** normal. **Weight:** normal.
- **dependsOn:** `c4-market` (it touches the Market's auto-dispatch and the same files).

## T1 — Colonist Thieves 0.3.0: caravans and birds on the Hideout's board (other repo)

**Intent.**
- The Hideout sees caravans and birds passing, by kind.
- The roll is against the caravan's escort. Birds are harder to take and give at most one stack.
- Robbing an ally is offered but marked, and a seen theft is betrayal (CaW decides that in `offend`).
- Everything degrades cleanly with an older CaW.

- **Repo:** `D:/Claude/thieves-030/repo` (main 67f8050 = 0.2.1). Its static checks:
  `bash D:/Claude/thieves-030/check-all.sh`.
- **id:** `t1-thieves-caravans`
- **WarBridge methods it calls, exactly:**
  - existing, unchanged: `hasWarRoom(IColony)`, `walls(IColony)`, `isOnCampaign(ICitizenData)`,
    `standing(IColony, int)`, `offend(IColony, int, int, String)`, `atWar(IColony, int)`,
    `convoysNear(ServerLevel, BlockPos, int)`, `convoyCargo(ServerLevel, long)`,
    `convoyEscort(ServerLevel, long)`, `robConvoy(ServerLevel, long, int)`;
  - new, each looked up on its own, optional, cached like the convoy four:
    `travellersNear(ServerLevel, BlockPos, int)` (9-field rows), `travellerKind(ServerLevel, long)`,
    `allied(IColony, int)`.

  With CaW 0.3.0 the new three are missing. The board then uses `convoysNear` with kind "convoy",
  exactly as 0.2.1. With 0.4.0 and the new methods hidden by the test hook, caravans still show
  through `convoysNear`, named "a convoy".
- **Files:**
  - `src/me/lovkar/thieves/compat/War.java`: `TRAVELLER_NAMES`/`TYPES` lookups; `travellers()`;
    `travellersNear` (falls back to `convoysNear` rows + kind 0); `travellerKind`; `allied`; the
    existing `convoyBridgeForTests` also clears the new lookups.
  - `src/me/lovkar/thieves/target/Convoys.java`:
    - `offered` uses `travellersNear`; it skips own and own-bound as today;
    - it hides birds when `!allowBirdTheft`, and allies' caravans when `!offerAlliesCaravans`;
    - names: "a caravan from Oakford to Millbrook", "a pigeon from ...", "an eagle from ...";
    - `Seen` gains `kind` and `ally`.
  - `src/me/lovkar/thieves/target/Target.java`: `carrier` string, saved; absent in 0.2.1 saves → "convoy".
  - `src/me/lovkar/thieves/assess/Profiles.java`: vigilance by kind:
    - convoy and caravan: `min(100, guards × convoyEscortWeight + heat)`, as today;
    - pigeon: `pigeonWatch` (45);
    - eagle: `eagleWatch` (70).
  - `src/me/lovkar/thieves/job/Interception.java`: `stacksFor` is capped at 1 for birds.
  - `src/me/lovkar/thieves/ai/EntityAIWorkThief.java`: the report line "this was your ally's
    caravan" when `War.allied` was true at the start; offend is unchanged (CaW applies betrayal).
  - `src/me/lovkar/thieves/colony/SightingsModule.java` + `SightingsModuleView.java`: a kind column
    and an ally mark. Writer and reader change together (`check_packets`).
  - `src/me/lovkar/thieves/ThievesCommands.java`: `/thieves convoy` lists kind and ally.
  - `src/me/lovkar/thieves/ThievesConfig.java`: `allowBirdTheft` true; `pigeonWatch` 45 [0..100];
    `eagleWatch` 70 [0..100]; `offerAlliesCaravans` true.
  - lang; `resources/META-INF/neoforge.mods.toml` version `0.3.0` (the `colonies_at_war` dependency
    stays optional); `docs/CHANGELOG-0.3.0.md`; `README.md` (Convoys → "Convoys and caravans").
  - `tools/caravangate/` (probe).
- **Rig probe `tools/caravangate`.** Built against the CaW jar. Colonies: Oakford, then Millbrook 800
  east, then Ashgrove beside the road with a Hideout level 3 and a thief. Oakford sends a caravan with
  2 guards, a pigeon and an eagle to Millbrook. Ashgrove's Hideout is placed so all three are in range
  at a quarter of the trip. Checks:
  1. `Convoys.offered` lists three entries with kinds caravan, pigeon and eagle, and the right names.
  2. With `allowBirdTheft=false`, only the caravan is listed.
  3. Vigilance: caravan = 2×8 + heat; pigeon 45; eagle 70.
  4. A forced CLEAN on the pigeon gives ≤ 1 stack and ≤ half of it. A CLEAN on the caravan gives
     ≤ half overall.
  5. Ashgrove allied to Oakford (CaW API):
     - the caravan is listed with the ally mark;
     - with `offerAlliesCaravans=false`, it is not listed;
     - a forced CAUGHT on it calls `offend`, and CaW reports the pair no longer allied (`allied`
       false) and Millbrook's standing to Ashgrove lower.
  6. `War.convoyBridgeForTests(<a class with only the ten 0.3.0 methods>)`: the board still lists the
     caravan, kind "convoy", via `convoysNear`.
  7. A 0.2.1-shaped board/ledger target with no `carrier` key reads back as "convoy".
  8. Save → read back the Hideout's sightings with kinds.
- **`tools/check_*.py`** in the Thieves repo: `check_packets` (Sightings pair), `check_lang`,
  `check_views`, `check_intel`.
- **Done when:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/build-addon.ps1" -Repo "D:/Claude/thieves-030/repo" -Probe caravangate -ExtraCp "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar"`
    builds;
  - `bash D:/Claude/thieves-030/check-all.sh` passes;
  - `powershell -NoProfile -ExecutionPolicy Bypass -File "D:/Claude/addon-rig-caw040/run-rig.ps1" -Name caravangate -Jars "D:/Claude/thieves-030/repo/colonist_thieves-0.3.0.jar,D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/addon-rig-caw040/probes/caravangate.jar" -ErrorMatch "(?i)colonies_at_war|colonist_thieves|me\.lovkar|caravangate"`
    exits 0;
  - `convoygate` (rebuilt with `-Probe convoygate -ExtraCp` the same jar) still passes against CaW
    0.4.0.
- **Out of scope:**
  - Thieves robbing kingdoms' convoys;
  - new thief jobs;
  - any change to `offend`'s meaning on the Thieves side;
  - Thieves 0.2.1 users (they see caravans by design, birds never).
- **Builder:** Sonnet. No Opus reason: reflection additions on the existing optional-lookup pattern
  and a small change to the roll.
- **Rigor:** normal. **Weight:** normal.
- **dependsOn:** `c5-birds` (birds in the bridge, for its probe).

## In-game test (after T1, before any release)

Run on the owner's dev instance and its TEST world. Their names are in the session hand-over note,
not here. Follow the 0.3.0 rules:
- test straight in the TEST world;
- confirm every command in `latest.log` (`[CHAT]` line);
- check `/data get entity @s playerGameType` → 1 before any teleport;
- shots that show colony 2 or its owner go to a `_private-not-for-posting` folder.

1. **The helper.** Copy `D:/Claude/caw-thieves-ingame/cawplay/` into `D:/Claude/caw-040/repo/tools/cawplay`
   and add these subcommands. Save the source back to `D:/Claude/caw-thieves-ingame/cawplay/` and
   remove the folder from the clone again.
   - `post <colony> <level>`: pastes the caravan post blueprint at the player through
     `CreativeBuildingStructureHandler.loadAndPlaceStructureWithRotation(level, blueprintFuture, pos,
     RotationMirror.NONE, true, player)` and sets the building level;
   - `carter <colony>`: hires a carter into the post;
   - `fill <colony> <item> <count>`: puts goods straight into the colony's post;
   - `needs <colony> <item> <count>`: opens a `Stack` request on the colony's first builder;
   - `colony <name> <x> <z>`: a third colony with a fake owner, named e.g. "Ashgrove".

   Then build: `build-addon.ps1 -Repo "D:/Claude/caw-040/repo" -Probe cawplay`.
2. **Swap the jars.** With the game closed:
   `powershell -File D:/Claude/caw-thieves-ingame/prepare.ps1 -Jars "D:/Claude/caw-040/repo/colonies_at_war-0.4.0.jar,D:/Claude/thieves-030/repo/colonist_thieves-0.3.0.jar,D:/Claude/addon-rig-caw040/probes/cawplay.jar"`.
   - Copy `config/colonies_at_war-server.toml` and `colonist_thieves-server.toml` out first.
   - Set `caravanMinutesPer200 = 0.5` and `marchMinutesPer200Blocks = 0.5`.
   - Start the instance and check that the world row says TEST.
3. **Posts and allies.**
   - In colony 1: `/cawplay post 1 3`, `/cawplay carter 1`, `/caravan status`.
   - In colony 2: `/cawplay post 2 2`, `/cawplay carter 2`.
   - Ally them:
     - in colony 1, `/caravan ally offer 2`;
     - teleport into colony 2, `/caravan ally accept 1` (the op path);
     - `/caravan ally list` on both sides;
     - the log shows `are allied`.
4. **A gift by caravan.** `/cawplay fill 1 minecraft:bread 64`, `/caravan load 2 minecraft:bread 64`,
   `/caravan send 2 2 caravan`.
   - Shot: the carter and the llama walking out by the road tag.
   - `/caravan trips` and `/cawplay where`. The bread is in colony 2's warehouse after arrival. The
     carter and guards come home.
5. **A robbery and betrayal.**
   - `/cawplay colony Ashgrove <x> <z>` on the far side of colony 1's Hideout from colony 2.
   - In colony 2: `/cawplay fill 2 minecraft:iron_ingot 64`, `/caravan load <ashgrove> minecraft:iron_ingot 64`,
     `/caravan send <ashgrove> 0 caravan`.
   - `/cawplay theft true` and `/cawplay autopin <x> <z> 200`.
   - The log shows the caravan offered and robbed. If the thief was seen or caught, it shows the
     betrayal line, and the alliance with colony 2 is gone (`/caravan ally list`).
   - Re-ally afterwards: colony 2 offers, which is allowed for the victim.
6. **A pigeon.** `/cawplay fill 1 minecraft:bread 16`, `/caravan load 2 minecraft:bread 16`,
   `/caravan send 2 0 bird`. Shot: the bird leaving the loft. It arrives in about a third of the
   caravan time.
7. **Builder help.**
   - `/cawplay needs 1 minecraft:oak_planks 20`, `/caravan help list`, `/caravan help post 1`.
   - In colony 2: `/caravan asks`, `/cawplay fill 2 minecraft:oak_planks 20`,
     `/caravan help accept <id>`.
   - On arrival the request is gone from `/caravan help list`, and colony 1's builder has the planks.
8. **A trade.**
   - In colony 1: `/caravan trade offer 2 minecraft:iron_ingot 32 minecraft:bread 32`, then fill.
   - In colony 2: accept, then fill.
   - Both are packed, both depart, both arrive.
9. **Notice and letters.** `/caravan ally leave 2`, `/caravan letters` on both sides, then
   `/caravan ally stay 2`.
10. **Look and restore.**
    - Look at the post at every level the owner wants to see (`/cawplay post 1 <n>` on a cleared spot).
    - Close the game, `restore.ps1`, put the two tomls back, and confirm the instance's mod list in
      `minecraftinstance.json`.
11. **GUIs.** Windows cannot be clicked here. They are covered by reading the code and by
    `check_packets` and `check_views`. A list of what could not be checked in game goes in the report.

## Docs (the last pass, before the owner's yes to publish)

- `docs/CHANGELOG-0.4.0.md`: one section per chunk in the earlier voice. C2's paragraph is moved
  from `tools/CARAVANPOST-DESIGN.md`.
- `README.md`:
  - "Standing, and war" gains alliances, notice and betrayal;
  - a new "Caravans" section (the post, the carter, trips, birds, trade, asks, builder help, what
    arrives where, letters);
  - the Convoys section points to the post;
  - the config table lists every new key with its default.
- `docs/CAMPAIGNS.md`:
  - "Terms": alliance without standing, notice, betrayal, who sees it;
  - a new "Caravans" section next to "Convoys": trip formula with examples, loads, escort, porch, the
    bridge ids and kinds;
  - "Convoys": unchanged rules plus the relation to caravans.
- The Thieves repo: `docs/CHANGELOG-0.3.0.md` and `README.md` (caravans, birds, allies, the new
  config keys).
- Renders: `docs/renders/caravanpost-*.png` (C2). Nothing in any doc, render or shot shows a private
  name.

## Chunk table

| id | title | builder | rigor | weight | dependsOn | points |
|---|---|---|---|---|---|---|
| c1-alliances | alliances: offer/accept, notice, betrayal, letters, ranks | Opus (security + save format) | normal | normal | — | 3 |
| c2-post-blueprints | the Caravan Post's look, design panel | Sonnet (+ Opus judge) | high | heavy | — | 5 |
| c3-post-and-caravans | the post, the carter, caravans on the road | Opus (core model + save + travelling lifecycle) | high | heavy | c1 | 5 |
| c4-market | Allies tab, trade, asks, builder help | Opus (escrow algorithm + save + request system) | normal | heavy | c3 | 3.5 |
| c5-birds | pigeons and eagles | Sonnet | normal | normal | c4 | 1.5 |
| t1-thieves-caravans | Colonist Thieves 0.3.0 | Sonnet | normal | normal | c5 | 1.5 |

Total about 19.5 points. A fix round doubles its chunk, so keep about 3 points in reserve, or ask the
owner for a new cap before a second fix round on C3 or C4.
