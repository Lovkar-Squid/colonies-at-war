# Colonies at War 0.4.1 (12 Dec 2026)

Caravans get better with the post: from level 2 they leave town as a real wagon, the guards that ride with them are the ones you assign, bandits may stop a caravan on a long road, and supporters of Lovkar's mods can give their colony's wagons another look. Worlds from 0.4.0 and 0.3.0 load as they were: every new setting and saved value has a default, a caravan already on the road finishes as it set out, and a post with no guard assigned sends the War Room's guards as before.

## Wagons

- **A real wagon from level 2.** A level 1 post still sends the carter with a pack llama. From level 2 the caravan leaves as a wagon pulled by vanilla animals: a donkey and a two-wheeled cart at level 2, one horse at level 3, a pair of horses at levels 4 and 5. Each level's wagon is bigger and better kept than the last, and the copper on it ages from bright to green like the post's own. The wagon follows the animals, its wheels turn while it moves and stand when it stands, and it is gone when the caravan is on the road. Like the llama it is for the eye only: the speed, load and guards are the same in every look.
- **Server-driven.** The wagon is an item display, not an entity of its own, and the animals are spawned, marked, made harmless and taken away the way the llama is. With animals off on the server the carter draws the wagon himself; with `caravanBeast` off there is no wagon (as there was no llama).
- **`caravanWagons`** (on) turns it off: the 0.4.0 llama at every level.

![The Merchant wagon, levels 2 to 5](renders/wagon-sheet.png)

## The Guards tab

- **Assign guards to the post**, the way MineColonies assigns guards to a mine. The Caravan Post has a new **Guards** tab listing the colony's guards (name, job, hut and level, and whether he is at home, on a caravan, wounded or away) with Assign and Unassign. Any citizen with a guard job in any guard building of the colony can be assigned; a guard belongs to at most one post, and assigning him to another moves him.
- **Slots by level: 1, 2, 4, 5 and 8** for post levels 1 to 5 (`caravanGuardSlots`, five whole numbers from 0 to 16). Lowering a post below the number assigned sends nobody away; no new guard fits until there is room.
- **They ride with the post's caravans.** An assigned guard does his own job between trips; when a caravan is sent the fit ones go as its escort, leaving the world with the carter and coming home with him, and count as away on campaign while out (so Colonist Thieves reads its garrison right). Caravans sent by a trade, an ask or a call for help take them too: in 0.4.0 those went alone.
- **No guard assigned: as in 0.4.0.** The War Room lends its fit guards, up to the slots.
- **`caravanEscortPerLevel` is replaced** by the slots. It is still read, so an old config file loads, and nothing uses it.
- **Commands.** `/caravan guards`, `/caravan guards assign <citizen> [post]` and `/caravan guards unassign <citizen> [post]`; every window action is checked on the server with the same ranks as the rest of the post.

![The Guards tab](renders/guards-tab-2026-12-11.png)

## Ambushes and wounds

- **Bandits on long roads.** Only a trip that takes at least `caravanAmbushMinMinutes` (6) one way can be ambushed, and then `caravanAmbushChance` percent (8) are. It is decided when the caravan leaves and happens between a quarter and three quarters of the way out. Never a bird or a War Room convoy. Nothing is drawn in the world; the fight is worked out.
- **The escort decides.** The bandits are 2 to 5 strong, one more for every full 1000 blocks of route. A guard counts 1 plus a tenth of his combat skill (the mean of Adaptability and the better of Strength and Agility). An escort at least as strong drives them off and loses nothing; each guard has a one in five chance of coming home wounded. A weaker escort, or none, loses up to half of what it carried (as a robbery does) and every guard comes home wounded.
- **Wounded, not dead.** A wounded guard comes home with about 40 percent of his health, rests, and shows as wounded in the Guards tab until healed. `caravanGuardsCanDie` (off) lets a guard of a lost fight die one time in four; by default no guard is ever lost to bandits.
- **Letters.** The post's owner gets a letter (driven off or goods lost, who was wounded) and the war log a line.

## Three caravan researches

Each in the Technology branch and needing a Caravan Post of level 3:

- **Escort Drill** (research level 2, after Roadcraft; 4 shields, 32 arrows): every guard counts a quarter more in an ambush.
- **Field Medicine** (research level 3, after Escort Drill; 16 paper, 8 glistering melon slices): a wounded guard of a Caravan Post heals twice as fast while he rests at home.
- **Lookouts** (research level 3, after Axles; 2 spyglasses, 16 torches): ambushes are 30 percent less likely. Nothing else about them changes.

## Supporter looks

- **Three more looks for the wagon**, cosmetic only: Country and Painted for supporters of Waker tier and up (a Discord booster counts as Waker), and Mantle for Colossus and up. Everyone else has the Merchant wagon. The colony owner's tier counts; the server checks it when the choice is made and every time a wagon is made, and a lapsed supporter's wagons are Merchant again with the choice kept. Pick it on the post's new **Wagon** tab or with `/caravan wagon <look>`.
- **The messenger birds follow the look.** The pigeon and the eagle a post sends wear its wagon look, on the way out, at the other colony's post and on the way home: Country a wood pigeon with a leather letter tube and a golden eagle, Painted a white dove and a Steller's sea eagle with a scroll tied in red, Mantle an ink-black pigeon and a hooded eagle whose eyes and wax seal glow (with a short trail of Mantle motes as they climb when `caravanWagonEffects` is `all`). The same tier check as the wagon; everyone else, and a bird of 0.4.0, is the Merchant bird as before.
- **What is read.** With `supporterLooks` on, the server asks supporters.lovkarsquid.com for its list when it starts and every 10 minutes, off the game thread. The list holds a salted hash of each UUID and a tier, never a name. Nothing is sent to players but which look the server picked. If the service is down nobody is a supporter and nothing breaks. `supporterLooks` off reads nothing.

![The Country wagon](renders/wagon-a-sheet.png)
![The Painted wagon](renders/wagon-c-sheet.png)

## The Mantle wagon

- **Mantle's cloak on wheels, and the one wagon that moves.** A dark hooded wagon with two pale eyes under the brim, tentacles under the hem and dark wheels; its light comes only from its eyes, its seams and, from level 4, rows of small code screens along its sides (ten a side at level 5, where the eyes also show on a screen now and then).
- **Moving parts.** The tentacles sway; every 17 to 24 seconds the right front one (levels 4 and 5) reaches out and up, looks round and draws back with a quiet click; the eyes breathe and blink one after the other; the wheels turn with the distance rolled. Each part is a display of its own riding on the wagon, so no client code is needed for it.
- **Three particles of the mod's own**, drawn by a small client-only provider that a dedicated server never loads: `mantle_mote` (mint motes drifting round the hood, every level), `mantle_glyph` (code glyphs rising from the screens, levels 4 and 5) and `mantle_signal` (a thin ring rising and widening above the hood every 6 to 8 seconds, level 5), with now and then a spark at a screen. At most six a second per wagon, shown only to players near it.
- **`caravanWagonEffects`** (`all`): `calm` keeps the moving parts and sends no particles or sounds; `off` makes the wagon one still model. Other wagons are not affected.
- **The colony's colour on the horses.** The horses that pull a Mantle wagon wear leather horse armour dyed in the colony's team colour at every level; the horses of the other looks wear it at post level 5 (they wore red armour there before). Their coats stay as they were, and a level 2 donkey wears none.

![The Mantle wagon, levels 2 to 5](renders/wagon-mantle-sheet.png)
![The Mantle wagon at night](renders/wagon-mantle-night.png)
![The Mantle wagon, moving](renders/wagon-mantle.gif)

## Fixes

- **Caravans sent at night walk out at night.** The carter stays awake from the order to send until the caravan is on the road, and goes back to bed once he is home. Before, he slept and the caravan left "on paper" after two and a half minutes, with no wagon, animals or escort in the world.
- **Night falling during a walk-out** no longer turns the procession round toward the carter's bed. The walk-out also ends in ground where entities move, so a carter no longer stops at the edge of the loaded world and heads back.
- **The wagon appears at the post**, within a few blocks of its loading spot or road. It is never made where the carter gave up a walk; it was once seen 110 blocks away.
- **Daytime caravans are always walked out.** Rain, the carter's leisure hour or a meal stopped his walk the same way the night did, and a slow walk was given up too soon. The procession now forms at the post's road if he cannot reach the post (on the road itself, never on a roof built over it), and while he is alive and in the colony a caravan never leaves on paper: if ten minutes pass without the walk-out, the caravan forms at the road round him, animals and wagon, and goes from there.
- **Loaded goods stay in the post.** Couriers could take a loaded food line away, keeping only the few loaves a building keeps for its workers. A carter who took the post's bread to eat now puts back all but a meal.
- **Ambush letters** read "32 of 64 items taken", not "32 items of 64 items taken".
- **Numbers in the log** use a dot on every system: the ambush line no longer prints "0,0" on a Slovenian PC.

## Settings and the bridge

- Seven new server settings under `caravans`: `caravanGuardSlots` ([1, 2, 4, 5, 8]), `caravanWagons` (on), `supporterLooks` (on), `caravanWagonEffects` (`all`; all, calm or off), `caravanAmbushMinMinutes` (6.0), `caravanAmbushChance` (8) and `caravanGuardsCanDie` (off). `caravanEscortPerLevel` (2) stays readable and is no longer used. The other caravan settings are unchanged.
- `WarBridge` is unchanged: every method keeps its name and shape, so Colonist Thieves needs no update, and the escort count it reads is the number of guards riding.
