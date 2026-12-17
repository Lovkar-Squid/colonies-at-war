# Campaigns — the war itself (0.2.0, skirmish depth)

Until 0.1.6 `/war declare` changed a word and wrote a log line. Nothing marched. This is the
warband: the War Room's guards go out, a battle is fought, they come back with plunder or wounds.

## The shape

A campaign is the thief's expedition with an army in it — and MineColonies already has the
mechanism for a citizen who leaves the world: **`ITravellingManager`**, the same thing the Nether
Worker uses. `startTravellingTo(citizen, warRoom, ticks)` + `entity.remove(DISCARDED)`; the colony
will not respawn a travelling citizen, and `updateEntityIfNecessary()` puts him back where we say
when we call `finishTravellingFor` first. No invisible guard standing in a corner, no mixin, no AI
state we do not own. Travel time = the thief's rule: a minute per 200 blocks, three minutes floor,
each way.

Phases, kept in `Campaigns` (a SavedData per overworld, like `Standing`):

    MARCHING → (BESIEGING) → RETURNING → DONE

At arrival the battle is one of two things, and both feed the same outcome:

- **the defender's colony is loaded and active** → a real MineColonies raid: `ArmyRaidEvent`
  extends `HordeRaidEvent`, sits in the Town Hall beside a barbarian horde, boss bar
  "Warband of <colony> — from the north", the soldiers are MineColonies raider mobs re-statted
  from the **attacker's** guards (never from the defender's raid level, which is what MineColonies
  does by default). Their guards fight it. Survivors decide: wiped out = the defence held; still
  standing when the night ends = the town was overrun. Since 0.3.0 one of them is the warband's
  named captain ("Captain Aldric of Ironhold" — see *Captains* below); the rest are "Soldier of
  Ironhold", a chief who is not the captain included.
- **nobody is there** → the siege is a number. `Battle.roll`: attack against defence with luck
  that scales with the size of the fight, the thief's `Heist.roll` shape.

Attack = per marching guard `4 + min(10, combat/10)` where combat is the mean of Adaptability and
the better of Strength and Agility, plus War Room level ×2, minus a quarter if the warband marched
hungry. Defence = the thief's `strength()` family: guards at home ×4 + military
×2 + walls + raidLevel/10. Same numbers the Hideout already shows as "an army against 400".

## What the victor takes — the war goal

`Standing.Relation.goal` was free text. It now means something:

- **plunder** (default) — a datapack loot table (`loot_table/plunder/colony.json`), rolled by wealth
  and margin, into the attacker's warehouse when the warband is home. Skirmish takes "a little";
  it does not empty anybody's racks.
- **raze** — a breach: the wall blocks nearest the army's approach are knocked down (only with
  `wallsCanBreak`, which already existed for exactly this). The register drops them itself; the
  Builder repairs them with `/war raise`. A bruise, not a death.

Defeat: the warband comes home hurt — health down, nobody dead at skirmish depth.

## Supply and weariness

Marching costs food: two per guard out of the warehouse at muster. Short of it, the men still go,
hungry, at three quarters strength — the report says so. Every campaign adds **weariness** to both
colonies (15 to the one that marched, 10 to the one attacked); it cools three a day, and above 60
the War Room refuses to muster ("the men will not march again so soon"). Peace clears it. That is
the war chest, supply line and war weariness of the wish list in three numbers.

## The war log

`WarLog` keeps the last 200 lines per world: who marched, with how many, what happened, what was
taken. `/war log` reads the ones about the colony you stand in. Both colonies' managers get a chat
line at each turn of a campaign.

## Registering the event — the trap

`EventManager.readFromNBT` builds the type id as `new ResourceLocation("minecolonies", name)` — it
saves only the path. A colony event registered under `colonies_at_war:` is **dropped on every
reload** with "Event is missing registryEntry!". So the event is registered on MineColonies'
registry under **their** namespace with a path that cannot collide: `minecolonies:caw_army`. (NeoForge
does not even warn about the foreign prefix on a custom registry.) The alternative is a siege that
vanishes when you quit. Proven headless: the raid is written and read back through MineColonies'
own `EventManager` as itself, and a server restart remembers every campaign, the log and the standing.

## Two more traps, found on the way

- **`RaidManager.onRaidEventFinished` reads `raidHistories.get(0)`.** MineColonies' own raids write
  a history line when they spawn; this event never did, so on a colony that has never been raided
  the superclass `onFinish` throws out of the colony tick. `ArmyRaidEvent.onFinish` asks
  `getAllRaids()` first and, with no history, cleans up by hand (soldiers, camp fires, boss bar).
- **`RaidManager.getRandomBuilding()` reads `getLastRaid()` without a null check**, and every
  raider calls it to pick the hut it walks at once the camp is struck. On a never-raided colony that
  is an NPE out of every soldier's AI, every tick - the warband stands at its fires all night. So
  `ArmyRaidEvent.onStart` writes the warband its own `RaidHistory` page (the list is private -
  reflection; NeoForge mod modules are open). Honest anyway: the Town Hall's raid info lists it as
  `minecolonies:caw_army`, its dead are counted, citizens lost to it weigh on the town's raid
  difficulty like any raid - which also means a town that repels a warband cleanly gets slightly
  harder barbarian raids afterwards, MineColonies' own adaptive rule. `onRaidEventFinished` is
  still never called: it would announce "the raiders were slain" whatever happened.
- **A guard building's hiring limit is combined.** `GuardBuildingModule.isFull()` counts every
  citizen the building has against the one module's maximum — that is what the Barracks Tower's
  knight, ranger and druid modules each saying "building level" means. 0.1 split the War Room's
  garrison between its knight and ranger modules and so halved it; a level-3 room held three men,
  not six. Both modules now say the whole garrison, and the same fix went into the Wall Tower.

## Proven

`/root/campaigngate`, a probe mod on the headless rig: two colonies, six guards, five campaigns —
a number; a raid saved and loaded while it stood, six soldiers on the field 140 blocks out who
strike camp and walk on the town, four of them struck down (MineColonies' raid history counts
them), the night decided at nightfall as a defence that held; a breach; a recall; and a second raid
that overruns the town — men home visible, hurt or laden each time, plunder in the warehouse, the
log and `/war campaigns` right after a restart, zero warnings from the mod. Camp fires are
MineColonies' own business (a rough shore may get none) and are only noted.

## Watched, not active

`IColony.isActive()` is true for UNLOADED as well — the owner online but far away, the town's
chunks kept loaded by the Town Hall — and an UNLOADED colony ticks no events. A siege laid there
would stand frozen until somebody walked up to it. So the warband fights for real only when the
colony's state is ACTIVE, and a siege that outlives its grace (the nights plus one day) is closed
and settled as a number rather than left to restart when the player comes back.

## Kingdoms — the war a single player can have

Another colony is a rare thing in singleplayer; a Waking World kingdom is not. `compat/Kingdoms`
is a reflection bridge (the thief's, plus two writers) onto Waking World's public `KingdomData`:
centre, tier, standing, wall arcs, catapults, houses. `/war march at <x> <z>` resolves what stands
there — a colony (the declared-war path) or a kingdom (`kingdomAt`, within 120 blocks of the keep,
no declaration). A campaign carries `kind` and `target` beside `defender` (0 for a kingdom).

At a kingdom's gate the fight is always `Battle.roll`: attack against
`(2 + tier*2 + catapults)*4 + tier*4 + min(100, arcs*12)` — the thief's `Profiles.kingdom`
exactly, so "an army against 72" reads the same in both mods. Won or lost:
`KingdomGrowth.favour(-kingdomStandingCost, "war")` and the owner goes into the kingdom's
`angryUntil` map for a day (its guards hunt him, traders refuse, the king will not see him — all
Waking World's own consequences); a sack costs the same again, three days of anger, and plunder from
`plunder/kingdom` by the kingdom's wealth (`25 + tier*12 + houses`). Standing feeds Waking World's
`tierFor`, so a kingdom sacked often enough shrinks.

**Reprisals.** A kingdom has no War Room, so the mod keeps its clock: every attack writes a
`Reprisal` (kind, kingdom, colony, due, expires, size, strength) into the same SavedData; a second
attack folds into it (bigger, not a second raid). Since 0.3.0 a camp or a village writes one too
(`kind` camp or village; see "Strike back" under camps and villages); a save without `kind` is a
kingdom's, so a 0.2.2 world's debts load as they were. Due after `reprisalDays` (half that for a sack),
`size = 2 + tier*2 + catapults` (+`tier*2` for a sack, 3..16), strength at least the kingdom's
defence. It is paid only when the colony is ACTIVE and loaded — a raid nobody sees is not revenge —
as an `ArmyRaidEvent` with `attacker = 0`, `attackerName` the kingdom's, `campaign = -id` (its
captain is "Captain <name> of <kingdom>", his trophy the kingdom's purple and gold); the
event's finish routes negative ids to `reprisalEnded`. The kingdom's men still standing at the end
(`Battle.fought`) carry `plunderRolls*2` stacks (16 each) out of the warehouses and `Breach` the
wall from the direction of the keep. Unpaid for a week, the debt is forgotten; standing at a town
that went quiet past its grace, the raid is closed and the men "go home".

Proven headless (`/root/kingdomgate`, against `wakingworld-0.3.0-beta.4`): a kingdom record with
tier 2 / 3 arcs / 1 engine / 4 houses / standing 20 reads as defence 72 and wealth 53; a march
thrown back costs 10 standing and a day of anger; a sack costs 20 and carries off the keep's gold;
one debt folded from the two attacks (11 soldiers, strength 80, due in a day) is paid as a raid in
Ironhold's Town Hall, eleven "Soldier of Hearthgard" on the field, and with nobody fighting them
they carry 28 items out of the warehouse. `/war targets` and `/war march at` from the console.

## Camps and villages — what is nobody's

`Places` resolves a position through two structure tags (`#colonies_at_war:camp`,
`#colonies_at_war:village`, the thief's approach: chunk-level `getAllStructuresAt`, a piece hit
wins) and finds the nearest of a kind with `findNearestMapStructure` (1200 blocks). Since 0.3.0 the
tags also name other mods' structures, each `"required": false` (Kings & Monsters' ogre camps,
IFC-Integrations' goblin camp and dwarf village, Valarian Conquest's camps, outposts and castles,
the kobold den); `tools/check_tags.py` reads every such id back out of the mod's jar. A place's name
is its structure id's path made readable, a trailing biome word or number dropped
(`ogre_outpost_plains` -> "Ogre Outpost").

Who stands there is counted only when the place is loaded, inside the structure start's box
(inflated by 8) together with the old 48-block reach, every mob once, in this order: Guard
Villagers' guard (entity type `guardvillagers:guard`, looked up with `getOptional` - the entity
registry defaults to the pig), iron golem, armed (`Enemy`, or a main-hand bow or crossbow or an
item whose attribute modifiers add attack damage, which covers other mods' weapons), folk (not
`Enemy`, `Animal`, `WaterAnimal`, `AmbientCreature` or `AbstractGolem`: villagers, kobolds,
dwarves). A camp's defence is `20 + spawners*5 + armed*3`, a guard who stands in a camp counted as
armed; the spawners are counted by walking the
structure start's bounding box - **by chunk** (`startsForStructure(ChunkPos)`), because the
nearest-structure search hands back a position at y = 0 and `getStructureAt` wants the block
inside the box. A warband that overruns a camp smashes every spawner in it - the camp goes quiet
for good - and rolls `plunder/camp`; a village (`max(20, 12 + golems*15 + guards*villageGuardWeight
+ folk*2 + armed*3)`, the weight 12 by default) only yields `plunder/village`. Until 0.3.0 nobody
held either against anybody; now both strike back (below).

A village's guards fight back (`Campaigns.fightGuards`, the numbers in `Battle.guardsFell` and
`Battle.lostToGuards`). Of the guards, `round(had * (0.5 + 0.5*margin))`, one at least, fall when
the warband wins, `round(had * 0.25 * (1 + margin))` when it is thrown back. The warband loses `had`
men when thrown back and `ceil(had / 2)` when it wins, capped at what it brought: sellswords first
(`mercenaries` goes down), then its own guards, the last of `guards`, who are not killed - a fight
nobody watched does not kill a colonist - but come home at 1 health (`carried`). The report gets
"; N village guards stood against it and M fell; it lost K men (...)". The campaign saves
`villageGuards`, `villageGuardsFell`, `lostToGuards` and `carried` (a 0.2.2 save reads 0), for the
village's reprisal. Guard Villagers puts guards of its own into a village it sees built, so with
that mod installed most villages already have several: a plains village on the rig came to 117 with
its own 6. Note the rig runs with
`generate-structures=false` by default; `camprun.sh` turns it on.

**Strike back** (0.3.0). An attack on a camp or a village, won or lost, writes a `Reprisal` of kind
`camp` or `village` in `arriveAtPlace`, the same record and the same clock as a kingdom's: due after
`reprisalDays` (half for a sack), forgotten a week after that if never paid, paid only when the
colony is ACTIVE and loaded and `siegeInWorld` is on (with it off, a place's debt, like a kingdom's,
is never paid and runs out). Its men are `round(defence/8) + hit + 2*guards`, clamped 3..16:
`defence` is the place's at the moment of the attack, `hit` a man for each spawner smashed, for
every two plunder rolls of a sack (`Plunder.rolls`, the same count the loot table was rolled) and
for each of its Guard Villagers' guards who fell, and `guards` the
guards who lived through it (`villageGuards - villageGuardsFell`, a village only), who lead the
answer. Strength `max(size*4, defence + hit*4)`. The debt is keyed on the colony, the kind and the
place's anchor (`Places.anchor`, the middle of its structure start's box, so two attacks on one
village from different houses are one village): a second attack folds into it, `size =
min(16, max(new, old + max(1, new/2)))`, strength `old + new/2` at least, the earlier due day, the
debt's id kept, and its week counted from the latest attack's due day, as a kingdom's is. Paid, it is an `ArmyRaidEvent` like a kingdom's (`attacker = 0`, `campaign = -id`)
with `attackerName` "the Ogre Outpost", and `answering(kind, title, guarded)`: the raid is called
"Raiders of the Ogre Outpost" or "Militia of the Village", its captain's raid kind is `raiders` or
`militia` ("Captain Aldric of the Ogre Outpost leads the raiders of the Ogre Outpost against
Ironhold!", banners black with a red saltire and white with blue), and a guard-led militia's men are
put in iron armour with a shield (none of it drops) when they register and again on every update,
so their captain comes out in diamond, a tier above them. The end goes through `reprisalEnded` like
a kingdom's: goods carried off when half of them stand at dawn, the wall breached from the place's
side. `placesStrikeBack` (on) turns it off. `/war targets` ends with "owed: the Ogre Outpost will
come for you in 2 days - 7 soldiers", `/war status` lists the debt, and the War Table writes the
same line under the place's row (a place that owes and is not the nearest of its kind gets a row of
its own); a kingdom's debt is written under the kingdom's row.

## Veterans and captives

Home from a fight, every guard gets `campaignExperience` (×1.5 for a win) through MineColonies'
own `CitizenExperienceHandler.addExperience`, which lands on the guard job's primary and secondary
skills with the building and intelligence modifiers - `Battle.worth` reads those skills, so a
warband that has been out is stronger. And the men who fell are not dead: `take()` holds
`min(fallen, marched/2)` after a raid fought in the world, or `round(marched * clamp(-margin, 0,
0.5))` after a number, as `Captive`s in the same SavedData - the holder is the colony (id) or the
kingdom (id 0, position), `until = now + ransomDays`. A held man's travelling gets a fresh, longer
clock so MineColonies never brings him back first; `arriveHome` skips him, `sweep` leaves him,
`depart` cannot muster him, `Battle.defence` does not count him. `/war ransom` pays
`ransomGold` a head in gold from the warehouse - to the holding colony's warehouse, or to the
kingdom (+5 standing) - and `free()` brings them home at half health; the clock lets them go for
nothing at `until`. Proven in `campaigngate`: 2 held after a numeric rout (margin -0.4), let go on
the clock; 3 held after the siege where 4 fell (half of six), ransom refused with no gold, paid with
12, everyone home.

## Expeditions — a march with a biome at the far end

The Explorer is a `WorkerBuildingModule` on the War Room (job `colonies_at_war:explorer`,
Adaptability/Agility, one; the Courier's model). He sits in a guard building's combined hiring
count, so `BuildingWarRoom.garrison` adds the explorers hired back on, and `Standing.isGuard`
keeps him out of `Battle.defence`, `depart` and the alarm. An expedition is a `Campaign` of kind
`expedition`: `explore()` gathers the explorer plus `wanted` fit guards through the same
`sendOff` the warband uses, `arrive` starts a clock of `exploreMinutesPerLevel × difficulty`
(the BESIEGING phase, reused), `conclude` rolls `Expeditions.roll`, and `arriveHome` brings
everyone back through `everyone()`.

The country is a survey: every 64 blocks out to `expeditionRange`, `level.getBiome` off the noise
(no chunk is loaded), each sample sorted into a **family** by an ordered list of predicates -
explicit ids first (caves, snow, mushroom, cherry, swamp, desert, plains), vanilla tags after
(jungle, badlands, savanna, mountain, taiga, forest, ocean, beach, river), `wilds` for the rest -
and the nearest of each kept, five minutes. Underground families are read at y = -24 only, the
rest at y = 70 only, so lush caves do not become the nearest thing to every town.

The haul is two rolls. The land: `expedition/<family>` (chest table, `2 + difficulty×2 +
guards/2 + skill/20` rolls, luck `skill/25`), `expedition/wilds` when the family has none. The
beasts: the biome's own `MobSpawnSettings` for MONSTER (`difficulty×2 + guards + 0..2` kills)
and CREATURE (`2 + difficulty + 0..2 + skill/20`), water spawns only where the water is the point
(ocean, river, beach, swamp), the glowing ones only underground; each kill is `type.create(level)`
never added to the world, its `getLootTable()` rolled with `LootContextParamSets.ENTITY` (this
entity, origin, a generic damage source - no player, so no player-only drops), then discarded.
The danger: `strength = 10 + guards×5 + skill` against `danger = difficulty×6 + hostiles`, luck
`±max(8, 0.35×(s+d))`; a loss drops every second stack and sends them home at 35 %, a win at
`1 − 0.1×difficulty`. Proven in `expeditiongate`: a normal trip with two knights to a frozen
shore killed salmon, slimes, spiders, a skeleton, squid, brought 21 stacks (warehouse 64 → 115),
everyone home visible, the explorer up 107 xp; a deadly trip alone was driven out (16 −4 against
50), 13 stacks, home at 35 %.

## Terms — peace, alliance, vassalage

`Standing.Relation` grew an `Offer` (from, kind, terms, gold, until) and a vassalage (lord,
vassal, until); `Standing.state()` reads all the clocks — a truce run out, an offer lapsed, a
vassalage over — and tells the three loose states (PEACE, TENSE, WARM) apart by the standing
alone, so a pair that rises past `allyThreshold` reads WARM without anybody pressing anything.
`campaign/Terms` is the negotiation: `offerPeace` / `offerAlliance` put an offer on the table and
tell the other town's managers; `accept` does the terms — gold out of one warehouse into the other
(refused, with the offer left standing, when the payer is short), `Standing.peace`, the weariness
cleared, every captive either side holds of the other freed ("exchanged at the peace"), and for
`vassal` terms `Campaigns.subjugate`; `refuse` clears it. `mayDeclare` is false for allies and
across a vassalage; `Standing.ally` refuses at war and across a vassalage.

**Alliances (0.4.0).** An alliance needs no standing. `Standing.mayAlly(mine, theirs)` is true when
the two are not at war, neither is the other's lord or vassal, they are not allied already, `theirs`
does not remember a betrayal by `mine`, and no refusal of `mine`'s offer by `theirs` is still
cooling; a TRUCE is no bar. `allianceNeedsWarm=true` adds the 0.3.0 rule (WARM only).
`Terms.cannotOfferAlliance` gives the first reason that fails, as a lang key with its arguments
(`Terms.reason` / `Terms.text`). The offer is the same `Offer` slot (kind `alliance`) and lapses
after `allyOfferHours` of server time; refusing one (`Terms.refuse` on the other side's offer)
sets the pair's `refusedBy` / `refusedUntil` (`allyOfferCooldownHours`). Accepting is
`Standing.ally` as before (standing at least `allyThreshold`), which also clears notice, betrayal
memory and refusal.

Every alliance clock is in hours of server time: `WarConfig.HOUR` = 72,000 ticks of the overworld's
game time, read through `Standing.now(level)` (which a rig probe may pin with
`Standing.nowForTests`). The game time only moves while the server ticks, so downtime and a closed
singleplayer world do not spend it; lag stretches it. War Room peace offers keep `offerDays`.

**Notice.** `Terms.breakAlliance` (Leave, `/caravan ally leave`, `/war break`) calls
`Standing.giveNotice`: `noticeUntil = now + allianceNoticeHours × HOUR`, `noticeBy = mine`. Either
side may give it; while it runs the pair is still ALLIED (`allied()`, `WarBridge.allied`, the
betrayal rule and the convoys' triple load all see an ally) and `inNotice` / `noticeUntil` /
`noticeBy` say so. Only the side that gave it may take it back (`Terms.stay`,
`Standing.withdrawNotice`). When it runs out the private `endAlliance` sets PEACE at standing 0.
That is checked lazily in `state()`, which reads the clocks, and by `Standing.onServerTick` every
600 ticks (`Standing.sweep`), so an alliance ends even if nobody looks; either way
`Terms.allianceEnded` writes both colonies a letter and logs a line. Notice 0 ends it at once.

**Betrayal.** `Standing.offend(mine, theirs, amount > 0, why)` on an ALLIED pair, notice or not, is
a betrayal by `mine` — the first colony is always the one that acted (`WarBridge.offend` and
Colonist Thieves pass the thief's colony first; the sack of a town passes the attacker's). So is
`/war declare <colony> <goal> betray` on an ally (`Standing.declare(..., true)`); without the word an
ally cannot be declared on, and the War Table never offers it. The private `betray`:

- ends the alliance at once: TENSE at standing `warThreshold` (-40), notice, offer and refusal
  cleared; then, for a declaration, WAR with the goal;
- remembers: `betrayer = mine`, `betrayedUntil = now + betrayalMemoryHours × HOUR`. Until then
  `untrusted(mine, theirs)` is true and `mine` may not offer `theirs` an alliance; `theirs` may
  still offer one to `mine`;
- finds the witnesses, every third colony that is allied with either side (in any dimension), or
  whose centre is within `betrayalSightBlocks` (flat, same dimension) of either centre (0: every
  colony in that dimension);
- lowers each witness's standing toward the betrayer by `betrayalWitnessCost`, the victim's allies'
  by twice that, through the private `lower`, which never counts as a betrayal itself (a witness
  allied with the betrayer stays allied);
- calls `Terms.betrayed`: the victim gets an IMPORTANT message and a letter, each witness a letter
  and, if a manager is online, a message, the betrayer a letter naming who saw it, and the war log
  one line.

**The reason word.** `Standing.offend` takes a `why`, and a betrayal reads it through
`Terms.betrayalKind` (trimmed, lower-cased). The words CaW and its partner mods pass are these; any
other word is `other`, which every letter words as "broke faith" and the war log as "faith was
broken", never as the raw word.

| word | who passes it | victim reads | everybody else reads | war log |
|---|---|---|---|---|
| `convoy`, `caravan` | Colonist Thieves, robbing one | "robbed your convoy / caravan" | "robbed their convoy / caravan" | "a convoy / a caravan was robbed" |
| `pigeon`, `eagle` | Colonist Thieves, robbing a bird | "took your pigeon / eagle" | "took their pigeon / eagle" | "a pigeon / an eagle was taken" |
| `bird` | any other mod, for a bird | "took your bird" | "took their bird" | "a bird was taken" |
| `convoy-caught`, `caravan-caught` | Colonist Thieves, a thief caught with nothing taken | "was caught trying to rob your convoy / caravan" | "was caught trying to rob their convoy / caravan" | "a thief was caught trying to rob a convoy / a caravan" |
| `pigeon-caught`, `eagle-caught` | the same, for a bird | "was caught trying to take your pigeon / eagle" | "was caught trying to take their pigeon / eagle" | "a thief was caught trying to take a pigeon / an eagle" |
| `sacked` | `Campaigns` at a sack (10 standing; the pair is at war then, so in practice no betrayal) | "sacked your colony" | "sacked their colony" | "the colony was sacked" |
| `war declared` | `Standing.declare` with the betray word | "declared war on you" | "declared war on them" | "war was declared" |
| anything else | | "broke faith with you" | "broke faith with them" | "faith was broken" |

The letter texts are the lang keys `com.colonies_at_war.betrayal.why.<victim|other|self>.<kind>`
(`war` for `war declared`). The betrayer's own letter reads "you ..." and uses `self` for the
`-caught` words ("you were caught trying to rob their caravan") and `other` for the rest ("you
robbed their caravan"). A caught thief still lowers standing, so it is still a betrayal on an
allied pair; only the wording tells it from a robbery.

**Who sees it, and what they are told.** `Terms.betrayed` writes, in one pass:

| who | told | how |
|---|---|---|
| the victim | at once | an IMPORTANT message to its online managers and a letter: "X betrayed you: it robbed your caravan. The alliance is over, and X may not offer you another for 168 hours." |
| each witness (allied with either side, or in sight) | at once | a letter (and a message if a manager is online): "X betrayed its ally Y: it ..., and you saw it. Your standing with X fell by 15." |
| the victim's own allies | the same | the same letter in the words "your ally", standing down by twice the cost |
| the betrayer | at once | a letter, "You betrayed Y: you ... Seen by: A, B." or "Nobody else saw it." |
| the war log | one line | "X betrayed its ally Y (a caravan was robbed) - seen by A, B" or "- nobody else saw it" |

**Save format.** Each pair also saves `noticeUntil` (long), `noticeBy` (int), `betrayer` (int),
`betrayedUntil` (long), `refusedBy` (int) and `refusedUntil` (long). A 0.3.0 save has none of them
and reads them as 0, which means "none": an ALLIED pair from 0.3.0 stays allied with no notice
running. Colony id 0 is never a real colony.

**Ranks (`colony/Rights`).** Acting (offer, accept, refuse, leave, stay) needs
`getPermissions().getRank(player).isColonyManager()` — the owner or an officer — and not a hostile
rank; viewing (lists, letters) needs `Action.ACCESS_HUTS`. An operator (permission 2) may act for
the colony they stand in, logged as `[caravan] op <name> acted for <colony>`. "My colony" for
`/caravan` is the colony at the player's position if they are a manager there (or an operator),
otherwise the only colony in the dimension they manage, otherwise "Stand in your colony".
`WarTableMessage` re-checks `Rights.canAct` for OFFER, ACCEPT, REFUSE, ALLY, LEAVE and STAY, on top
of the huts permission every verb needs.

**Letters (`colony/Letters`, SavedData `colonies_at_war_letters`).** Every offer, answer, notice,
end and betrayal writes a letter to each colony it concerns:
`boxes: {<colonyId>: {letters: [{t, from, key, args: [string], important}], read: {<uuid>: long}, left: {<uuid>: long}}}`
(`left` is new in 0.4.5; a 0.4.4 box has none and reads as no marks).
A letter is a lang key and text arguments, any of which that is itself a lang key (a bird's kind) is
translated when the letter is read; 0.3.0's English peace messages go in under `letters.said`. A box keeps `lettersKept` letters and drops any older than 14 × 24 hours; letters in
one box are a tick apart at least, and a player's read mark is the time of the newest letter they
have read. `/caravan letters` lists the unread letters and marks them read, as does the Mark read
button of the Allies tab's Letters page (`LETTERS_READ`); nothing else marks a letter read.

**Letters at login (0.4.5).** A login shows a manager only the letters that came while they were
away, each once. `PlayerLoggedInEvent` (`Letters.atLogin`) first drops the player's left marks in
boxes of colonies they do not manage now (`Rights.managed`; a player demoted while online would
otherwise list every letter newer than the old mark when promoted again), then lists, across the
colonies they manage and oldest first, the unread letters after the left mark: a head line, at most
8, then "and N more - /caravan letters". A box where the player has no left mark (a 0.4.4 save, a
player who has not logged in since the update, a colony they were made manager of while online)
lists nothing; its unread letters add up to one summary line, "N unread letters - /caravan letters"
(`letters.waiting`, with its English text as the translation fallback so a 0.4.4 client does not show
the raw key), shown last and not part of "and N more". Then the login gives every managed colony a
left mark: in a box with letters it moves to the newest letter, so the next login does not repeat
them; a colony with an empty or no box gets a box and a mark just below the clock, below any letter
written later. `PlayerLoggedOutEvent` (`Letters.atLogout`) drops the marks of colonies they no longer
manage and moves the marks that exist to the time of the newest letter (an empty box: just below the
clock), which is exact even when many letters were written in one tick and run ahead of the clock; it
never creates a mark, so a colony they started managing during the session shows the summary line at
the next login. The left mark is not the read mark: a login marks nothing read, and a left entry is
kept per player per managed colony. A crash or a killed server sends no logout, so the marks stay at
the last login and the next login lists the letters that came during that session once more.

The war goal `conquer` (declared at conquest depth only) makes a won campaign end the war on the
spot: `Campaigns.subjugate` writes a `Vassalage` (lord, vassal, until = now + vassalDays days,
lastDay) beside the campaigns, `Standing.subjugate` sets TRUCE until the vassalage is over and
then `truceDays` more, and the clock pays `tributeStacks` of `takeGoods(vassal)` into the lord's
warehouse once a game day (`lastDay`), logs it, tells both, and frees the vassal when the days are
up. `cannotMarch` refuses a vassal its lord. `/war release` frees one early.

## Depth

`warLevel` finally does something. `WarConfig.depth()` is 0/1/2 for skirmish/siege/conquest and
is read where it matters: `declare` refuses *raze* below siege and *conquer* below conquest,
`resolve` breaches only at siege or deeper and subjugates only at conquest, `hire` refuses below
siege, `Terms.cannotOfferPeace` refuses *vassal* below conquest. Captives are still governed by
`captives`. The default moved from skirmish to **siege**, because that is what every earlier
cut did regardless; a world whose config already says skirmish now gets a real skirmish.

## Sellswords

`Campaigns.sellswords` is a map of colony → (count, until). `hire` takes `mercenaryGold` a man
out of the warehouse (put back if short), caps at `sellswordCap` = War Room level ×
`mercenariesPerLevel`, and resets the `until` clock to `mercenaryDays`. `depart` takes them off
the map and onto the campaign: `Campaign.mercenaries`, `attack += n × SELLSWORD_WORTH (6)`,
`soldiers() = guards + mercenaries` is the horde size of an in-world siege. A win costs
`sellswordsShare`: `max(1, n/2)` stacks off the end of the plunder, never the last one. They are
not citizens: no captives, no wounds, no experience. The clock sends unused ones away when
`until` passes.

## Convoys

A campaign of kind `convoy`: `Campaigns.convoy(colony)` / `convoyTo(kingdom)` take what the
War Room's **manifest** has and the room holds — `ConvoyModule.take(stacks)`, `convoyStacks`
stacks at most (×3 to an ally) — into `plunder`, an escort of `fitGuards`, and a courier — the
first `JobDeliveryman` who is fit — into `courier`; all of them `sendOff` like a warband.
`arriveWithConvoy` delivers into the partner's warehouse and `mend`s the standing by
`convoyStanding` (a kingdom: `Kingdoms.favour`, and any reprisal it owed the colony that has not
yet marched is forgiven), then `turnHome`; home, the escort is unhurt and whatever could not be
delivered goes back to the warehouse. `Standing.convoys` counts departures per "from->to" (a
kingdom keyed by its centre) and `cannotConvoy` refuses past `convoysPerWeek`, at war, or with
one already out; nothing loaded is a reason at send time, not a closed road, so the table's
button can open the bay instead.

**Robbed on the road** (0.3.0, for Colonist Thieves). A convoy is on the road out while it is
`MARCHING` and `now < arrive` (`Campaign.onTheRoad`; the campaign tick arrives it up to a second
after `arrive`, and from then on it is not). Where it is, `whereNow`, is the straight line from
`warRoom` to `target`, as far along as `(now - departed) / (arrive - departed)` says, clamped.
`sendConvoy` writes `setOutWith`, the items it left with. `Campaigns.rob(id, maxStacks)` takes
from the end of `plunder` (the last loaded first), splitting a stack when only part of it fits,
up to `maxStacks` stacks and never past `setOutWith / 2 - robbed` items; `robbed` adds up every
theft, so a second robbery reaches no further than the first could have. `setOutWith` and `robbed`
are saved; a 0.2.2 save reads both as 0, and such a convoy counts as having set out with what it
holds (`setOut()`, pinned at the first robbery). `arriveWithConvoy` delivers what is left, and when
`robbed > 0` the war log line and the report carry the `com.colonies_at_war.convoy.robbed` note
("robbed on the road: 80 of its 160 items taken", resolved on the server, since the log keeps plain
text) and both colonies are told (`convoy.robbed_told`); a convoy that found nobody brings the rest
home as before, and one recalled after a robbery carries the note in its "was recalled" report.
`rob` answers only in the convoy's own dimension, like `convoysOnTheRoad`. Standing is never touched by any of it: the thief calls `offend` himself when his
man was caught or seen. The bridge's side is `WarBridge.convoysNear(level, at, range)` (one
`long[]` a convoy: id, sender, receiver or 0 for a kingdom, escort, stacks, x, y, z; the range is
measured flat, on x and z), `convoyCargo` (copies), `convoyEscort` (the guards, not the courier;
-1 unknown) and `robConvoy`, each failing soft to an empty answer. `tools/roadgate` proves it on
the rig.

The manifest is `ConvoyModule`, a `IPersistentModule` + `ITickingModule` + `IAltersRequiredItems`
on the War Room, and it is MineColonies' minimum stock turned into a one-off order. One
`ItemStack` line a kind, `add(kind, ±count)` under a cap of `convoyStacks × 3` stacks (a line's
stacks are `ceil(count / maxStackSize)`), `loaded(line)` off `InventoryUtils.hasBuildingEnough-
ElseCount` over the hut and its racks. `onColonyTick`: one open `Stack` request a line for the
whole shortfall (`Stack(kind, false, true, EMPTY, short, 1)`, async, matched against
`getOpenRequestsByRequestableType` by `compareItemStacksIgnoreStackSize`), cancelled when the
line is full or gone. `alterItemsToBeKept` keeps the manifest's counts in the room so a courier's
pick-up does not fetch them back. `take` extracts line by line out of `getItemHandlersFromProvider`
under the cap, merges into whole stacks, reduces the lines by what left (an empty line drops),
and calls the couriers off; `clear` does the same with nothing taken. The view carries the cap,
each line and its loaded count through `ItemStack.OPTIONAL_STREAM_CODEC` (which
`check_packets.py` now reads as a field). `WarTableMessage` `LOAD` (item id + signed count) and
`UNLOAD` change it; `/war load` and `/war unload` are the same two verbs from the chat.

**Convoys and caravans.** The rules above are unchanged in 0.4.0: a convoy is still a campaign of
kind `convoy` with its own ids (small numbers from `Campaigns.next`), its own save, the War Room's
manifest and `convoyStacks`, and it is still the only way to send goods to a Waking World
kingdom. A caravan is a separate thing (see Caravans below) with its own clock and its own ids
(`>= FIRST_ID`). What they share: the escort (`Campaigns.escortFor`, the same fit guards of the War
Room, and `Campaigns.sweep` leaves a caravan's guards alone while `Caravans.holds` them), the
robbery rule (`rob`: the last loaded first, never past half of `setOutWith`), and the bridge
(`convoysNear` lists both, `convoyCargo`, `convoyEscort` and `robConvoy` work on either id). A pair
of allies may use both; a notice running does not stop a War Room convoy between them (only the
post's trades, asks and help). The War Room's convoy tab points players at the post with a
one-line hint.

Proven in `termsgate`: three towns at conquest depth; two sellswords hired (gold out, the cap and
an empty purse refused), a war to conquer marched with them (strength counts them, the War Room
is empty of them), won — Millbrook a vassal, a truce, nobody may declare, the sellswords' stack
taken, tribute paid out of one warehouse into the other when a day passes, freed when the days
are up; war again and peace for 10 gold offered, the offerer unable to accept his own offer, a
100-gold demand refused as unpayable, 10 gold moved on acceptance with a truce and no weariness;
a white peace refused; Oakford mended past the threshold, an alliance offered and accepted,
neither able to declare; the manifest loaded three lines, capped at twelve stacks and the rest
refused, asked for from the couriers (three open requests), two lines and half the third
"delivered" and counted, the full lines' requests cancelled, a stack of torches taken under
`take(1)` with the rest left wanted, torches taken off the manifest but left in the racks; then
a convoy with two guards that carried the manifest and nothing else — the torches and the
warehouse untouched — delivered and the standing up by eight, the half line kept wanted, the bay
torn up with its request gone, the escort home unhurt, the weekly cap and the closed road at war,
the alliance broken to nothing; everything saved and read back.

## Caravans (0.4.0)

Goods between colonies, without a war. A new hut, the **Caravan Post** (`BuildingCaravanPost`,
`blockhutcaravanpost`, five levels, unlocked from the start), hires **Carters** (`JobCarter`,
Strength and Agility, the Courier's clothes and voice lines) and keeps a **bay**
(`CaravanBayModule`). Its clock is its own SavedData, `Caravans` (`colonies_at_war_caravans` in
the overworld's storage), not a kind of campaign: War Room convoys are untouched, keep their save,
and stay the only way to send to a Waking World kingdom.

| post level | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|
| carters | 1 | 1 | 2 | 2 | 3 |
| stacks a caravan (`round(table × caravanLoadPercent/100)` + Axles 0/2/4) | 4 | 6 | 9 | 12 | 16 |
| pigeons / eagles in the loft (`eagleLevel` 4, Falconry from level 2) | 1 / 0 | 1 / 0 | 2 / 0 | 2 / 1 | 3 / 2 |
| escort, at most (`caravanGuardSlots` since 0.4.1; in 0.4.0 `caravanEscortPerLevel` × level, 2 to 10) | 1 | 2 | 4 | 5 | 8 |

A colony with more than one Caravan Post uses the highest-level one for destinations, deliveries and
commands (`BuildingCaravanPost.of`).

**Loads.** A line is "here" as far as the post's racks hold its kind: the post's goods of one kind
go to that kind's lines in the order the lines were made. A trip takes what is here, never more
than the line says, up to the caravan's stacks (a bird's, for a bird); what is not here, or did not
fit, stays on the manifest for the next trip, and a new `load` of the same kind adds to that line.
The Load page counts items, not stacks ("32 of 64 items here for Millbrook"); "Ready" means the
whole manifest is here, otherwise it says "Send takes 32 of 64 items; the rest stays on the
manifest". The answers to `load` and `send` carry what is on the manifest ("1 Bread added to the
manifest for Millbrook: 8 Bread in all"). The escort line says "Guards: 4 - only 2 fit, 2 go" or
"none fit, it goes alone"; a `send` with no guards number takes as many as the post allows.

**Who may receive one.** `Caravans.cannotReach(level, mine, to)` is the one gate, and its reason
is shown as it is by the window, the commands and the packet: caravans off, no such colony,
itself, another dimension, at war, the alliance in notice, and - with `caravansToNonAllies` off -
not an ally. A gift may go to any other colony in the same dimension.

**The bay.** The convoy manifest with a destination column: `Line{to, kind (count 1), count,
purpose, ref}`, in the order the lines were made. `loaded(line)` counts the kind in the hut and
its racks (`hasBuildingEnoughElseCount`) and hands it to that kind's lines in creation order, so
goods dropped in by hand count. `add` refuses a line whole when the destination's lines would ask
for more than one caravan's stacks (the reason names the cap and the room left), and refuses past
three caravans' worth over every destination (`no.bay_full`). `onColonyTick` keeps one `Stack`
request a kind for the shortfall over all its lines and withdraws it once covered or unwanted;
`alterItemsToBeKept` keeps the counts in the post. `take(to, stacks)` extracts what has arrived,
line by line, merges it into whole stacks under the cap and reduces the lines; what has not come
stays wanted for the next caravan. Saved as `caravanBay`, each kind with a count of one and the
count beside it; a hut without the tag reads empty.

**Sending.** `Caravans.send(level, mine, post, to, guards, how)` refuses, in order: the gate
above, no built post, no carter, no carter free, nothing on the manifest, nothing
arrived (with `how` a bird, see Pigeons and eagles below). Then it takes the goods, an escort of up to `min(guards, escort max)` of the War Room's
fit guards (`Campaigns.escortFor`, the warband's own `fitGuards`), marks the guards on campaign
and writes a trip in phase `leaving`. Too few fit guards is no refusal: it goes with fewer and the
letter says so.

**The carter.** `EntityAIWorkCarter` sees his trip `leaving`: he walks to the post's `loading`
tag and swings for 60 ticks (status "loading for Millbrook"), shuts the lid, and departs - the
pack llama (`CaravanBeast`, if `caravanBeast`) comes out of the `stable` tag on a lead, he walks it
to the `road` tag, waits there up to 400 ticks for the escort to close up ("waiting for the escort
to fall in"), walks on along the bearing to the destination for up to `caravanWalkOut` blocks,
drawn back to loaded ground, waits up to 200 ticks more for the guards, and marks the trip ready.
He never sends it himself. Between trips he wanders the yard ("greasing the axles"); away, he
stands idle, like the Explorer.

**The escort on the walk out.** From the carter's first packing step, each escort guard's own
MineColonies guard AI gets one AI-blocking event at the head of its list (`ai/CaravanEscort`,
added once per AI): while his caravan is `leaving` and the carter is in his world it holds him in
the state `ESCORTING`, where he only follows the carter - three blocks behind for the first pair,
a row further for each pair after, a quicker step when more than twelve behind, up from a bench
if he was dozing. A guard who is fighting, fleeing, was just struck or has an enemy within 16
blocks is left to his own AI and falls in again after; a guard let go from the War Room meanwhile
is not held. When the caravan takes the road the clock takes the guards out of the world with the
carter; a guard still in it is handed back at `START_WORKING`.

**The clock.** Every second `Caravans.tick(server, now)`; every 30 seconds the slow pass.
- `leaving` → `out` when the carter marked it ready, or when he is not there to walk it out. A carter
  in the world is kept awake and at work (`CarterAwake`) until his caravan has left, also at night.
  The last resort, after `LEAVE_LIMIT` = 12000 ticks (ten minutes) from the order: the procession
  forms at the post's road round him, stands there for `FORM_SHOW` ticks and goes; a trip never
  leaves on paper while its carter is here. **The carter wait:** when
  the carter is hired and the post's ground is loaded but his entity is not in the world (just
  hired, just home), the trip waits for him for `CARTER_WAIT` = 600 ticks from the order, so the
  walk-out is seen; when none is hired, or the post's ground is not loaded (an owner offline: nobody
  can see it), or the 600 ticks have passed, it leaves at once on paper. `leave` sets `departed`,
  `arrive = departed + travel`, `home = arrive + travel`, takes the carter and the guards out of the
  world the Nether Worker's way (`startTravellingTo(post, 2 × travel + 2400)`, entity discarded),
  drops a guard let go from the War Room meanwhile, discards the llama, and writes the letters.
- `out` → `back` at `arrive`. Gone receiver, or at war now: the goods turn back. Otherwise they go
  into the receiver's loaded warehouses, then its post if that is loaded, then its **porch**, and
  never on the ground. An arrival with goods mends the receiver's standing toward the sender by
  `caravanStanding` (2), once per pair per 24 hours (`standingAt["from->to"]`).
- `back` → removed at `home`: `finishTravellingFor`, a respawn by the post, visible, off campaign;
  goods that came back are stored at home the same way.
- The slow pass empties each porch into a loaded warehouse or post, takes away pack llamas of no
  caravan leaving, and makes visible a carter who came back invisible on no trip.

`Campaigns.sweep` skips everybody `Caravans.holds`, so an escort is not stood down early.

**Trip time, one way.** `d` is the flat distance from the sender's post to the receiver's post,
or to its centre when it has none.

    base    = max(caravanMinimumMinutes, d / 200 × caravanMinutesPer200)      (2.0, 1.0)
    level   = 1 − caravanLevelSpeedup × (L − 1)                               (0.10: 1.0 .. 0.6)
    roads   = 0, 0.10 (Roadcraft), 0.25 (Waystations)
    minutes = max(caravanMinimumMinutes, base × level × (1 − roads));  ticks = round(minutes × 1200)

| trip | minutes | ticks |
|---|---|---|
| 200 blocks, level 1, no research | 1.0, raised to the minimum 2.0 | 2400 |
| 800 blocks, level 3, no research | 4.0 × 0.8 = 3.2 | 3840 |
| 800 blocks, level 5, Waystations | 4.0 × 0.6 × 0.75 = 1.8, raised to 2.0 | 2400 |
| 3000 blocks, level 3, Roadcraft | 15.0 × 0.8 × 0.9 = 10.8 | 12960 |

The way home takes as long again.

A bird's time is `max(birdMinimumMinutes × 1200, round(caravan ticks × speed))`: over 800 blocks
from a level 3 post a pigeon takes round(3840 × 0.35) = 1344 ticks and an eagle round(3840 × 0.25) =
960; over 200 blocks from level 1 (2400 ticks) the eagle's 600 is also the floor (0.5 minutes).

**Research** (Technology branch; the post level is the requirement, the research level its place in
the tree): Roadcraft (post level 1, roads 0.10), Axles (post 2, +2 stacks), Falconry (post 2, an
eagle from loft level 2), Waystations (post 4, research level 3 after Axles: roads 0.25 and +4
stacks). Roads and Axles are effects with a strength per level (`roads` 0.10, 0.25; `axles` 2, 4),
read by `Caravans.roads` and `Caravans.axles`.

**The bridge.** Caravan ids start at `Caravans.FIRST_ID = 1L << 40`; War Room convoy ids come
from `Campaigns.next` and never get near it, so each convoy method of `WarBridge` dispatches on
the id. `convoysNear` lists caravans on the road out (`out` and `now < arrive`) beside convoys, in
the same eight-field row - x, y, z the straight line from the post to the destination - so
an older Colonist Thieves sees caravans without knowing they are new. `convoyCargo` (copies),
`convoyEscort` and `robConvoy` work for either id; a caravan not on the road answers empty and -1.
`Caravans.rob` is `Campaigns.rob`'s rule: the last loaded first, never past half of `setOutWith`
over every robbery, and the letters at both ends say so. New: `travellersNear(level, at, range)`,
the same rows with a ninth field, the kind - 0 a War Room convoy, 1 a caravan, 2 a pigeon, 3 an
eagle (birds only here, never in `convoysNear`; a bird's escort is 0) - and `travellerKind(level, id)`:
`"convoy"`, `"caravan"`, `"pigeon"`, `"eagle"`, or `""` for an id unknown or no longer on
the road.

**Statistics.** The post records four MineColonies statistics through `StatsUtil.trackStat`, on the
sending post, named in the lang file under `com.minecolonies.coremod.gui.townhall.stats.<id>` (the
key shape the Stats tab reads): `caw_caravans_sent` and `caw_birds_sent` when a trip leaves,
`caw_items_delivered` (items, not stacks) when goods arrive, `caw_caravans_robbed` when a trip
ends robbed (a bird counts too).

**The pack llama** is persistent, invulnerable, untamed (so its chest cannot be opened), named
with `Component.empty().append(...)`, and tagged `colonies_at_war:caravan=<trip id>` in its
persistent data. It lives only while its caravan is `leaving`: one that joins the world for any
other trip - a chunk saved mid-departure, say - is refused at the door, and the slow pass takes
away any it finds. A trip gets one try at a llama: one that went (killed, unloaded) is not
replaced. A server with `spawn-animals=false` gets none, since vanilla discards every `Animal`
on its first tick there (`ServerLevel.shouldDiscardEntity`); the carter walks out alone.

**Saved.** `next`; `trips` (`id, kind, from, to, toKingdom, dim, post, dest, carter, guards,
goods, setOutWith, robbed, purpose, ref, departed, arrive, home, phase`, and the window's
`sent, travel, asked, fromName, toName`); `porch` (`"<id>"`, or `"<id>@<dimension>"` off the
overworld); `standingAt`. Every key is optional: a 0.3.0 world has none and reads as no trips.
Colony ids are per dimension, so every trip and porch keeps its dimension.

**Commands.** `/caravan status`, `/caravan trips` and `/caravan loft` (anyone who may open the colony's huts),
`/caravan load|unload <colony> <item> <count>`, `/caravan clear <colony>` and
`/caravan send <colony> [guards] [caravan|bird]` (owner or officer; guards left out = as many as
the post takes). The four that change something are `CaravanActionMessage.act`, the code the
bay's buttons reach; the packet adds the hut check, the rank check and a limit of 20 a player in
200 ticks.

Proven in `postgate`: Oakford (a level-2 War Room of four knights, a level-3 post with two
carters) and Millbrook (a warehouse, no post) 800 blocks apart and allied; 128 iron and 32 bread
loaded and counted, a line past nine stacks refused; the three trip times; a caravan with two
guards sent, the guards left alone by the sweep, the two guards walking out with the carter and
standing beside him at the end of his walk, everyone out of the world; the bridge finding it
a quarter of the way along next to a War Room convoy, by kind, robbed to exactly half; saved and
read back; delivered less the theft with standing up by two, a second caravan the same hour
mending nothing; everyone home; a caravan arriving at an unloaded Millbrook waiting on the porch
until it is loaded; one leaving an unloaded Oakford on paper; the refusals; the llama's tag; the
packet's rights and rate; the four researches.

### Short trip ids (shared with Colonist Thieves)

A caravan's or bird's id is `Caravans.FIRST_ID` (`1L << 40`) plus a world-wide sequence, so as a plain number it is 13 digits long; a War Room convoy's id is a small number. Everything a player reads or types uses one short form, the same in both mods:

- an id at or above `FIRST_ID` is shown as `c` + (id - FIRST_ID + 1): 1099511627785 is `c10`;
- an id below `FIRST_ID` is a convoy and is shown as its plain number;
- a command that takes a caravan or bird id accepts `c10`, `C10`, `#c10` and the old long number (and a plain number for a convoy).

The two conversions are `TripIds.show(long)` and `TripIds.parse(String)` (`-1` for text that is none of these). `WarBridge` is not touched; the ids it hands out are still the raw longs. No `/caravan` command takes a caravan or bird id today; `/caravan trips` and `/caravan loft` print them.

## Pigeons and eagles — the loft (0.4.0)

Small loads that should not wait for a carter go by a bird of the post's loft. A bird is a `Trip`
like a caravan's, with `kind` `pigeon` or `eagle` (the field was saved from the start), carter 0, no
guards, no beast, and phase `out` at once: there is nothing to wait for. Its id is a caravan id
(`>= FIRST_ID`), so every bridge method that works by id works on it, and a bird robbed on the road
loses up to half of what it set out with by the same rule as a caravan.

**The loft.** Nothing is saved: a post keeps `pigeons(level)` = 1, 1, 2, 2, 3 for levels 1 to 5 and
`eagles(level, falconry)` (one from `eagleLevel`, 4; two at level 5; one from level 2 with the
Falconry research), both zero when `birds` is off, and what is at home is that less the trips of
that kind still out or coming back. A bird that is away is unavailable until `home`; the count
cannot drift from the trips.

**Time.** One way a bird takes `max(birdMinimumMinutes * 1200, round(caravanTicks * speed))` ticks,
with `pigeonSpeed` 0.35 or `eagleSpeed` 0.25 of the ticks a caravan would take over the same road
(research and post level included), and is home after as long again.

**Load.** A pigeon takes one stack of at most `pigeonItems` (16) items; an eagle at most
`eagleStacks` (2) stacks. `Caravans.choose` says which bird takes it, in this order of refusals:
birds off, no post, no bird of the kind asked for, too big for every kept bird that was asked for
(the reason names the limits), every bird that fits is away (the reason says when the first is back).
A pigeon is tried before an eagle unless the verb says which.

**Sending.** `/caravan send <colony> [guards] bird` (or the bay's By bird button) takes what has
reached the post for that colony and puts it in the chosen bird: the whole manifest for that colony
has to fit it, so a big manifest is refused with the limits rather than half sent. There is no carter
to be free and no escort to find. `Caravans.BY_PIGEON` and `BY_EAGLE` ask for one kind.

**By itself.** With `helpByBird` on (default), the Market sends a complete ask or builder-help line by
a bird when `Caravans.birdFor` finds one that is home and takes it, and by caravan otherwise.
Trades always go by caravan: both halves leave together and are meant to be a weighty thing.
Letters at both ends say bird, not caravan, and the strings the Market shares are worded for either.

**What is seen.** `BirdFlight`: a vanilla `item_display` entity with the stack of the token item
`colonies_at_war:pigeon` or `:eagle` - never in anyone's inventory or the creative tab - whose model
is cubes on vanilla block textures. The Merchant bird has two poses, wings up (the plain model) and wings
down (custom model data 1); every other caravan look has its own pair and the Mantle bird a glow model too, all numbered
in `BirdLooks`. The bird wears the sending post's look (`CaravanLookModule.styleOf`) on the way out, at the landing and
on the way home. The flight swaps the two poses so the wings beat - every three or four ticks for a
pigeon, four or five for an eagle (a tick slower over the last sixth of the climb), which also glides
for 14 ticks on every fifth beat on the way out, and both slow to a flutter as they come in. A pigeon
flies 100 ticks and an eagle 130, longer than the plan's 60 so that the arc can be seen. It hops off
the perch, climbs along the bearing of the colony it is bound for on a rising arc with a drift to
either side, and is gone; if the receiving post is loaded the same flight comes in the other way with
the wings slowing, flares and settles on the perch, and likewise when the bird comes home. It is
moved every tick with the display's teleport interpolation, so the client needs nothing of ours. The
trip does not depend on any of it: the clock is the same with nobody near. A display is tagged
`colonies_at_war:bird` and, as the pack llama's strays are, one that is no flight of this run is
discarded when its chunk loads and by the slow pass. If a display cannot be made, a puff of cloud and
a wing sound are all there is. Perches are the blueprint's `perch` tags when it has any, else the top
of the hut.

**The loft tab** is `LoftModule` (nothing saved) with `LoftModuleView` and `LoftWindow`: the birds
kept and at home, what each takes, why there is no eagle yet, and every bird of the post that is
away. The bay's trips list shows birds beside caravans. `/caravan loft` is its twin.

**Config** (`birds` section): `birds`, `pigeonItems`, `eagleStacks`, `pigeonSpeed`, `eagleSpeed`,
`birdMinimumMinutes`, `eagleLevel`, and `helpByBird` among the caravans.

Proven in `birdgate` (a rig probe): the loft's counts by post level, with and without Falconry; a
pigeon sent, its display in the air swapping poses and gone at the end of its flight; the load
limits and every refusal; an ask going by bird and one too big for it by caravan; the bridge's
rows and kinds for a bird; a bird robbed to at most half; and the bird home and free again.

## The Market — trades, asks and builder help (0.4.0)

What allies do for each other with their posts. One more SavedData, `Market`
(`colonies_at_war_market` in the overworld's storage), keeps every trade and ask; the bay and the
caravans do the carrying. Ids count up from 1 and are shared by trades and asks, so
`/caravan asks accept 7` means one thing.

**Allies only.** `Market.cannotDeal(level, mine, theirs)` is the gate for all three: caravans on,
a colony that exists, not itself, the same dimension, allied, and no notice running either way.
Gifts from the bay keep `Caravans.cannotReach` and are not touched by any of this.

**A trade** is two loads that cross. `offerTrade(a, b, giveKind, give, wantKind, want)` - counts
1..4096, `give` must fit one of A's caravans and `want` one of B's, at most `tradesPerPair` (3)
open between the pair. An offer stands `tradeHours` (48). `acceptTrade` puts a line in each bay
(purpose `trade`, ref the trade's id): A's for `give` to B, B's for `want` to A. The line is
gathered like any manifest line, but asks no stack room of the gifts. On the bay's tick
(`Market.bayTick`, called from `CaravanBayModule.onColonyTick`) a trade line that is complete is
**packed**: its goods are extracted from the post into the trade (`stagedA`/`stagedB`, split into
stacks of at most 64) and the line is torn up. When both halves are packed, the Market's
one-second clock sends each half as soon as its post may dispatch (`Caravans.dispatch`, purpose
`trade`, no escort, no button). From then on neither side can call it off. Before that either side
may (`cancelTrade`), and `tradeHours` after the accept the slow pass lets it run out; packed goods
go back to their own post, then its porch (`Caravans.store`), and both sides get a letter. A pair
at war with both halves packed has both halves sent home. A half that lands - in the warehouse,
post or porch, as any caravan - sets a bit of `landed`; at 3 the trade is `done`.

**An ask** is one-sided. `ask(a, b, kind, count)`, at most `asksOpen` (5) asks and calls for help
open per asking colony. If B takes it on (`acceptAsk`), B's bay gets an `ask` line to A, and the
bay tick sends it by itself, with no escort, as soon as it is all in the post and a carter is free -
so an ally who accepted and logged off still delivers. It runs out `askHours` (48) after asking if
nobody takes it on, and again `askHours` after it was taken on if it has not left.

**Builder help** is an ask a builder made. `BuilderRequests.open(colony)` lists, for every
`AbstractBuildingStructureBuilder` of the colony, its open requests whose requestable is a
MineColonies `Stack` (others are not offered), with the item, the count, the builder's position,
the token's id and the builder's name. `postHelp` makes an ask with `to = 0` that every ally not
under notice sees, and writes each a letter; posting the same token twice is refused. The first
ally to accept takes it (the others are refused with "taken by Millbrook" and their Deals page says
so); a helper who gives up opens it to the others again. On arrival `BuilderRequests.fill` finds the
request again by token among the builder's open requests. **Still open:** the goods go into the
builder's hut (`InventoryUtils.addItemStackToProvider`, as much as fits) and the request is
overruled with what went in (`IRequestManager.overruleRequest`, what a player's "fulfil" does);
the builder takes them from his own hut. `marketgate` shows the request `COMPLETED` and 20 planks
in the hut, so this is the path that ships; the plan's warehouse fallback was not built. **Still
open, but the hut cannot take it** (its ground is not loaded because the owner is away, or it is
full): everything goes to the warehouse, post or porch, the request stays open for the couriers to
fill from there, and the letters say so (`help_wait.*`, `help_out_stores`). **Gone** (filled,
cancelled, hut gone): everything goes to the warehouse, post or porch, and the letter says where. A
call still open whose request has gone is withdrawn by the slow pass, with a letter.

**Calling off.** Every 600 ticks the slow pass looks at every dealing not yet on the road: a pair
no longer allied, or under notice, has everything between it called off, with the goods sent home
and letters both ways; trips already on the road finish. Run-out clocks are read here too.
Finished dealings are forgotten a day after they closed. A colony that is gone ends its dealings.
A trade with both halves packed is ended only when it never could go: a colony in it is gone, or
a half that has not left has lost its post (`trade_no_post`, whether the other half is still here
or already on the road); every half still here then goes home - a half whose post is gone into its
warehouse, else onto its porch - and the half on the road arrives as
any caravan does, the trade staying called off. A
trade half that turns back (the other side gone, or at war) calls the trade off the same way, so
it is never counted done.

**The Allies tab** (`AlliesModule`, nothing kept): every colony in the dimension, the 64 nearest,
each as four lines - name; a short state word (`gui.allies.word.*`, the War Table's are too long for
the row), standing and distance; what is pending (a notice and when
it ends and who gave it, an offer either way with its hours, a betrayal remembered either way,
otherwise why an alliance cannot be offered); and the road both ways with the open dealings. Up to
two buttons a row: Offer (greyed when `Terms.cannotOfferAlliance` says no, the reason then on the
third line), Accept and Refuse, Withdraw, Leave, Stay. Then a page of the last ten letters, newest
first, unread ones marked for the player looking, and Mark read. The module looks once a second
whether its colony's letters, trips or market changed, and sends the window again if so.

**The Market tab** (`MarketModule`): three pages. *Builders* - every waiting stack request, with the
builder's name and Ask allies; once asked, how it stands ("#6: asked Millbrook and Farrow - 46 h
left", then "Millbrook is gathering it"). The call keeps the allies it was passed to in `toName`. *Deals* - every trade,
ask and call for help the colony is in, the ones waiting for its answer first, each with its state
in words and Accept, Refuse, Cancel or Give up. *Propose* - pick an ally, choose Trade or Ask,
pick items from the shelf or by search (Give and Want buttons on each), set counts, and Propose;
the line beside it says why it would be refused before you press.

**Two BlockUI traps the layouts keep clear of.** A list's rows are 8 narrower than the list (the
scrollbar has the rest, and the row container clips there), so in a 168-wide list everything in a
row ends by x 158. And a text pane that is too short for its text drops whole lines without a word
(`AbstractTextElement` keeps `((int)(height / scale) + 1) / 9` lines; without `wrap` only the
first), so every pane is sized for its longest likely line.

**Commands.** `/caravan trade offer <colony> <give> <count> <want> <count>`, `/caravan trade
accept|cancel <id>`, `/caravan ask <colony> <item> <count>`, `/caravan asks [accept|cancel <id>]`,
`/caravan help list|post <n>|accept <id>|cancel <id>`, and for the Allies tab `/caravan ally
offer|accept|refuse|leave|stay <colony>` and `/caravan letters`. All of them go through
`CaravanActionMessage.actFor`, the code the buttons reach; the packet adds the hut check, the rank
check (owner or officer to act, the right to open huts for Mark read) and the rate limit.

**Saved.** `next`; `trades` (`id, a, b, giveKind, give, wantKind, want, state, until, stagedA,
stagedB, packedA, packedB, landed, closed, aName, bName`); `asks` (`id, from, to, kind, item,
count, builder, token, state, by, until, closed, fromName, toName, byName, who`). Every key is
optional; a world without the file reads as no dealings.

Proven in `marketgate`: Oakford (a level-3 post with two carters, a builder with a builder, a
warehouse), Millbrook (a level-2 post with one carter, a warehouse) and Farrow (no post), allied
to Oakford, and Ashgrove, nobody's ally. 32 iron for 32 bread offered and accepted by command, each
half packed when complete with no caravan until both are, then two caravans, nothing left held,
no calling off, both arriving and the trade done; a trade called off and one run out with the
packed iron back in the post, and an offer run out; Ashgrove refused both ways with the reason; an
ask taken on and delivered by itself; a builder's request for 20 planks listed, posted by
Oakford's officer with `/caravan help post 1`, refused a second time, taken by Millbrook, refused
to Farrow and shown to it as taken, and delivered into the builder's hut with the request
completed; a call whose request was cancelled on the road ending in the warehouse with the letter
saying so; a call for a builder whose hut is full ending in the warehouse with the request still
open; a trade with both halves packed whose post goes before either left, both halves home, and one whose
post goes after the other half set out, only the half still here going home; the
fourth trade, the sixth ask, too many items and too big a load refused; saved and
read back with 70 packed iron in two stacks; the packet's rights; a notice, then a betrayal, each
calling off the open trade and ask with the iron back home.

## Captains — one man at the head of every raid (0.3.0)

`campaign/Captains`. Every `IColonyRaidEvent` with men in the world gets one captain: the warband,
a kingdom's or a place's reprisal, MineColonies' barbarians, pirates (on the ground, by ship, drowned),
Egyptians, Norsemen and Amazons, and whatever raid another mod adds. Nothing hooks into a raid —
MineColonies' events are theirs, and a mixin into each would break every month — so twice a second
each colony's events are copied and looked at from outside, the way `RaidAlarm` finds raiders.

- **One per raid, ever.** A line per raid in the `colonies_at_war_captains` SavedData on the
  overworld, keyed `<dimension>/<colony>/<event>`, says it has had its captain; a raid with a line is
  never given another, dead captain or not. Lines go when the event leaves the colony's event map.
  An old save has no such file: an empty one.
- **Who.** The event's boss raider type (or an `IChiefMobEntity`) at once. Failing that, after 100
  ticks — a ship lands its crew a few at a time — the first (lowest entity id) ordinary melee raider:
  the event's normal raider type or an `IMeleeMobEntity`, never an archer; failing even him, anyone.
  A boss who arrives later is a soldier.
- **Name.** Lang keys, twelve a list: barbarian, pirate (the drowned too), Egyptian, Norse, Amazon,
  and plain names for a warband or an army, which are "Captain <name> of <attacker>". Picked by a
  hash of dimension, colony and event, stepped past any name a captain of another raid on the same
  colony already has. `ArmyRaidEvent.registerEntity` gives a returning captain his own name back,
  the other men "Soldier of <attacker>" (a lang key now, too).
- **Gear.** A ladder: wood/leather 0, stone/chainmail 1, iron 2, diamond 3, netherite 4. The men's
  tier is the best piece any of them has on, and men with nothing tiered count as stone. The captain
  gets a full armour set and a weapon at the men's tier + 1 (an axe for an axe-man, else a sword); a
  weapon already as good stays (MineColonies' chief sword is diamond-tier), and a bow, crossbow,
  spear or the pharaoh's scepter stays with Power I or Sharpness I. Drop chance 0 on the four
  armour slots and the main hand: his kit is not farmable. A chief's own loot table is untouched.
- **Health.** A `colonies_at_war:captain_health` modifier, `ADD_MULTIPLIED_BASE`,
  `captainExtraHealth / 100`. A modifier, not a base: MineColonies re-stats every raider on a
  reload and the warband re-stats on every registration, and both only set the base.
- **Bar.** A `ServerBossEvent`, red, progress = health, for players within 64 blocks, brought up to
  date every 10 ticks. It goes on his death, on `EntityLeaveLevelEvent` (unload, despawn, the raid's
  own clean-up) and when his event is done, cancelled or gone; it comes back on
  `EntityJoinLevelEvent`, and from the scan for a captain whose chunk came in before his colony's raids.
- **The mark.** Compound `colonies_at_war_captain` in the entity's persistent data: colony, event,
  name key, attacker name and id, raid kind, `fell`, `trophy`. It is what brings him back as himself.
- **His fall.** `LivingDeathEvent` at LOWEST, not when cancelled: one line to the colony's players,
  once (`fell`). A `DamageSourceKeys.DESPAWN` death — MineColonies' own after a long night — is no
  fall. `LivingDropsEvent`: the trophy, when the killer (the source's entity, else the kill credit)
  is a player or a citizen whose job `isGuard()`, mob loot is on, and neither the mark nor the saved
  line says it has dropped. A banner, a design per raid kind — a warband's is its colony's flag on its
  team colour — or with `captainTrophy = weapon` a copy of his main hand; named "Banner of <name>"
  or "Weapon of <name>", lore: the raid, the colony, the colony's day.

Proven headless (`tools/capgate`, NeoForge 21.1.249, MineColonies 1.1.1420): MineColonies' own
barbarian raid started through its raid manager, a warband of Ironhold and a chiefless warband of
Stonebrook at once. Each got one named captain — the chief of the first two, the first barbarian of
the third — in iron over stone-axe men (the chiefs keeping their chief swords), drop chances 0,
27/27 on a base of 13.5, 60/60 on 30, 40/40 against his men's 20, and a red bar at 1.0 that read 0.5
at half health; a chief sent to Stonebrook afterwards stayed a soldier. Killed by a fake player's
attack, each dropped exactly one named trophy with both lore lines (the colony's name, the colony's
day) and none of his armour, his bar went, a second death and a second call of the drops hook
dropped nothing, and five seconds later nobody had been promoted in his place. The gate sets
`captainTrophy` itself before each kill, so one run proves both kinds: banners from the two
chiefs, the iron axe from Stonebrook's captain. MineColonies treats a fake player's blow like the weather —
it can wound a raider, never kill him — so the gate's killing blow is `die` with the fake player's
attack as the source.

## Not in this cut

Joint war between allies; a Waystation hut (Waystations is a research only); caravans to a
Waking World kingdom (War Room convoys are still the only way there).
