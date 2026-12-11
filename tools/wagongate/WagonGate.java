package me.lovkar.wagongate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.CaravanBeast;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.item.WagonItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.animal.horse.Variant;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Rig gate for the caravan wagon (0.4.1, W1): what leaves a Caravan Post by its level, and what stands behind it.
 *
 * <p>Oakford has a Caravan Post (raised level by level) and a carter; Millbrook, 400 blocks east, is its ally with a warehouse.
 * Every scenario is a real caravan sent by the bay, walked out by the carter's own AI, and watched every tick while it leaves:
 * level 1 a pack llama and no wagon; level 2 a donkey, 3 a horse, 4 and 5 a pair of one coat (armour in the colony colour at 5), each with
 * exactly one wagon display of the right level carrying {@code colonies_at_war:wagon}, a few blocks behind the animals,
 * turning with them and swapping its wheel pose while it rolls and never while it stands; everything gone once the caravan is on
 * the road. Then {@code caravanWagons=false} (a llama at level 4), {@code spawn-animals=false} (a wagon the carter draws himself,
 * no animal), {@code caravanBeast=false} (nothing), and strays: a marked display and a marked horse are removed by the slow pass
 * and refused at the door.</p>
 */
@Mod("wagongate")
public final class WagonGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("wagongate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 120;
    private static final int TIMEOUT = 16000;
    /** The clock sends a caravan on paper after this many ticks of leaving. */
    private static final int LEAVING_WAIT = 3300;
    /** Scenarios that only look at what is made end after this many ticks of leaving. */
    private static final int EARLY = 200;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};

    /** One caravan to send and what it must make. */
    private record Scenario(String name, int level, Boolean wagons, Boolean beast, boolean animals, String kind, int count, boolean wagon,
                            boolean early) {
    }

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("level 1", 1, null, null, true, "llama", 1, false, false),
            new Scenario("level 2", 2, null, null, true, "donkey", 1, true, false),
            new Scenario("level 3", 3, null, null, true, "horse", 1, true, false),
            new Scenario("level 4", 4, null, null, true, "horse", 2, true, false),
            new Scenario("level 5", 5, null, null, true, "horse", 2, true, false),
            new Scenario("level 4 with caravanWagons off", 4, false, null, true, "llama", 1, false, true),
            new Scenario("level 3 with animals off", 3, null, null, false, "none", 0, true, false),
            new Scenario("level 3 with caravanBeast off", 3, null, false, true, "none", 0, false, true));

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost post;
    private IBuilding store;
    private ICitizenData carter;
    private final List<long[]> forced = new ArrayList<>();
    private final Map<Integer, Runnable> later = new TreeMap<>();
    private boolean animalsWere;
    private int fails;
    private int checks;
    private boolean finished;

    private int index = -1;
    private Scenario sc;
    private Caravans.Trip trip;
    private Obs obs;
    private int sentAt;
    private boolean waitingHome;

    /** What one caravan showed, sampled every tick while it was leaving. */
    private static final class Obs {
        final Set<String> kinds = new TreeSet<>();
        final Set<UUID> beasts = new HashSet<>();
        final Set<UUID> displays = new HashSet<>();
        final Set<Integer> models = new TreeSet<>();
        final Set<Variant> coats = new HashSet<>();
        final List<Animal> firstBeasts = new ArrayList<>();
        Display.ItemDisplay firstDisplay;
        int maxBeasts;
        int flips;
        int flipsStill;
        int samples;
        int paired;
        int behind;
        int movingPaired;
        double minGap = Double.MAX_VALUE;
        double maxGap;
        double worstYaw;
        int yawBad;
        int yawSamples;
        double maxLift;
        double travelled;
        boolean leashed;
        boolean invulnerable = true;
        boolean refused;
        boolean interacted;
        String armour = "";
        int lastCmd = -1;
        double lastX = Double.NaN;
        double lastZ = Double.NaN;
        double carterGap;
        double maxCarterGap;
    }

    public WagonGate(final IEventBus bus) {
        // after the wagon's own tick (normal priority, same event): the gate looks at what it just did
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[wagongate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private long now() {
        return server.overworld().getGameTime();
    }

    private void in(final int ticks, final Runnable step) {
        later.put(tick + ticks, step);
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (finished) {
            return;
        }
        tick++;
        server = e.getServer();
        try {
            if (tick == SETUP) {
                setUp();
            } else if (tick == HIRE) {
                if (post == null || store == null) {
                    check("the colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
            } else if (tick == RUN) {
                next();
            } else if (tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "tick " + tick + ", scenario " + (sc == null ? "-" : sc.name));
                finish();
                return;
            }
            watch();
            final Runnable step = later.remove(tick);
            if (step != null) {
                step.run();
            }
        } catch (final Throwable t) {
            LOGGER.error("[wagongate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.caravanWagonsForTests = null;
            WarConfig.caravanBeastForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Caravans.roadsForTests = null;
            animals(animalsWere);
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[wagongate] {} checks, {} failed", checks, fails);
            LOGGER.info("[wagongate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        animalsWere = server.isSpawningAnimals();
        final boolean on = animals(true);
        LOGGER.info("[wagongate] the server had animals {}; turned on: {}", animalsWere ? "on" : "off", on);
        force(OAK);
        force(MILL);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        owner = fake("oakford_owner", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("millbrook_owner", mill), "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null || !on) {
            check("two colonies are created and animals can be turned on", false, oakford + " " + millbrook + " animals " + on);
            return;
        }
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block warehouse = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutwarehouse"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        final IBuilding built = hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1);
        post = built instanceof BuildingCaravanPost p ? p : null;
        store = hut(millbrook, mill.offset(-10, 0, 0), warehouse, 1);
        WarConfig.allianceNeedsWarmForTests = false;
        Caravans.roadsForTests = 0.0;
        final String offered = Terms.offerAlliance(level, oakford, millbrook.getID());
        final String accepted = Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[wagongate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
    }

    private void hire() {
        final WorkerBuildingModule module = post.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, post.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        carter = data;
        LOGGER.info("[wagongate] {} hired into Oakford's post: {}; carters free {}", data.getName(), ok,
                Caravans.freeCarters(level, oakford, post).size());
        check("a carter is hired into the post", ok && Caravans.freeCarters(level, oakford, post).size() == 1, ok);
    }

    // ------------------------------------------------------------------ one caravan after another

    private void next() {
        index++;
        if (index >= SCENARIOS.size()) {
            strays();
            finish();
            return;
        }
        sc = SCENARIOS.get(index);
        obs = new Obs();
        waitingHome = false;
        post.setBuildingLevel(sc.level);
        WarConfig.caravanWagonsForTests = sc.wagons;
        WarConfig.caravanBeastForTests = sc.beast;
        animals(sc.animals);
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 16));
        final String line = CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        trip = sent.trip();
        sentAt = tick;
        if (trip == null) {
            check(sc.name + ": the caravan is sent", false, line + " / " + Terms.text(sent.reason()).getString());
            finish();
            return;
        }
        LOGGER.info("[wagongate] {}: caravan {} sent from a level {} post", sc.name, trip.id, post.getBuildingLevel());
    }

    /** Every tick: look at the caravan that is leaving, and when it is on the road (or time is up) judge it. */
    private void watch() {
        if (trip == null || waitingHome) {
            return;
        }
        if (Caravans.LEAVING.equals(trip.phase)) {
            sample();
            final int age = tick - sentAt;
            if (sc.early && age >= EARLY && obs.samples >= 40) {
                Caravans.markReady(trip.id);
                Caravans.of(server).tick(server, now());
            } else if (age > LEAVING_WAIT) {
                check(sc.name + ": the caravan left in time", false, "still leaving after " + age + " ticks");
                judge();
            }
            return;
        }
        judge();
    }

    private void sample() {
        final Obs o = obs;
        final List<Animal> beasts = CaravanBeast.animals(level, trip.id);
        final Display.ItemDisplay display = CaravanWagon.displayFor(level, trip.id);
        for (final Animal a : beasts) {
            o.kinds.add(a.getType().toShortString());
            o.beasts.add(a.getUUID());
            o.leashed |= a.isLeashed();
            o.invulnerable &= a.isInvulnerable();
            if (a instanceof Horse h) {
                o.coats.add(h.getVariant());
                if (!h.getBodyArmorItem().isEmpty()) {
                    final DyedItemColor dye = h.getBodyArmorItem().get(DataComponents.DYED_COLOR);
                    o.armour = h.getBodyArmorItem().getItem() + (dye == null ? "" : " #" + Integer.toHexString(dye.rgb()));
                }
            }
        }
        if (o.firstBeasts.isEmpty() && !beasts.isEmpty()) {
            o.firstBeasts.addAll(beasts);
        }
        o.maxBeasts = Math.max(o.maxBeasts, beasts.size());
        if (!beasts.isEmpty() && !o.interacted) {
            o.interacted = true;
            final PlayerInteractEvent.EntityInteract click = new PlayerInteractEvent.EntityInteract(owner, InteractionHand.MAIN_HAND, beasts.get(0));
            NeoForge.EVENT_BUS.post(click);
            o.refused = click.isCanceled();
        }
        o.samples++;
        if (display == null) {
            return;
        }
        o.displays.add(display.getUUID());
        if (o.firstDisplay == null) {
            o.firstDisplay = display;
        }
        final ItemStack shown = display.getSlot(0).get();
        final int cmd = WagonItem.cmdOf(shown);
        o.models.add(shown.is(Warfare.WAGON.get()) ? cmd : -1);
        if (o.lastCmd >= 0 && cmd != o.lastCmd) {
            o.flips++;
            if (!Double.isNaN(o.lastX) && Math.abs(display.getX() - o.lastX) + Math.abs(display.getZ() - o.lastZ) < 0.002) {
                o.flipsStill++;
            }
        }
        o.lastCmd = cmd;
        final double moved = Double.isNaN(o.lastX) ? 0.0 : Math.hypot(display.getX() - o.lastX, display.getZ() - o.lastZ);
        o.travelled += moved;
        o.lastX = display.getX();
        o.lastZ = display.getZ();
        if (!beasts.isEmpty()) {
            double cx = 0;
            double cz = 0;
            double cy = 0;
            for (final Animal a : beasts) {
                cx += a.getX();
                cz += a.getZ();
                cy += a.getY();
            }
            cx /= beasts.size();
            cz /= beasts.size();
            cy /= beasts.size();
            final double gap = Math.hypot(display.getX() - cx, display.getZ() - cz);
            o.paired++;
            // behind: the wagon lies on the far side of the animals from where they face
            final double yaw = Math.toRadians(beasts.get(0).yBodyRot);
            final double fx = -Math.sin(yaw);
            final double fz = Math.cos(yaw);
            if ((display.getX() - cx) * fx + (display.getZ() - cz) * fz < 0) {
                o.behind++;
            }
            if (o.paired > 40) {                                    // not in the first moments, while they sort themselves out
                o.minGap = Math.min(o.minGap, gap);
                o.maxGap = Math.max(o.maxGap, gap);
                o.maxLift = Math.max(o.maxLift, Math.abs(display.getY() - 0.5 - cy));
                if (moved > 0.05) {
                    o.yawSamples++;
                    final double diff = Mth.degreesDifferenceAbs(display.getYRot(), beasts.get(0).yBodyRot);
                    o.worstYaw = Math.max(o.worstYaw, diff);
                    if (diff > 60) {
                        o.yawBad++;
                    }
                }
            }
        } else {
            final AbstractEntityCitizen hands = carter.getEntity().orElse(null);
            if (hands != null) {
                o.carterGap = Math.hypot(display.getX() - hands.getX(), display.getZ() - hands.getZ());
                if (o.samples > 40) {
                    o.maxCarterGap = Math.max(o.maxCarterGap, o.carterGap);
                }
            }
        }
    }

    private int tagged() {
        return level.getEntities(EntityTypeTest.forClass(Animal.class), e -> e.isAlive() && e.getPersistentData().contains(CaravanBeast.TAG)).size();
    }

    private int displays() {
        return level.getEntities(EntityType.ITEM_DISPLAY, e -> e.isAlive() && e.getPersistentData().contains(CaravanWagon.TAG)).size();
    }

    private void judge() {
        waitingHome = true;
        final Obs o = obs;
        final String n = sc.name;
        final long id = trip.id;
        // what was made
        final boolean kindOk = sc.count == 0 ? o.beasts.isEmpty() : o.kinds.equals(Set.of(sc.kind)) && o.maxBeasts == sc.count && o.beasts.size() == sc.count;
        check(n + ": the animals are " + sc.count + " " + sc.kind, kindOk, o.beasts.size() + " animal(s) " + o.kinds + ", at most " + o.maxBeasts + " together");
        if (sc.count > 0) {
            check(n + ": they are on a lead, cannot be hurt, and a click on one is refused", o.leashed && o.invulnerable && o.refused,
                    "leashed " + o.leashed + ", invulnerable " + o.invulnerable + ", click refused " + o.refused);
        }
        if (sc.kind.equals("horse") && sc.count == 2) {
            check(n + ": the pair are of one coat", o.coats.size() == 1, o.coats);
        }
        if (sc.kind.equals("horse")) {
            final boolean armoured = sc.level == 5;
            final net.minecraft.ChatFormatting team = oakford.getTeamColonyColor();
            final int want = team == null || team.getColor() == null ? me.lovkar.war.campaign.CaravanBeast.colonyColour(null)
                    : team.getColor() & 0xFFFFFF;
            final String colony = "#" + Integer.toHexString(want);
            check(n + ": " + (armoured ? "the horses wear leather armour in the colony colour" : "the horses wear no armour"),
                    armoured ? o.armour.contains("leather_horse_armor") && o.armour.endsWith(colony) : o.armour.isEmpty(), "'" + o.armour + "'");
        }
        // the wagon
        if (sc.wagon) {
            final int want = WagonItem.cmd(0, sc.level, 0);
            check(n + ": exactly one wagon display, showing colonies_at_war:wagon with the level " + sc.level + " model (custom model data "
                            + want + " or " + (want + 1) + ")",
                    o.displays.size() == 1 && !o.models.isEmpty() && o.models.stream().allMatch(m -> m == want || m == want + 1),
                    o.displays.size() + " display(s), models " + o.models);
            if (sc.count > 0) {
                check(n + ": the wagon stands a few blocks behind the animals (between 1.2 and 3.6 blocks, on the far side of where they face) and"
                                + " at their ground height",
                        o.paired > 60 && o.minGap >= 1.2 && o.maxGap <= 3.6 && o.behind >= o.paired * 0.85 && o.maxLift < 1.3,
                        o.paired + " samples, gap " + round(o.minGap) + ".." + round(o.maxGap) + ", behind " + o.behind + ", worst height difference "
                                + round(o.maxLift));
                check(n + ": its yaw follows the animals' while it moves (within 60 degrees of theirs in 90 % of the moving ticks, worst " + round(o.worstYaw) + ")",
                        o.yawSamples > 20 && o.yawBad * 10 <= o.yawSamples, o.yawSamples + " moving samples, " + o.yawBad + " bad");
            } else {
                check(n + ": the carter draws the wagon himself: it stays within 4 blocks of him",
                        o.maxCarterGap > 0.5 && o.maxCarterGap <= 4.0, "gap up to " + round(o.maxCarterGap));
            }
            check(n + ": the wheels swap while it rolls and never while it stands",
                    o.travelled > 8 && o.flips >= 3 && o.flipsStill == 0,
                    round(o.travelled) + " blocks rolled, " + o.flips + " swaps, " + o.flipsStill + " while standing");
        } else {
            check(n + ": no wagon", o.displays.isEmpty() && displays() == 0, o.displays.size() + " display(s)");
        }
        // gone when the caravan is on the road
        if (Caravans.LEAVING.equals(trip.phase)) {
            Caravans.markReady(id);
            Caravans.of(server).tick(server, now());
        }
        final boolean out = Caravans.OUT.equals(trip.phase);
        final boolean beastsGone = o.firstBeasts.stream().allMatch(a -> a.isRemoved()) && CaravanBeast.animals(level, id).isEmpty() && tagged() == 0;
        final boolean wagonGone = (o.firstDisplay == null || o.firstDisplay.isRemoved()) && CaravanWagon.displayFor(level, id) == null && displays() == 0;
        check(n + ": on the road every animal and the wagon are gone", out && beastsGone && wagonGone,
                "phase " + trip.phase + ", animals gone " + beastsGone + ", wagon gone " + wagonGone + ", marked left " + tagged() + " / " + displays());
        // bring it home so the carter is free for the next one
        final Caravans data = Caravans.of(server);
        trip.arrive = now();
        trip.home = now() + 200_000L;
        data.tick(server, now());
        trip.home = now();
        data.tick(server, now());
        in(5, this::homeAgain);
    }

    private void homeAgain() {
        if (Caravans.freeCarters(level, oakford, post).isEmpty() && tick < TIMEOUT - 400) {
            in(20, this::homeAgain);
            return;
        }
        trip = null;
        next();
    }

    // ------------------------------------------------------------------ strays

    private void strays() {
        WarConfig.caravanWagonsForTests = null;
        WarConfig.caravanBeastForTests = null;
        final BlockPos at = post.getPosition().offset(4, 1, -4);
        final long nobody = Caravans.FIRST_ID + 9_999_999L;
        // joined first, marked after: the slow pass takes it away
        final Display.ItemDisplay late = EntityType.ITEM_DISPLAY.create(level);
        late.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final boolean joined = level.addFreshEntity(late);
        late.getPersistentData().putLong(CaravanWagon.TAG, nobody);
        final Horse lateHorse = EntityType.HORSE.create(level);
        lateHorse.moveTo(at.getX() + 3.5, at.getY(), at.getZ() + 0.5);
        final boolean horseJoined = level.addFreshEntity(lateHorse);
        lateHorse.getPersistentData().putLong(CaravanBeast.TAG, nobody);
        Caravans.of(server).slowPass(server);
        check("a wagon display and a horse marked for no caravan leaving are taken away by the slow pass",
                joined && late.isRemoved() && horseJoined && lateHorse.isRemoved(), "display removed " + late.isRemoved() + ", horse removed " + lateHorse.isRemoved());
        // already marked when it arrives: refused at the door
        final Display.ItemDisplay early = EntityType.ITEM_DISPLAY.create(level);
        early.moveTo(at.getX() + 2.5, at.getY(), at.getZ() + 0.5);
        early.getPersistentData().putLong(CaravanWagon.TAG, nobody);
        final boolean added = level.addFreshEntity(early);
        final Horse earlyHorse = EntityType.HORSE.create(level);
        earlyHorse.moveTo(at.getX() + 5.5, at.getY(), at.getZ() + 0.5);
        earlyHorse.getPersistentData().putLong(CaravanBeast.TAG, nobody);
        final boolean horseAdded = level.addFreshEntity(earlyHorse);
        check("a wagon display and a horse that arrive already marked, for no caravan leaving, are refused at the door",
                !added && level.getEntity(early.getUUID()) == null && !horseAdded && level.getEntity(earlyHorse.getUUID()) == null,
                "display added " + added + ", horse added " + horseAdded);
        // the birds' display is not the wagon's: a bird-marked display is no business of the wagon sweep
        check("the wagon's mark is its own, not the birds'", !CaravanWagon.TAG.equals(me.lovkar.war.campaign.BirdFlight.TAG), CaravanWagon.TAG);
        check("nothing marked is left in the world", tagged() == 0 && displays() == 0, tagged() + " / " + displays());
    }

    // ------------------------------------------------------------------ helpers

    private static double round(final double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private boolean animals(final boolean on) {
        try {
            final DedicatedServerProperties props = ((DedicatedServer) server).getProperties();
            final Field f = DedicatedServerProperties.class.getDeclaredField("spawnAnimals");
            f.setAccessible(true);
            f.setBoolean(props, on);
            return server.isSpawningAnimals() == on;
        } catch (final Throwable t) {
            LOGGER.info("[wagongate] the animals setting could not be changed: {}", t.toString());
            return false;
        }
    }

    private void force(final int[] centre) {
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                final int x = (centre[0] >> 4) + cx;
                final int z = (centre[1] >> 4) + cz;
                level.setChunkForced(x, z, true);
                forced.add(new long[] {x, z});
            }
        }
    }

    private BlockPos surface(final int x, final int z) {
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
    }

    private FakePlayer fake(final String name, final BlockPos at) {
        final FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    private IBuilding hut(final IColony colony, final BlockPos pos, final Block block, final int buildingLevel) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        final BlockEntity te = level.getBlockEntity(pos);
        if (!(te instanceof AbstractTileEntityColonyBuilding hut)) {
            LOGGER.info("[wagongate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[wagongate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }
}
