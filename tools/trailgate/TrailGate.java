package me.lovkar.trailgate;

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
import me.lovkar.war.campaign.MantleWagon;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanLookModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.item.WagonItem;
import me.lovkar.war.supporters.Supporters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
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
import java.util.UUID;

/**
 * Rig gate for 0.4.2, W10: the wagon follows the path its animals took, vanishes in a puff of dust where it does not fit, and comes back.
 *
 * <p>Oakford has a Caravan Post at level 5 and a carter; Millbrook, 400 blocks east, is its ally. Every scenario is a real caravan sent
 * by the bay and walked out by the carter's own AI, watched every tick while it leaves. The world is flat; the gate builds what each
 * scenario needs round the post and takes it away again.</p>
 * <ul>
 * <li>open ground: nothing built; the Merchant wagon stays on the path its animals walked (its centre within 0.6 block of the line of
 * their recorded middles), is never hidden, no puff is sent once the caravan has left the post's yard;</li>
 * <li>a hop on open ground: out of the yard the animals jump once with their own strength (as a horse does at the post's hut block);
 * from then on the wagon's wheels stay on the flat road (its height is the ground under it, not the animals'), so the hop is never
 * played back behind them;</li>
 * <li>a step up and a step down on open ground: a terrace one block high across the way out; the wagon climbs onto it and comes down
 * off it again without ever being hidden and without a puff;</li>
 * <li>an L-shaped lane, 5 wide and 3 high, that the walk-out must turn in: the same, with the animals seen to turn, and a wagon whose
 * box (measured here on its own, point by point) never stands in a block while it is shown;</li>
 * <li>a low beam across a lane the animals and the carter fit under (2 blocks of air): the wagon is hidden before its box reaches the
 * beam, at least one puff is sent, and after the lane it is shown again with a second puff, on the trail, of the right level and look;</li>
 * <li>catch-up: an animal 12 blocks from the carter, whose usual spot behind him is inside a wall, is put on a free spot with ground
 * under it within the heel distance; with no free spot at all it is not teleported;</li>
 * <li>the Mantle wagon through the same beam: every riding part shows nothing while the wagon is hidden and is back after it, the same
 * parts, none lost or doubled, and no Mantle particle is sent meanwhile.</li>
 * </ul>
 * <p>Pass conditions are positions and states, never timings.</p>
 */
@Mod("trailgate")
public final class TrailGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("trailgate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 120;
    private static final int TIMEOUT = 26000;
    /** The clock sends a caravan on paper after this many ticks of leaving. */
    private static final int LEAVING_WAIT = 3300;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};
    private static final String SALT = "trailgate-salt";
    private static final int LEVEL = 5;
    /** The box rules as the wagon keeps them (WagonBox.java): the shrink on its sides and ends, the curb, the headroom already in the view's height. */
    private static final double SHRINK = 0.1;
    private static final double CURB = 0.6;
    /** How far from the line of the animals' recorded middles the wagon's centre may be, blocks. */
    private static final double OFF_TRAIL = 0.6;
    /** Where the beam stands, blocks east of the post, and where the beam lane ends (after it the ground is open). */
    private static final int BEAM_X = 10;
    private static final int BEAM_END = 12;
    private static final int HEEL = 7;
    /** The hop: made this far east of the post (out of the yard). */
    private static final int HOP_FROM = 6;
    /** The steps: a terrace one block high across the way out, from this far east of the post to that far, and as wide as this both ways. */
    private static final int STEP_FROM = 8;
    private static final int STEP_TO = 18;
    private static final int STEP_HALF = 9;

    private enum Kind {
        OPEN, HOP, STEPS, L_LANE, BEAM, CATCH, MANTLE_BEAM
    }

    /** One caravan to send. */
    private record Scenario(String name, Kind kind, int rank) {
    }

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("open ground", Kind.OPEN, 0),
            new Scenario("a hop on open ground", Kind.HOP, 0),
            new Scenario("a step up and a step down on open ground", Kind.STEPS, 0),
            new Scenario("an L-shaped lane", Kind.L_LANE, 0),
            new Scenario("a low beam", Kind.BEAM, 0),
            new Scenario("catch-up", Kind.CATCH, 0),
            new Scenario("the Mantle wagon through the low beam", Kind.MANTLE_BEAM, 2));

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
    private final List<BlockPos> built = new ArrayList<>();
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
    private boolean catchDone;

    /** What one caravan showed, sampled every tick while it was leaving. */
    private static final class Obs {
        int samples;
        /** The animals' recorded middles since the wagon last stood off its trail: the line it must keep to. */
        final List<double[]> line = new ArrayList<>();
        double[] lastMid;
        int shownTicks;
        int shownTrailed;
        int hiddenTicks;
        int mismatch;
        int boxHits;
        String firstHit = "";
        double maxOff;
        double firstHiddenX = Double.NaN;
        int shownBeforeHide;
        int shownRun;
        int north;
        int east;
        int animalsOutside;
        String firstOutside = "";
        /** The last tick's state, and the last shown sample. */
        boolean lastShown = true;
        double lastX;
        boolean lastTrailed;
        int lastCmd = -1;
        double lastOff;
        /** The puffs sent in all, and when the wagon was first hidden after a good while shown. */
        int puffs;
        int puffsAtHide = -1;
        /** The Mantle wagon: parts in the world, parts shown, ids, and the particles sent while it was hidden. */
        final Set<UUID> partIds = new HashSet<>();
        int maxParts;
        int partsShownWhileHidden;
        int partsAtEnd = -1;
        int partsShownAtEnd = -1;
        int partsLost;
        int sentWhileHidden;
        int lastSent;
        boolean lastHidden;
        int partsShownMax;
        /** The steps: the highest the wagon's wheels stood above the yard while shown, and the last height they stood at. */
        double stepTop = -9.0;
        double stepLast = Double.NaN;
        /** The hop: whether the animals were made to jump, how high their middle rose, and the wagon's wheels off the flat road from then on. */
        boolean hopped;
        double hopTop;
        double hopWorst;
        int hopSamples;
        double hopLastFoot = Double.NaN;
    }

    public TrailGate(final IEventBus bus) {
        // after the wagon's own tick (normal priority, same event): the gate looks at what it just did
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[trailgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
            LOGGER.error("[trailgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            clearBuilt();
            WarConfig.supporterLooksForTests = null;
            WarConfig.caravanWagonEffectsForTests = null;
            Supporters.listingForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Caravans.roadsForTests = null;
            animals(animalsWere);
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[trailgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[trailgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        animalsWere = server.isSpawningAnimals();
        final boolean on = animals(true);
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
        LOGGER.info("[trailgate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
    }

    private void hire() {
        final WorkerBuildingModule module = post.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, post.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        carter = data;
        LOGGER.info("[trailgate] {} hired into Oakford's post: {}", data.getName(), ok);
        check("a carter is hired into the post", ok && Caravans.freeCarters(level, oakford, post).size() == 1, ok);
    }

    // ------------------------------------------------------------------ what is built

    private void put(final BlockPos at, final Block block) {
        level.setBlock(at, block.defaultBlockState(), 3);
        built.add(at.immutable());
    }

    private void clearBuilt() {
        if (level == null) {
            return;
        }
        for (final BlockPos p : built) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
        built.clear();
    }

    /** A lane: the cells (x, z) from the post that are open, walled three high all round except past {@code endX}. */
    private void lane(final List<int[]> boxes, final int endX) {
        final BlockPos p0 = post.getPosition();
        final Set<Long> open = new HashSet<>();
        for (final int[] b : boxes) {
            for (int x = b[0]; x <= b[1]; x++) {
                for (int z = b[2]; z <= b[3]; z++) {
                    open.add(key(x, z));
                }
            }
        }
        final Set<Long> walls = new HashSet<>();
        for (final int[] b : boxes) {
            for (int x = b[0] - 1; x <= b[1] + 1; x++) {
                for (int z = b[2] - 1; z <= b[3] + 1; z++) {
                    if (!open.contains(key(x, z)) && x <= endX) {
                        walls.add(key(x, z));
                    }
                }
            }
        }
        for (final long w : walls) {
            final int x = (int) (w / 4000L) - 1000;
            final int z = (int) (w % 4000L) - 1000;
            for (int y = 0; y < 3; y++) {
                put(p0.offset(x, y, z), Blocks.STONE_BRICKS);
            }
        }
    }

    private static long key(final int x, final int z) {
        return (x + 1000L) * 4000L + (z + 1000L);
    }

    private void buildFor(final Kind kind) {
        clearBuilt();
        if (kind == Kind.L_LANE) {
            // north out of the yard, then east: the walk-out to the east must turn
            lane(List.of(new int[] {-2, 2, -14, 4}, new int[] {-2, 24, -14, -10}), 24);
        } else if (kind == Kind.STEPS) {
            // a terrace one block high on open ground: the caravan walks up onto it and down off it again
            for (int x = STEP_FROM; x <= STEP_TO; x++) {
                for (int z = -STEP_HALF; z <= STEP_HALF; z++) {
                    put(post.getPosition().offset(x, 0, z), Blocks.STONE_BRICKS);
                }
            }
        } else if (kind == Kind.BEAM || kind == Kind.MANTLE_BEAM) {
            lane(List.of(new int[] {-2, BEAM_END, -2, 2}), BEAM_END);
            // the beam: one block across the lane, its underside two blocks above the road
            for (int z = -2; z <= 2; z++) {
                put(post.getPosition().offset(BEAM_X, 2, z), Blocks.STONE_BRICKS);
            }
        }
    }

    // ------------------------------------------------------------------ one caravan after another

    private void next() {
        index++;
        clearBuilt();
        if (index >= SCENARIOS.size()) {
            finish();
            return;
        }
        sc = SCENARIOS.get(index);
        obs = new Obs();
        waitingHome = false;
        post.setBuildingLevel(LEVEL);
        buildFor(sc.kind);
        WarConfig.supporterLooksForTests = sc.kind == Kind.MANTLE_BEAM ? Boolean.TRUE : null;
        if (sc.kind == Kind.MANTLE_BEAM) {
            Supporters.listingForTests = listing(owner.getUUID(), 2);
            CaravanLookModule.choose(post, MantleWagon.STYLE);
            Supporters.listingForTests = listing(owner.getUUID(), sc.rank);
            WarConfig.caravanWagonEffectsForTests = "all";
        }
        MantleWagon.resetCountsForTests();
        CaravanWagon.resetPuffsForTests();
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
        LOGGER.info("[trailgate] {}: caravan {} sent from a level {} post", sc.name, trip.id, post.getBuildingLevel());
        if (sc.kind == Kind.CATCH) {
            catchUp();
            in(60, this::endCatch);
        }
    }

    private static Supporters.Listing listing(final UUID who, final int rank) {
        return rank <= 0 ? new Supporters.Listing(SALT, Map.of()) : new Supporters.Listing(SALT, Map.of(Supporters.hash(SALT, who), rank));
    }

    /** Every tick: look at the caravan that is leaving, and when it is on the road (or time is up) judge it. */
    private void watch() {
        if (trip == null || waitingHome || sc == null || sc.kind == Kind.CATCH) {
            return;
        }
        if (Caravans.LEAVING.equals(trip.phase)) {
            sample();
            final int age = tick - sentAt;
            if (age > LEAVING_WAIT) {
                check(sc.name + ": the caravan left in time", false, "still leaving after " + age + " ticks");
                judge();
            }
            return;
        }
        judge();
    }

    // ------------------------------------------------------------------ looking

    private void sample() {
        final Obs o = obs;
        o.samples++;
        final List<Animal> beasts = CaravanBeast.animals(level, trip.id);
        final Display.ItemDisplay display = CaravanWagon.displayFor(level, trip.id);
        final CaravanWagon.View v = CaravanWagon.viewOf(level, trip.id);
        if (display == null || v == null || beasts.isEmpty()) {
            o.line.clear();
            o.lastMid = null;
            return;
        }
        double mx = 0;
        double mz = 0;
        for (final Animal a : beasts) {
            mx += a.getX();
            mz += a.getZ();
        }
        final double[] mid = {mx / beasts.size(), mz / beasts.size()};
        for (final Animal a : beasts) {
            if (!insideLane(a.getX(), a.getZ())) {
                o.animalsOutside++;
                if (o.firstOutside.isEmpty()) {
                    o.firstOutside = "tick " + tick + " at " + round(a.getX()) + "," + round(a.getZ());
                }
            }
        }
        // which way the animals went: the L-lane must have turned them
        if (o.lastMid != null) {
            final double dx = mid[0] - o.lastMid[0];
            final double dz = mid[1] - o.lastMid[1];
            if (Math.hypot(dx, dz) > 0.9) {
                LOGGER.info("[trailgate] {}: the animals' middle moved {} blocks in one tick at tick {}, to {}, {}", sc.name, round(Math.hypot(dx, dz)), tick,
                        round(mid[0]), round(mid[1]));
            }
            if (dz < -0.05 && Math.abs(dz) > Math.abs(dx)) {
                o.north++;
            } else if (dx > 0.05 && Math.abs(dx) > Math.abs(dz)) {
                o.east++;
            }
        }
        o.lastMid = mid;
        if (!v.trailed() && o.lastTrailed) {
            o.line.clear();                                  // it was hitched up again (or the trail broke): a new line from here
        }
        o.line.add(mid);
        final boolean visible = !display.getSlot(0).get().isEmpty();
        if (visible != v.shown()) {
            o.mismatch++;
        }
        if (sc.kind == Kind.HOP) {
            hop(o, beasts, v, visible);
        }
        final double off = v.trailed() ? distToLine(o.line, display.getX(), display.getZ()) : 0.0;
        if (visible) {
            o.shownTicks++;
            if (v.trailed()) {
                o.shownTrailed++;
                o.maxOff = Math.max(o.maxOff, off);
            }
            final int hits = boxHits(v, display);
            if (hits > 0) {
                o.boxHits++;
                if (o.firstHit.isEmpty()) {
                    o.firstHit = "tick " + tick + " at " + round(display.getX()) + "," + round(display.getZ()) + " yaw " + round(display.getYRot())
                            + " hits " + hits;
                }
            }
            if (sc.kind == Kind.STEPS) {
                o.stepTop = Math.max(o.stepTop, v.foot() - post.getPosition().getY());
                o.stepLast = v.foot() - post.getPosition().getY();
            }
            o.lastCmd = WagonItem.cmdOf(display.getSlot(0).get());
            o.lastOff = off;
            o.shownRun++;
        } else {
            o.hiddenTicks++;
            // the first time it is hidden after a good while shown (not in the yard, where the post's own block may stand in its way)
            if (o.lastShown && o.shownRun >= 20 && Double.isNaN(o.firstHiddenX)) {
                o.firstHiddenX = display.getX();
                o.shownBeforeHide = o.shownRun;
                o.puffsAtHide = CaravanWagon.puffs();
            }
            o.shownRun = 0;
        }
        if (visible != o.lastShown) {
            LOGGER.info("[trailgate] {}: the wagon {} at tick {} at {}, {} (the post is at {}, {}), puffs so far {}", sc.name, visible ? "is shown again" : "is hidden", tick,
                    round(display.getX()), round(display.getZ()), post.getPosition().getX(), post.getPosition().getZ(), CaravanWagon.puffs());
        }
        o.lastShown = visible;
        o.lastX = display.getX();
        o.lastTrailed = v.trailed();
        if (sc.kind == Kind.MANTLE_BEAM) {
            mantleParts(o, display, visible);
        }
    }

    /**
     * The hop: once the wagon has stood on its trail a while and the animals are out of the yard and on the ground, every one of them
     * jumps with its own strength, all in the same tick; from then on, while the wagon is shown, how far its wheels are from the
     * animals' height (their middle, as wagongate measures it).
     */
    private void hop(final Obs o, final List<Animal> beasts, final CaravanWagon.View v, final boolean visible) {
        double cy = 0;
        boolean grounded = true;
        for (final Animal a : beasts) {
            cy += a.getY();
            grounded &= a.onGround();
        }
        cy /= beasts.size();
        if (!o.hopped) {
            if (visible && v.trailed() && o.shownTrailed >= 20 && grounded && o.lastMid != null
                    && o.lastMid[0] >= post.getPosition().getX() + HOP_FROM) {
                for (final Animal a : beasts) {
                    final Vec3 m = a.getDeltaMovement();
                    a.setDeltaMovement(m.x, a.getAttributeValue(Attributes.JUMP_STRENGTH), m.z);
                }
                o.hopped = true;
                LOGGER.info("[trailgate] {}: the animals hop at tick {}, {} blocks east of the post", sc.name, tick,
                        round(o.lastMid[0] - post.getPosition().getX()));
            }
            return;
        }
        o.hopTop = Math.max(o.hopTop, cy - post.getPosition().getY());
        if (visible) {
            o.hopSamples++;
            o.hopWorst = Math.max(o.hopWorst, Math.abs(v.foot() - post.getPosition().getY()));
            o.hopLastFoot = v.foot();
        }
    }

    private void mantleParts(final Obs o, final Display.ItemDisplay wagon, final boolean visible) {
        final List<? extends Display.ItemDisplay> marked = level.getEntities(EntityType.ITEM_DISPLAY, MantleWagon::marked);
        int shown = 0;
        for (final Display.ItemDisplay part : marked) {
            o.partIds.add(part.getUUID());
            if (!part.getSlot(0).get().isEmpty()) {
                shown++;
            }
        }
        o.maxParts = Math.max(o.maxParts, marked.size());
        o.partsShownMax = Math.max(o.partsShownMax, shown);
        if (!visible) {
            o.partsShownWhileHidden += shown;
        }
        final int sent = MantleWagon.particlesSent();
        if (!visible && o.lastHidden) {
            o.sentWhileHidden += sent - o.lastSent;
        }
        o.lastSent = sent;
        o.lastHidden = !visible;
        o.partsAtEnd = marked.size();
        o.partsShownAtEnd = shown;
    }

    /** Whether a point stands inside the lane of this scenario (or past its open end, or in no lane at all). */
    private boolean insideLane(final double x, final double z) {
        final double px = post.getPosition().getX();
        final double pz = post.getPosition().getZ();
        if (sc.kind == Kind.L_LANE) {
            if (x >= px + 25) {
                return true;
            }
            return (x >= px - 2 && x < px + 3 && z >= pz - 14 && z < pz + 5) || (x >= px - 2 && z >= pz - 14 && z < pz - 9);
        }
        if (sc.kind == Kind.BEAM || sc.kind == Kind.MANTLE_BEAM) {
            return x >= px + BEAM_END + 1 || (x >= px - 2 && z >= pz - 2 && z < pz + 3);
        }
        return true;
    }

    /** The distance (flat) from a point to the polyline of the animals' middles. */
    private static double distToLine(final List<double[]> line, final double x, final double z) {
        if (line.isEmpty()) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        double[] p = line.get(0);
        best = Math.hypot(x - p[0], z - p[1]);
        for (int i = 1; i < line.size(); i++) {
            final double[] q = line.get(i);
            final double sx = q[0] - p[0];
            final double sz = q[1] - p[1];
            final double len2 = sx * sx + sz * sz;
            double t = len2 < 1.0e-9 ? 0.0 : ((x - p[0]) * sx + (z - p[1]) * sz) / len2;
            t = Math.max(0.0, Math.min(1.0, t));
            best = Math.min(best, Math.hypot(x - (p[0] + sx * t), z - (p[1] + sz * t)));
            p = q;
        }
        return best;
    }

    /**
     * How many sample points of the wagon's shrunk box, laid out here on their own from the box the wagon reports, lie inside a block's
     * collision shape: the box turned to the display's yaw (ahead is (-sin, cos), left (cos, sin)), shrunk by 0.1 on its sides and ends,
     * from a curb above the wheels' foot to the roof with its headroom.
     */
    private int boxHits(final CaravanWagon.View v, final Display.ItemDisplay d) {
        final double r = Math.toRadians(d.getYRot());
        final double fx = -Math.sin(r);
        final double fz = Math.cos(r);
        final double lx = Math.cos(r);
        final double lz = Math.sin(r);
        final double eps = 0.004;
        final double u0 = -v.right() + SHRINK + eps;
        final double u1 = v.left() - SHRINK - eps;
        final double w0 = -v.back() + SHRINK + eps;
        final double w1 = v.front() - SHRINK - eps;
        final double y0 = v.foot() + CURB + eps;
        final double y1 = v.foot() + v.height() - eps;
        int hits = 0;
        for (double u = u0; u <= u1 + 1.0e-9; u += 0.1) {
            for (double w = w0; w <= w1 + 1.0e-9; w += 0.1) {
                for (double y = y0; y <= y1 + 1.0e-9; y += 0.2) {
                    final double x = d.getX() + lx * u + fx * w;
                    final double z = d.getZ() + lz * u + fz * w;
                    final BlockPos at = BlockPos.containing(x, y, z);
                    if (at.equals(post.getPosition())) {
                        continue;                            // the post's own hut block is no obstacle to its wagon
                    }
                    final BlockState state = level.getBlockState(at);
                    if (state.isAir() || state.getCollisionShape(level, at).isEmpty()) {
                        continue;
                    }
                    for (final AABB box : state.getCollisionShape(level, at).toAabbs()) {
                        if (box.move(at).contains(x, y, z)) {
                            hits++;
                            break;
                        }
                    }
                }
            }
        }
        return hits;
    }

    // ------------------------------------------------------------------ judging

    private int displays() {
        return level.getEntities(EntityType.ITEM_DISPLAY, e -> e.isAlive() && (e.getPersistentData().contains(CaravanWagon.TAG)
                || e.getPersistentData().contains(MantleWagon.TAG))).size();
    }

    private int tagged() {
        return level.getEntities(EntityTypeTest.forClass(Animal.class), e -> e.isAlive() && e.getPersistentData().contains(CaravanBeast.TAG)).size();
    }

    private void judge() {
        waitingHome = true;
        final Obs o = obs;
        final String n = sc.name;
        final long id = trip.id;
        o.puffs = CaravanWagon.puffs();
        final int want = WagonItem.cmd(sc.kind == Kind.MANTLE_BEAM ? MantleWagon.STYLE : 0, LEVEL, sc.kind == Kind.MANTLE_BEAM ? MantleWagon.BODY : 0);
        LOGGER.info("[trailgate] {}: {} samples, shown {} (on its trail {}), hidden {}, puffs {}, off the trail at most {}, box hits {}, north {} east {},"
                        + " first hidden at x {}, last model {}", n, o.samples, o.shownTicks, o.shownTrailed, o.hiddenTicks, o.puffs, round(o.maxOff),
                o.boxHits, o.north, o.east, round(o.firstHiddenX), o.lastCmd);
        check(n + ": the wagon shows what the display shows (shown <=> item not empty)", o.mismatch == 0, o.mismatch + " ticks differ");
        check(n + ": the wagon was seen on its trail for a good while (60 ticks or more, shown)", o.shownTrailed >= 60, o.shownTrailed);
        check(n + ": while shown its centre stays within " + OFF_TRAIL + " block of the line of the animals' recorded middles", o.maxOff <= OFF_TRAIL,
                "at most " + round(o.maxOff));
        check(n + ": while shown its box never stands in a block", o.boxHits == 0, o.boxHits + " ticks, first: " + o.firstHit);
        check(n + ": the animals always stood inside the lane (none was put on the far side of a wall)", o.animalsOutside == 0,
                o.animalsOutside + " animal-ticks outside, first " + o.firstOutside);
        switch (sc.kind) {
            case OPEN -> {
                check(n + ": the wagon is never hidden and no puff is sent", o.hiddenTicks == 0 && o.puffs == 0, o.hiddenTicks + " hidden ticks, " + o.puffs + " puffs");
            }
            case STEPS -> {
                check(n + ": the wagon is never hidden and no puff is sent, up the step and down it", o.hiddenTicks == 0 && o.puffs == 0,
                        o.hiddenTicks + " hidden ticks, " + o.puffs + " puffs");
                check(n + ": the wagon climbed onto the terrace (its wheels stood a block up) and came down again to the yard's height",
                        o.stepTop > 0.95 && o.stepTop < 1.05 && Math.abs(o.stepLast) < 0.05, "top " + round(o.stepTop) + ", last " + round(o.stepLast));
            }
            case HOP -> {
                check(n + ": the animals hopped on the open road (their middle rose 2 blocks or more)", o.hopped && o.hopTop >= 2.0,
                        "hopped " + o.hopped + ", rose " + round(o.hopTop));
                check(n + ": from the hop on the wagon's wheels stay on the flat road (the hop is never played back behind them)",
                        o.hopSamples >= 40 && o.hopWorst < 0.05 && Math.abs(o.hopLastFoot - post.getPosition().getY()) < 0.05,
                        o.hopSamples + " shown samples, worst " + round(o.hopWorst) + ", last foot " + round(o.hopLastFoot - post.getPosition().getY())
                                + " above the road");
            }
            case L_LANE -> {
                check(n + ": the animals were turned by the lane (north, then east)", o.north >= 20 && o.east >= 20, "north " + o.north + ", east " + o.east);
            }
            case BEAM, MANTLE_BEAM -> {
                final double beamX = post.getPosition().getX() + BEAM_X;
                check(n + ": the wagon was shown for a good while, then hidden before its box reached the beam (never shown in it), with a puff",
                        !Double.isNaN(o.firstHiddenX) && o.hiddenTicks >= 1 && o.puffs >= 1, o.shownBeforeHide + " shown ticks before, " + o.hiddenTicks
                                + " hidden, " + o.puffs + " puffs");
                check(n + ": it was hidden short of the beam (its centre west of the beam's far side)", o.firstHiddenX < beamX + 1.0, "hidden at x " + round(o.firstHiddenX)
                        + ", beam at " + beamX);
                check(n + ": after the lane it is shown again, with a second puff, on its trail, of the right level and look (model " + want + " or " + (want + 1) + ")",
                        o.lastShown && o.lastTrailed && o.puffsAtHide >= 1 && o.puffs > o.puffsAtHide && o.lastX > beamX + 2.0 && (o.lastCmd == want || o.lastCmd == want + 1),
                        "shown " + o.lastShown + ", trailed " + o.lastTrailed + ", puffs " + o.puffsAtHide + " -> " + o.puffs + ", x " + round(o.lastX) + ", model " + o.lastCmd);
                if (sc.kind == Kind.MANTLE_BEAM) {
                    final int parts = MantleWagon.partsAt(LEVEL);
                    check(n + ": every riding part shows nothing while the wagon is hidden", o.partsShownWhileHidden == 0 && o.hiddenTicks > 0,
                            "shown part-ticks while hidden " + o.partsShownWhileHidden);
                    check(n + ": all " + parts + " parts were shown before and are shown again after it, the same ones, none lost or doubled",
                            o.partsShownMax == parts && o.partsShownAtEnd == parts && o.partsAtEnd == parts && o.maxParts == parts && o.partIds.size() == parts,
                            "most shown " + o.partsShownMax + ", at the end " + o.partsShownAtEnd + " shown of " + o.partsAtEnd + ", most in the world " + o.maxParts
                                    + ", distinct ids " + o.partIds.size());
                    check(n + ": no Mantle particle is sent while it is hidden (and some are sent while it is shown)", o.sentWhileHidden == 0 && MantleWagon.particlesSent() > 0,
                            o.sentWhileHidden + " while hidden, " + MantleWagon.particlesSent() + " in all");
                }
            }
            default -> {
            }
        }
        // gone when the caravan is on the road, the wagon with its parts
        if (Caravans.LEAVING.equals(trip.phase)) {
            Caravans.markReady(id);
            Caravans.of(server).tick(server, now());
        }
        final boolean out = Caravans.OUT.equals(trip.phase);
        check(n + ": on the road every animal, the wagon and its parts are gone", out && CaravanBeast.animals(level, id).isEmpty() && tagged() == 0
                && CaravanWagon.displayFor(level, id) == null && displays() == 0, "phase " + trip.phase + ", marked left " + tagged() + " / " + displays());
        clearBuilt();
        bringHome();
    }

    private void bringHome() {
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

    // ------------------------------------------------------------------ catch-up

    /**
     * An animal 12 blocks from the carter, who stands where the spot behind him is inside a wall: it is put on a free spot with ground
     * under it and within the heel distance. With no free spot at all it is not teleported. All in one tick, on open ground away from
     * the post, with the carter and the animals put back afterwards.
     */
    private void catchUp() {
        final AbstractEntityCitizen c = carter.getEntity().orElse(null);
        if (c == null) {
            check("catch-up: the carter is in the world", false, "no entity");
            return;
        }
        final List<Animal> beasts = CaravanBeast.spawn(trip, c);
        check("catch-up: the animals are made at the post", beasts.size() == 2, beasts.size());
        if (beasts.size() != 2) {
            return;
        }
        final BlockPos site = surface(40, 40);
        final double[][] homeAnimals = new double[2][];
        for (int i = 0; i < 2; i++) {
            homeAnimals[i] = new double[] {beasts.get(i).getX(), beasts.get(i).getY(), beasts.get(i).getZ()};
        }
        final double[] home = {c.getX(), c.getY(), c.getZ()};
        final float homeYaw = c.getYRot();
        c.getNavigation().stop();
        c.teleportTo(site.getX() + 0.5, site.getY(), site.getZ() + 0.5);
        c.setYRot(0f);
        c.yBodyRot = 0f;
        // yaw 0 faces south (+z): "behind" is north, 2.4 blocks, the pair 0.75 either side of the line
        final int gy = site.getY();
        final List<BlockPos> wall = new ArrayList<>();
        for (int x = site.getX() - 4; x <= site.getX() + 4; x++) {
            for (int z = site.getZ() - 4; z <= site.getZ() - 2; z++) {
                for (int y = 0; y < 3; y++) {
                    wall.add(new BlockPos(x, gy + y, z));
                }
            }
        }
        for (final BlockPos p : wall) {
            put(p, Blocks.STONE_BRICKS);
        }
        // the usual spots are in the wall
        boolean inWall = true;
        final double[] sides = {-0.75, 0.75};
        for (final double side : sides) {
            final BlockPos usual = BlockPos.containing(site.getX() + 0.5 + side, gy + 0.5, site.getZ() + 0.5 - 2.4);
            inWall &= !level.getBlockState(usual).getCollisionShape(level, usual).isEmpty();
        }
        check("catch-up: the spot behind the carter, where an animal used to be put, is inside a wall", inWall, "wall " + wall.size() + " blocks");
        for (int i = 0; i < 2; i++) {
            beasts.get(i).getNavigation().stop();
            beasts.get(i).teleportTo(site.getX() + 0.5 + sides[i], gy, site.getZ() + 0.5 + 12.0);
        }
        CaravanBeast.heel(trip, c);
        for (int i = 0; i < 2; i++) {
            final Animal a = beasts.get(i);
            final boolean free = !level.getBlockCollisions(a, a.getBoundingBox()).iterator().hasNext();
            final BlockPos under = BlockPos.containing(a.getX(), a.getY() - 0.1, a.getZ());
            final boolean sturdy = level.getBlockState(under).isFaceSturdy(level, under, Direction.UP);
            final boolean seen = level.clip(new ClipContext(c.getEyePosition(), new Vec3(a.getX(), a.getY() + 0.9, a.getZ()), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, c)).getType() == HitResult.Type.MISS;
            final double d = a.distanceTo(c);
            check("catch-up: animal " + (i + 1) + " of the pair, brought to heel with the spot behind the carter walled, has a bounding box free of blocks,"
                            + " ground under it, is in the carter's sight and within " + HEEL + " blocks of him", free && sturdy && seen && d <= HEEL,
                    "free " + free + ", ground " + sturdy + ", in sight " + seen + ", " + round(d) + " blocks from the carter, at " + round(a.getX()) + "," + round(a.getY()) + "," + round(a.getZ()));
        }
        clearBuilt();
        // no free spot anywhere near him: a block of stone with a pocket for the carter alone; the animals stay where they are
        for (int x = site.getX() - 9; x <= site.getX() + 9; x++) {
            for (int z = site.getZ() - 9; z <= site.getZ() + 9; z++) {
                if (x == site.getX() && z == site.getZ()) {
                    continue;
                }
                for (int y = 0; y < 4; y++) {
                    put(new BlockPos(x, gy + y, z), Blocks.STONE_BRICKS);
                }
            }
        }
        final double[][] far = new double[2][];
        for (int i = 0; i < 2; i++) {
            beasts.get(i).teleportTo(site.getX() + 0.5 + sides[i], gy, site.getZ() + 0.5 + 12.0);
            far[i] = new double[] {beasts.get(i).getX(), beasts.get(i).getY(), beasts.get(i).getZ()};
        }
        CaravanBeast.heel(trip, c);
        boolean stayed = true;
        for (int i = 0; i < 2; i++) {
            final Animal a = beasts.get(i);
            stayed &= Math.abs(a.getX() - far[i][0]) < 1.0e-6 && Math.abs(a.getY() - far[i][1]) < 1.0e-6 && Math.abs(a.getZ() - far[i][2]) < 1.0e-6;
        }
        check("catch-up: with no free spot anywhere near the carter an animal is not teleported (it walks)", stayed, "stayed " + stayed);
        clearBuilt();
        // everything back where it was
        c.getNavigation().stop();
        c.teleportTo(home[0], home[1], home[2]);
        c.setYRot(homeYaw);
        for (int i = 0; i < 2; i++) {
            beasts.get(i).getNavigation().stop();
            beasts.get(i).teleportTo(homeAnimals[i][0], homeAnimals[i][1], homeAnimals[i][2]);
        }
        catchDone = true;
    }

    private void endCatch() {
        waitingHome = true;
        check("catch-up: the test ran", catchDone, catchDone);
        if (Caravans.LEAVING.equals(trip.phase)) {
            Caravans.markReady(trip.id);
            Caravans.of(server).tick(server, now());
        }
        check("catch-up: on the road every animal and the wagon are gone", Caravans.OUT.equals(trip.phase) && CaravanBeast.animals(level, trip.id).isEmpty()
                && tagged() == 0 && displays() == 0, "phase " + trip.phase + ", marked left " + tagged() + " / " + displays());
        bringHome();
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
            LOGGER.info("[trailgate] the animals setting could not be changed: {}", t.toString());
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
            LOGGER.info("[trailgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[trailgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }
}
