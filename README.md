# Colonies at War

Walls your colony can actually build, towers your guards actually walk, a room where the
marching is decided, and a post where the caravans set out.

## The wall

MineColonies has no idea of a wall — a wall is whatever blocks a player happened to lay. So this
mod ships its own, and **a wall built out of it registers itself**: every piece tells the colony
where it stands and what tier it is, and takes itself back out when it is broken. Nothing has to
sample the ground, mistake a long barn for a rampart, or miss a wall because nobody was standing
near enough to load it.

Three tiers — **palisade**, **stone rampart**, **fortified rampart**, each with its parapet — and
the tier *is* the strength, never the skin. The parapet is deliberately knee-high rather than a
full block, so the walk stays clear for MineColonies' pathfinding: a guard who will not climb onto
his own wall is the fastest way to make the whole idea look broken.

**Who makes them.** The sawmill and the stonemason know these recipes from the start, no teaching
needed: the sawmill makes the palisade (4 oak logs and 2 sticks make 6) and the palisade parapet,
the stonemason the stone rampart, the fortified rampart and their parapets. Palisades from another
wood (spruce, birch, a modded log) you teach the sawmill by hand. A builder raising a wall gets
these blocks from the colony's own workers.

**Crafting the palisade yourself** takes any log: two columns of log, stick, log in a crafting
table (`L S L` twice) make 6. It is a 3x2 grid of its own now, so four logs in a 2x2 give vanilla's
wood blocks again.

Two numbers come out of it. **Coverage** — how much of the circle round the town has wall between
it and the outside, with a real bonus for closing the ring. And **strength** — height by tier,
measured per column, because a long stretch of two-high wall is not a tower.

Measured on a test server: a closed two-high stone ring scores **69**; the same ring raised to five
high scores **100**; knock a thirteen-block breach in it and it falls to **75**.

Wall blocks are hard but **not invincible**. A wall you cannot lose is a wall nobody attacks.

### Somebody else's wall

Registering itself is the right *default*, not the only way in. Nearly every MineColonies style
pack ships a `walls/` category, and a town ringed in Caledonia curtain wall or Nordic palisade has
built a wall by any reading of the word. So a second door: the **decoration controller** every
built decoration leaves behind is read where it stands, and if its blueprint path says walls, what
is standing inside the decoration's own corners is measured and credited — 515 wall blueprints
across 23 style packs, out of the box.

What counts is read off the blueprint's **folder**, never its name, so a moat, a fence and a hedge
— all of them shipped under `walls/` by somebody — stay out, and the promise that a long barn is
still a barn survives. Strength comes from the material, the same as ours; only the courses above
the anchor count, because a wall is not credited for the ground it stands on; and a piece is
dropped the moment it is gone. Borrowed wall counts towards the score and is deliberately **not**
patrolled: a patrol laid through the body of a three-thick foreign wall is worse than none.

## The Wall Tower

A guard post that stands *in* a wall — the walk runs through it at head height, so a rampart butted
into either side carries straight on. Its men patrol the wall itself, turning at the next tower, and
they see further than men on the ground.

It needs no mixin and fights nothing: MineColonies' own `addPatrolTarget`, `resetPatrolTargets` and
the manual patrol mode are public API, and **a wall patrol is simply a list of points laid along the
walk** — taken from the register, so the tower never looks at the world. Set the patrol mode back to
automatic and you have an ordinary guard tower; the choice stays yours.

## The War Room

A table, a map, and the people who march. It hires a garrison the way the Barracks does, with the
level deciding how many: **2, 4, 6, 9, 12**, knights and rangers in whatever mix you like.

One line matters more than it looks: **tower guards defend, War Room guards campaign.** Without it
every war strips your walls and the answer to every war is "stay home". With it, a colony that
empties its towers to march is a colony a thief can walk into.

## Find the Raiders

A research in the University's Combat tree, under *A Standing Army*, that needs a War Room. Without
it a guard finds a raider the way anyone does: by seeing him, within thirty blocks and in line of
sight, on a patrol that wanders between your own buildings — and a raid that comes in from the far
side of a big town is at the warehouse before a tower has noticed. With it, the town has an alarm.
Every three seconds of a raid, **every guard building on patrol is pointed at the raider nearest it**
through the same door MineColonies' guards use to call each other, and **every idle or napping guard
with a raider within reach is set on him at once**, the way a citizen's cry for help sets him on an
attacker. A guard still on his way runs. Nothing here is a new AI — it is the information the guards
were missing, handed to code that already knew what to do with it.

A guard told to **stand** somewhere keeps his ground and answers only within his own reach — with one
exception: **a raider who has got behind him**, nearer the Town Hall than his post, is his. His post
and a rally are moved onto that raider until nobody is behind him, then put back where they were.
That is how the alarm meets Colonist Errands' defensive line: the line stands, and whatever slips
through it is hunted. A guard told to **follow** stays with you, and a rallying banner on a patrol
still wins: your orders, kept. It works on every raid — barbarians, pirates, a neighbour's warband,
a kingdom's reprisal. Off switch: `findTheRaiders`.

### Hue and Cry

The second bell, a research under *Find the Raiders*: posted guards leave their posts for any
raider within forty-eight blocks of them, not only for one that has got behind them — and go
back when he is dead. Costs two bells and eight iron.

## Named captains

Every raid on a colony is led by somebody. MineColonies' barbarians, pirates, Egyptians, Norsemen,
Amazons and drowned pirates, a neighbour's warband and a kingdom's men all bring **one captain** a
raid: the raid's chief when it brought one, otherwise its first fighting man, promoted. He has a
name — *Thrain Skullsplitter*, *Red Nell Tasker*, *Captain Aldric of Ironhold* — and the town is told
when he takes the field ("Thrain Skullsplitter leads the barbarian raid against Ironhold!") and
again when he falls. He wears a full set of armour and carries a weapon a tier above the best his
men have (none of it ever drops: a captain is not a mine), double the health the raid gave him, and anybody
within 64 blocks of him sees a red bar with his name and how much of him is left. A chief who turns
up after a captain has been made stays a soldier, and a raid whose captain is dead does not get
another.

Kill him — a player or any colony guard — and he leaves **a trophy**, once: the banner of his raid,
named for him, saying which raid on which colony and on what day of the colony he fell (a warband's
banner is its own colony's flag). A server that would rather hand out his weapon says so. He comes
back from a restart as himself, bar and all.

Config, the `captains` block: `captains` (on/off), `captainExtraHealth` (percent, 100),
`captainBossBar`, `captainTrophy` (`banner` or `weapon`).

## The Explorer, and expeditions

The one person in the War Room who goes out to look rather than to fight. Hire an **Explorer**
there (one; Adaptability and Agility) and send him on an **expedition**: pick a kind of country —
forest, jungle, taiga, desert, savanna, swamp, snow, mountains, ocean, beach, river, badlands,
mushroom fields, a cherry grove, the caves — or an exact biome, pick how hard the trip should be
(easy, normal, hard, deadly), pick how many of the War Room's guards go with him, and he goes.
The country round the colony is read off the world's own noise every sixty-four blocks, so the
table knows what is within reach and how far, and nothing is loaded to ask.

What comes home is two things. The **land's** goods come from a loot table per kind of country in
the datapack (`expedition/forest`, `expedition/jungle`, …), so a pack can say what its own forests
are worth. The **beasts'** goods come from the biome itself: the men kill a handful of whatever
that biome's spawn lists say lives there, hostile and not, and each kill rolls that creature's real
loot table — a zombie's rotten flesh, a skeleton's bones, a cow's leather, a sheep's wool — and the
report names them: *killed 3 Zombies, 2 Spiders, 4 Cows*. Nobody is spawned for it. A harder trip
means more of both and more danger: the party (10 + guards ×5 + the Explorer's Adaptability)
against the country (difficulty ×6 + what it met), with luck the size of the fight. Driven off, they drop
half of it and come home hurt; even a trip that went well wears the men down by how hard it was.
Everyone who went learns from it.

`/war biomes` lists what is within reach, `/war explore <kind> [easy|normal|hard|deadly] [guards]`
sends him, `/war campaigns` shows him out. Config block `expeditions`: `expeditions`,
`expeditionRange`, `exploreMinutesPerLevel`, `expeditionRolls`.

## The table

Three tabs in the War Room window do what the commands do, so none of this needs the chat. **The
war table** lists everything a warband could march on — colonies, kingdoms, the nearest camp and
village — nearest first, with distance, direction, strength and standing, a *March* button lit only
when the men could actually go and the reason in small print when they could not. For a colony you
are not at war with, that first button is the alliance's instead: *Ally* when one may be offered,
*Leave* for an ally, *Stay* while your own notice runs. A second button is for whatever else there
is to do with that neighbour: *Peace* while at war, *Accept* or *Withdraw* while an offer is on the
table, *Convoy* the rest of the time. Above them a button for how many go, *Recall*, *Ransom*, *Hire* (a sellsword a
press), the warband out, the men held or the sellswords waiting, and the last lines of the war
log. **Expeditions** shows
the Explorer, every kind of country within reach with the biome found and how far, a difficulty
button, a guards button, and *Go* beside each. **The convoy** is the loading bay: the manifest,
what has come, and the shelf to fill it from. Every press is re-checked on the server. And the red
**?** every MineColonies hut has is on the War Room and the Wall Tower too — the same book, with
pages of its own.

## Standing, and war

**Standing falls only when somebody is caught.** There is no drift, no proximity, no tick that
decides two neighbours must dislike each other. The only way down is something being done and the
victim knowing who did it.

**War is never declared by the game.** Low standing unlocks the choice; a person makes it. The war
is declared for a goal — **plunder**, **raze** or **conquer** — that decides what the victor may
take. `/war declare` is the entry point, and nothing in the mod calls it.

**Neither is peace.** Peace is a negotiation: one side puts terms on the table and the other
accepts or refuses them, by hand, within `offerDays`. The terms are a **white** peace, **tribute**
(gold from the other side), **pay** (gold to them) or their **vassalage**. Accepting does all of
it at once — the gold changes warehouses, every man held on either side goes home (a prisoner
exchange), a truce holds for `truceDays` and the war weariness on both sides is gone, because
that was the point. `/war offer <colony> [white|tribute <gold>|pay <gold>|vassal]`, `/war accept
<colony>`, `/war refuse <colony>`; `/war peace <colony>` offers a white peace. An offer nobody
answers lapses.

**Nor is an alliance.** An alliance is something two colonies agree on, not something standing
earns. Any two colonies that are not at war, are not lord and vassal and are not allied already may
offer each other one, at any standing; a truce is no bar. One side offers, the other accepts or
refuses within `allyOfferHours` (48, hours of server time), and accepting lifts standing to at
least `allyThreshold` (40). Then neither may declare on the other, convoys between them carry three
times the goods, and the Caravan Post's trades, asks and builder help are open to them (see
*Caravans*). A colony whose offer was refused waits 12 hours before it offers again. A server that
wants the old rule, warm standing only, sets `allianceNeedsWarm`.
`/caravan ally offer|accept|refuse <colony>`, or *Ally* on the War Table; `/war ally <colony>`,
`/war accept`, `/war refuse` are the operators' twins.

**Leaving takes notice.** *Leave* on the War Table, `/caravan ally leave <colony>` or `/war break
<colony>` gives 24 hours of notice (`allianceNoticeHours`). Until it runs out the two are still
allies, for good and for ill. The side that gave notice may take it back with *Stay* or `/caravan
ally stay <colony>`. When it runs out, the alliance ends by itself, at peace and at standing 0,
whether anybody is looking or not. The hours are hours of server time: they count only while the
server runs, so a night with the server off does not use them up.

**Betrayal.** Wronging an ally betrays it: anything that lowers standing between two allies (a
thief caught robbing an ally's caravan, say) or a war declared on one. The alliance ends at once,
with no notice, and the pair is tense at standing -40, so the victim may declare war. The victim
remembers for a week (`betrayalMemoryHours`, 168): until then the betrayer may not offer it another
alliance, though the victim may still offer one to the betrayer. A betrayal is seen. Every colony
allied with either side, and every colony within 1500 blocks of either one (`betrayalSightBlocks`),
is a witness, and thinks less of the betrayer: 15 standing for a witness, 30 for the victim's own
allies (`betrayalWitnessCost`). The victim hears at once, the witnesses get a letter, and the
betrayer gets a letter that names who saw it. Declaring war on an ally needs the extra word:
`/war declare <colony> <goal> betray`. The War Table never offers it.

**Letters.** Every offer, answer, notice, end of an alliance and betrayal writes a letter to each
colony it concerns, so an owner who was away reads it when they come back. A manager who logs in is
shown their unread letters (eight at most). `/caravan letters` lists them and marks them read. A
colony keeps 30 letters (`lettersKept`) and none older than two weeks.

**Ranks.** `/caravan` is open to every player, and checks MineColonies' ranks: to offer, accept,
refuse, leave or stay, you must be the owner or an officer of the colony. `/caravan ally list`
shows your allies, any notice and any betrayal remembered.

### Depth

`warLevel` in the server config says how far a war may go, and the rest of the mod obeys it:

- **skirmish** — a warband marches and a battle is fought, in the world or as a number, and the
  winner carries off plunder; but no wall is breached, nobody is taken, no sellswords are for
  hire, and peace is a white peace or gold. The goals *raze* and *conquer* are refused.
- **siege** (the default) — breaches, captives and ransom, sellswords.
- **conquest** — all of that, and the goal *conquer*: a town overrun becomes the victor's
  **vassal** for `vassalDays`. The war is over at once (a truce), the vassal pays `tributeStacks`
  of goods out of its warehouse to its lord every day, cannot march on him, and is its own again
  when the days are up or its lord releases it (`/war release`). Vassalage can also be a term of
  peace. Nobody's colony changes hands: a vassal is still yours, it just pays.

### Sellswords

At siege depth or deeper the War Room hires **sellswords** — `mercenaryGold` a man, out of the
warehouse, up to `mercenariesPerLevel` times the War Room's level. They wait `mercenaryDays` for
the next warband and go with it, counted in its strength (six a man) and, in a raid fought in the
world, standing on the field beside the guards; they are not citizens, they cannot be held
captive, and they take a share of the plunder — a stack for every two of them. `/war hire
[count]`, or *Hire* on the table.

### Convoys

Goods to another colony, or a Waking World kingdom, with an escort — and the goods are chosen,
not grabbed. The War Room's **convoy tab** holds a manifest: pick the items and how many (a stack
a press, out of a search over everything there is, or the usual goods when nothing is typed), and
the room asks the colony for them the way a hut asks for its minimum stock — a courier brings them
from the warehouse into the War Room's racks, or you carry them over yourself; the tab says what
has come, and what is on the manifest is kept there, out of the couriers' own pick-ups. Then
*Convoy* beside a neighbour on the war table sends what has arrived, with as many War Room guards
as you choose and a courier from the warehouse when one is free — with nothing loaded, the button
opens the bay instead. A convoy takes only the manifest — the knights' swords in the same racks
stay — at most `convoyStacks` stacks, three times that to an ally. It walks the map like a warband
and, arriving, puts the goods in the partner's warehouse and earns `convoyStanding` with them —
the one way standing rises that costs something, takes time, and could be interfered with. Goods
for a neighbour can also go by the Caravan Post (see *Caravans* below), with no War Room needed; a
convoy is still the only way to a kingdom. At most `convoysPerWeek` to the same partner. To a kingdom it is a gift that also pays a debt: a reprisal
the kingdom owed you and had not yet sent is forgiven. No road while at war. `/war load <item>
[count]`, `/war unload [item] [count]`, `/war convoy <colony> [guards]`, `/war convoy at <x> <z>
[guards]`, or the convoy tab and *Convoy* on the table.

## Caravans

A war is not the only reason to send goods to a neighbour. The **Caravan Post** is a hut, in
MineColonies' huts tab from the start, that sends a colony's goods to other colonies and takes
theirs in. It has five levels. It looks like a trading post: a timber hall, covered wagons in a
cobbled yard, a dovecote tower and, at level 5, a gatehouse over the road out.

![The Caravan Post at level 5](docs/renders/caravanpost-level5.png)

### The post and the carter

The post hires a **Carter**: one at levels 1 and 2, two at levels 3 and 4, three at level 5. It
has racks for the goods (2, 3, 4, 6 and 8 by level). A caravan carries **4, 6, 9, 12 or 16 stacks**
by the post's level. Besides MineColonies' usual tabs, the post's window has **Carters** (to hire
them), **Caravans** (the Load page and the Road page), **Allies**, **Market**, **Loft**, **Stats**,
**Guards** (see *The Guards tab*) and **Wagon** (see *Supporter looks*).

On the Load page, pick a neighbour with the arrows. The page shows how far it is and how many
minutes the road takes each way. Then put goods on its manifest from the shelf, a stack a press,
or search for anything. The couriers bring the goods from the warehouse to the post. You may drop
goods into the post's racks yourself too. One neighbour's lines may not ask for more than one
caravan carries, and the post holds three caravans' worth in all.

### Trips

**Send** goes as soon as something for that neighbour is in the post and a carter is free. It
takes what has arrived, up to the caravan's load. What has not arrived stays on the manifest for
the next trip. When Send is grey, the line beside it says why.

You choose how many guards go with it, up to the post's guard slots (see *The Guards tab* below).
They are the caravan's escort. If fewer are fit, it goes with fewer, and the page says so. (Leave
the number out of `/caravan send` and it sends as many as the post allows.) The carter packs the
goods while the guards come over from their posts. Then he leads the caravan out to the road, the
escort falls in behind him, and they walk out. A level 1 post sends a **pack llama**; from level 2
it sends a **wagon** (see *The wagon*). Both are only for the eye: they cannot be opened or hurt,
and the goods do not ride in them. When the post has a carter who has just been hired or has just
come home, the caravan waits up to 30 seconds for him, so you see him walk it out. After that, the
carter and the escort leave the world and the caravan is on the road.

**How long it takes.** One way, a trip takes a minute for every 200 blocks, never less than two
minutes. Each level of the post after the first takes a tenth off. The research *Roadcraft* takes
a tenth off the whole trip, and *Waystations* a quarter in its place. The way home takes as long again.

| Distance | Level 1 | Level 3 | Level 5 |
|---|---|---|---|
| 200 blocks | 2 min | 2 min | 2 min |
| 800 blocks | 4 min | 3.2 min | 2.4 min |
| 3000 blocks | 15 min | 12 min | 9 min |

These are one way, with no research. With Waystations, 800 blocks from a level 5 post still takes
the two minutes, because that is the least a trip may take.

While a caravan is out, the Road page shows it: where it goes, when it is due, its escort, and
whether thieves had it. **Colonist Thieves** can rob a caravan on the road, of up to half of what
it set out with, and never more.

**Research.** In the Technology branch, each needing a Caravan Post: *Roadcraft* (post level 1)
and *Waystations* (post level 4, after Axles) make trips shorter. *Axles* (post level 2) add two
stacks to every caravan, and Waystations make it four. *Falconry* (post level 2) gives the loft an
eagle early. Three more look after the road itself, each needing post level 3:

| Research | After | Cost | Effect |
|---|---|---|---|
| *Escort Drill* (research level 2) | Roadcraft | 4 shields, 32 arrows | Every guard of a caravan counts a quarter more (x1.25) in an ambush. |
| *Field Medicine* (research level 3) | Escort Drill | 16 paper, 8 glistering melon slices | A wounded guard of a Caravan Post heals twice as fast while he rests at home. |
| *Lookouts* (research level 3) | Axles | 2 spyglasses, 16 torches | An ambush is 30 percent less likely (8 percent becomes 5.6). Nothing else about it changes. |

The effects are read from the sending colony's research at the moment they apply. A study finished
while a caravan is on the road counts from the next roll.

### The wagon

From post level 2 the caravan leaves town as a real **wagon** pulled by animals, not a llama: a
donkey pulling a two-wheeled cart at level 2, a horse at level 3, and a pair of horses at levels 4
and 5. Each level's wagon is bigger and better kept than the last (the copper on it ages from bright
to green with the post's own). The wagon follows the animals, its wheels turn while it moves, and it
is gone when the caravan is on the road. It is for the eye only: the same speed, load and guards in
every look. `caravanWagons` off keeps the llama at every level. The wagon needs `caravanBeast` on;
on a server with animals off the carter draws the wagon himself.

![The Merchant wagon, levels 2 to 5](docs/renders/wagon-sheet.png)

The Merchant wagon is the look everyone has. Supporters have more (see *Supporter looks*).

### The Guards tab

Like MineColonies' mine, the Caravan Post has a **Guards** tab. Assign the colony's guards to the
post, one by one. Any citizen with a guard job in any guard building of the colony (a guard tower, a
barracks tower, the War Room, a wall tower) can be assigned. A guard belongs to at most one post:
assigning him to another moves him. The tab lists the colony's guards with their hut, level and
state (at home, on a caravan, wounded, away) and Assign or Unassign beside each.

| Post level | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|
| Guard slots | 1 | 2 | 4 | 5 | 8 |

An assigned guard does his own job between trips and rides with every caravan of the post as its
escort, leaving the world with the carter and coming back with him. Only the fit ones go. If the post
has **no guard assigned at all**, the War Room lends its fit guards as in 0.4.0, up to the slots.
Caravans a trade, an ask or a call for help sends take the assigned guards too. If the post is
lowered below the number assigned, nobody is sent away, but no new guard fits until there is room.
`caravanGuardSlots` changes the numbers. Commands: `/caravan guards`, `/caravan guards assign
<citizen> [post]` and `/caravan guards unassign <citizen> [post]`.

![The Guards tab](docs/renders/guards-tab-2026-12-11.png)

### Ambushes and wounds

Bandits may stop a caravan on a long road, even where Colonist Thieves is not installed. Only a trip
that takes at least `caravanAmbushMinMinutes` (6 minutes one way) can be ambushed, and such a trip
is ambushed with a chance of `caravanAmbushChance` percent (8 by default). It is decided when the caravan leaves, and the ambush happens
somewhere between a quarter and three quarters of the way out. Birds and War Room convoys are never
ambushed. Nothing is drawn in the world: the fight is worked out.

- The bandits are 2 to 5 strong, and one stronger for every full 1000 blocks of the route.
- Each guard of the escort counts 1, plus a tenth of his combat skill (the mean of his Adaptability
  and the better of his Strength and Agility), times 1.25 with *Escort Drill*.
- An escort at least as strong **drives the bandits off**: nothing is lost, and each guard has one
  chance in five to come home wounded.
- A weaker escort, or none, **loses goods** the way a robbery does (up to half of what it set out
  with), and every guard comes home wounded. With `caravanGuardsCanDie` on, such a guard dies one
  time in four; off (the default), no guard is ever lost to bandits.
- A wounded guard comes home with about 40 percent of his health and rests until he has healed; the
  Guards tab shows him as wounded. *Field Medicine* heals him twice as fast.
- The colony gets a letter about the ambush (driven off or goods lost, who was wounded), and the war
  log gets a line.

### Supporter looks

Supporters of Lovkar's mods may give their colony's wagons another look. It is **cosmetic only**:
the same wagon, animals, speed, load and guards in every look. Pick it on the post's **Wagon** tab
or with `/caravan wagon <look>`.

| Look | Who has it |
|---|---|
| Merchant | Everyone |
| Country | Waker and up |
| Painted | Waker and up |
| Mantle | Colossus and up |

A Discord server booster counts as Waker. The colony owner's tier is the one that counts. The server
checks it when the choice is made and again every time a wagon is made: if the owner is no longer
listed, the wagons are Merchant wagons again and the choice is kept for when they are. The post's
messenger birds wear the same look as its wagons: a wood pigeon and a golden eagle for Country, a
white dove and a Steller's sea eagle for Painted, and ink-black birds with glowing eyes for Mantle.

![The Country wagon](docs/renders/wagon-a-sheet.png)
![The Painted wagon](docs/renders/wagon-c-sheet.png)

**What the mod reads.** With `supporterLooks` on, the server (never a client) asks
`supporters.lovkarsquid.com` for its list when it starts and every 10 minutes, off the game thread.
The list holds a salted hash of each listed player's UUID and a tier, never a name, so it can answer
"is this UUID listed" and nothing else. Nothing about it is sent to players; the only trace in the
world is which look the server picked. If the service cannot be reached, nobody is a supporter and
nothing breaks. With `supporterLooks` off nothing is read and every wagon is a Merchant wagon.

**The Mantle wagon.** Mantle's cloak on wheels, and the one wagon that moves: a near-black and
deep-teal hood with two pale eyes in the dark under the brim, tentacles under the hem, dark wheels,
and light only from its eyes, its seams and, from level 4, rows of small code screens along its
sides (ten a side at level 5, where the eyes also show on a screen now and then). While the caravan
leaves town:

- the tentacles sway; every 17 to 24 seconds the right front tentacle (levels 4 and 5) reaches out
  and up, looks round and draws back, with a quiet click;
- the eyes breathe and blink, one after the other, every 6 to 10 seconds;
- the wheels turn with the distance rolled and stand when the wagon stands;
- three particles of the mod's own, drawn on the client: mint motes drifting round the hood (every
  level), code glyphs rising from the screens (levels 4 and 5) and a thin ring that rises and widens
  above the hood every 6 to 8 seconds (level 5), with now and then a spark at a screen. At most six
  a second per wagon, and only players near it see them.

`caravanWagonEffects` sets how much of that happens: `all` (the default), `calm` (it moves, with no
particles or sounds) or `off` (it stands still as one model).

![The Mantle wagon, levels 2 to 5](docs/renders/wagon-mantle-sheet.png)
![The Mantle wagon at night](docs/renders/wagon-mantle-night.png)
![The Mantle wagon, moving](docs/renders/wagon-mantle.gif)

### Birds

The post's **loft** keeps messenger birds for small loads that should not wait for a carter. It
has **pigeons** from level 1 (1, 1, 2, 2 and 3 by level) and an **eagle** from level 4 (two at level
5), or from level 2 with Falconry. A pigeon carries one stack of up to 16 items. An eagle carries
two stacks. A bird needs no carter and no escort. It flies as soon as the goods are in the post,
and it is home again after as long. A pigeon takes about a third of a caravan's time, an eagle a
quarter, never under half a minute. Use **By bird** on the Load page, or `/caravan send <colony>
bird`. You see the bird hop off the loft and fly away towards the colony, and land on the other
loft if that colony is loaded. A bird can be robbed on the road like a caravan can.

![A pigeon](docs/screenshots/2026-12-10-c5-bird-pigeon.png)
![An eagle](docs/screenshots/2026-12-10-c5-bird-eagle.png)

### Trade, asks and builder help

These are between **allies**, and they stop while either side has given notice.

- **Trade.** Offer an ally so many of one thing for so many of another (Market tab, or
  `/caravan trade offer <colony> <item> <count> <item> <count>`). When they accept, each post
  gathers its own half. A half that is complete is **packed**: it leaves the post and the trade
  holds it. When both halves are packed, both caravans set out and nobody can call it off. Until
  then either side may cancel, and the packed goods go home. So a trade cannot be cheated, and it
  cannot be left half done. An offer stands 48 hours, and a trade must be packed within 48 hours of
  being accepted. At most three trades are open between two colonies.
- **Ask.** Ask an ally for goods (`/caravan ask <colony> <item> <count>`). If they take it on, their
  post gathers the goods and sends them by itself when they are all there.
- **Builder help.** The Market tab's first page lists what your builders are waiting for. Press
  **Ask allies**, and every ally not under notice hears of it. The first one to take it on sends
  the goods. When they arrive while the builder still waits, they go straight into his hut.
- A colony may have five asks and calls for help open. The **Deals** page and `/caravan asks`
  list every trade, ask and call you are in, with what you can do about each.
- Small asks and calls go by bird by themselves when a bird is home and the goods fit. Trades
  always go by caravan.

### What arrives where

The goods go into the receiving colony's **warehouse**. If it is full, or not loaded, they go into
its **Caravan Post**. If that is not possible either, they wait on the post's **porch** until there
is room. Goods are never dropped on the ground. When a builder no longer waits for the goods of a
call, they go to the warehouse, the post or the porch the same way, and the letter says which.
When goods arrive, the receiver thinks a little better of the sender: 2 standing, once a day for
each pair. A caravan that finds the other colony at war with it turns back and brings the goods
home.

Gifts may go to any colony in the same dimension that is not at war with you. A server may allow
allies only (`caravansToNonAllies`). War Room convoys are still the only way to a kingdom.

### Letters, short numbers and statistics

Both colonies get a **letter** for every caravan, bird, trade, ask and call: when it leaves, when
it arrives, when it is robbed or turned back. Letters are kept for owners who were away. The
Allies tab shows the last ten, and `/caravan letters` lists them.

A caravan or a bird has a short number: **c10**, not a 13-digit one. `/caravan trips` and
`/caravan loft` show it. A War Room convoy keeps its plain number.

The **Stats** tab of the post counts caravans sent, birds sent, items delivered and caravans and
birds robbed.

Every button of the post has a command twin: `/caravan status`, `trips`, `loft`, `load`, `unload`,
`clear`, `send`, `ally ...`, `trade ...`, `ask`, `asks`, `help ...` and `letters`.

## The campaign

Once a war is declared, the War Room's guards can **march**. They leave the world the way the
Nether Worker does, walk the map at a minute per 200 blocks (three minutes at the least), and what
happens at the other end depends on who is there:

- **Somebody is watching the town** — a real raid. The warband stands in the defender's Town Hall
  beside any barbarian horde, raises the same boss bar ("Warband of Ironhold — from the north"),
  and is fought by the same guards. Its soldiers are MineColonies raider mobs statted from the
  **attacking** colony's men, not from the defender's raid level, and carry the attacker's name;
  one of them is its captain, *Captain Aldric of Ironhold*, with his colony's flag for a trophy.
  Half of them still standing when the siege's time is up — the next nightfall, by default — is a
  town overrun; fewer is a defence that held.
- **Nobody is** — a number: the warband's strength against the town's, with luck the size of the
  fight. The same numbers Colonist Thieves shows as "an army against 400".

The victor takes what the war was declared for. **Plunder** rolls a loot table by the town's wealth
and the margin and carries it home to the warehouse; **raze** knocks a breach in the wall nearest
the road the army came by (the Builder repairs it). Defeat sends the men home hurt. Marching eats
two rations a man out of the warehouse — short of food they still go, hungry, at three quarters
strength — and every campaign adds weariness to both towns; above 60 the men refuse, peace clears
it. All of it is written in the war log.

`/war march <colony> [guards]`, `/war march at <x> <z> [guards]` (whatever stands there),
`/war targets` (everything a warband could march on, with distance and strength), `/war recall`
(only while they are still on the road), `/war ransom`, `/war campaigns`, `/war log [lines]`.

### Kingdoms

With **The Waking World** installed a warband can march on one of its kingdoms — the war a
single player can actually have. No declaration: a kingdom is nobody's. At its gate the fight is
always a number, the warband against the keep's garrison, engines and arcs of wall as the kingdom
keeps them (the same figures Colonist Thieves shows). Win or lose, the kingdom now hates the
colony's owner — its guards turn on him within reach, its traders refuse him, its king will not see
him — and its standing with him falls; a sack costs twice as much and carries off the keep's gold.

**And the kingdom strikes back.** Some days after an attack its men come to the colony: a real
raid at the walls, led by a captain of the kingdom's, fought by the colony's guards, the next time somebody is there — more of them
and sooner after a sack, forgotten if nobody is home for a week. If they have their way they carry
goods out of the warehouse and break the wall. `/war campaigns` says when they are due.

Config: `marchOnKingdoms`, `kingdomStandingCost`, `kingdomsStrikeBack`, `reprisalDays`.

### Camps and villages

A warband can also march on what is nobody's: a raider camp (MineColonies' barbarian, amazon and
desert camps, the pirate ship, a pillager outpost) or a village. A camp overrun is **cleared** —
its spawners smashed, the one thing a warband changes in the world for good — and yields the
raiders' goods; a village only loses what the men carry off. `/war targets` names the nearest of
each, by the structure's own name; what counts as which is the structure tags
`#colonies_at_war:camp` and `:village`, so a datapack can add any structure. Config: `marchOnCamps`.

Other mods' camps and villages are targets too, when those mods are installed. None of them is
needed and none is a dependency:

- **Kings & Monsters**: the ogre outposts and the Ogre King's fort (camps).
- **IFC-Integrations**: the goblin camp (a camp) and the dwarf village (a village).
- **Valarian Conquest**: the bandit camp, the bandit ruins, the tent camps, the neutral outpost and
  every faction's outpost and castle (camps).
- **Kobolds**: the kobold den (a village).
- **Guard Villagers**: its guards defend their village, 12 each by default (`villageGuardWeight`;
  an iron golem is 15, a villager 2). A warband that fights them loses men to them: its sellswords
  die, its own guards come home carried.

**And they strike back.** Some days after an attack, won or lost, a camp's or a village's survivors
come to the colony the way a kingdom's men do: "Raiders of the Pillager Outpost" or "Militia of the
Village", led by a captain of their own, more of them the harder the place was hit (spawners
smashed, plunder carried off, guards fallen), sooner after a sack, forgotten if nobody is home for a
week. Where Guard Villagers' guards lived through it, they lead their village's militia, in iron
with shields. `/war targets` and the War Table say what is owed. Config: `placesStrikeBack`,
`reprisalDays`.

### Veterans, and the men who fell

Every guard who fought earns experience on his guard job's skills when he is home — half again
for a victory — so a warband that has been out is worth more (`campaignExperience`). And nobody
dies at this depth: the men who fell in a lost fight are **held** by the colony or kingdom that
beat them, up to half the warband, until a ransom is paid — `/war ransom`, `ransomGold` a head out
of the warehouse, and a colony that holds them gets the gold — or they are let go after
`ransomDays`. `/war campaigns` lists who is held and what he costs. Config: `captives`.

## Config

The server config is `colonies_at_war-server.toml` in the world's `serverconfig` folder. Every key of the mod is here, with its default and what it accepts. Hours are hours of server time (72,000 ticks of the overworld's game time); days are game days.

**The `war` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `warLevel` | `siege` | skirmish, siege, conquest | How far a war may go: `skirmish`, `siege` or `conquest`. |
| `wallsCanBreak` | on |  | Raiders and warbands may break wall blocks. |
| `warThreshold` | -40 | -100 to 0 | Standing at or below which declaring war unlocks. |
| `countStylePackWalls` | on |  | Walls from other style packs count for the wall score. |
| `extraWallFolders` | (empty) |  | Extra blueprint folder names (comma separated) that mean "wall". |
| `findTheRaiders` | on |  | What the Find the Raiders research does; off leaves it doing nothing. |

**The `campaigns` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `siegeInWorld` | on |  | A warband that finds somebody watching is fought as a real raid. |
| `armyLook` | `barbarian` | barbarian, norsemen, pirate, amazon | What a warband looks like: `barbarian`, `norsemen`, `pirate` or `amazon`. |
| `siegeNights` | 1 | 1 to 3 | Nights a warband stays at the walls before the fight is decided. |
| `marchMinutesPer200Blocks` | 1.0 | 0.1 to 30.0 | Minutes a warband needs per 200 blocks, each way. |
| `marchMinimumMinutes` | 3.0 | 0.1 to 60.0 | The shortest march, in minutes. |
| `plunderRolls` | 3 | 1 to 12 | Rolls of the plunder table for a decisive victory over a poor town. |
| `rationsPerGuard` | 2 | 0 to 16 | Food taken from the warehouse per guard when a warband musters. |
| `marchOnKingdoms` | on |  | A warband may march on a Waking World kingdom. |
| `kingdomStandingCost` | 10 | 0 to 50 | Standing a kingdom loses toward the player for an attack (twice for a sack). |
| `captives` | on |  | Men who fell in a lost fight are held, up to half the warband. |
| `ransomGold` | 4 | 0 to 64 | Gold ingots a held man costs to buy back. |
| `ransomDays` | 3 | 1 to 30 | Days a held man is kept before he is let go. |
| `campaignExperience` | 20 | 0 to 200 | Experience each guard earns when the warband is home. |
| `marchOnCamps` | on |  | A warband may march on a raider camp or a village. |
| `villageGuardWeight` | 12 | 0 to 60 | What one of Guard Villagers' guards adds to a village's defence. |
| `kingdomsStrikeBack` | on |  | A kingdom that was marched on sends a raid later. |
| `placesStrikeBack` | on |  | A camp or village that was marched on sends a raid later. |
| `reprisalDays` | 2 | 1 to 14 | Days until a kingdom's, camp's or village's men arrive (half after a sack). |
| `truceDays` | 7 | 1 to 60 | Days a truce holds after a peace. |
| `offerDays` | 2 | 1 to 30 | Days a peace offer stands before it lapses. |
| `mercenaryGold` | 3 | 0 to 64 | Gold ingots a sellsword costs for one campaign. |
| `mercenariesPerLevel` | 2 | 0 to 10 | Sellswords a War Room may keep, per War Room level. |
| `mercenaryDays` | 3 | 1 to 30 | Days sellswords wait for a campaign. |
| `vassalDays` | 7 | 1 to 60 | Days a conquered town stays a vassal. |
| `tributeStacks` | 2 | 0 to 12 | Stacks of goods a vassal pays its lord every day. |
| `allyThreshold` | 40 | 0 to 100 | Standing that accepting an alliance lifts a pair to, at least; with `allianceNeedsWarm`, also the standing that unlocks the offer. |

**The `alliances` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `allianceNeedsWarm` | off |  | Only warm standing unlocks an alliance offer (the 0.3.0 rule). |
| `allyOfferHours` | 48 | 1 to 336 | Hours an alliance offer stands. |
| `allyOfferCooldownHours` | 12 | 0 to 168 | Hours before a refused colony may offer the same colony again. |
| `allianceNoticeHours` | 24 | 0 to 336 | Hours of notice before an alliance one side leaves is over (0 ends it at once). |
| `betrayalWitnessCost` | 15 | 0 to 100 | Standing a witness loses toward the betrayer (the victim's allies lose twice). |
| `betrayalSightBlocks` | 1500 | 0 to 30000 | How far a betrayal is seen; 0 makes every colony in the dimension a witness. |
| `betrayalMemoryHours` | 168 | 0 to 1440 | Hours the victim remembers a betrayal. |
| `lettersKept` | 30 | 5 to 100 | Letters kept per colony. |

**The `convoys` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `convoys` | on |  | The War Room may send convoys. |
| `convoyStacks` | 4 | 1 to 24 | Stacks a convoy carries (three times as many to an ally). |
| `convoyStanding` | 8 | 0 to 40 | Standing a convoy earns on arrival. |
| `convoysPerWeek` | 2 | 1 to 20 | Convoys a colony may send to the same partner in seven days. |

**The `caravans` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `caravans` | on |  | Caravan Posts may send caravans. Trips already on the road finish. |
| `caravanMinutesPer200` | 1.0 | 0.1 to 10.0 | Minutes a caravan takes per 200 blocks, one way. |
| `caravanMinimumMinutes` | 2.0 | 0.5 to 30.0 | The shortest a caravan's trip may be, one way, in minutes. |
| `caravanLevelSpeedup` | 0.10 | 0.0 to 0.18 | How much faster each post level past the first makes a trip. |
| `caravanLoadPercent` | 100 | 25 to 400 | The post's load per trip, in percent of the table (4, 6, 9, 12, 16 stacks). |
| `caravanEscortPerLevel` | 2 | 0 to 8 | **Replaced in 0.4.1 by `caravanGuardSlots`; no longer used.** Kept so a 0.4.0 config still reads. |
| `caravanGuardSlots` | [1, 2, 4, 5, 8] | five whole numbers, 0 to 16 | Guards a Caravan Post may have assigned, for post levels 1 to 5. With none assigned, the War Room lends up to this many. Anything else reads as the default. |
| `caravanWalkOut` | 48 | 0 to 128 | Blocks the carter walks the caravan out past the road before it is on its way. |
| `caravanBeast` | on |  | A pack llama walks out beside the carter (for the eye only). |
| `caravanWagons` | on |  | From post level 2 the caravan leaves as a wagon pulled by a donkey, a horse or a pair of horses; off keeps the llama at every level. Needs `caravanBeast`. |
| `supporterLooks` | on |  | Supporters may give their colony's wagons another look (cosmetic only). On reads the supporter list from supporters.lovkarsquid.com; off reads nothing and every wagon is a Merchant wagon. |
| `caravanWagonEffects` | `all` | all, calm, off | How much a Mantle wagon moves and glows: `all`, `calm` (moves, no particles or sounds) or `off` (stands still). Other wagons are not affected. |
| `caravanAmbushMinMinutes` | 6.0 | 0.0 to 60.0 | Only a trip of at least this many minutes one way can be ambushed by bandits. 0 turns ambushes off. Never a bird. |
| `caravanAmbushChance` | 8 | 0 to 100 | Percent of the trips long enough that are ambushed. |
| `caravanGuardsCanDie` | off |  | A guard of an escort that lost an ambush may die (one in four) instead of coming home wounded. |
| `caravanStanding` | 2 | 0 to 10 | Standing an arriving caravan earns, at most once a day per pair. |
| `caravansToNonAllies` | on |  | A caravan may carry a gift to a colony that is not an ally. |
| `tradeHours` | 48 | 1 to 336 | Hours a trade offer waits for its answer, and again for both halves to be packed. |
| `askHours` | 48 | 1 to 336 | Hours an ask or a call for help waits for an ally, and again once taken on. |
| `tradesPerPair` | 3 | 1 to 10 | Trades open between the same two allies. |
| `asksOpen` | 5 | 1 to 20 | Asks and calls for help a colony may have open. |
| `helpByBird` | on |  | An ask or help that is small enough goes by bird when one is home. |

**The `birds` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `birds` | on |  | Caravan Posts keep birds. Birds in the air finish their trip. |
| `pigeonItems` | 16 | 1 to 64 | Items in the one stack a pigeon carries. |
| `eagleStacks` | 2 | 1 to 9 | Stacks an eagle carries. |
| `pigeonSpeed` | 0.35 | 0.05 to 1.0 | Share of a caravan's time a pigeon takes. |
| `eagleSpeed` | 0.25 | 0.05 to 1.0 | Share of a caravan's time an eagle takes. |
| `birdMinimumMinutes` | 0.5 | 0.1 to 10.0 | The shortest a bird's trip may be, one way, in minutes. |
| `eagleLevel` | 4 | 1 to 5 | Post level at which the loft keeps an eagle without Falconry (two at level 5). |

**The `expeditions` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `expeditions` | on |  | The War Room may send expeditions. |
| `expeditionRange` | 2048 | 256 to 8192 | Blocks round the colony the Explorer looks for a biome. |
| `exploreMinutesPerLevel` | 2.0 | 0.1 to 60.0 | Minutes spent out there per level of difficulty. |
| `expeditionRolls` | 2 | 0 to 10 | Base rolls on the biome's loot table. |

**The `captains` block**

| Key | Default | Range | What it does |
|---|---|---|---|
| `captains` | on |  | Every raid is led by one named captain. |
| `captainExtraHealth` | 100 | 0 to 1000 | Extra health of a captain, in percent (100 doubles it). |
| `captainBossBar` | on |  | A red bar with his name and health for players within 64 blocks. |
| `captainTrophy` | `banner` | banner, weapon | `banner` or `weapon`: what he leaves when killed. |

Design notes in [docs/CAMPAIGNS.md](docs/CAMPAIGNS.md).

## Building

See [BUILDING.md](BUILDING.md). Plain `javac`, no Gradle; the blueprints are generated from Python.

Made by Lovkar & Claude.
