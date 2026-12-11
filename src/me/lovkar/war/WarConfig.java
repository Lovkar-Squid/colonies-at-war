package me.lovkar.war;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * How much war this server wants.
 *
 * <p>Lovkar's call, and the right one: <b>all three depths ship, and the server chooses which is
 * active.</b> A skirmish is a report and a bruise; a siege breaks walls and takes prisoners; a
 * conquest moves borders. One setting, and nobody has to install a different mod to play at a
 * different intensity.</p>
 */
public final class WarConfig {
    private WarConfig() {
    }

    /** Nothing is permanent: a battle resolves as a report, the losers go home hurt. */
    public static final String SKIRMISH = "skirmish";
    /** Engines, broken walls, wounded and captured citizens, a colony knocked down a level. */
    public static final String SIEGE = "siege";
    /** Territory, captured buildings, tribute, vassalage and terms. */
    public static final String CONQUEST = "conquest";

    /** A captain's trophy: the banner of his raid, named for him. */
    public static final String TROPHY_BANNER = "banner";
    /** ...or his weapon, named for him. */
    public static final String TROPHY_WEAPON = "weapon";

    public static final ModConfigSpec SPEC;

    private static final ModConfigSpec.ConfigValue<String> WAR_LEVEL;
    private static final ModConfigSpec.BooleanValue WALLS_BREAK;
    private static final ModConfigSpec.IntValue THRESHOLD;
    private static final ModConfigSpec.BooleanValue STYLE_PACK_WALLS;
    private static final ModConfigSpec.ConfigValue<String> EXTRA_WALL_FOLDERS;
    private static final ModConfigSpec.BooleanValue FIND_THE_RAIDERS;
    private static final ModConfigSpec.BooleanValue SIEGE_IN_WORLD;
    private static final ModConfigSpec.ConfigValue<String> ARMY_LOOK;
    private static final ModConfigSpec.IntValue SIEGE_NIGHTS;
    private static final ModConfigSpec.DoubleValue MARCH_MINUTES_PER_200;
    private static final ModConfigSpec.DoubleValue MARCH_MINIMUM_MINUTES;
    private static final ModConfigSpec.IntValue PLUNDER_ROLLS;
    private static final ModConfigSpec.IntValue RATIONS_PER_GUARD;
    private static final ModConfigSpec.BooleanValue MARCH_ON_KINGDOMS;
    private static final ModConfigSpec.IntValue KINGDOM_STANDING_COST;
    private static final ModConfigSpec.BooleanValue KINGDOMS_STRIKE_BACK;
    private static final ModConfigSpec.BooleanValue PLACES_STRIKE_BACK;
    private static final ModConfigSpec.BooleanValue MARCH_ON_CAMPS;
    private static final ModConfigSpec.IntValue VILLAGE_GUARD_WEIGHT;
    private static final ModConfigSpec.IntValue CAMPAIGN_EXPERIENCE;
    private static final ModConfigSpec.BooleanValue CAPTIVES;
    private static final ModConfigSpec.IntValue RANSOM_GOLD;
    private static final ModConfigSpec.IntValue RANSOM_DAYS;
    private static final ModConfigSpec.IntValue REPRISAL_DAYS;
    private static final ModConfigSpec.BooleanValue EXPEDITIONS;
    private static final ModConfigSpec.IntValue EXPEDITION_RANGE;
    private static final ModConfigSpec.DoubleValue EXPLORE_MINUTES_PER_LEVEL;
    private static final ModConfigSpec.IntValue EXPEDITION_ROLLS;
    private static final ModConfigSpec.IntValue TRUCE_DAYS;
    private static final ModConfigSpec.IntValue OFFER_DAYS;
    private static final ModConfigSpec.IntValue MERCENARY_GOLD;
    private static final ModConfigSpec.IntValue MERCENARIES_PER_LEVEL;
    private static final ModConfigSpec.IntValue MERCENARY_DAYS;
    private static final ModConfigSpec.IntValue VASSAL_DAYS;
    private static final ModConfigSpec.IntValue TRIBUTE_STACKS;
    private static final ModConfigSpec.BooleanValue CONVOYS;
    private static final ModConfigSpec.IntValue CONVOY_STACKS;
    private static final ModConfigSpec.IntValue CONVOY_STANDING;
    private static final ModConfigSpec.IntValue CONVOYS_PER_WEEK;
    private static final ModConfigSpec.IntValue ALLY_THRESHOLD;
    private static final ModConfigSpec.BooleanValue ALLIANCE_NEEDS_WARM;
    private static final ModConfigSpec.IntValue ALLY_OFFER_HOURS;
    private static final ModConfigSpec.IntValue ALLY_OFFER_COOLDOWN_HOURS;
    private static final ModConfigSpec.IntValue ALLIANCE_NOTICE_HOURS;
    private static final ModConfigSpec.IntValue BETRAYAL_WITNESS_COST;
    private static final ModConfigSpec.IntValue BETRAYAL_SIGHT_BLOCKS;
    private static final ModConfigSpec.IntValue BETRAYAL_MEMORY_HOURS;
    private static final ModConfigSpec.IntValue LETTERS_KEPT;
    private static final ModConfigSpec.BooleanValue CARAVANS;
    private static final ModConfigSpec.DoubleValue CARAVAN_MINUTES_PER_200;
    private static final ModConfigSpec.DoubleValue CARAVAN_MINIMUM_MINUTES;
    private static final ModConfigSpec.DoubleValue CARAVAN_LEVEL_SPEEDUP;
    private static final ModConfigSpec.IntValue CARAVAN_LOAD_PERCENT;
    private static final ModConfigSpec.IntValue CARAVAN_ESCORT_PER_LEVEL;
    private static final ModConfigSpec.ConfigValue<java.util.List<? extends Integer>> CARAVAN_GUARD_SLOTS;
    private static final ModConfigSpec.IntValue CARAVAN_WALK_OUT;
    private static final ModConfigSpec.BooleanValue CARAVAN_BEAST;
    private static final ModConfigSpec.BooleanValue CARAVAN_WAGONS;
    private static final ModConfigSpec.BooleanValue SUPPORTER_LOOKS;
    private static final ModConfigSpec.ConfigValue<String> CARAVAN_WAGON_EFFECTS;
    private static final ModConfigSpec.DoubleValue CARAVAN_AMBUSH_MIN_MINUTES;
    private static final ModConfigSpec.IntValue CARAVAN_AMBUSH_CHANCE;
    private static final ModConfigSpec.BooleanValue CARAVAN_GUARDS_CAN_DIE;
    private static final ModConfigSpec.IntValue CARAVAN_STANDING;
    private static final ModConfigSpec.BooleanValue CARAVANS_TO_NON_ALLIES;
    private static final ModConfigSpec.IntValue TRADE_HOURS;
    private static final ModConfigSpec.IntValue ASK_HOURS;
    private static final ModConfigSpec.IntValue TRADES_PER_PAIR;
    private static final ModConfigSpec.IntValue ASKS_OPEN;
    private static final ModConfigSpec.BooleanValue HELP_BY_BIRD;
    private static final ModConfigSpec.BooleanValue BIRDS;
    private static final ModConfigSpec.IntValue PIGEON_ITEMS;
    private static final ModConfigSpec.IntValue EAGLE_STACKS;
    private static final ModConfigSpec.DoubleValue PIGEON_SPEED;
    private static final ModConfigSpec.DoubleValue EAGLE_SPEED;
    private static final ModConfigSpec.DoubleValue BIRD_MINIMUM_MINUTES;
    private static final ModConfigSpec.IntValue EAGLE_LEVEL;
    private static final ModConfigSpec.BooleanValue CAPTAINS;
    private static final ModConfigSpec.IntValue CAPTAIN_EXTRA_HEALTH;
    private static final ModConfigSpec.BooleanValue CAPTAIN_BOSS_BAR;
    private static final ModConfigSpec.ConfigValue<String> CAPTAIN_TROPHY;

    static {
        final ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Colonies at War").push("war");
        WAR_LEVEL = builder
                .comment("How far a war may go: skirmish, siege or conquest.",
                        "skirmish  - a warband marches and a battle is fought, in the world or as a number, and the",
                        "            winner carries off plunder; but no wall is breached, nobody is taken captive, and",
                        "            peace is a white peace or gold - the war goals raze and conquer are refused.",
                        "siege     - breaches (the raze goal), captives and ransom, mercenaries.",
                        "conquest  - all of the above, plus the conquer goal: a town overrun becomes the victor's",
                        "            vassal and pays tribute out of its warehouse every day for a while.")
                .define("warLevel", SIEGE, v -> SKIRMISH.equals(v) || SIEGE.equals(v) || CONQUEST.equals(v));
        WALLS_BREAK = builder
                .comment("Raiders and enemy warbands may break wall blocks. Off makes walls scenery;",
                        "on is the point of them - a wall you cannot lose is a wall nobody attacks.")
                .define("wallsCanBreak", true);
        THRESHOLD = builder
                .comment("Standing at or below which the declare-war button unlocks. War is never declared",
                        "by the game; this only decides when a person is allowed to declare it.")
                .defineInRange("warThreshold", -40, -100, 0);
        STYLE_PACK_WALLS = builder
                .comment("Count walls built from other style packs, not only this mod's own pieces.",
                        "Nearly every MineColonies style pack ships a walls/ category - Caledonia's",
                        "curtain walls, the Fortress ramparts, Nordic's palisade. With this on, a town",
                        "ringed with those scores as walled, measured inside the decoration's own",
                        "corners. Off leaves only blocks this mod placed itself counting.")
                .define("countStylePackWalls", true);
        EXTRA_WALL_FOLDERS = builder
                .comment("Extra blueprint folder names that mean 'this is a wall', comma separated.",
                        "Only needed for a style pack that files its walls under a name of its own;",
                        "walls, wall, gate, gates, fortifications, rampart, ramparts and palisade are",
                        "always counted, and moat, fence, misc, hedge and path never are.")
                .define("extraWallFolders", "");
        FIND_THE_RAIDERS = builder
                .comment("What the Find the Raiders research does. While a town is raided, its patrolling",
                        "guards are told every few seconds where the nearest raider is and go to him, and",
                        "any idle or napping guard with a raider within reach is set on him at once. Off",
                        "leaves the research in the tree doing nothing.")
                .define("findTheRaiders", true);
        builder.pop();

        builder.comment("Campaigns - the warband that marches when a war is declared").push("campaigns");
        SIEGE_IN_WORLD = builder
                .comment("When the warband arrives at a colony somebody is watching, fight it for real: a raid",
                        "at their gate, their guards against your soldiers. Off, every battle is a number and",
                        "a report, even with the defender standing on the wall.")
                .define("siegeInWorld", true);
        ARMY_LOOK = builder
                .comment("What a warband's soldiers look like: barbarian, norsemen, pirate or amazon.",
                        "They are MineColonies' raiders with a colony's name; a model of their own is later.")
                .define("armyLook", "barbarian", me.lovkar.war.campaign.ArmyLook::valid);
        SIEGE_NIGHTS = builder
                .comment("How many nights a warband stays at the walls before the fight is decided.",
                        "Soldiers still standing when the last night ends have overrun the town.")
                .defineInRange("siegeNights", 1, 1, 3);
        MARCH_MINUTES_PER_200 = builder
                .comment("Minutes of real time a warband needs per 200 blocks, each way.")
                .defineInRange("marchMinutesPer200Blocks", 1.0, 0.1, 30.0);
        MARCH_MINIMUM_MINUTES = builder
                .comment("The shortest march there is, in minutes, however close the two towns stand.")
                .defineInRange("marchMinimumMinutes", 3.0, 0.1, 60.0);
        PLUNDER_ROLLS = builder
                .comment("Rolls of the plunder loot table a decisive victory over a poor town earns;",
                        "a rich town and the 'plunder' war goal add to it.")
                .defineInRange("plunderRolls", 3, 1, 12);
        RATIONS_PER_GUARD = builder
                .comment("Food taken from the warehouse per guard when a warband musters. Short of it the men",
                        "still march, hungry, at three quarters of their strength. 0 turns supply off.")
                .defineInRange("rationsPerGuard", 2, 0, 16);
        MARCH_ON_KINGDOMS = builder
                .comment("With The Waking World installed, a warband may march on one of its kingdoms: a number,",
                        "never a raid, and the kingdom holds it against the colony's owner afterwards.")
                .define("marchOnKingdoms", true);
        KINGDOM_STANDING_COST = builder
                .comment("How much of a kingdom's standing with the player an attack on it costs; a sack costs it twice.")
                .defineInRange("kingdomStandingCost", 10, 0, 50);
        CAPTIVES = builder
                .comment("The men who fell in a lost fight are held by the colony or kingdom that beat them, up to half the",
                        "warband, until a ransom is paid (/war ransom) or they are let go. Nobody dies. Off, and they all limp home.")
                .define("captives", true);
        RANSOM_GOLD = builder
                .comment("Gold ingots a held man costs to buy back. A colony that holds him gets the gold.")
                .defineInRange("ransomGold", 4, 0, 64);
        RANSOM_DAYS = builder
                .comment("Days a held man is kept before he is let go for nothing.")
                .defineInRange("ransomDays", 3, 1, 30);
        CAMPAIGN_EXPERIENCE = builder
                .comment("Experience every guard who fought earns when the warband is home (half again for a victory),",
                        "on his guard job's own skills, so a warband that has been out is worth more. 0 turns it off.")
                .defineInRange("campaignExperience", 20, 0, 200);
        MARCH_ON_CAMPS = builder
                .comment("A warband may march on a raider camp (the camp is cleared - its spawners smashed) or a",
                        "village (robbed). What counts as which is the structure tags #colonies_at_war:camp and :village.")
                .define("marchOnCamps", true);
        VILLAGE_GUARD_WEIGHT = builder
                .comment("What one of Guard Villagers' guards adds to a village's defence (an iron golem adds 15, a",
                        "villager 2). A warband that fights a village with guards loses men to them. Without Guard",
                        "Villagers installed this does nothing.")
                .defineInRange("villageGuardWeight", 12, 0, 60);
        KINGDOMS_STRIKE_BACK = builder
                .comment("A kingdom that was marched on sends its own men to the colony some days later - a real raid,",
                        "fought when somebody is there. Off, and a kingdom only holds a grudge.")
                .define("kingdomsStrikeBack", true);
        PLACES_STRIKE_BACK = builder
                .comment("A camp or a village that was marched on (won or lost) sends its survivors to the colony some",
                        "days later - raiders, or a militia led by its surviving Guard Villagers' guards - as a real raid,",
                        "fought when somebody is there, on the same days as a kingdom's. Off, and nobody comes.")
                .define("placesStrikeBack", true);
        REPRISAL_DAYS = builder
                .comment("Days until a kingdom's, a camp's or a village's men arrive after an attack on it; a sack is",
                        "answered in half the time. Unpaid for a week (nobody home), the debt is forgotten.")
                .defineInRange("reprisalDays", 2, 1, 14);
        TRUCE_DAYS = builder
                .comment("Days a truce holds after a peace: neither side may declare war again until it runs out.")
                .defineInRange("truceDays", 7, 1, 60);
        OFFER_DAYS = builder
                .comment("Days a peace offer, or an offer of alliance, stands before it lapses unanswered.")
                .defineInRange("offerDays", 2, 1, 30);
        MERCENARY_GOLD = builder
                .comment("Gold ingots a sellsword costs to hire for one campaign (at siege depth or deeper).",
                        "Sellswords wait at the War Room and go with the next warband; they are not citizens,",
                        "they cannot be held captive, and they take a share of the plunder.")
                .defineInRange("mercenaryGold", 3, 0, 64);
        MERCENARIES_PER_LEVEL = builder
                .comment("How many sellswords a War Room may keep waiting, per level of the War Room.")
                .defineInRange("mercenariesPerLevel", 2, 0, 10);
        MERCENARY_DAYS = builder
                .comment("Days sellswords wait for a campaign before they take their pay and leave.")
                .defineInRange("mercenaryDays", 3, 1, 30);
        VASSAL_DAYS = builder
                .comment("Days a town overrun by a warband whose war goal was 'conquer' stays the victor's vassal",
                        "(at conquest depth). While it does it pays tribute daily and cannot march on its lord.")
                .defineInRange("vassalDays", 7, 1, 60);
        TRIBUTE_STACKS = builder
                .comment("Stacks of goods (16 a stack) a vassal's warehouse pays its lord every day.")
                .defineInRange("tributeStacks", 2, 0, 12);
        ALLY_THRESHOLD = builder
                .comment("Standing at or above which two colonies read as warm - the mirror of warThreshold. An",
                        "alliance, once sworn, lifts standing to at least this; with alliances.allianceNeedsWarm on,",
                        "it is also the standing needed to offer one. An alliance is never made by the game.")
                .defineInRange("allyThreshold", 40, 0, 100);
        builder.pop();

        builder.comment("Alliances - offered and accepted by hand, left with notice, and betrayal remembered.",
                "Every time below is in hours of server time: 72,000 ticks of overworld game time. The clock",
                "runs only while the server runs and is not paused, so downtime does not use it up; on a",
                "server that is always on it reads as wall-clock hours, and a lagging server stretches it.").push("alliances");
        ALLIANCE_NEEDS_WARM = builder
                .comment("Whether an alliance may only be offered at warm standing (allyThreshold or more), as in",
                        "0.3.0. Off, any two colonies not at war, not lord and vassal and not already allied may",
                        "offer one: an alliance is something players agree on, not something standing earns.")
                .define("allianceNeedsWarm", false);
        ALLY_OFFER_HOURS = builder
                .comment("Hours an offer of an alliance stays on the table before it lapses.")
                .defineInRange("allyOfferHours", 48, 1, 336);
        ALLY_OFFER_COOLDOWN_HOURS = builder
                .comment("Hours a colony whose alliance was refused waits before it may offer the same colony again.")
                .defineInRange("allyOfferCooldownHours", 12, 0, 168);
        ALLIANCE_NOTICE_HOURS = builder
                .comment("Hours of notice before an alliance one side leaves is over. While it runs the two are",
                        "still allies (an attack is still a betrayal) and the leaver may take the notice back.",
                        "0 ends an alliance at once.")
                .defineInRange("allianceNoticeHours", 24, 0, 336);
        BETRAYAL_WITNESS_COST = builder
                .comment("Standing every witness of a betrayal loses toward the betrayer; the victim's own allies",
                        "lose twice this.")
                .defineInRange("betrayalWitnessCost", 15, 0, 100);
        BETRAYAL_SIGHT_BLOCKS = builder
                .comment("How far a betrayal is seen: every colony whose centre is within this many blocks (flat,",
                        "same dimension) of the victim's or the betrayer's centre is a witness, besides both sides'",
                        "allies. 0 makes every colony in that dimension a witness.")
                .defineInRange("betrayalSightBlocks", 1500, 0, 30000);
        BETRAYAL_MEMORY_HOURS = builder
                .comment("Hours the victim of a betrayal remembers it: until then the betrayer may not offer it an",
                        "alliance. The victim may still offer one.")
                .defineInRange("betrayalMemoryHours", 168, 0, 1440);
        LETTERS_KEPT = builder
                .comment("Letters kept per colony for owners who were away; older ones go first, and every letter",
                        "goes after 14 x 24 hours.")
                .defineInRange("lettersKept", 30, 5, 100);
        builder.pop();

        builder.comment("Convoys - goods sent to another colony or a kingdom, with an escort, for standing").push("convoys");
        CONVOYS = builder
                .comment("Whether the War Room may send convoys at all.")
                .define("convoys", true);
        CONVOY_STACKS = builder
                .comment("Stacks of goods (16 a stack) a convoy carries out of the warehouse; an ally gets three times as many.")
                .defineInRange("convoyStacks", 4, 1, 24);
        CONVOY_STANDING = builder
                .comment("Standing a convoy that arrives earns with the colony or kingdom it went to.")
                .defineInRange("convoyStanding", 8, 0, 40);
        CONVOYS_PER_WEEK = builder
                .comment("How many convoys a colony may send to the same partner in seven days. An alliance",
                        "should be a season's work, not an afternoon's.")
                .defineInRange("convoysPerWeek", 2, 1, 20);
        builder.pop();

        builder.comment("Caravans - goods carried between colonies by the Caravan Post's carter, a pack llama or a wagon,",
                "and the guards assigned to the post (or lent by the War Room). Sending is free; the road is a number,",
                "the time it takes.").push("caravans");
        CARAVANS = builder
                .comment("Whether Caravan Posts may send caravans at all. Trips already on the road finish either way.")
                .define("caravans", true);
        CARAVAN_MINUTES_PER_200 = builder
                .comment("Minutes a caravan takes for every 200 blocks between the two posts, one way.")
                .defineInRange("caravanMinutesPer200", 1.0, 0.1, 10.0);
        CARAVAN_MINIMUM_MINUTES = builder
                .comment("The shortest a caravan's trip may be, one way, in minutes, however near and however fast.")
                .defineInRange("caravanMinimumMinutes", 2.0, 0.5, 30.0);
        CARAVAN_LEVEL_SPEEDUP = builder
                .comment("How much faster each post level past the first makes the trip: 0.10 takes a level 5 post",
                        "there in six tenths of a level 1 post's time.")
                .defineInRange("caravanLevelSpeedup", 0.10, 0.0, 0.18);
        CARAVAN_LOAD_PERCENT = builder
                .comment("The post's load per trip, in percent of the table (4, 6, 9, 12 and 16 stacks by level),",
                        "before the Axles research adds its stacks.")
                .defineInRange("caravanLoadPercent", 100, 25, 400);
        CARAVAN_ESCORT_PER_LEVEL = builder
                .comment("No longer used since 0.4.1: caravanGuardSlots below says how many guards ride along.",
                        "Kept so that a config file from 0.4.0 still reads.")
                .defineInRange("caravanEscortPerLevel", 2, 0, 8);
        CARAVAN_GUARD_SLOTS = builder
                .comment("Guards a Caravan Post may have assigned in its Guards tab, by post level 1 to 5. They ride with",
                        "every caravan of the post; with none assigned, the War Room lends up to this many of its own.",
                        "Five whole numbers from 0 to 16; anything else reads as the default [1, 2, 4, 5, 8].")
                .defineList("caravanGuardSlots", java.util.List.of(1, 2, 4, 5, 8), () -> 1, WarConfig::slotValue);
        CARAVAN_WALK_OUT = builder
                .comment("Blocks the carter walks the caravan out past the post's road before it is on its way.",
                        "0 leaves from the road itself.")
                .defineInRange("caravanWalkOut", 48, 0, 128);
        CARAVAN_BEAST = builder
                .comment("Whether a pack llama walks out beside the carter. It is for the eye only: the goods are",
                        "in the trip, never in the llama, and it is gone once the caravan is on the road.")
                .define("caravanBeast", true);
        CARAVAN_WAGONS = builder
                .comment("Whether a caravan from a Caravan Post of level 2 or more leaves town as a wagon pulled by animals:",
                        "a donkey at level 2, a horse at 3, a pair of horses at 4 and 5. False keeps the pack llama of",
                        "0.4.0 at every level. The wagon is for the eye only, like the llama. It needs caravanBeast on;",
                        "on a server with animals off the carter draws the wagon himself.")
                .define("caravanWagons", true);
        SUPPORTER_LOOKS = builder
                .comment("Whether supporters of Lovkar's mods may give their colony's wagons another look (Country, Painted or",
                        "Mantle; cosmetic only). True reads the supporter list from supporters.lovkarsquid.com (a salted hash of each",
                        "listed UUID, never a name), off the game thread, at start and every 10 minutes; nothing about it is sent",
                        "to players. False reads nothing and every wagon is the Merchant wagon.")
                .define("supporterLooks", true);
        CARAVAN_WAGON_EFFECTS = builder
                .comment("How much a Mantle wagon (a supporter look) moves and glows while its caravan leaves town: all (its eyes",
                        "blink, its tentacles sway and reach, its wheels turn, and a few motes, code glyphs and signal rings of its",
                        "own rise from it), calm (it moves, without particles or sounds) or off (it stands still as one model).",
                        "Other wagons are not affected.")
                .define("caravanWagonEffects", "all", WarConfig::effectsValue);
        CARAVAN_AMBUSH_MIN_MINUTES = builder
                .comment("Only a caravan whose trip takes at least this many minutes one way can be ambushed by bandits on",
                        "the road. 0 turns ambushes off. Never a bird.")
                .defineInRange("caravanAmbushMinMinutes", 6.0, 0.0, 60.0);
        CARAVAN_AMBUSH_CHANCE = builder
                .comment("Percent of the trips long enough (see caravanAmbushMinMinutes) that are ambushed. The escort decides",
                        "how it ends: a strong one drives the bandits off, a weak one or none loses up to half of the goods",
                        "and its guards come home wounded.")
                .defineInRange("caravanAmbushChance", 8, 0, 100);
        CARAVAN_GUARDS_CAN_DIE = builder
                .comment("Whether a guard of an escort that lost an ambush may die (one chance in four) instead of coming",
                        "home wounded. Off: no guard is ever lost to bandits.")
                .define("caravanGuardsCanDie", false);
        CARAVAN_STANDING = builder
                .comment("Standing a caravan that arrives earns with the colony it went to, at most once a day",
                        "(24 hours of server time) between the same two colonies.")
                .defineInRange("caravanStanding", 2, 0, 10);
        CARAVANS_TO_NON_ALLIES = builder
                .comment("Whether a caravan may carry a gift to a colony that is not an ally. Never to a colony at",
                        "war with the sender, nor to one in notice with it.")
                .define("caravansToNonAllies", true);
        TRADE_HOURS = builder
                .comment("Hours a trade offer waits for its answer, and then again, once accepted, for both halves to",
                        "be packed. Until both are packed either side may call it off; the goods go back to their post.")
                .defineInRange("tradeHours", 48, 1, 336);
        ASK_HOURS = builder
                .comment("Hours an ask for goods (or a builder's request passed to the allies) waits for an ally to",
                        "take it on, and then again for the ally's caravan to set out with it.")
                .defineInRange("askHours", 48, 1, 336);
        TRADES_PER_PAIR = builder
                .comment("Trades that may be open between the same two allies at one time.")
                .defineInRange("tradesPerPair", 3, 1, 10);
        ASKS_OPEN = builder
                .comment("Asks and builder's requests a colony may have open with its allies at one time.")
                .defineInRange("asksOpen", 5, 1, 20);
        HELP_BY_BIRD = builder
                .comment("Whether an ask or a builder's help that is small enough for a bird goes by the post's pigeon or",
                        "eagle instead of waiting for a carter. Trades always go by caravan.")
                .define("helpByBird", true);
        builder.pop();

        builder.comment("Birds - the Caravan Post's loft: pigeons from level 1, eagles later, for small loads that",
                "should not wait for a caravan. No carter, no escort; the bird is back after as long again.").push("birds");
        BIRDS = builder
                .comment("Whether Caravan Posts keep birds at all. Birds already in the air finish their trip either way.")
                .define("birds", true);
        PIGEON_ITEMS = builder
                .comment("Items in the one stack a pigeon carries.")
                .defineInRange("pigeonItems", 16, 1, 64);
        EAGLE_STACKS = builder
                .comment("Whole stacks an eagle carries.")
                .defineInRange("eagleStacks", 2, 1, 9);
        PIGEON_SPEED = builder
                .comment("How much of a caravan's time a pigeon takes: 0.35 is a little over a third.")
                .defineInRange("pigeonSpeed", 0.35, 0.05, 1.0);
        EAGLE_SPEED = builder
                .comment("How much of a caravan's time an eagle takes.")
                .defineInRange("eagleSpeed", 0.25, 0.05, 1.0);
        BIRD_MINIMUM_MINUTES = builder
                .comment("The shortest a bird's trip may be, one way, in minutes, however near.")
                .defineInRange("birdMinimumMinutes", 0.5, 0.1, 10.0);
        EAGLE_LEVEL = builder
                .comment("The post level at which the loft keeps an eagle without the Falconry research (two at level 5).",
                        "With Falconry the loft keeps one from level 2.")
                .defineInRange("eagleLevel", 4, 1, 5);
        builder.pop();

        builder.comment("Expeditions - the War Room's Explorer, sent out to a biome with an escort").push("expeditions");
        EXPEDITIONS = builder
                .comment("Whether the War Room may send expeditions at all.")
                .define("expeditions", true);
        EXPEDITION_RANGE = builder
                .comment("How far round the colony the Explorer looks for a biome, in blocks. The country is",
                        "sampled every 64 blocks off the world's noise; nothing is loaded to ask.")
                .defineInRange("expeditionRange", 2048, 256, 8192);
        EXPLORE_MINUTES_PER_LEVEL = builder
                .comment("Minutes spent out there per level of difficulty, once the party has arrived:",
                        "easy is one level, deadly is four. The walk there and back is on top, at the",
                        "campaign's own rate.")
                .defineInRange("exploreMinutesPerLevel", 2.0, 0.1, 60.0);
        EXPEDITION_ROLLS = builder
                .comment("Base rolls on the biome's own loot table; a harder trip, a bigger escort and a",
                        "better Explorer each add to it, up to fourteen.")
                .defineInRange("expeditionRolls", 2, 0, 10);
        builder.pop();

        builder.comment("Captains - one named man at the head of every raid on a colony").push("captains");
        CAPTAINS = builder
                .comment("Every raid on a colony - MineColonies' barbarians, pirates, Egyptians, Norsemen and Amazons,",
                        "a neighbour's warband, a kingdom's men - is led by a named captain: its chief if it brought",
                        "one, else its first fighting man. He wears a full set of armour and carries a weapon a tier",
                        "above his men (neither ever drops), and the town is told when he takes the field and when he",
                        "falls. Off, raids have no captains; a captain already in the field keeps his name and gear.")
                .define("captains", true);
        CAPTAIN_EXTRA_HEALTH = builder
                .comment("How much more health a captain has than the raid gave him, in percent: 100 doubles it.")
                .defineInRange("captainExtraHealth", 100, 0, 1000);
        CAPTAIN_BOSS_BAR = builder
                .comment("A red bar with the captain's name and health, on the screen of every player within 64 blocks",
                        "of him, gone when he dies or the raid ends.")
                .define("captainBossBar", true);
        CAPTAIN_TROPHY = builder
                .comment("What a captain leaves when a player or a colony guard kills him, once: banner (a banner in",
                        "his raid's colours, named for him, saying which raid on which colony and on what day he",
                        "fell) or weapon (his weapon, named for him, with the same words).")
                .define("captainTrophy", TROPHY_BANNER, v -> TROPHY_BANNER.equals(v) || TROPHY_WEAPON.equals(v));
        builder.pop();
        SPEC = builder.build();
    }

    public static String warLevel() {
        try {
            return WAR_LEVEL.get();
        } catch (final Throwable t) {
            return SKIRMISH;
        }
    }

    public static boolean wallsCanBreak() {
        try {
            return WALLS_BREAK.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int threshold() {
        try {
            return THRESHOLD.get();
        } catch (final Throwable t) {
            return -40;
        }
    }

    public static boolean findTheRaiders() {
        try {
            return FIND_THE_RAIDERS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static boolean countStylePackWalls() {
        try {
            return STYLE_PACK_WALLS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    /** The extra folder names, lower case and already split - empty when nobody has added any. */
    public static java.util.Set<String> extraWallFolders() {
        final String raw;
        try {
            raw = EXTRA_WALL_FOLDERS.get();
        } catch (final Throwable t) {
            return java.util.Set.of();
        }
        if (raw == null || raw.isBlank()) {
            return java.util.Set.of();
        }
        if (raw.equals(extraRaw)) {
            return extraSplit;
        }
        final java.util.Set<String> out = new java.util.HashSet<>();
        for (final String part : raw.toLowerCase(java.util.Locale.ROOT).split(",")) {
            final String one = part.trim();
            if (!one.isEmpty()) {
                out.add(one);
            }
        }
        extraRaw = raw;
        extraSplit = java.util.Set.copyOf(out);
        return extraSplit;
    }

    public static boolean siegeInWorld() {
        try {
            return SIEGE_IN_WORLD.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static String armyLook() {
        try {
            return ARMY_LOOK.get();
        } catch (final Throwable t) {
            return "barbarian";
        }
    }

    public static int siegeNights() {
        try {
            return SIEGE_NIGHTS.get();
        } catch (final Throwable t) {
            return 1;
        }
    }

    public static double marchMinutesPer200() {
        try {
            return MARCH_MINUTES_PER_200.get();
        } catch (final Throwable t) {
            return 1.0;
        }
    }

    public static double marchMinimumMinutes() {
        try {
            return MARCH_MINIMUM_MINUTES.get();
        } catch (final Throwable t) {
            return 3.0;
        }
    }

    public static int plunderRolls() {
        try {
            return PLUNDER_ROLLS.get();
        } catch (final Throwable t) {
            return 3;
        }
    }

    public static boolean marchOnKingdoms() {
        try {
            return MARCH_ON_KINGDOMS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static boolean captives() {
        try {
            return CAPTIVES.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int ransomGold() {
        try {
            return RANSOM_GOLD.get();
        } catch (final Throwable t) {
            return 4;
        }
    }

    public static int ransomDays() {
        try {
            return RANSOM_DAYS.get();
        } catch (final Throwable t) {
            return 3;
        }
    }

    public static int campaignExperience() {
        try {
            return CAMPAIGN_EXPERIENCE.get();
        } catch (final Throwable t) {
            return 20;
        }
    }

    public static boolean marchOnCamps() {
        try {
            return MARCH_ON_CAMPS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int villageGuardWeight() {
        try {
            return VILLAGE_GUARD_WEIGHT.get();
        } catch (final Throwable t) {
            return 12;
        }
    }

    public static boolean kingdomsStrikeBack() {
        try {
            return KINGDOMS_STRIKE_BACK.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static boolean placesStrikeBack() {
        try {
            return PLACES_STRIKE_BACK.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int reprisalDays() {
        try {
            return REPRISAL_DAYS.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static int kingdomStandingCost() {
        try {
            return KINGDOM_STANDING_COST.get();
        } catch (final Throwable t) {
            return 10;
        }
    }

    public static boolean expeditions() {
        try {
            return EXPEDITIONS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int expeditionRange() {
        try {
            return EXPEDITION_RANGE.get();
        } catch (final Throwable t) {
            return 2048;
        }
    }

    public static double exploreMinutesPerLevel() {
        try {
            return EXPLORE_MINUTES_PER_LEVEL.get();
        } catch (final Throwable t) {
            return 2.0;
        }
    }

    public static int expeditionRolls() {
        try {
            return EXPEDITION_ROLLS.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    /** 0 skirmish, 1 siege, 2 conquest. */
    public static int depth() {
        final String level = warLevel();
        return CONQUEST.equals(level) ? 2 : SIEGE.equals(level) ? 1 : 0;
    }

    public static int truceDays() {
        try {
            return TRUCE_DAYS.get();
        } catch (final Throwable t) {
            return 7;
        }
    }

    public static int offerDays() {
        try {
            return OFFER_DAYS.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static int mercenaryGold() {
        try {
            return MERCENARY_GOLD.get();
        } catch (final Throwable t) {
            return 3;
        }
    }

    public static int mercenariesPerLevel() {
        try {
            return MERCENARIES_PER_LEVEL.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static int mercenaryDays() {
        try {
            return MERCENARY_DAYS.get();
        } catch (final Throwable t) {
            return 3;
        }
    }

    public static int vassalDays() {
        try {
            return VASSAL_DAYS.get();
        } catch (final Throwable t) {
            return 7;
        }
    }

    public static int tributeStacks() {
        try {
            return TRIBUTE_STACKS.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static int allyThreshold() {
        try {
            return ALLY_THRESHOLD.get();
        } catch (final Throwable t) {
            return 40;
        }
    }

    public static boolean convoys() {
        try {
            return CONVOYS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int convoyStacks() {
        try {
            return CONVOY_STACKS.get();
        } catch (final Throwable t) {
            return 4;
        }
    }

    public static int convoyStanding() {
        try {
            return CONVOY_STANDING.get();
        } catch (final Throwable t) {
            return 8;
        }
    }

    public static int convoysPerWeek() {
        try {
            return CONVOYS_PER_WEEK.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static int rationsPerGuard() {
        try {
            return RATIONS_PER_GUARD.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static boolean captains() {
        try {
            return CAPTAINS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int captainExtraHealth() {
        try {
            return CAPTAIN_EXTRA_HEALTH.get();
        } catch (final Throwable t) {
            return 100;
        }
    }

    public static boolean captainBossBar() {
        try {
            return CAPTAIN_BOSS_BAR.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    /** {@link #TROPHY_BANNER} or {@link #TROPHY_WEAPON}. */
    public static String captainTrophy() {
        try {
            return CAPTAIN_TROPHY.get();
        } catch (final Throwable t) {
            return TROPHY_BANNER;
        }
    }

    /** Ticks in one hour of server time: the unit of every alliance clock. */
    public static final long HOUR = 72000L;

    /** Set only by the rig probe: forces {@link #allianceNeedsWarm()}; null reads the config. */
    public static Boolean allianceNeedsWarmForTests = null;

    public static boolean allianceNeedsWarm() {
        if (allianceNeedsWarmForTests != null) {
            return allianceNeedsWarmForTests;
        }
        try {
            return ALLIANCE_NEEDS_WARM.get();
        } catch (final Throwable t) {
            return false;
        }
    }

    public static int allyOfferHours() {
        try {
            return ALLY_OFFER_HOURS.get();
        } catch (final Throwable t) {
            return 48;
        }
    }

    public static int allyOfferCooldownHours() {
        try {
            return ALLY_OFFER_COOLDOWN_HOURS.get();
        } catch (final Throwable t) {
            return 12;
        }
    }

    public static int allianceNoticeHours() {
        try {
            return ALLIANCE_NOTICE_HOURS.get();
        } catch (final Throwable t) {
            return 24;
        }
    }

    public static int betrayalWitnessCost() {
        try {
            return BETRAYAL_WITNESS_COST.get();
        } catch (final Throwable t) {
            return 15;
        }
    }

    public static int betrayalSightBlocks() {
        try {
            return BETRAYAL_SIGHT_BLOCKS.get();
        } catch (final Throwable t) {
            return 1500;
        }
    }

    public static int betrayalMemoryHours() {
        try {
            return BETRAYAL_MEMORY_HOURS.get();
        } catch (final Throwable t) {
            return 168;
        }
    }

    public static int lettersKept() {
        try {
            return LETTERS_KEPT.get();
        } catch (final Throwable t) {
            return 30;
        }
    }

    // ------------------------------------------------------------------ caravans

    public static boolean caravans() {
        try {
            return CARAVANS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static double caravanMinutesPer200() {
        try {
            return CARAVAN_MINUTES_PER_200.get();
        } catch (final Throwable t) {
            return 1.0;
        }
    }

    public static double caravanMinimumMinutes() {
        try {
            return CARAVAN_MINIMUM_MINUTES.get();
        } catch (final Throwable t) {
            return 2.0;
        }
    }

    public static double caravanLevelSpeedup() {
        try {
            return CARAVAN_LEVEL_SPEEDUP.get();
        } catch (final Throwable t) {
            return 0.10;
        }
    }

    public static int caravanLoadPercent() {
        try {
            return CARAVAN_LOAD_PERCENT.get();
        } catch (final Throwable t) {
            return 100;
        }
    }

    /** No longer used since 0.4.1 ({@link #caravanGuardSlots} took its place); still read so old files load. */
    public static int caravanEscortPerLevel() {
        try {
            return CARAVAN_ESCORT_PER_LEVEL.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    /** The default of {@code caravanGuardSlots}: guards a post may have assigned, by level 1 to 5. */
    public static final int[] GUARD_SLOTS = {1, 2, 4, 5, 8};
    /** The most guards one post level may have assigned. */
    public static final int MOST_GUARD_SLOTS = 16;

    /** Set only by the rig probe: forces {@link #caravanGuardSlots()}; null reads the config. */
    public static int[] caravanGuardSlotsForTests = null;

    /** One entry of {@code caravanGuardSlots}: a whole number from 0 to 16. */
    private static boolean slotValue(final Object one) {
        if (!(one instanceof Number n)) {
            return false;
        }
        final double d = n.doubleValue();
        return d == Math.rint(d) && d >= 0 && d <= MOST_GUARD_SLOTS;
    }

    /**
     * Guards a Caravan Post may have assigned, by level 1 to 5 (index 0 is level 1). A list that is not five
     * whole numbers from 0 to 16 is the default {@link #GUARD_SLOTS}, never a part of one.
     */
    public static int[] caravanGuardSlots() {
        if (caravanGuardSlotsForTests != null) {
            return slots(caravanGuardSlotsForTests.length == 5 ? java.util.Arrays.stream(caravanGuardSlotsForTests).boxed().toList() : null);
        }
        try {
            return slots(CARAVAN_GUARD_SLOTS.get());
        } catch (final Throwable t) {
            return GUARD_SLOTS.clone();
        }
    }

    /** Five whole numbers from 0 to 16 as they are, anything else the default. */
    static int[] slots(final java.util.List<?> list) {
        if (list == null || list.size() != GUARD_SLOTS.length) {
            return GUARD_SLOTS.clone();
        }
        final int[] out = new int[GUARD_SLOTS.length];
        for (int i = 0; i < out.length; i++) {
            if (!slotValue(list.get(i))) {
                return GUARD_SLOTS.clone();
            }
            out[i] = ((Number) list.get(i)).intValue();
        }
        return out;
    }

    public static int caravanWalkOut() {
        try {
            return CARAVAN_WALK_OUT.get();
        } catch (final Throwable t) {
            return 48;
        }
    }

    /** Set only by the rig probe: forces {@link #caravanBeast()}; null reads the config. */
    public static Boolean caravanBeastForTests = null;

    public static boolean caravanBeast() {
        if (caravanBeastForTests != null) {
            return caravanBeastForTests;
        }
        try {
            return CARAVAN_BEAST.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    /** Set only by the rig probe: forces {@link #caravanWagons()}; null reads the config. */
    public static Boolean caravanWagonsForTests = null;

    public static boolean caravanWagons() {
        if (caravanWagonsForTests != null) {
            return caravanWagonsForTests;
        }
        try {
            return CARAVAN_WAGONS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    /** The three settings of {@code caravanWagonEffects}. */
    public static final java.util.List<String> WAGON_EFFECTS = java.util.List.of("all", "calm", "off");

    private static boolean effectsValue(final Object value) {
        // literal names: the spec is built before WAGON_EFFECTS is set
        return value instanceof String s && ("all".equals(s) || "calm".equals(s) || "off".equals(s));
    }

    /** Set only by the rig probe: forces {@link #caravanWagonEffects()}; null reads the config. */
    public static String caravanWagonEffectsForTests = null;

    /** {@code all}, {@code calm} or {@code off}: how much a Mantle wagon moves and glows. Anything else reads as {@code all}. */
    public static String caravanWagonEffects() {
        String v = caravanWagonEffectsForTests;
        if (v == null) {
            try {
                v = CARAVAN_WAGON_EFFECTS.get();
            } catch (final Throwable t) {
                v = "all";
            }
        }
        return WAGON_EFFECTS.contains(v) ? v : "all";
    }

    /** Set only by the rig probe: forces {@link #supporterLooks()}; null reads the config. */
    public static Boolean supporterLooksForTests = null;

    public static boolean supporterLooks() {
        if (supporterLooksForTests != null) {
            return supporterLooksForTests;
        }
        try {
            return SUPPORTER_LOOKS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    /** Set only by the rig probe: forces {@link #caravanAmbushMinMinutes()}; null reads the config. */
    public static Double caravanAmbushMinMinutesForTests = null;

    /** The one-way minutes from which a caravan can be ambushed; 0 means never. */
    public static double caravanAmbushMinMinutes() {
        if (caravanAmbushMinMinutesForTests != null) {
            return caravanAmbushMinMinutesForTests;
        }
        try {
            return CARAVAN_AMBUSH_MIN_MINUTES.get();
        } catch (final Throwable t) {
            return 6.0;
        }
    }

    /** Set only by the rig probe: forces {@link #caravanAmbushChance()}; null reads the config. */
    public static Integer caravanAmbushChanceForTests = null;

    /** Percent of the long enough trips that are ambushed. */
    public static int caravanAmbushChance() {
        if (caravanAmbushChanceForTests != null) {
            return caravanAmbushChanceForTests;
        }
        try {
            return CARAVAN_AMBUSH_CHANCE.get();
        } catch (final Throwable t) {
            return 8;
        }
    }

    /** Set only by the rig probe: forces {@link #caravanGuardsCanDie()}; null reads the config. */
    public static Boolean caravanGuardsCanDieForTests = null;

    /** Whether a guard of a lost ambush may die. */
    public static boolean caravanGuardsCanDie() {
        if (caravanGuardsCanDieForTests != null) {
            return caravanGuardsCanDieForTests;
        }
        try {
            return CARAVAN_GUARDS_CAN_DIE.get();
        } catch (final Throwable t) {
            return false;
        }
    }

    public static int caravanStanding() {
        try {
            return CARAVAN_STANDING.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static boolean caravansToNonAllies() {
        try {
            return CARAVANS_TO_NON_ALLIES.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int tradeHours() {
        try {
            return TRADE_HOURS.get();
        } catch (final Throwable t) {
            return 48;
        }
    }

    public static int askHours() {
        try {
            return ASK_HOURS.get();
        } catch (final Throwable t) {
            return 48;
        }
    }

    public static int tradesPerPair() {
        try {
            return TRADES_PER_PAIR.get();
        } catch (final Throwable t) {
            return 3;
        }
    }

    public static int asksOpen() {
        try {
            return ASKS_OPEN.get();
        } catch (final Throwable t) {
            return 5;
        }
    }

    /** Set only by the rig probe: forces {@link #helpByBird()}; null reads the config. */
    public static Boolean helpByBirdForTests = null;

    public static boolean helpByBird() {
        if (helpByBirdForTests != null) {
            return helpByBirdForTests;
        }
        try {
            return HELP_BY_BIRD.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    // ------------------------------------------------------------------ birds

    public static boolean birds() {
        try {
            return BIRDS.get();
        } catch (final Throwable t) {
            return true;
        }
    }

    public static int pigeonItems() {
        try {
            return PIGEON_ITEMS.get();
        } catch (final Throwable t) {
            return 16;
        }
    }

    public static int eagleStacks() {
        try {
            return EAGLE_STACKS.get();
        } catch (final Throwable t) {
            return 2;
        }
    }

    public static double pigeonSpeed() {
        try {
            return PIGEON_SPEED.get();
        } catch (final Throwable t) {
            return 0.35;
        }
    }

    public static double eagleSpeed() {
        try {
            return EAGLE_SPEED.get();
        } catch (final Throwable t) {
            return 0.25;
        }
    }

    public static double birdMinimumMinutes() {
        try {
            return BIRD_MINIMUM_MINUTES.get();
        } catch (final Throwable t) {
            return 0.5;
        }
    }

    public static int eagleLevel() {
        try {
            return EAGLE_LEVEL.get();
        } catch (final Throwable t) {
            return 4;
        }
    }

    /** The split is cached because it is asked for once per block of every wall decoration. */
    private static volatile String extraRaw = null;
    private static volatile java.util.Set<String> extraSplit = java.util.Set.of();
}
