package me.lovkar.escortgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.ai.CaravanEscort;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.BuildingWarRoom;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.CaravanModules;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Rig gate for 0.4.1 W2: guards assigned to the Caravan Post.
 *
 * <p>Oakford stands 1600 blocks east of spawn with a town hall, a level-2 War Room of three knights, three
 * level-1 guard towers with a knight each, a level-2 Caravan Post (A) and a level-1 Caravan Post (B), each with a
 * carter. Millbrook, its ally, stands 800 blocks further east. The gate:</p>
 * <ol>
 * <li>reads the slots (1, 2, 4, 5, 8 by default, a config list that falls back to the default when broken);</li>
 * <li>assigns two tower guards to post A through the window's own path (a third is refused on the server, so is a
 *     friend, a carter, an unknown citizen and a guard already there), takes one off and back with the command twins,
 *     moves one to post B and back, lowers A below its count (nobody dropped, nobody new), saves and reads the list
 *     back through the building's own save, and drops guards who are gone;</li>
 * <li>has the sweep make an invisible tower guard with no trip visible again;</li>
 * <li>sends a caravan from A: its escort is exactly the two assigned tower guards, who fall in with the carter, leave
 *     the world with him, are on campaign for the bridge (isOnCampaign, convoyEscort, travellersNear) and come home
 *     visible and off campaign;</li>
 * <li>sends one from B, which has nobody assigned: the War Room lends its knights as in 0.4.0, capped at B's one
 *     slot, and none who is assigned to a post;</li>
 * <li>has the market dispatch a caravan from A, which takes A's assigned guards, and one from B, which goes alone;</li>
 * <li>reads a 0.4.0 save with a caravan still leaving with War Room guards, and sees it leave and come home.</li>
 * </ol>
 */
@Mod("escortgate")
public final class EscortGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("escortgate");
    private static final String BRIDGE = "me.lovkar.war.api.WarBridge";
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int ASSIGN = 160;
    /** The clock sends a caravan on paper after Caravans.LEAVE_TIMEOUT ticks; a little more for its next look. */
    private static final int LEAVING_WAIT = 3200;
    /** Once a guard has been seen escorting, the gate lets the walk go on this long, then sends the caravan itself. */
    private static final int AFTER_ESCORT = 100;
    private static final int PAUSE = 60;
    private static final int TIMEOUT = 7200;
    private static final int[] OAK = {1590, 8};
    private static final int[] MILL = {2400, 8};

    private int tick;
    private int stage;
    private int stageTick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private FakePlayer friend;
    private IBuilding room;
    private BuildingCaravanPost postA;
    private BuildingCaravanPost postB;
    private final List<IBuilding> towers = new ArrayList<>();
    private final List<ICitizenData> knights = new ArrayList<>();
    private final List<ICitizenData> towerGuards = new ArrayList<>();
    private ICitizenData carterA;
    private ICitizenData carterB;
    private Caravans.Trip first;
    private int escortSeenAt = -1;
    private final Set<Integer> escorting = new HashSet<>();
    private final List<Integer> checkVisible = new ArrayList<>();
    private final List<long[]> forced = new ArrayList<>();
    private int fails;
    private int checks;
    private boolean finished;

    public EscortGate(final IEventBus bus) {
        // ahead of the caravan clock, as the post gate: a caravan marked ready is seen before the clock takes it
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[escortgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private void next(final int to) {
        stage = to;
        stageTick = tick;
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
            switch (stage) {
                case 0 -> {
                    if (tick == SETUP) {
                        setUp();
                        next(1);
                    }
                }
                case 1 -> {
                    if (tick == HIRE) {
                        if (oakford == null || millbrook == null || postA == null || postB == null || room == null || towers.size() != 3) {
                            check("the two colonies and their huts to test with", false, "setup failed");
                            finish();
                            return;
                        }
                        hire();
                        next(2);
                    }
                }
                case 2 -> {
                    if (tick == ASSIGN) {
                        if (towerGuards.size() != 3 || knights.size() != 3 || carterA == null || carterB == null) {
                            check("three knights in the War Room, one in each tower, a carter in each post", false,
                                    knights.size() + " knights, " + towerGuards.size() + " tower guards");
                            finish();
                            return;
                        }
                        slots();
                        assign();
                        sweep();
                        saved();
                        sendFirst();
                        next(3);
                    }
                }
                case 3 -> {
                    if (first == null) {
                        finish();
                        return;
                    }
                    if (Caravans.LEAVING.equals(first.phase)) {
                        for (final int id : first.guards) {
                            if (CaravanEscort.escorting(oakford.getCitizenManager().getCivilian(id)) && escorting.add(id)) {
                                LOGGER.info("[escortgate] guard {} is walking with the caravan (tick {})", id, tick);
                            }
                        }
                        if (!escorting.isEmpty() && escortSeenAt < 0) {
                            escortSeenAt = tick;
                        }
                        if (escortSeenAt >= 0 && tick - escortSeenAt >= AFTER_ESCORT) {
                            Caravans.markReady(first.id);
                            Caravans.of(server).tick(server, now());
                        }
                    }
                    if (!Caravans.LEAVING.equals(first.phase) || tick - stageTick > LEAVING_WAIT) {
                        onTheRoad();
                        homeFirst();
                        next(4);
                    }
                }
                case 4 -> {
                    if (tick - stageTick >= PAUSE) {
                        visible("4. the escort is back in the world at home, visible");
                        warRoomLends();
                        next(5);
                    }
                }
                case 5 -> {
                    if (tick - stageTick >= PAUSE) {
                        warRoomLendsNoneAssigned();
                        next(6);
                    }
                }
                case 6 -> {
                    if (tick - stageTick >= PAUSE) {
                        market();
                        next(7);
                    }
                }
                case 7 -> {
                    if (tick - stageTick >= PAUSE) {
                        oldSave();
                        next(8);
                    }
                }
                case 8 -> {
                    if (tick - stageTick >= PAUSE) {
                        visible("7. the 0.4.0 trip's War Room guards are back in the world, visible");
                        finish();
                    }
                }
                default -> finish();
            }
            if (!finished && tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "stage " + stage);
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[escortgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.caravanGuardSlotsForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            CaravanActionMessage.resetRateForTests();
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[escortgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[escortgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the bridge, as Colonist Thieves sees it

    private static Object bridge(final String name, final Class<?>[] types, final Object... args) throws ReflectiveOperationException {
        final Method m = Class.forName(BRIDGE).getMethod(name, types);
        return m.invoke(null, args);
    }

    private boolean isOnCampaign(final ICitizenData citizen) throws ReflectiveOperationException {
        return (Boolean) bridge("isOnCampaign", new Class<?>[] {ICitizenData.class}, citizen);
    }

    private int convoyEscort(final long id) throws ReflectiveOperationException {
        return (Integer) bridge("convoyEscort", new Class<?>[] {ServerLevel.class, long.class}, level, id);
    }

    @SuppressWarnings("unchecked")
    private List<long[]> travellersNear(final BlockPos at, final int range) throws ReflectiveOperationException {
        return (List<long[]>) bridge("travellersNear", new Class<?>[] {ServerLevel.class, BlockPos.class, int.class}, level, at, range);
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        force(OAK, true);
        force(MILL, true);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        owner = fake("escort_owner", oak);
        friend = fake("escort_friend", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("escort_millbrook", mill), "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null) {
            check("two colonies are created", false, oakford + " " + millbrook);
            return;
        }
        oakford.getPermissions().addPlayer(friend.getGameProfile(), oakford.getPermissions().getRankFriend());
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block tower = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutguardtower"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        room = hut(oakford, oak.offset(0, 0, 12), Warfare.BLOCK_HUT_WAR_ROOM.get(), 2);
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
        LOGGER.info("[escortgate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
        check("0. both posts have a Guards module, the level-2 post is the colony's post",
                CaravanGuardsModule.of(postA) != null && CaravanGuardsModule.of(postB) != null && BuildingCaravanPost.of(oakford) == postA
                        && CaravanGuardsModule.posts(oakford).size() == 2,
                "A " + CaravanGuardsModule.of(postA) + ", B " + CaravanGuardsModule.of(postB) + ", of() " + BuildingCaravanPost.of(oakford));
    }

    private void force(final int[] centre, final boolean on) {
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                final int x = (centre[0] >> 4) + cx;
                final int z = (centre[1] >> 4) + cz;
                level.setChunkForced(x, z, on);
                if (on) {
                    forced.add(new long[] {x, z});
                }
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
            LOGGER.info("[escortgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[escortgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private ICitizenData hireInto(final IBuilding building, final BlockPos at) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, at);
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[escortgate] {} (#{}) hired into {}: {} -> {}", data.getName(), data.getId(), building.getClass().getSimpleName(), ok,
                data.getJob() == null ? "no job" : data.getJob().getClass().getSimpleName());
        return ok ? data : null;
    }

    private void hire() {
        for (int i = 0; i < 3; i++) {
            final ICitizenData k = hireInto(room, room.getPosition().offset(2, 1, 2 + i));
            if (k != null) {
                knights.add(k);
            }
        }
        for (final IBuilding t : towers) {
            final ICitizenData g = hireInto(t, t.getPosition().offset(2, 1, 2));
            if (g != null) {
                towerGuards.add(g);
            }
        }
        carterA = hireInto(postA, postA.getPosition().offset(-2, 1, 2));
        carterB = hireInto(postB, postB.getPosition().offset(2, 1, 2));
    }

    private ICitizenData citizen(final int id) {
        return oakford.getCitizenManager().getCivilian(id);
    }

    private static Set<Integer> ids(final List<ICitizenData> who) {
        return who.stream().map(ICitizenData::getId).collect(Collectors.toSet());
    }

    private static Set<Integer> ids(final int[] who) {
        return Arrays.stream(who).boxed().collect(Collectors.toSet());
    }

    private CaravanGuardsModule guardsOf(final BuildingCaravanPost post) {
        return CaravanGuardsModule.of(post);
    }

    // ------------------------------------------------------------------ 1: the slots

    private void slots() {
        final int[] def = {BuildingCaravanPost.slots(0), BuildingCaravanPost.slots(1), BuildingCaravanPost.slots(2),
                BuildingCaravanPost.slots(3), BuildingCaravanPost.slots(4), BuildingCaravanPost.slots(5)};
        WarConfig.caravanGuardSlotsForTests = new int[] {0, 3, 6, 9, 16};
        final int[] set = {BuildingCaravanPost.slots(1), BuildingCaravanPost.slots(2), BuildingCaravanPost.slots(5)};
        WarConfig.caravanGuardSlotsForTests = new int[] {1, 2, 3};
        final int shortList = BuildingCaravanPost.slots(3);
        WarConfig.caravanGuardSlotsForTests = new int[] {1, 2, 99, 4, 5};
        final int tooMany = BuildingCaravanPost.slots(3);
        WarConfig.caravanGuardSlotsForTests = new int[] {1, -2, 3, 4, 5};
        final int negative = BuildingCaravanPost.slots(3);
        WarConfig.caravanGuardSlotsForTests = null;
        check("1. slots by level are 0 unbuilt, then 1, 2, 4, 5, 8; a config of [0, 3, 6, 9, 16] is read as it is",
                Arrays.equals(def, new int[] {0, 1, 2, 4, 5, 8}) && Arrays.equals(set, new int[] {0, 3, 16}),
                Arrays.toString(def) + " / " + Arrays.toString(set));
        check("1. a broken caravanGuardSlots (three numbers, a 99, a -2) reads as the default",
                shortList == 4 && tooMany == 4 && negative == 4, shortList + " " + tooMany + " " + negative);
    }

    // ------------------------------------------------------------------ 2: assigning

    /** The window's path: the packet's own check (a Caravan Post, the right to act, the rate), then the work. */
    private CaravanActionMessage.Answer window(final FakePlayer who, final BuildingCaravanPost post, final String verb, final int id) {
        if (!CaravanActionMessage.allowed(who, post.getPosition(), verb)) {
            return new CaravanActionMessage.Answer(false, net.minecraft.network.chat.Component.literal("refused by the packet's check"));
        }
        return CaravanActionMessage.act(who, post.getPosition(), verb, 0, "", id);
    }

    private int as(final FakePlayer player, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
            LOGGER.info("[escortgate] /{} -> {}", command, result);
            return result;
        } catch (final CommandSyntaxException e) {
            LOGGER.info("[escortgate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    private void assign() {
        CaravanActionMessage.resetRateForTests();
        final ICitizenData t1 = towerGuards.get(0);
        final ICitizenData t2 = towerGuards.get(1);
        final ICitizenData t3 = towerGuards.get(2);
        final CaravanGuardsModule a = guardsOf(postA);
        final CaravanGuardsModule b = guardsOf(postB);
        check("2. every tower guard and every knight is assignable, a carter is not; the colony lists six guards",
                towerGuards.stream().allMatch(g -> CaravanGuardsModule.assignable(oakford, g))
                        && knights.stream().allMatch(g -> CaravanGuardsModule.assignable(oakford, g))
                        && !CaravanGuardsModule.assignable(oakford, carterA) && CaravanGuardsModule.colonyGuards(oakford).size() == 6
                        && !CaravanGuardsModule.assignable(millbrook, t1),
                CaravanGuardsModule.colonyGuards(oakford).size() + " guards");

        final CaravanActionMessage.Answer one = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t1.getId());
        final CaravanActionMessage.Answer two = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t2.getId());
        final CaravanActionMessage.Answer three = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t3.getId());
        check("2. the owner assigns two tower guards to the level-2 post; the third is refused on the server, the post is full",
                one.ok() && two.ok() && !three.ok() && a.count() == 2 && a.has(t1.getId()) && a.has(t2.getId()) && !a.has(t3.getId())
                        && CaravanGuardsModule.assign(postA, t3.getId()).reason().equals(Terms.reason("com.colonies_at_war.guards.no.full", 2, 2)),
                one.text().getString() + " / " + two.text().getString() + " / " + three.text().getString());
        check("2. the bay's escort count is the two assigned guards, fit at home", Campaigns.escortFit(oakford, postA) == 2,
                Campaigns.escortFit(oakford, postA));

        final boolean friendMay = CaravanActionMessage.allowed(friend, postA.getPosition(), CaravanActionMessage.GUARD_UNASSIGN);
        final int friendCmd = as(friend, "caravan guards unassign " + t1.getId());
        final CaravanActionMessage.Answer carter = window(owner, postB, CaravanActionMessage.GUARD_ASSIGN, carterA.getId());
        final CaravanActionMessage.Answer nobody = window(owner, postB, CaravanActionMessage.GUARD_ASSIGN, 99999);
        final CaravanActionMessage.Answer again = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t1.getId());
        final CaravanActionMessage.Answer notHere = window(owner, postB, CaravanActionMessage.GUARD_UNASSIGN, t3.getId());
        check("2. refused: a friend (window and command), a carter, an unknown citizen, a guard already there, unassigning one not there",
                !friendMay && friendCmd == 0 && !carter.ok() && !nobody.ok() && !again.ok() && !notHere.ok() && a.count() == 2
                        && b.count() == 0,
                "friend " + friendMay + "/" + friendCmd + "; " + carter.text().getString() + " / " + nobody.text().getString() + " / "
                        + again.text().getString() + " / " + notHere.text().getString());

        final int off = as(owner, "caravan guards unassign " + t2.getId());
        final boolean wasOff = !a.has(t2.getId()) && a.count() == 1;
        final int on = as(owner, "caravan guards assign " + t2.getId());
        check("2. the command twins take a guard off the colony's post and put him back", off == 1 && wasOff && on == 1 && a.has(t2.getId()),
                off + " " + wasOff + " " + on);

        final BlockPos bp = postB.getPosition();
        final int moved = as(owner, "caravan guards assign " + t1.getId() + " " + bp.getX() + " " + bp.getY() + " " + bp.getZ());
        final boolean atB = b.has(t1.getId()) && !a.has(t1.getId()) && CaravanGuardsModule.postOf(oakford, t1.getId()) == postB;
        final CaravanActionMessage.Answer back = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t1.getId());
        check("2. a guard belongs to one post: assigned to post B he leaves post A, and assigned to A again he leaves B",
                moved == 1 && atB && back.ok() && a.has(t1.getId()) && !b.has(t1.getId()) && b.count() == 0
                        && CaravanGuardsModule.postOf(oakford, t1.getId()) == postA,
                "moved " + moved + ", at B " + atB + ", back: " + back.text().getString());

        final int listed = as(owner, "caravan guards");
        check("2. /caravan guards lists the colony's six guards", listed == 6, listed);

        postA.setBuildingLevel(1);
        final int kept = a.count();
        final CaravanActionMessage.Answer lowered = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, t3.getId());
        postA.setBuildingLevel(2);
        check("2. a post lowered below its count keeps its guards and takes no new one", kept == 2 && !lowered.ok() && a.count() == 2,
                kept + " kept, " + lowered.text().getString());

        // gone guards drop off lazily: a list with a guard, a carter and a citizen who does not exist
        final CompoundTag stale = new CompoundTag();
        stale.putIntArray("caravanGuards", new int[] {t3.getId(), carterB.getId(), 99999});
        b.deserializeNBT(server.registryAccess(), stale);
        final int before = b.ids().size();
        final List<ICitizenData> read = b.guards();
        final boolean lazily = before == 3 && read.size() == 1 && read.get(0) == t3 && b.ids().equals(List.of(t3.getId()));
        stale.putIntArray("caravanGuards", new int[] {99998});
        b.deserializeNBT(server.registryAccess(), stale);
        final int pruned = CaravanGuardsModule.prune(level);
        check("2. a guard who is gone (not a guard, no such citizen) is dropped when the list is read and by the slow pass",
                lazily && pruned == 1 && b.ids().isEmpty(), "before " + before + ", read " + read.size() + ", pruned " + pruned);
        CaravanActionMessage.resetRateForTests();
    }

    // ------------------------------------------------------------------ 3: the sweep

    private void sweep() {
        final ICitizenData t3 = towerGuards.get(2);
        final var entity = t3.getEntity().orElse(null);
        if (entity == null) {
            check("3. the third tower guard stands in the world", false, "no entity");
            return;
        }
        entity.setInvisible(true);
        Standing.setOnCampaign(t3, true);
        Campaigns.sweep(level);
        check("3. the sweep makes a guard tower's guard who came back invisible with no trip visible and off campaign",
                !entity.isInvisible() && !Standing.onCampaign(t3), "invisible " + entity.isInvisible() + ", on campaign " + Standing.onCampaign(t3));
    }

    // ------------------------------------------------------------------ 2: saved

    private void saved() {
        final CaravanGuardsModule a = guardsOf(postA);
        // the building writes each module under building_modules, by its producer's key
        final CompoundTag tag = postA.serializeNBT(server.registryAccess()).getCompound("building_modules")
                .getCompound(CaravanModules.GUARDS.key);
        final CaravanGuardsModule copy = new CaravanGuardsModule();
        copy.deserializeNBT(server.registryAccess(), tag);
        final CaravanGuardsModule old = new CaravanGuardsModule();
        old.deserializeNBT(server.registryAccess(), new CompoundTag());
        check("2. the assignment is saved with the post under caravanGuards and reads back; a 0.4.0 post reads nobody assigned",
                tag.getIntArray("caravanGuards").length == 2 && copy.ids().equals(a.ids()) && old.ids().isEmpty(),
                Arrays.toString(tag.getIntArray("caravanGuards")) + " -> " + copy.ids() + ", old " + old.ids());
    }

    // ------------------------------------------------------------------ 4: the first caravan, with the assigned guards

    private void load(final BuildingCaravanPost post, final int bread) {
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, bread));
        final String no = CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), bread, Caravans.SEND, 0L);
        if (no != null) {
            LOGGER.info("[escortgate] could not load {} bread: {}", bread, Terms.text(no).getString());
        }
    }

    private void sendFirst() {
        load(postA, 32);
        final Set<Integer> assigned = ids(guardsOf(postA).guards());
        final Caravans.Sent sent = Caravans.send(level, oakford, postA, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        first = sent.trip();
        check("4. a caravan from post A takes exactly its two assigned tower guards, no War Room knight, and they are on campaign",
                first != null && ids(first.guards).equals(assigned) && assigned.size() == 2
                        && Arrays.stream(first.guards).allMatch(id -> citizen(id).getWorkBuilding() instanceof BuildingGuardTower
                        && Standing.onCampaign(citizen(id)))
                        && knights.stream().noneMatch(Standing::onCampaign),
                first == null ? Terms.text(sent.reason()).getString() : ids(first.guards) + " vs assigned " + assigned);
    }

    private boolean gone(final ICitizenData one) {
        return one.getEntity().map(e -> e.isRemoved() || !e.isAlive()).orElse(true);
    }

    private void onTheRoad() throws ReflectiveOperationException {
        final Caravans.Trip t = first;
        LOGGER.info("[escortgate] the first caravan is {} after {} ticks; guards seen walking with it: {}", t.phase, tick - stageTick, escorting);
        check("4. the tower guards fall in with the carter while the caravan leaves (the escort walk is not only for the War Room)",
                !escorting.isEmpty(), "seen " + escorting);
        final List<ICitizenData> men = new ArrayList<>();
        for (final int id : t.guards) {
            men.add(citizen(id));
        }
        final boolean away = !men.isEmpty() && men.stream().allMatch(m -> m != null && oakford.getTravellingManager().isTravelling(m)
                && gone(m) && Standing.onCampaign(m));
        check("4. it took the road with both tower guards: kept at leave, travelling, out of the world, on campaign",
                Caravans.OUT.equals(t.phase) && t.guards.length == 2 && away,
                t.phase + ", " + men.stream().map(m -> m == null ? "missing" : m.getName() + " travelling "
                        + oakford.getTravellingManager().isTravelling(m) + " gone " + gone(m)).toList());
        boolean bridgeAway = true;
        for (final ICitizenData m : men) {
            bridgeAway &= m != null && isOnCampaign(m);
        }
        final boolean homeNot = !isOnCampaign(towerGuards.get(2));
        Campaigns.sweep(level);
        final boolean stillAway = men.stream().allMatch(m -> m != null && oakford.getTravellingManager().isTravelling(m) && Standing.onCampaign(m));
        check("4. the bridge's isOnCampaign says the two are away and the tower guard at home is not; the sweep leaves them away",
                bridgeAway && homeNot && stillAway, "away " + bridgeAway + ", home " + homeNot + ", after sweep " + stillAway);

        final long trip = Math.max(400, t.arrive - t.departed);
        final long now = now();
        t.departed = now - trip / 4;
        t.arrive = t.departed + trip;
        t.home = t.arrive + trip;
        final BlockPos at = t.whereNow(now);
        long[] row = null;
        for (final long[] r : travellersNear(at, 16)) {
            if (r[0] == t.id) {
                row = r;
            }
        }
        final int escort = convoyEscort(t.id);
        check("4. the bridge counts the escort: convoyEscort and travellersNear say 2",
                escort == 2 && row != null && row[3] == 2 && row[8] == 1, "escort " + escort + ", row " + (row == null ? "none" : Arrays.toString(row)));
    }

    private void homeFirst() throws ReflectiveOperationException {
        final Caravans data = Caravans.of(server);
        final Caravans.Trip t = first;
        t.arrive = now();
        data.tick(server, now());
        t.home = now();
        data.tick(server, now());
        final List<String> still = new ArrayList<>();
        for (final int id : t.guards) {
            final ICitizenData g = citizen(id);
            if (g == null || oakford.getTravellingManager().isTravelling(g) || Standing.onCampaign(g) || isOnCampaign(g)) {
                still.add(g == null ? "#" + id : g.getName());
            }
            checkVisible.add(id);
        }
        check("4. home: the tower guards travel no more and are off campaign for the bridge; the trip is gone",
                still.isEmpty() && Caravans.byId(level, t.id) == null, "still away " + still + ", phase " + t.phase);
    }

    /** Every guard in the list whose entity is back stands visible, and at least one is back. */
    private void visible(final String what) {
        int present = 0;
        final List<String> hidden = new ArrayList<>();
        for (final int id : checkVisible) {
            final ICitizenData g = citizen(id);
            final var e = g == null ? null : g.getEntity().orElse(null);
            if (e != null && e.isAlive()) {
                present++;
                if (e.isInvisible()) {
                    hidden.add(g.getName());
                }
            }
        }
        check(what, present > 0 && hidden.isEmpty(), present + " of " + checkVisible.size() + " back, invisible " + hidden);
        checkVisible.clear();
    }

    /** Leave at once, then arrive and come home at once. */
    private void roundTrip(final Caravans.Trip t) {
        final Caravans data = Caravans.of(server);
        Caravans.markReady(t.id);
        data.tick(server, now());
        t.arrive = now();
        data.tick(server, now());
        t.home = now();
        data.tick(server, now());
    }

    // ------------------------------------------------------------------ 5: nobody assigned - the War Room lends

    private void warRoomLends() {
        load(postB, 16);
        final Caravans.Sent sent = Caravans.send(level, oakford, postB, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        final Caravans.Trip t = sent.trip();
        check("5. post B has nobody assigned: the War Room lends its knights as in 0.4.0, capped at B's one slot",
                t != null && t.guards.length == 1 && citizen(t.guards[0]).getWorkBuilding() instanceof BuildingWarRoom
                        && Campaigns.escortFit(oakford, postB) == 2,
                t == null ? Terms.text(sent.reason()).getString() : ids(t.guards) + ", fit now " + Campaigns.escortFit(oakford, postB));
        if (t == null) {
            return;
        }
        final ICitizenData knight = citizen(t.guards[0]);
        Caravans.markReady(t.id);
        Caravans.of(server).tick(server, now());
        final boolean out = Caravans.OUT.equals(t.phase) && t.guards.length == 1 && oakford.getTravellingManager().isTravelling(knight);
        t.arrive = now();
        Caravans.of(server).tick(server, now());
        t.home = now();
        Caravans.of(server).tick(server, now());
        check("5. the lent knight rides out and comes home off campaign",
                out && !oakford.getTravellingManager().isTravelling(knight) && !Standing.onCampaign(knight), "out " + out);
    }

    private void warRoomLendsNoneAssigned() {
        // A now takes two of the War Room's knights instead of the tower guards
        final CaravanGuardsModule a = guardsOf(postA);
        for (final ICitizenData g : towerGuards) {
            if (a.has(g.getId())) {
                window(owner, postA, CaravanActionMessage.GUARD_UNASSIGN, g.getId());
            }
        }
        final CaravanActionMessage.Answer k1 = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, knights.get(0).getId());
        final CaravanActionMessage.Answer k2 = window(owner, postA, CaravanActionMessage.GUARD_ASSIGN, knights.get(1).getId());
        WarConfig.caravanGuardSlotsForTests = new int[] {3, 3, 3, 3, 3};
        load(postB, 16);
        final Caravans.Sent sent = Caravans.send(level, oakford, postB, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        WarConfig.caravanGuardSlotsForTests = null;
        final Caravans.Trip t = sent.trip();
        check("5. the War Room lends none of its knights who is assigned to a post: with three slots, B takes only the third knight",
                k1.ok() && k2.ok() && t != null && ids(t.guards).equals(Set.of(knights.get(2).getId())),
                k1.text().getString() + " / " + k2.text().getString() + " / "
                        + (t == null ? Terms.text(sent.reason()).getString() : ids(t.guards)));
        if (t != null) {
            roundTrip(t);
        }
    }

    // ------------------------------------------------------------------ 6: the market's caravans

    private void market() {
        final Set<Integer> assigned = ids(guardsOf(postA).guards());
        final Caravans.Sent fromA = Caravans.dispatch(level, oakford, postA, millbrook.getID(), List.of(new ItemStack(Items.BREAD, 16)),
                Market.TRADE, 0L);
        final Caravans.Trip a = fromA.trip();
        check("6. a market caravan from post A takes A's assigned guards (two War Room knights), on campaign",
                a != null && assigned.size() == 2 && ids(a.guards).equals(assigned) && Market.TRADE.equals(a.purpose)
                        && Arrays.stream(a.guards).allMatch(id -> Standing.onCampaign(citizen(id))),
                a == null ? Terms.text(fromA.reason()).getString() : ids(a.guards) + " vs " + assigned);
        final Caravans.Sent fromB = Caravans.dispatch(level, oakford, postB, millbrook.getID(), List.of(new ItemStack(Items.BREAD, 16)),
                Market.TRADE, 0L);
        final Caravans.Trip b = fromB.trip();
        check("6. a market caravan from post B, which has nobody assigned, goes alone as in 0.4.0 (nobody is borrowed)",
                b != null && b.guards.length == 0, b == null ? Terms.text(fromB.reason()).getString() : ids(b.guards));
        // the gate's market trips have no trade behind them: they arrive as gifts
        for (final Caravans.Trip t : new Caravans.Trip[] {a, b}) {
            if (t != null) {
                t.purpose = Caravans.SEND;
                roundTrip(t);
                for (final int id : t.guards) {
                    checkVisible.add(id);
                }
            }
        }
        final boolean home = a == null || Arrays.stream(a.guards).noneMatch(id -> Standing.onCampaign(citizen(id))
                || oakford.getTravellingManager().isTravelling(citizen(id)));
        check("6. the market caravan's guards come home off campaign", home, "");
    }

    // ------------------------------------------------------------------ 7: a 0.4.0 save with a caravan leaving

    @SuppressWarnings("unchecked")
    private static <T> T field(final Object o, final String name) throws ReflectiveOperationException {
        final Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    private void oldSave() throws ReflectiveOperationException {
        final ICitizenData k2 = knights.get(1);
        final ICitizenData k3 = knights.get(2);
        final long id = Caravans.FIRST_ID + 900_000L;
        // the trip as 0.4.0 wrote it: the War Room's guards, still leaving
        final CompoundTag one = new CompoundTag();
        one.putLong("id", id);
        one.putString("kind", Caravans.KIND_CARAVAN);
        one.putInt("from", oakford.getID());
        one.putInt("to", millbrook.getID());
        one.putString("toKingdom", "");
        one.putString("dim", Level.OVERWORLD.location().toString());
        one.putLong("post", postB.getPosition().asLong());
        one.putLong("dest", millbrook.getCenter().asLong());
        one.putInt("carter", carterB.getId());
        one.putIntArray("guards", new int[] {k2.getId(), k3.getId()});
        one.put("goods", new ListTag());
        one.putInt("setOutWith", 0);
        one.putInt("robbed", 0);
        one.putString("purpose", Caravans.SEND);
        one.putLong("ref", 0L);
        one.putLong("departed", 0L);
        one.putLong("arrive", 0L);
        one.putLong("home", 0L);
        one.putString("phase", Caravans.LEAVING);
        one.putLong("sent", now());
        one.putInt("travel", 2400);
        one.putInt("asked", 2);
        one.putString("fromName", "Oakford");
        one.putString("toName", "Millbrook");
        final ListTag trips = new ListTag();
        trips.add(one);
        final CompoundTag saved = new CompoundTag();
        saved.putLong("next", id + 1);
        saved.put("trips", trips);
        final Caravans read = Caravans.FACTORY.deserializer().apply(saved, server.registryAccess());
        final List<Caravans.Trip> readTrips = field(read, "trips");
        final Caravans.Trip t = readTrips.isEmpty() ? null : readTrips.get(0);
        if (t == null) {
            check("7. a 0.4.0 save with a caravan leaving reads", false, "no trip read");
            return;
        }
        // into the live data, as the world would have loaded it, with the guards marked away as 0.4.0 marked them
        final List<Caravans.Trip> live = field(Caravans.of(server), "trips");
        live.add(t);
        Standing.setOnCampaign(k2, true);
        Standing.setOnCampaign(k3, true);
        Caravans.markReady(t.id);
        Caravans.of(server).tick(server, now());
        final boolean out = Caravans.OUT.equals(t.phase) && ids(t.guards).equals(Set.of(k2.getId(), k3.getId()))
                && oakford.getTravellingManager().isTravelling(k2) && oakford.getTravellingManager().isTravelling(k3) && gone(k2) && gone(k3);
        t.arrive = now();
        Caravans.of(server).tick(server, now());
        t.home = now();
        Caravans.of(server).tick(server, now());
        final boolean home = !oakford.getTravellingManager().isTravelling(k2) && !Standing.onCampaign(k2)
                && !oakford.getTravellingManager().isTravelling(k3) && !Standing.onCampaign(k3) && Caravans.byId(level, id) == null;
        check("7. a 0.4.0 save with a caravan still leaving with two War Room guards loads, leaves with both and brings them home",
                out && home, "out " + out + " (" + t.phase + ", " + ids(t.guards) + "), home " + home);
        checkVisible.add(k2.getId());
        checkVisible.add(k3.getId());
    }
}
