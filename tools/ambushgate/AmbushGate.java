package me.lovkar.ambushgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.mojang.authlib.GameProfile;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Ambush;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.campaign.WarLog;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Standing;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rig gate for 0.4.1 W3: bandit ambushes on long caravan roads, and wounded guards.
 *
 * <p>Oakford stands 1600 blocks east of spawn with a town hall, three level-1 guard towers with a knight each, a level-2
 * Caravan Post (A) with two of them assigned and a level-1 post (B) with nobody, each with a carter. Millbrook, its ally,
 * stands 800 blocks further east. Every roll is forced through the test hooks; the trips are real ones, left and brought
 * home by the clock's own {@code tick}. The gate:</p>
 * <ol>
 * <li>the rules without a trip: who can be ambushed (a bird, a trip under the minutes, ambushes off by 0 minutes or 0
 *     percent are never), the chance roll, a point a quarter to three quarters of the way out, the bandits (2..5, one
 *     more per full 1,000 blocks), a guard's worth 1 + combat / 10;</li>
 * <li>a short trip is never ambushed, whatever the roll;</li>
 * <li>a long trip is decided at leave, the decision is saved and read back (an old save has none), and it is played out
 *     by the clock at its point: a strong escort (as strong as the bandits, no stronger) drives them off, loses nothing
 *     and nobody is hurt on a good roll; on a bad roll the guards come home wounded, the wound shown by the Guards tab,
 *     and a wounded guard does not ride with the next caravan until he is healed; with {@code caravanGuardsCanDie} on a
 *     won fight still kills nobody;</li>
 * <li>a weaker escort loses goods by the robbery's rule (at most half, shared with Thieves' robberies), every guard
 *     comes home wounded and none dies by default, however the roll falls; the bridge keeps counting the guards;</li>
 * <li>no escort loses goods the same way;</li>
 * <li>with {@code caravanGuardsCanDie} on and a bad roll the guards of a lost fight die cleanly at home; on a good roll
 *     they are only wounded;</li>
 * <li>a wound whose guard is not in the world yet waits (and is saved) and is applied in the slow pass;</li>
 * <li>every ambush wrote a letter and a war-log line of the kind {@code ambush}.</li>
 * </ol>
 */
@Mod("ambushgate")
public final class AmbushGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("ambushgate");
    private static final String BRIDGE = "me.lovkar.war.api.WarBridge";
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int START = 160;
    private static final int PAUSE = 60;
    private static final int TIMEOUT = 5000;
    private static final int[] OAK = {1590, 8};
    private static final int[] MILL = {2400, 8};
    private static final String LETTER = "com.colonies_at_war.caravan.letter.";

    private int tick;
    private int stage;
    private int stageTick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost postA;
    private BuildingCaravanPost postB;
    private final List<IBuilding> towers = new ArrayList<>();
    private final List<ICitizenData> towerGuards = new ArrayList<>();
    private ICitizenData carterA;
    private ICitizenData carterB;
    private final List<long[]> forced = new ArrayList<>();
    private final List<Runnable> steps = new ArrayList<>();
    private int fails;
    private int checks;
    private boolean finished;

    // what one scenario carries from its begin to its verify
    private Caravans.Trip trip;
    private int[] escort = new int[0];
    private int setOut;
    private ICitizenData ghost;

    public AmbushGate(final IEventBus bus) {
        // ahead of the caravan clock, as the post gate
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[ambushgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private long now() {
        return server.overworld().getGameTime();
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (finished) {
            return;
        }
        tick++;
        server = e.getServer();
        try {
            if (stage == 0 && tick == SETUP) {
                setUp();
                stage = 1;
            } else if (stage == 1 && tick == HIRE) {
                if (oakford == null || millbrook == null || postA == null || postB == null || towers.size() != 3) {
                    check("the two colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
                stage = 2;
            } else if (stage == 2 && tick == START) {
                if (towerGuards.size() != 3 || carterA == null || carterB == null) {
                    check("a knight in each of three towers, a carter in each post", false, towerGuards.size() + " guards");
                    finish();
                    return;
                }
                CaravanGuardsModule.assign(postA, towerGuards.get(0).getId());
                CaravanGuardsModule.assign(postA, towerGuards.get(1).getId());
                plan();
                stage = 3;
                stageTick = tick;
            } else if (stage == 3 && tick - stageTick >= PAUSE) {
                if (steps.isEmpty()) {
                    finish();
                    return;
                }
                stageTick = tick;
                steps.remove(0).run();
            }
            if (!finished && tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "stage " + stage + ", " + steps.size() + " steps left");
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[ambushgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.caravanAmbushMinMinutesForTests = null;
            WarConfig.caravanAmbushChanceForTests = null;
            WarConfig.caravanGuardsCanDieForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Ambush.chanceRollForTests = null;
            Ambush.whereForTests = null;
            Ambush.banditsForTests = null;
            Ambush.hurtRollForTests = null;
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[ambushgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[ambushgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the bridge, as Colonist Thieves sees it

    private int convoyEscort(final long id) throws ReflectiveOperationException {
        final Method m = Class.forName(BRIDGE).getMethod("convoyEscort", ServerLevel.class, long.class);
        return (Integer) m.invoke(null, level, id);
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        force(OAK);
        force(MILL);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        owner = fake("ambush_owner", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("ambush_millbrook", mill), "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null) {
            check("two colonies are created", false, oakford + " " + millbrook);
            return;
        }
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block tower = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutguardtower"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        final IBuilding a = hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 2);
        final IBuilding b = hut(oakford, oak.offset(-10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1);
        postA = a instanceof BuildingCaravanPost p ? p : null;
        postB = b instanceof BuildingCaravanPost p ? p : null;
        for (final BlockPos at : List.of(oak.offset(0, 0, -12), oak.offset(12, 0, -14), oak.offset(-12, 0, -14))) {
            final IBuilding t = hut(oakford, at, tower, 1);
            if (t instanceof BuildingGuardTower) {
                towers.add(t);
            }
        }
        WarConfig.allianceNeedsWarmForTests = false;
        final String offered = Terms.offerAlliance(level, oakford, millbrook.getID());
        final String accepted = Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[ambushgate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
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
            LOGGER.info("[ambushgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[ambushgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private ICitizenData hireInto(final IBuilding building, final BlockPos at) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, at);
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[ambushgate] {} (#{}) hired into {}: {}", data.getName(), data.getId(), building.getClass().getSimpleName(), ok);
        return ok ? data : null;
    }

    private void hire() {
        for (final IBuilding t : towers) {
            final ICitizenData g = hireInto(t, t.getPosition().offset(2, 1, 2));
            if (g != null) {
                towerGuards.add(g);
            }
        }
        carterA = hireInto(postA, postA.getPosition().offset(-2, 1, 2));
        carterB = hireInto(postB, postB.getPosition().offset(2, 1, 2));
    }

    // ------------------------------------------------------------------ helpers

    private ICitizenData citizen(final int id) {
        return oakford.getCitizenManager().getCivilian(id);
    }

    private AbstractEntityCitizen entityOf(final int id) {
        final ICitizenData c = citizen(id);
        return c == null ? null : c.getEntity().orElse(null);
    }

    private void healAll() {
        for (final ICitizenData g : towerGuards) {
            final AbstractEntityCitizen e = g.getEntity().orElse(null);
            if (e != null && e.isAlive()) {
                e.setHealth(e.getMaxHealth());
            }
        }
    }

    /** The forced rolls, for an ambush at half way: chance 100 percent, the roll under it, a point, and the bandits. */
    private void hooks(final double chanceRoll, final Integer bandits, final double hurtRoll) {
        WarConfig.caravanAmbushChanceForTests = 100;
        WarConfig.caravanAmbushMinMinutesForTests = 0.5;
        Ambush.chanceRollForTests = chanceRoll;
        Ambush.whereForTests = 0.5;
        Ambush.banditsForTests = bandits;
        Ambush.hurtRollForTests = hurtRoll;
    }

    private void load(final BuildingCaravanPost post, final int bread) {
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, bread));
        final String no = CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), bread, Caravans.SEND, 0L);
        if (no != null) {
            LOGGER.info("[ambushgate] could not load {} bread: {}", bread, Terms.text(no).getString());
        }
    }

    private static int count(final List<ItemStack> goods) {
        int n = 0;
        for (final ItemStack stack : goods) {
            n += stack.getCount();
        }
        return n;
    }

    private Caravans.Trip send(final BuildingCaravanPost post, final int guards) {
        load(post, 64);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), guards, Caravans.BY_CARAVAN);
        trip = sent.trip();
        if (trip == null) {
            LOGGER.info("[ambushgate] could not send: {}", Terms.text(sent.reason()).getString());
            return null;
        }
        escort = trip.guards.clone();
        setOut = trip.setOutWith;
        return trip;
    }

    /** The carter has walked it out: the clock lets it leave, and decides about the bandits. */
    private void leave(final Caravans.Trip t) {
        Caravans.markReady(t.id);
        Caravans.of(server).tick(server, now());
    }

    /** The clock reaches the point of the ambush. */
    private void strike(final Caravans.Trip t) {
        Caravans.of(server).tick(server, t.ambushAt);
    }

    private void home(final Caravans.Trip t) {
        final Caravans data = Caravans.of(server);
        t.arrive = now();
        data.tick(server, now());
        t.home = now();
        data.tick(server, now());
    }

    private double worth(final int[] ids) {
        double w = 0;
        for (final int id : ids) {
            w += Ambush.strength(citizen(id));
        }
        return w;
    }

    private int lettersOf(final String key) {
        int n = 0;
        for (final Letters.Letter letter : Letters.all(server, oakford.getID())) {
            if (letter.key().equals(key)) {
                n++;
            }
        }
        return n;
    }

    private int ambushLines() {
        int n = 0;
        for (final WarLog.Entry entry : Campaigns.log(level).about(oakford.getID(), 200)) {
            if (WarLog.AMBUSH.equals(entry.kind())) {
                n++;
            }
        }
        return n;
    }

    private boolean allWounded(final int[] ids) {
        for (final int id : ids) {
            final AbstractEntityCitizen e = entityOf(id);
            if (e == null || !e.isAlive() || !(e.getHealth() < e.getMaxHealth()) || !CaravanGuardsModule.wounded(citizen(id))
                    || CaravanGuardsModule.state(level, oakford, citizen(id)) != CaravanGuardsModule.WOUNDED) {
                return false;
            }
        }
        return ids.length > 0;
    }

    private boolean noneWounded(final int[] ids) {
        for (final int id : ids) {
            final AbstractEntityCitizen e = entityOf(id);
            if (e == null || !e.isAlive() || e.getHealth() < e.getMaxHealth() || CaravanGuardsModule.wounded(citizen(id))) {
                return false;
            }
        }
        return true;
    }

    private String healths(final int[] ids) {
        final List<String> out = new ArrayList<>();
        for (final int id : ids) {
            final AbstractEntityCitizen e = entityOf(id);
            out.add(e == null ? "#" + id + " no entity" : "#" + id + " " + e.getHealth() + "/" + e.getMaxHealth() + (e.isAlive() ? "" : " dead"));
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ the plan

    private void plan() {
        steps.add(this::rules);
        steps.add(this::shortBegin);
        steps.add(this::shortVerify);
        steps.add(this::strongBegin);
        steps.add(this::strongVerify);
        steps.add(this::hurtBegin);
        steps.add(this::hurtVerify);
        steps.add(this::weakBegin);
        steps.add(this::weakVerify);
        steps.add(this::aloneBegin);
        steps.add(this::aloneVerify);
        steps.add(this::tollBegin);
        steps.add(this::tollVerify);
        steps.add(this::mayDieBegin);
        steps.add(this::mayDieVerify);
        steps.add(this::deathBegin);
        steps.add(this::deathVerify);
        steps.add(this::lettersVerify);
    }

    // ------------------------------------------------------------------ 1: the rules, without a trip

    private Caravans.Trip synthetic(final String kind, final int travel, final BlockPos from, final BlockPos to) {
        final Caravans.Trip t = new Caravans.Trip();
        t.kind = kind;
        t.travel = travel;
        t.post = from.asLong();
        t.dest = to.asLong();
        t.departed = 1000;
        t.arrive = 1000 + travel;
        return t;
    }

    private void rules() {
        final BlockPos zero = BlockPos.ZERO;
        final BlockPos east = new BlockPos(800, 64, 0);
        WarConfig.caravanAmbushMinMinutesForTests = 6.0;
        WarConfig.caravanAmbushChanceForTests = 100;
        final boolean at = Ambush.eligible(synthetic(Caravans.KIND_CARAVAN, 7200, zero, east));
        final boolean under = Ambush.eligible(synthetic(Caravans.KIND_CARAVAN, 7199, zero, east));
        final boolean pigeon = Ambush.eligible(synthetic(Caravans.KIND_PIGEON, 20000, zero, east));
        final boolean eagle = Ambush.eligible(synthetic(Caravans.KIND_EAGLE, 20000, zero, east));
        WarConfig.caravanAmbushMinMinutesForTests = 0.0;
        final boolean off = Ambush.eligible(synthetic(Caravans.KIND_CARAVAN, 72000, zero, east));
        WarConfig.caravanAmbushMinMinutesForTests = 6.0;
        WarConfig.caravanAmbushChanceForTests = 0;
        final boolean noChance = Ambush.eligible(synthetic(Caravans.KIND_CARAVAN, 72000, zero, east));
        check("1. only a caravan of at least the minutes can be ambushed: 6 min is, 7199 ticks is not, a pigeon and an eagle never, "
                        + "0 minutes and 0 percent turn it off",
                at && !under && !pigeon && !eagle && !off && !noChance,
                at + " " + under + " " + pigeon + " " + eagle + " " + off + " " + noChance);

        WarConfig.caravanAmbushChanceForTests = 8;
        Ambush.chanceRollForTests = 0.079;
        final Caravans.Trip yes = synthetic(Caravans.KIND_CARAVAN, 7200, zero, east);
        final boolean decidedYes = Ambush.decide(yes);
        Ambush.chanceRollForTests = 0.08;
        final Caravans.Trip no = synthetic(Caravans.KIND_CARAVAN, 7200, zero, east);
        final boolean decidedNo = Ambush.decide(no);
        check("1. at 8 percent a roll of 0.079 ambushes and 0.08 does not; no ambush leaves the time at 0",
                decidedYes && !decidedNo && yes.ambushAt > 0 && no.ambushAt == 0 && no.ambush.isEmpty(), yes.ambushAt + " / " + no.ambushAt);
        Ambush.chanceRollForTests = 0.0;
        boolean inside = true;
        for (int i = 0; i < 200; i++) {
            final Caravans.Trip t = synthetic(Caravans.KIND_CARAVAN, 7200, zero, east);
            Ambush.decide(t);
            inside &= t.ambushAt >= t.departed + 1800 && t.ambushAt <= t.departed + 5400;
        }
        Ambush.whereForTests = 0.5;
        final Caravans.Trip mid = synthetic(Caravans.KIND_CARAVAN, 7200, zero, east);
        Ambush.decide(mid);
        check("1. the ambush is a quarter to three quarters of the way out, between departed and arrive (200 draws), 0.5 is half way",
                inside && mid.ambushAt == mid.departed + 3600, "inside " + inside + ", half way " + (mid.ambushAt - mid.departed));
        Ambush.whereForTests = null;

        Ambush.banditsForTests = 3;
        final int shortRoute = Ambush.bandits(synthetic(Caravans.KIND_CARAVAN, 7200, zero, new BlockPos(999, 64, 0)));
        final int oneMore = Ambush.bandits(synthetic(Caravans.KIND_CARAVAN, 7200, zero, new BlockPos(1000, 64, 0)));
        final int twoMore = Ambush.bandits(synthetic(Caravans.KIND_CARAVAN, 7200, zero, new BlockPos(0, 64, 2100)));
        Ambush.banditsForTests = null;
        boolean range = true;
        for (int i = 0; i < 400; i++) {
            final int n = Ambush.bandits(synthetic(Caravans.KIND_CARAVAN, 7200, zero, east));
            range &= n >= 2 && n <= 5;
        }
        check("1. bandits are 2 to 5 at random, one more for every full 1,000 blocks of route (999: +0, 1000: +1, 2100: +2)",
                range && shortRoute == 3 && oneMore == 4 && twoMore == 5, range + " " + shortRoute + " " + oneMore + " " + twoMore);

        final ICitizenData g = towerGuards.get(0);
        final int adapt = g.getCitizenSkillHandler().getLevel(Skill.Adaptability);
        final int arms = Math.max(g.getCitizenSkillHandler().getLevel(Skill.Strength), g.getCitizenSkillHandler().getLevel(Skill.Agility));
        final double expect = 1.0 + ((adapt + arms) / 2) / 10.0;
        check("1. a guard counts 1 + combat / 10, combat the mean of Adaptability and the better of Strength and Agility, never under 1",
                Ambush.strength(g) == expect && Ambush.strength(g) >= 1.0, "adapt " + adapt + ", arms " + arms + " -> " + Ambush.strength(g));
        WarConfig.caravanAmbushMinMinutesForTests = null;
        WarConfig.caravanAmbushChanceForTests = null;
        Ambush.chanceRollForTests = null;
    }

    // ------------------------------------------------------------------ 2: a short trip

    private void shortBegin() {
        final Caravans.Trip t = send(postA, -1);
        if (t == null) {
            check("2. a caravan can be sent from post A", false, "no trip");
            return;
        }
        final double minutes = t.travel / 1200.0;
        hooks(0.0, 2, 0.0);
        WarConfig.caravanAmbushMinMinutesForTests = minutes * 2.0;        // the trip is shorter than that
        leave(t);
        check("2. a trip shorter than caravanAmbushMinMinutes is not ambushed, with the chance at 100 percent and a roll of 0",
                Caravans.OUT.equals(t.phase) && t.ambushAt == 0L && t.ambush.isEmpty(),
                t.phase + ", " + String.format("%.1f", minutes) + " min, ambushAt " + t.ambushAt);
        before = new int[] {lettersOf(LETTER + "ambush_won"), lettersOf(LETTER + "ambush_lost"), lettersOf(LETTER + "ambush_alone"), ambushLines()};
        home(t);
    }

    private int[] before = new int[4];

    private void shortVerify() {
        final int[] now = {lettersOf(LETTER + "ambush_won"), lettersOf(LETTER + "ambush_lost"), lettersOf(LETTER + "ambush_alone"), ambushLines()};
        check("2. the short trip came home with no letter and no log line about bandits, its guards unhurt",
                java.util.Arrays.equals(before, now) && noneWounded(escort) && Caravans.byId(level, trip.id) == null,
                java.util.Arrays.toString(before) + " -> " + java.util.Arrays.toString(now) + " " + healths(escort));
        healAll();
    }

    // ------------------------------------------------------------------ 3: a strong escort drives them off

    private int bandits;

    private void strongBegin() {
        final Caravans.Trip t = send(postA, -1);
        if (t == null || t.guards.length != 2) {
            check("3. a caravan from post A with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        // as strong as the escort, not stronger: the bandits are driven off
        bandits = (int) Math.floor(worth(escort));
        hooks(0.0, bandits, 0.99);
        final long departed = now();
        leave(t);
        final long span = Math.max(1, t.arrive - t.departed);
        check("3. a long trip is decided at leave: the ambush is set between departed and arrive, half way here",
                Caravans.OUT.equals(t.phase) && t.ambushAt == t.departed + Math.round(span * 0.5) && t.ambushAt > departed && t.ambushAt < t.arrive,
                "departed " + t.departed + ", at " + t.ambushAt + ", arrive " + t.arrive);

        // the decision is saved with the trip and read back; a save from before 0.4.1 has none
        final CompoundTag tag = Caravans.of(server).save(new CompoundTag(), server.registryAccess());
        CompoundTag mine = null;
        for (final Tag raw : tag.getList("trips", Tag.TAG_COMPOUND)) {
            if (((CompoundTag) raw).getLong("id") == t.id) {
                mine = (CompoundTag) raw;
            }
        }
        final boolean saved = mine != null && mine.getLong("ambushAt") == t.ambushAt;
        final Caravans original = Caravans.of(server);
        boolean readBack = false;
        boolean oldNone = false;
        try {
            final Caravans copy = Caravans.FACTORY.deserializer().apply(tag, server.registryAccess());
            server.overworld().getDataStorage().set(Caravans.NAME, copy);
            final Caravans.Trip again = Caravans.byId(level, t.id);
            readBack = again != null && again.ambushAt == t.ambushAt && Caravans.OUT.equals(again.phase);
            final CompoundTag old = tag.copy();
            for (final Tag raw : old.getList("trips", Tag.TAG_COMPOUND)) {
                final CompoundTag one = (CompoundTag) raw;
                one.remove("ambushAt");
                one.remove("ambush");
                one.remove("hurt");
                one.remove("fallen");
            }
            old.remove("tolls");
            server.overworld().getDataStorage().set(Caravans.NAME, Caravans.FACTORY.deserializer().apply(old, server.registryAccess()));
            final Caravans.Trip none = Caravans.byId(level, t.id);
            oldNone = none != null && none.ambushAt == 0L && none.ambush.isEmpty() && none.hurt.length == 0 && none.fallen.length == 0;
        } finally {
            server.overworld().getDataStorage().set(Caravans.NAME, original);
        }
        check("3. the decision is saved with the trip, reads back, and a trip saved before 0.4.1 reads as no ambush",
                saved && readBack && oldNone && Caravans.byId(level, t.id) == t, saved + " " + readBack + " " + oldNone);

        // the clock a tick before the point on the road: nothing yet
        final long due = t.ambushAt;
        Caravans.of(server).tick(server, due - 1);
        check("3. the clock a tick before the ambush's time plays nothing out yet",
                t.ambushAt == due && t.ambush.isEmpty() && count(t.goods) == setOut && Caravans.OUT.equals(t.phase),
                "ambushAt " + t.ambushAt + ", ambush '" + t.ambush + "', goods " + count(t.goods));

        final int row = convoyEscort(t);
        strike(t);
        check("3. a strong escort (worth " + String.format("%.1f", worth(escort)) + " against " + bandits + " bandits) drives them off: "
                        + "nothing lost, nobody marked to be hurt on a good roll",
                Ambush.DRIVEN_OFF.equals(t.ambush) && count(t.goods) == setOut && t.robbed == 0 && t.hurt.length == 0 && t.fallen.length == 0
                        && t.ambushAt == 0L,
                t.ambush + ", goods " + count(t.goods) + " of " + setOut + ", hurt " + t.hurt.length);
        check("3. the bridge still counts both guards of the escort after the ambush (Thieves' watch does not drift)",
                row == 2 && convoyEscortSafe(t.id) == 2, row + " / " + convoyEscortSafe(t.id));
        strike(t);        // a second look of the clock does not fight again
        check("3. it happens once: the clock's next look changes nothing", Ambush.DRIVEN_OFF.equals(t.ambush) && count(t.goods) == setOut, "");
        home(t);
    }

    private int convoyEscortSafe(final long id) {
        try {
            return convoyEscort(id);
        } catch (final ReflectiveOperationException e) {
            return -99;
        }
    }

    private int convoyEscort(final Caravans.Trip t) {
        return convoyEscortSafe(t.id);
    }

    private void strongVerify() {
        check("3. the guards of the won fight come home unhurt and off campaign; the trip is gone",
                noneWounded(escort) && escort.length == 2 && Caravans.byId(level, trip.id) == null
                        && java.util.Arrays.stream(escort).noneMatch(id -> Standing.onCampaign(citizen(id))), healths(escort));
        check("3. the letter 'driven off' and a war-log line of the kind ambush were written",
                lettersOf(LETTER + "ambush_won") == 1 && ambushLines() == 1, lettersOf(LETTER + "ambush_won") + " letters, " + ambushLines() + " lines");
        healAll();
    }

    // ------------------------------------------------------------------ 3b: a won fight, a bad roll: the guards are wounded

    private void hurtBegin() {
        // with caravanGuardsCanDie on, a won fight still kills nobody
        WarConfig.caravanGuardsCanDieForTests = true;
        final Caravans.Trip t = send(postA, -1);
        if (t == null || t.guards.length != 2) {
            check("3b. a caravan from post A with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        bandits = (int) Math.floor(worth(escort));
        hooks(0.0, bandits, 0.0);
        leave(t);
        strike(t);
        check("3b. a won fight on a bad roll (under 20 percent) marks both guards to come home wounded, nobody to die, even with caravanGuardsCanDie",
                Ambush.DRIVEN_OFF.equals(t.ambush) && t.hurt.length == 2 && t.fallen.length == 0 && count(t.goods) == setOut,
                t.ambush + ", hurt " + t.hurt.length + ", fallen " + t.fallen.length);
        home(t);
        WarConfig.caravanGuardsCanDieForTests = null;
    }

    private void hurtVerify() {
        Caravans.of(server).slowPass(server);
        check("3b. at home each comes back with about 40 percent of his health (below half): wounded, alive, shown wounded by the Guards tab",
                allWounded(escort), healths(escort));
        final int fit = Campaigns.escortFit(oakford, postA);
        final Caravans.Sent sent = Caravans.send(level, oakford, postA, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        // nothing is loaded, so no trip: the wounded guards are what the escort count says
        check("3b. a wounded guard does not ride with the next caravan: post A has none fit to go until they are healed",
                fit == 0 && sent.trip() == null, "fit " + fit);
        for (final int id : escort) {
            final AbstractEntityCitizen e = entityOf(id);
            if (e != null) {
                e.setHealth(e.getMaxHealth());
            }
        }
        check("3b. healed, both are fit again", Campaigns.escortFit(oakford, postA) == 2, "fit " + Campaigns.escortFit(oakford, postA));
        healAll();
    }

    // ------------------------------------------------------------------ 4: a weaker escort

    private void weakBegin() {
        final Caravans.Trip t = send(postA, -1);
        if (t == null || t.guards.length != 2) {
            check("4. a caravan from post A with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        // one stronger than the escort; a bad roll for the guards, and caravanGuardsCanDie off: nobody dies
        bandits = (int) Math.floor(worth(escort)) + 1;
        hooks(0.0, bandits, 0.0);
        leave(t);
        strike(t);
        final int lost = setOut - count(t.goods);
        check("4. a weaker escort (worth " + String.format("%.1f", worth(escort)) + " against " + bandits + " bandits) loses goods: some, "
                        + "and never more than half of what it set out with",
                Ambush.LOST.equals(t.ambush) && lost > 0 && lost <= setOut / 2 && t.robbed == lost,
                t.ambush + ", lost " + lost + " of " + setOut + ", robbed " + t.robbed);
        check("4. every guard is marked wounded and nobody to die (caravanGuardsCanDie is off, whatever the roll)",
                t.hurt.length == 2 && t.fallen.length == 0, "hurt " + t.hurt.length + ", fallen " + t.fallen.length);
        // a server that stops between the ambush and the homecoming keeps the outcome and the wounds owed
        final CompoundTag tag = Caravans.of(server).save(new CompoundTag(), server.registryAccess());
        final Caravans kept = Caravans.of(server);
        final Caravans.Trip back;
        try {
            server.overworld().getDataStorage().set(Caravans.NAME, Caravans.FACTORY.deserializer().apply(tag, server.registryAccess()));
            back = Caravans.byId(level, t.id);
        } finally {
            server.overworld().getDataStorage().set(Caravans.NAME, kept);
        }
        check("4. the outcome and the wounded are saved with the trip and read back",
                back != null && Ambush.LOST.equals(back.ambush) && back.ambushAt == 0L
                        && java.util.Arrays.equals(back.hurt, t.hurt) && back.fallen.length == 0,
                back == null ? "not read back" : back.ambush + ", hurt " + java.util.Arrays.toString(back.hurt));
        check("4. thieves find the rest guarded by the same half rule: nothing more can be robbed after the ambush took the half",
                Caravans.rob(level, t.id, 10).isEmpty() == (setOut / 2 - t.robbed <= 0), "robbed " + t.robbed);
        home(t);
    }

    private void weakVerify() {
        Caravans.of(server).slowPass(server);
        final boolean alive = java.util.Arrays.stream(escort).allMatch(id -> citizen(id) != null && entityOf(id) != null && entityOf(id).isAlive());
        check("4. at home every guard of the lost fight is alive and wounded (health below half, the tab says wounded), none dead",
                alive && allWounded(escort), healths(escort));
        check("4. the letter 'goods lost' was written, and the trip is gone with its guards off campaign",
                lettersOf(LETTER + "ambush_lost") == 1 && Caravans.byId(level, trip.id) == null
                        && java.util.Arrays.stream(escort).noneMatch(id -> Standing.onCampaign(citizen(id))),
                lettersOf(LETTER + "ambush_lost") + " letters");
        healAll();
    }

    // ------------------------------------------------------------------ 5: no escort

    private void aloneBegin() {
        final Caravans.Trip t = send(postB, -1);
        if (t == null || t.guards.length != 0) {
            check("5. a caravan from post B, which has nobody assigned and no War Room to lend, goes with no escort", false,
                    t == null ? "no trip" : t.guards.length + " guards");
            return;
        }
        hooks(0.0, 2, 0.0);
        leave(t);
        strike(t);
        final int lost = setOut - count(t.goods);
        check("5. with no escort the bandits take goods by the same rule: some, never more than half",
                Ambush.LOST.equals(t.ambush) && lost > 0 && lost <= setOut / 2 && t.robbed == lost && t.hurt.length == 0,
                t.ambush + ", lost " + lost + " of " + setOut);
        home(t);
    }

    private void aloneVerify() {
        check("5. the letter for a caravan with no escort was written", lettersOf(LETTER + "ambush_alone") == 1,
                lettersOf(LETTER + "ambush_alone") + " letters");
    }

    // ------------------------------------------------------------------ 6: a wound that waits for the entity

    private void tollBegin() {
        final Caravans.Trip t = send(postB, -1);
        if (t == null) {
            check("6. a caravan from post B", false, "no trip");
            return;
        }
        // a guard whose entity is not in the world: his wound cannot be applied at the homecoming
        ghost = oakford.getCitizenManager().createAndRegisterCivilianData();
        final boolean noEntity = ghost.getEntity().isEmpty();
        hooks(0.0, 2, 0.0);
        leave(t);
        strike(t);
        t.hurt = new int[] {ghost.getId()};
        home(t);
        boolean waiting = false;
        for (final Caravans.Toll toll : Caravans.tolls(server)) {
            waiting |= toll.citizen() == ghost.getId() && !toll.dead();
        }
        check("6. a wound whose guard is not in the world yet is kept as a toll, not lost", noEntity && waiting,
                "no entity " + noEntity + ", tolls " + Caravans.tolls(server));
        // the wait survives a save
        final CompoundTag tag = Caravans.of(server).save(new CompoundTag(), server.registryAccess());
        final ListTag owed = tag.getList("tolls", Tag.TAG_COMPOUND);
        final Caravans copy = Caravans.FACTORY.deserializer().apply(tag, server.registryAccess());
        boolean readBack = false;
        final Caravans original = Caravans.of(server);
        try {
            server.overworld().getDataStorage().set(Caravans.NAME, copy);
            for (final Caravans.Toll toll : Caravans.tolls(server)) {
                readBack |= toll.citizen() == ghost.getId() && !toll.dead();
            }
        } finally {
            server.overworld().getDataStorage().set(Caravans.NAME, original);
        }
        check("6. the toll is saved and reads back", owed.size() >= 1 && readBack, owed.size() + " saved");
        oakford.getCitizenManager().spawnOrCreateCitizen(ghost, level, postB.getPosition().offset(3, 1, 3));
    }

    private void tollVerify() {
        if (ghost == null) {
            return;
        }
        Caravans.of(server).slowPass(server);
        final AbstractEntityCitizen e = ghost.getEntity().orElse(null);
        boolean still = false;
        for (final Caravans.Toll toll : Caravans.tolls(server)) {
            still |= toll.citizen() == ghost.getId();
        }
        check("6. once his entity is there the slow pass applies the wound and the toll is gone",
                e != null && e.isAlive() && e.getHealth() <= e.getMaxHealth() * 0.5f && !still,
                e == null ? "no entity" : e.getHealth() + "/" + e.getMaxHealth() + ", toll kept " + still);
    }

    // ------------------------------------------------------------------ 7: caravanGuardsCanDie

    private void mayDieBegin() {
        healAll();
        WarConfig.caravanGuardsCanDieForTests = true;
        final Caravans.Trip t = send(postA, -1);
        if (t == null || t.guards.length != 2) {
            check("7. a caravan from post A with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        bandits = (int) Math.floor(worth(escort)) + 1;
        // a good roll for the guards (not under 25 percent): only wounded
        hooks(0.0, bandits, 0.99);
        leave(t);
        strike(t);
        check("7. caravanGuardsCanDie on, a lost fight and a good roll: the guards are wounded, nobody falls",
                Ambush.LOST.equals(t.ambush) && t.hurt.length == 2 && t.fallen.length == 0, "hurt " + t.hurt.length + ", fallen " + t.fallen.length);
        home(t);
    }

    private void mayDieVerify() {
        Caravans.of(server).slowPass(server);
        check("7. at home both are alive and wounded", allWounded(escort), healths(escort));
        healAll();
    }

    private void deathBegin() {
        WarConfig.caravanGuardsCanDieForTests = true;
        final Caravans.Trip t = send(postA, -1);
        if (t == null || t.guards.length != 2) {
            check("8. a caravan from post A with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        bandits = (int) Math.floor(worth(escort)) + 1;
        hooks(0.0, bandits, 0.0);
        leave(t);
        strike(t);
        check("8. caravanGuardsCanDie on, a lost fight and a bad roll (under 25 percent): both guards are marked fallen, none wounded",
                Ambush.LOST.equals(t.ambush) && t.fallen.length == 2 && t.hurt.length == 0, "hurt " + t.hurt.length + ", fallen " + t.fallen.length);
        check("8. the guards are still on the road, away, until they come home: the bridge still counts two",
                convoyEscort(t) == 2 && java.util.Arrays.stream(escort).allMatch(id -> Standing.onCampaign(citizen(id))), "" + convoyEscort(t));
        home(t);
        WarConfig.caravanGuardsCanDieForTests = null;
    }

    private void deathVerify() {
        Caravans.of(server).slowPass(server);
        boolean clean = true;
        final List<String> state = new ArrayList<>();
        for (final int id : escort) {
            final ICitizenData c = citizen(id);
            final AbstractEntityCitizen e = c == null ? null : c.getEntity().orElse(null);
            final boolean dead = c == null || e == null || !e.isAlive() || e.isRemoved();
            state.add("#" + id + (c == null ? " gone from the colony" : " data kept") + (e == null ? ", no entity" : e.isAlive() ? ", ALIVE" : ", dead"));
            clean &= dead && c == null || dead && !Standing.onCampaign(c);
        }
        check("8. the fallen guards died at home by MineColonies' own death handling: no entity alive, not on campaign, no stale toll or trip",
                clean && Caravans.byId(level, trip.id) == null && Caravans.tolls(server).isEmpty()
                        && java.util.Arrays.stream(escort).noneMatch(id -> Caravans.holds(level, oakford.getID(), id)),
                state + ", tolls " + Caravans.tolls(server));
        check("8. the survivors of the colony are untouched: the third tower guard and both carters are alive",
                alive(towerGuards.get(2)) && alive(carterA) && alive(carterB), "");
    }

    private boolean alive(final ICitizenData c) {
        final AbstractEntityCitizen e = c.getEntity().orElse(null);
        return e != null && e.isAlive();
    }

    // ------------------------------------------------------------------ 9: the letters, read

    private void lettersVerify() {
        final int total = lettersOf(LETTER + "ambush_won") + lettersOf(LETTER + "ambush_lost") + lettersOf(LETTER + "ambush_alone");
        boolean readable = true;
        final List<String> lines = new ArrayList<>();
        for (final Letters.Letter letter : Letters.all(server, oakford.getID())) {
            if (letter.key().startsWith(LETTER + "ambush")) {
                final String text = letter.text().getString();
                lines.add(text);
                readable &= !text.isBlank();
            }
        }
        check("9. one letter for each of the seven ambushes of this run (2 driven off, 3 lost with an escort, 2 with none), "
                        + "and one war-log line each, of the kind ambush",
                total == ambushLines() && total == 7 && readable, total + " letters, " + ambushLines() + " lines");
        LOGGER.info("[ambushgate] letters as they read: {}", lines);
        finish();
    }
}
