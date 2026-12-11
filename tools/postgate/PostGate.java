package me.lovkar.postgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.sounds.ModSoundEvents;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.ai.CaravanEscort;
import me.lovkar.war.campaign.CaravanBeast;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.item.WagonItem;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.ConvoyModule;
import me.lovkar.war.colony.JobCarter;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.item.Item;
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
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Rig gate for the Caravan Post (0.4.0, C3): the hut, its carters, the bay, the trip clock and the
 * bridge's view of a caravan.
 *
 * <p>Oakford stands 1600 blocks east of spawn with a town hall, a level-2 War Room of four knights
 * and a level-3 Caravan Post with two carters. Millbrook stands 800 blocks further east with a town
 * hall and a warehouse and no post; the two are allies. Oakford loads 128 iron and 32 bread for
 * Millbrook and sends a caravan with two guards. The carter's own AI gets the time it needs to walk
 * it out (or the clock sends it on paper); after that the gate moves time by setting the trip's
 * fields and calling the clock itself. On the road the bridge is asked about it the way Colonist
 * Thieves asks, by reflection, next to a War Room convoy; it is robbed, saved and read back, and
 * delivered. The two guards walk out beside the carter and the horse and wagon of a level 3 post, not left at their posts.
 * A second caravan the same hour mends no standing. A third arrives while Millbrook is
 * not loaded and waits on the porch until it is. A fourth leaves while Oakford is not loaded. The
 * refusals, the pack llama's tag, the packet's rights and rate limit and the four researches are
 * checked on the way.</p>
 */
@Mod("postgate")
public final class PostGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("postgate");
    private static final String BRIDGE = "me.lovkar.war.api.WarBridge";
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int SEND = 200;
    /** The clock sends a caravan on paper after Caravans.LEAVE_TIMEOUT ticks; a little more for its next look. */
    private static final int LEAVING_WAIT = 3200;
    private static final int UNLOAD_WAIT = 900;
    private static final int TIMEOUT = 7200;
    private static final int IRON = 128;
    private static final int BREAD = 32;
    private static final int TOTAL = IRON + BREAD;
    private static final int[] OAK = {1590, 8};
    private static final int[] MILL = {2400, 8};
    private static final int[] ASH = {1600, 1400};

    private int tick;
    private int stage;
    private int stageTick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private IColony ashgrove;
    private FakePlayer owner;
    private FakePlayer friend;
    private IBuilding room;
    private BuildingCaravanPost post;
    private IBuilding warehouse;
    private final List<ICitizenData> knights = new ArrayList<>();
    private final List<ICitizenData> carters = new ArrayList<>();
    private final List<long[]> forced = new ArrayList<>();
    private Caravans.Trip first;
    private Caravans.Trip third;
    private Caravans.Trip fourth;
    private boolean llamaSeen;
    private Animal lastLlama;
    private Animal firstLlama;
    /** The first caravan's wagon displays seen (one is expected), the models they showed, and the first one for the removal check. */
    private final java.util.Set<UUID> wagons = new java.util.HashSet<>();
    private final java.util.Set<Integer> wagonModels = new java.util.TreeSet<>();
    private Display.ItemDisplay firstWagon;
    /** The server's own animals setting, put back at the end; and whether the gate could turn animals on. */
    private boolean animalsWere;
    private boolean animalsOn;
    private final java.util.Set<UUID> llamas = new java.util.HashSet<>();
    private final java.util.Set<String> beastKinds = new java.util.TreeSet<>();
    /** The escort as the carter marked the caravan ready: whether it was measured, how far the
     *  farthest guard stood from him, how far he stood from the post, how far each guard had come. */
    private boolean escortMeasured;
    private double escortFarthest = -1;
    private double carterOut = -1;
    private final List<String> escortWalked = new ArrayList<>();
    private final java.util.Map<Integer, BlockPos> guardsAtSend = new java.util.HashMap<>();
    private boolean escortStateSeen;
    /** Bread in Millbrook's warehouse before the third caravan, measured while it was loaded. */
    private int breadBeforePorch = -1;
    private int llamaLogs;
    private int fails;
    private int checks;
    private boolean finished;

    public PostGate(final IEventBus bus) {
        // Ahead of the caravan clock (same event, normal priority): when the carter marks a caravan
        // ready on a tick the clock also looks, the clock takes it away in that same tick, and a
        // probe that looked after it would never see the moment it was ready.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[postgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
                        if (oakford == null || millbrook == null || post == null || room == null || warehouse == null) {
                            check("the two colonies and their huts to test with", false, "setup failed");
                            finish();
                            return;
                        }
                        hire();
                        load();
                        tripTimes();
                        llama();
                        packetRights();
                        research();
                        next(2);
                    }
                }
                case 2 -> {
                    if (tick == SEND) {
                        sendFirst();
                        next(3);
                    }
                }
                case 3 -> {
                    if (first == null) {
                        finish();
                        return;
                    }
                    watchLlama();
                    watchEscort();
                    if (!Caravans.LEAVING.equals(first.phase) || tick - stageTick > LEAVING_WAIT) {
                        onTheRoad();
                        bridge();
                        saveAndReadBack();
                        arrival();
                        homecoming();
                        startPorch();
                        next(4);
                    }
                }
                case 4 -> {
                    if (!WorldUtil.isBlockLoaded(level, warehouse.getPosition()) || tick - stageTick > UNLOAD_WAIT) {
                        porch();
                        force(MILL, true);
                        next(5);
                    }
                }
                case 5 -> {
                    if (WorldUtil.isBlockLoaded(level, warehouse.getPosition()) && tick - stageTick > 20 || tick - stageTick > UNLOAD_WAIT) {
                        porchDrained();
                        startUnloadedDeparture();
                        next(6);
                    }
                }
                case 6 -> {
                    if (!WorldUtil.isBlockLoaded(level, post.getPosition()) || tick - stageTick > UNLOAD_WAIT) {
                        unloadedDeparture();
                        force(OAK, true);
                        next(7);
                    }
                }
                case 7 -> {
                    if (tick - stageTick > 40) {
                        refusals();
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
            LOGGER.error("[postgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            Caravans.roadsForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            if (server.isSpawningAnimals() != animalsWere) {
                animals(animalsWere);
            }
            CaravanActionMessage.resetRateForTests();
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[postgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[postgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the bridge, as the thief sees it

    private static Object bridge(final String name, final Class<?>[] types, final Object... args) throws ReflectiveOperationException {
        final Method m = Class.forName(BRIDGE).getMethod(name, types);
        return m.invoke(null, args);
    }

    @SuppressWarnings("unchecked")
    private List<long[]> convoysNear(final BlockPos at, final int range) throws ReflectiveOperationException {
        return (List<long[]>) bridge("convoysNear", new Class<?>[] {ServerLevel.class, BlockPos.class, int.class}, level, at, range);
    }

    @SuppressWarnings("unchecked")
    private List<long[]> travellersNear(final BlockPos at, final int range) throws ReflectiveOperationException {
        return (List<long[]>) bridge("travellersNear", new Class<?>[] {ServerLevel.class, BlockPos.class, int.class}, level, at, range);
    }

    private String kind(final long id) throws ReflectiveOperationException {
        return (String) bridge("travellerKind", new Class<?>[] {ServerLevel.class, long.class}, level, id);
    }

    @SuppressWarnings("unchecked")
    private List<ItemStack> cargo(final long id) throws ReflectiveOperationException {
        return (List<ItemStack>) bridge("convoyCargo", new Class<?>[] {ServerLevel.class, long.class}, level, id);
    }

    private int escort(final long id) throws ReflectiveOperationException {
        return (Integer) bridge("convoyEscort", new Class<?>[] {ServerLevel.class, long.class}, level, id);
    }

    @SuppressWarnings("unchecked")
    private List<ItemStack> rob(final long id, final int maxStacks) throws ReflectiveOperationException {
        return (List<ItemStack>) bridge("robConvoy", new Class<?>[] {ServerLevel.class, long.class, int.class}, level, id, maxStacks);
    }

    private static long[] row(final List<long[]> rows, final long id) {
        for (final long[] r : rows) {
            if (r[0] == id) {
                return r;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the two colonies

    private void setUp() {
        level = server.overworld();
        animalsWere = server.isSpawningAnimals();
        animalsOn = animals(true);
        LOGGER.info("[postgate] the server had animals {}; turned on for the carter's llama: {}", animalsWere ? "on" : "off", animalsOn);
        force(OAK, true);
        force(MILL, true);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        final BlockPos ash = surface(ASH[0], ASH[1]);
        owner = fake("oakford_owner", oak);
        friend = fake("oakford_friend", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("millbrook_owner", mill), "Millbrook", "Medieval Oak");
        ashgrove = IColonyManager.getInstance().createColony(level, ash, fake("ashgrove_owner", ash), "Ashgrove", "Medieval Oak");
        if (oakford == null || millbrook == null || ashgrove == null) {
            check("three colonies are created", false, oakford + " " + millbrook + " " + ashgrove);
            return;
        }
        oakford.getPermissions().addPlayer(friend.getGameProfile(), oakford.getPermissions().getRankFriend());
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block store = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutwarehouse"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        room = hut(oakford, oak.offset(0, 0, 12), Warfare.BLOCK_HUT_WAR_ROOM.get(), 2);
        final BlockPos at = oak.offset(10, 0, 0);
        final IBuilding built = hut(oakford, at, Warfare.BLOCK_HUT_CARAVAN_POST.get(), 3);
        post = built instanceof BuildingCaravanPost p ? p : null;
        warehouse = hut(millbrook, mill.offset(-10, 0, 0), store, 1);
        final BlockEntity te = level.getBlockEntity(at);
        check("1. the post registers as a level-3 BuildingCaravanPost, and its hut's block entity is our colonybuilding type",
                post != null && post.getBuildingLevel() == 3 && te != null && te.getType() == Warfare.BUILDING_BE.get()
                        && BuildingCaravanPost.of(oakford) == post,
                (built == null ? "none" : built.getClass().getSimpleName() + " level " + built.getBuildingLevel()) + ", "
                        + (te == null ? "no block entity" : BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(te.getType())));

        WarConfig.allianceNeedsWarmForTests = false;
        final String offered = Terms.offerAlliance(level, oakford, millbrook.getID());
        final String accepted = Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[postgate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
    }

    /**
     * Turn the server's animals on or off, the way {@code spawn-animals} in server.properties does:
     * the rig runs with them off, and vanilla discards every animal on its first tick then.
     */
    private boolean animals(final boolean on) {
        try {
            final DedicatedServerProperties props = ((DedicatedServer) server).getProperties();
            final Field f = DedicatedServerProperties.class.getDeclaredField("spawnAnimals");
            f.setAccessible(true);
            f.setBoolean(props, on);
            return server.isSpawningAnimals() == on;
        } catch (final Throwable t) {
            LOGGER.info("[postgate] the animals setting could not be changed: {}", t.toString());
            return false;
        }
    }

    /** Force (or let go) the chunks round a colony's centre. */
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
            LOGGER.info("[postgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[postgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private ICitizenData hireInto(final IBuilding building, final BlockPos at) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, at);
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[postgate] {} hired into {}: {} -> {}", data.getName(), building.getClass().getSimpleName(), ok,
                data.getJob() == null ? "no job" : data.getJob().getClass().getSimpleName());
        return data;
    }

    private static int count(final IBuilding b, final Item item) {
        int n = 0;
        if (b == null) {
            return 0;
        }
        for (final IItemHandler handler : InventoryUtils.getItemHandlersFromProvider(b)) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                final ItemStack s = handler.getStackInSlot(slot);
                if (s.is(item)) {
                    n += s.getCount();
                }
            }
        }
        return n;
    }

    private static int count(final List<ItemStack> goods, final Item item) {
        int n = 0;
        for (final ItemStack s : goods) {
            if (s.is(item)) {
                n += s.getCount();
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ 2-4: carters, the bay, the trip

    private void hire() {
        for (int i = 0; i < 4; i++) {
            knights.add(hireInto(room, room.getPosition().offset(2, 1, 2 + i)));
        }
        for (int i = 0; i < 2; i++) {
            carters.add(hireInto(post, post.getPosition().offset(-2, 1, 2 + i)));
        }
        final boolean carterJobs = carters.stream().allMatch(c -> c.getJob() instanceof JobCarter && c.getWorkBuilding() == post);
        check("2. two carters hire into the level-3 post with JobCarter, and the carter has voice lines",
                carterJobs && Caravans.carters(post).size() == 2 && BuildingCaravanPost.carters(post) == 2
                        && ModSoundEvents.CITIZEN_SOUND_EVENTS.containsKey("carter"),
                Caravans.carters(post).size() + " carters, voice " + ModSoundEvents.CITIZEN_SOUND_EVENTS.containsKey("carter"));
        LOGGER.info("[postgate] the War Room's fit guards: {}", Campaigns.guardsAtHome(oakford));
    }

    private void load() {
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.IRON_INGOT, 64));
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.IRON_INGOT, 64));
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, BREAD));
        final CaravanBayModule bay = CaravanBayModule.of(post);
        final int mill = millbrook.getID();
        final String a = bay.add(mill, new ItemStack(Items.IRON_INGOT), IRON, Caravans.SEND, 0L);
        final String b = bay.add(mill, new ItemStack(Items.BREAD), BREAD, Caravans.SEND, 0L);
        final List<CaravanBayModule.Line> lines = bay.linesFor(mill);
        int iron = -1;
        int bread = -1;
        for (final CaravanBayModule.Line line : lines) {
            if (line.kind.is(Items.IRON_INGOT)) {
                iron = bay.loaded(line);
            } else if (line.kind.is(Items.BREAD)) {
                bread = bay.loaded(line);
            }
        }
        check("3. 128 iron and 32 bread go on Millbrook's lines and count as loaded from the post's own stores",
                a == null && b == null && lines.size() == 2 && iron == IRON && bread == BREAD && bay.loadedStacks(mill) == 3
                        && bay.wantedStacks(mill) == 3,
                a + " / " + b + ", loaded iron " + iron + " bread " + bread + ", stacks " + bay.loadedStacks(mill) + " of " + bay.wantedStacks(mill));
        final String tooMuch = bay.add(mill, new ItemStack(Items.COBBLESTONE), 7 * 64, Caravans.SEND, 0L);
        check("3. a line that would take Millbrook past 9 stacks is refused whole, the cap and the room left in the reason",
                tooMuch != null && tooMuch.equals(Terms.reason("com.colonies_at_war.caravan.no.too_much", 9, 6))
                        && bay.linesFor(mill).size() == 2,
                tooMuch == null ? "taken" : Terms.text(tooMuch).getString());
        final String noItem = bay.add(mill, ItemStack.EMPTY, 5, Caravans.SEND, 0L);
        final String noCount = bay.add(mill, new ItemStack(Items.APPLE), 0, Caravans.SEND, 0L);
        check("3. no item, or no count, is refused", noItem != null && noItem.startsWith("com.colonies_at_war.caravan.no.item")
                && noCount != null && noCount.startsWith("com.colonies_at_war.caravan.no.count"), noItem + " / " + noCount);
    }

    private void tripTimes() {
        final int mill = millbrook.getID();
        final double blocks = Math.sqrt(Math.pow(post.getPosition().getX() - millbrook.getCenter().getX(), 2)
                + Math.pow(post.getPosition().getZ() - millbrook.getCenter().getZ(), 2));
        Caravans.roadsForTests = null;
        final int plain = Caravans.tripTicks(post, millbrook);
        post.setBuildingLevel(5);
        Caravans.roadsForTests = 0.25;
        final int best = Caravans.tripTicks(post, millbrook);
        post.setBuildingLevel(3);
        Caravans.roadsForTests = 0.10;
        final int roadcraft = Caravans.tripTicks(post, millbrook);
        Caravans.roadsForTests = null;
        final int far = Caravans.tripTicks(3000, 3, 0.10);
        check("4. one way: 800 blocks at level 3 is 3840 ticks, at level 5 with Waystations the 2400 minimum, 3000 blocks"
                        + " at level 3 with Roadcraft 12960",
                plain == 3840 && best == 2400 && far == 12960 && roadcraft == 3456 && Math.abs(blocks - 800) < 0.01,
                blocks + " blocks: " + plain + " / " + best + " / " + roadcraft + " (Roadcraft at 800) / " + far + ", colony " + mill);
    }

    // ------------------------------------------------------------------ 13: the pack llama's tag

    private void llama() {
        final BlockPos at = post.getPosition().offset(4, 1, -4);
        final Llama late = EntityType.LLAMA.create(level);
        late.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final boolean joined = level.addFreshEntity(late);
        late.getPersistentData().putLong(CaravanBeast.TAG, 424242L);
        Caravans.of(server).slowPass(server);
        check("13. a llama tagged after it joined, for no caravan leaving, is taken away by the slow pass",
                joined && late.isRemoved(), "joined " + joined + ", removed " + late.isRemoved());
        final Llama early = EntityType.LLAMA.create(level);
        early.moveTo(at.getX() + 2.5, at.getY(), at.getZ() + 0.5);
        early.getPersistentData().putLong(CaravanBeast.TAG, 434343L);
        final boolean added = level.addFreshEntity(early);
        check("13. a llama that arrives already tagged, for no caravan leaving, is refused at the door",
                !added && level.getEntity(early.getUUID()) == null, "added " + added);
    }

    // ------------------------------------------------------------------ 14: the packet's rights and rate

    private void packetRights() {
        CaravanActionMessage.resetRateForTests();
        final BlockPos at = post.getPosition();
        final boolean friendSend = CaravanActionMessage.allowed(friend, at, CaravanActionMessage.SEND);
        final boolean notAPost = CaravanActionMessage.allowed(owner, oakford.getCenter(), CaravanActionMessage.SEND);
        final boolean unknown = CaravanActionMessage.allowed(owner, at, "explode");
        int passed = 0;
        for (int i = 0; i < 20; i++) {
            if (CaravanActionMessage.allowed(owner, at, CaravanActionMessage.SEND)) {
                passed++;
            }
        }
        final boolean twentyFirst = CaravanActionMessage.allowed(owner, at, CaravanActionMessage.SEND);
        check("14. a friend may not send, a town hall is not a post, an unknown verb is nothing, the owner passes 20 times"
                        + " and the 21st in ten seconds is dropped",
                !friendSend && !notAPost && !unknown && passed == 20 && !twentyFirst,
                "friend " + friendSend + ", town hall " + notAPost + ", unknown " + unknown + ", passed " + passed + ", 21st " + twentyFirst);
        CaravanActionMessage.resetRateForTests();

        final int mill = millbrook.getID();
        final int load = as(owner, "caravan load " + mill + " minecraft:apple 8");
        final boolean onLine = CaravanBayModule.of(post).linesFor(mill).stream().anyMatch(l -> l.kind.is(Items.APPLE) && l.count == 8);
        final int unload = as(owner, "caravan unload " + mill + " minecraft:apple");
        final boolean gone = CaravanBayModule.of(post).linesFor(mill).stream().noneMatch(l -> l.kind.is(Items.APPLE));
        final int friendLoad = as(friend, "caravan load " + mill + " minecraft:apple 8");
        final int status = as(owner, "caravan status");
        final int trips = as(owner, "caravan trips");
        check("14. the twins: /caravan load and unload change the bay, a friend's load is refused, status and trips answer",
                load == 1 && onLine && unload == 1 && gone && friendLoad == 0 && status == 1 && trips == 0,
                "load " + load + " " + onLine + ", unload " + unload + " " + gone + ", friend " + friendLoad + ", status " + status + ", trips " + trips);
    }

    private int as(final FakePlayer player, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
            LOGGER.info("[postgate] /{} -> {}", command, result);
            return result;
        } catch (final CommandSyntaxException e) {
            LOGGER.info("[postgate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    // ------------------------------------------------------------------ 15: research

    private void research() {
        final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();
        final String[] names = {"roadcraft", "axles", "falconry", "waystations"};
        final List<String> missing = new ArrayList<>();
        for (final String name : names) {
            if (!tree.hasResearch(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "technology/" + name))) {
                missing.add(name);
            }
        }
        for (final String effect : new String[] {"roads", "axles", "falconry"}) {
            if (!tree.hasResearchEffect(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "effects/" + effect))) {
                missing.add("effects/" + effect);
            }
        }
        check("15. the four Technology researches and their three effects are loaded", missing.isEmpty(), "missing " + missing);
    }

    // ------------------------------------------------------------------ 5: the first caravan

    private void sendFirst() {
        final int mill = millbrook.getID();
        final int fit = Campaigns.guardsAtHome(oakford);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, mill, 2, Caravans.BY_CARAVAN);
        first = sent.trip();
        check("5. the caravan is ordered with two guards, an id from 1 << 40 up", first != null && first.id >= Caravans.FIRST_ID
                        && Caravans.LEAVING.equals(first.phase) && first.guards.length == 2 && Plunder.count(first.goods) == TOTAL,
                first == null ? Terms.text(sent.reason()).getString() : first.id + " " + first.phase + ", " + first.guards.length
                        + " guards of " + fit + " fit, " + Plunder.describe(first.goods));
        if (first == null) {
            return;
        }
        for (final int id : first.guards) {
            oakford.getCitizenManager().getCivilian(id).getEntity().ifPresent(e -> guardsAtSend.put(id, e.blockPosition()));
        }
        check("5. the goods have left the post and the lines are spent", count(post, Items.IRON_INGOT) == 0
                        && count(post, Items.BREAD) == 0 && CaravanBayModule.of(post).linesFor(mill).isEmpty(),
                count(post, Items.IRON_INGOT) + " iron, " + count(post, Items.BREAD) + " bread left in the post");

        // the War Room's sweep: a guard of a caravan still leaving, invisible for whatever reason, is left alone
        final ICitizenData guard = oakford.getCitizenManager().getCivilian(first.guards[0]);
        guard.getEntity().ifPresent(e -> e.setInvisible(true));
        Campaigns.sweep(level);
        final boolean kept = Standing.onCampaign(guard);
        guard.getEntity().ifPresent(e -> e.setInvisible(false));
        check("5. Campaigns.sweep leaves a caravan's guard alone (still on campaign)", kept && Caravans.holds(level, oakford.getID(), guard.getId()),
                guard.getName() + " on campaign " + kept);
    }

    /** The trip's animals and wagon, every tick while it leaves: how many there were (one horse and one wagon at level 3), and why one went. */
    private void watchLlama() {
        final List<Animal> now = CaravanBeast.animals(level, first.id);
        for (final Animal one : now) {
            llamaSeen = true;
            llamas.add(one.getUUID());
            beastKinds.add(one.getType().toShortString());
            if (firstLlama == null) {
                firstLlama = one;
            }
        }
        final Display.ItemDisplay wagon = CaravanWagon.displayFor(level, first.id);
        if (wagon != null) {
            wagons.add(wagon.getUUID());
            wagonModels.add(WagonItem.cmdOf(wagon.getSlot(0).get()) / 10 * 10);
            if (firstWagon == null) {
                firstWagon = wagon;
            }
        }
        final Animal head = now.isEmpty() ? null : now.get(0);
        if (lastLlama != null && (head == null || !head.getUUID().equals(lastLlama.getUUID())) && llamaLogs < 3) {
            llamaLogs++;
            LOGGER.info("[postgate] the animal {} went: removed {} ({}), alive {}, health {}, at {}, in the level {}, leashed {}",
                    lastLlama.getUUID(), lastLlama.isRemoved(), lastLlama.getRemovalReason(), lastLlama.isAlive(), lastLlama.getHealth(),
                    lastLlama.blockPosition().toShortString(), level.getEntity(lastLlama.getUUID()) != null, lastLlama.isLeashed());
        }
        lastLlama = head;
    }

    /**
     * The escort, every tick while the first caravan leaves: whether a guard's AI is walking with
     * it, and - once, at the moment the carter marks it ready at the end of his walk - where the
     * guards stand.
     */
    private void watchEscort() {
        if (first == null || !Caravans.LEAVING.equals(first.phase)) {
            return;
        }
        for (final int id : first.guards) {
            if (CaravanEscort.escorting(oakford.getCitizenManager().getCivilian(id))) {
                escortStateSeen = true;
            }
        }
        if (escortMeasured || !Caravans.isReady(first.id)) {
            return;
        }
        final AbstractEntityCitizen carter = carterEntity(first);
        if (carter == null) {
            return;
        }
        escortMeasured = true;
        final BlockPos from = post.getPosition();
        carterOut = Math.sqrt(Math.pow(carter.getX() - from.getX(), 2) + Math.pow(carter.getZ() - from.getZ(), 2));
        escortFarthest = 0;
        for (final int id : first.guards) {
            final ICitizenData guard = oakford.getCitizenManager().getCivilian(id);
            final AbstractEntityCitizen e = guard == null ? null : guard.getEntity().orElse(null);
            if (e == null || !e.isAlive()) {
                escortFarthest = Double.MAX_VALUE;
                escortWalked.add((guard == null ? id : guard.getName()) + " not in the world");
                continue;
            }
            escortFarthest = Math.max(escortFarthest, e.distanceTo(carter));
            final BlockPos was = guardsAtSend.get(id);
            escortWalked.add(guard.getName() + " " + Math.round(e.distanceTo(carter)) + " from the carter, came "
                    + (was == null ? "?" : Math.round(Math.sqrt(was.distSqr(e.blockPosition())))) + " blocks");
        }
        LOGGER.info("[postgate] the carter marked the caravan ready {} blocks out from the post after {} ticks: {}",
                Math.round(carterOut), tick - stageTick, escortWalked);
    }

    private AbstractEntityCitizen carterEntity(final Caravans.Trip t) {
        final ICitizenData data = oakford.getCitizenManager().getCivilian(t.carter);
        return data == null ? null : data.getEntity().orElse(null);
    }

    /** Caravan animals (llamas, donkeys, horses) loaded in the overworld, alive. */
    private List<? extends Animal> tagged() {
        return level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Animal.class),
                e -> e.isAlive() && e.getPersistentData().contains(CaravanBeast.TAG));
    }

    private boolean gone(final ICitizenData one) {
        return one.getEntity().map(e -> e.isRemoved() || !e.isAlive()).orElse(true);
    }

    private void onTheRoad() {
        final Caravans.Trip t = first;
        LOGGER.info("[postgate] the first caravan is {} after {} ticks; its animals were {}", t.phase, tick - stageTick,
                llamaSeen ? "seen on their leads (the carter walked them out)" : "never seen (it left on paper)");
        if (animalsOn) {
            check("13. the carter of the level 3 post leads exactly one horse out, and it is gone once the caravan is on the road",
                    llamas.size() == 1 && beastKinds.equals(java.util.Set.of("horse")) && firstLlama.isRemoved()
                            && CaravanBeast.animals(level, t.id).isEmpty(),
                    llamas.size() + " animal(s) seen for the trip " + beastKinds + ", the first removed " + (firstLlama != null && firstLlama.isRemoved()));
            check("13. ... with exactly one wagon behind it (the level 3 model, wheels swapping), gone with the horse",
                    wagons.size() == 1 && firstWagon != null && firstWagon.isRemoved() && wagonModels.equals(java.util.Set.of(30))
                            && CaravanWagon.displayFor(level, t.id) == null,
                    wagons.size() + " wagon display(s) seen, models " + wagonModels + ", removed " + (firstWagon != null && firstWagon.isRemoved()));
        } else {
            check("13. with animals off no animal is made for the walk out", llamas.isEmpty(), llamas.size() + " animal(s)");
            check("13. ... and the carter draws the wagon himself", wagons.size() <= 1, wagons.size() + " wagon display(s)");
        }
        check("5. the escort walks out with the caravan: both guards leave their posts, fall in behind the carter and stand"
                        + " beside him at the end of his walk",
                escortMeasured && escortStateSeen && carterOut >= 20 && escortFarthest <= CaravanEscort.CLOSE,
                escortMeasured ? "carter " + Math.round(carterOut) + " blocks out, escort state seen " + escortStateSeen + ": " + escortWalked
                        : "the carter never marked it ready (it left on paper)");
        final ICitizenData carter = oakford.getCitizenManager().getCivilian(t.carter);
        final List<ICitizenData> men = new ArrayList<>();
        men.add(carter);
        for (final int id : t.guards) {
            men.add(oakford.getCitizenManager().getCivilian(id));
        }
        final boolean away = men.stream().allMatch(m -> m != null && oakford.getTravellingManager().isTravelling(m) && gone(m)
                && Standing.onCampaign(m));
        check("5. it took the road: phase out, carter and both guards travelling and out of the world",
                Caravans.OUT.equals(t.phase) && t.guards.length == 2 && away && t.arrive > t.departed,
                t.phase + ", " + men.stream().map(m -> m == null ? "missing" : m.getName() + " travelling "
                        + oakford.getTravellingManager().isTravelling(m) + " gone " + gone(m)).toList());
        Campaigns.sweep(level);
        check("5. Campaigns.sweep leaves the guards on the road travelling",
                Arrays.stream(t.guards).allMatch(id -> oakford.getTravellingManager().isTravelling(oakford.getCitizenManager().getCivilian(id))), "");
    }

    // ------------------------------------------------------------------ 6: the bridge

    private void bridge() throws ReflectiveOperationException {
        final Caravans.Trip t = first;
        final long id = t.id;
        final long now = now();
        final long trip = t.arrive - t.departed;
        t.departed = now - trip / 4;
        t.arrive = t.departed + trip;
        t.home = t.arrive + trip;
        final BlockPos a = BlockPos.of(t.post);
        final BlockPos b = BlockPos.of(t.dest);
        final BlockPos quarter = new BlockPos(a.getX() + (b.getX() - a.getX()) / 4, a.getY() + (b.getY() - a.getY()) / 4,
                a.getZ() + (b.getZ() - a.getZ()) / 4);
        final long[] near = row(convoysNear(quarter, 8), id);
        check("6. convoysNear finds the caravan a quarter of the way along, in the 8-field row with its escort of 2",
                near != null && near.length == 8 && near[1] == oakford.getID() && near[2] == millbrook.getID() && near[3] == 2
                        && near[4] == t.goods.size() && Math.abs(near[5] - quarter.getX()) <= 2 && Math.abs(near[7] - quarter.getZ()) <= 2,
                near == null ? "not found" : Arrays.toString(near) + " vs " + quarter.toShortString());
        final long[] trav = row(travellersNear(quarter, 8), id);
        check("6. travellersNear lists it as kind 1, travellerKind says caravan",
                trav != null && trav.length == 9 && trav[8] == 1 && "caravan".equals(kind(id)),
                (trav == null ? "not found" : Arrays.toString(trav)) + " / '" + kind(id) + "'");
        check("6. nobody near the post or the far end sees it (64 blocks)", row(convoysNear(a, 64), id) == null
                && row(convoysNear(b, 64), id) == null, "");

        // a War Room convoy on the same road: the old ids, kind 0
        InventoryUtils.addItemStackToProvider(room, new ItemStack(Items.COAL, 16));
        ConvoyModule.of(room).add(new ItemStack(Items.COAL), 16);
        final StringBuilder why = new StringBuilder();
        final Campaigns.Campaign convoy = Campaigns.convoy(level, oakford, millbrook.getID(), 0, why);
        if (convoy == null) {
            check("6. a War Room convoy goes out next to it", false, why);
        } else {
            final BlockPos there = convoy.whereNow(now);
            final long[] c = row(travellersNear(there, 8), convoy.id);
            check("6. a War Room convoy keeps a small id, is kind 0 and travellerKind says convoy",
                    convoy.id < Caravans.FIRST_ID && c != null && c[8] == 0 && "convoy".equals(kind(convoy.id))
                            && row(convoysNear(there, 8), convoy.id) != null,
                    convoy.id + " " + (c == null ? "not found" : Arrays.toString(c)) + " '" + kind(convoy.id) + "'");
        }
        check("6. an unknown caravan id: no kind, no cargo, escort -1", "".equals(kind(Caravans.FIRST_ID + 999_999L))
                && cargo(Caravans.FIRST_ID + 999_999L).isEmpty() && escort(Caravans.FIRST_ID + 999_999L) == -1, "");

        final List<ItemStack> load = cargo(id);
        final int before = Plunder.count(load);
        if (!load.isEmpty()) {
            load.get(0).shrink(10);
        }
        check("6. convoyCargo hands out copies of the caravan's goods, and convoyEscort says 2",
                before == TOTAL && count(load, Items.BREAD) == BREAD && Plunder.count(t.goods) == TOTAL && escort(id) == 2,
                before + " in the cargo, " + Plunder.count(t.goods) + " still on the caravan, escort " + escort(id));
        final List<ItemStack> firstRob = rob(id, 5);
        final int took = Plunder.count(firstRob);
        final List<ItemStack> secondRob = rob(id, 10);
        final int more = Plunder.count(secondRob);
        check("6. robConvoy takes at most half, and a second robbery stops at exactly half",
                took > 0 && took <= TOTAL / 2 && took + more == TOTAL / 2 && t.robbed == TOTAL / 2 && Plunder.count(t.goods) == TOTAL / 2
                        && rob(id, 10).isEmpty(),
                took + " then " + more + ", robbed " + t.robbed + ", left " + Plunder.describe(t.goods));
    }

    // ------------------------------------------------------------------ 7: saved

    @SuppressWarnings("unchecked")
    private static <T> T field(final Object o, final String name) throws ReflectiveOperationException {
        final Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    private void saveAndReadBack() throws ReflectiveOperationException {
        final Caravans.Trip t = first;
        final CompoundTag saved = Caravans.of(server).save(new CompoundTag(), server.registryAccess());
        final Caravans read = Caravans.FACTORY.deserializer().apply(saved, server.registryAccess());
        Caravans.Trip back = null;
        for (final Caravans.Trip one : PostGate.<List<Caravans.Trip>>field(read, "trips")) {
            if (one.id == t.id) {
                back = one;
            }
        }
        check("7. a save and a read-back keep the trip: phase, times, carter, guards, goods, the theft",
                back != null && Caravans.OUT.equals(back.phase) && back.arrive == t.arrive && back.home == t.home
                        && back.carter == t.carter && Arrays.equals(back.guards, t.guards) && Plunder.count(back.goods) == TOTAL / 2
                        && back.robbed == TOTAL / 2 && back.setOutWith == TOTAL && back.to == t.to && back.dim.equals(t.dim)
                        && PostGate.<Long>field(read, "next") > t.id,
                back == null ? "lost" : back.phase + " " + back.robbed + "/" + back.setOutWith + " " + Plunder.describe(back.goods));
        final Caravans empty = Caravans.FACTORY.deserializer().apply(new CompoundTag(), server.registryAccess());
        check("7. a 0.3.0 world (no caravan data) reads as no trips, ids from 1 << 40",
                PostGate.<List<Caravans.Trip>>field(empty, "trips").isEmpty() && PostGate.<Long>field(empty, "next") == Caravans.FIRST_ID, "");

        // the bay's lines: saved kind counts are always 1, and a 0.3.0 building has none
        final CaravanBayModule bay = CaravanBayModule.of(post);
        bay.add(millbrook.getID(), new ItemStack(Items.OAK_LOG), 100, Caravans.SEND, 0L);
        final CompoundTag lines = new CompoundTag();
        bay.serializeNBT(server.registryAccess(), lines);
        final CaravanBayModule copy = new CaravanBayModule();
        copy.deserializeNBT(server.registryAccess(), lines);
        final CaravanBayModule old = new CaravanBayModule();
        old.deserializeNBT(server.registryAccess(), new CompoundTag());
        final CompoundTag kind = lines.getList("caravanBay", 10).getCompound(0).getCompound("kind");
        check("7. the bay's lines read back (100 oak logs saved as one kind and a count), a 0.3.0 hut reads none",
                copy.lines().size() == 1 && copy.lines().get(0).count == 100 && copy.lines().get(0).kind.is(Items.OAK_LOG)
                        && kind.getInt("count") == 1 && old.lines().isEmpty(),
                lines + "");
        bay.clear(millbrook.getID());
    }

    // ------------------------------------------------------------------ 8: arrival

    private void arrival() {
        final Caravans data = Caravans.of(server);
        final Caravans.Trip t = first;
        final int oak = oakford.getID();
        final int standing = Standing.between(millbrook, oak);
        final int ironBefore = count(warehouse, Items.IRON_INGOT);
        final int breadBefore = count(warehouse, Items.BREAD);
        final long now = now();
        t.arrive = now;
        t.home = now + 200_000L;
        data.tick(server, now);
        final int got = count(warehouse, Items.IRON_INGOT) - ironBefore + count(warehouse, Items.BREAD) - breadBefore;
        final int after = Standing.between(millbrook, oak);
        check("8. it arrives: the goods less the theft are in Millbrook's warehouse, the trip turns home",
                Caravans.BACK.equals(t.phase) && got == TOTAL / 2 && t.goods.isEmpty() && Caravans.porch(level, millbrook.getID()).isEmpty(),
                t.phase + ", " + got + " in the warehouse");
        check("8. Millbrook thinks 2 better of Oakford", after == Math.min(100, standing + 2), standing + " -> " + after);

        // a second caravan the same hour: delivered, no more standing
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 16));
        CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        final Caravans.Trip second = sent.trip();
        if (second == null) {
            check("8. a second caravan goes the same hour", false, Terms.text(sent.reason()).getString());
            return;
        }
        // one team a trip: a second call gives the same animals, and ones that went are not replaced; a post of level 1 still has its llama
        final AbstractEntityCitizen hand = carterEntity(second);
        if (animalsOn && hand != null) {
            final List<Animal> one = CaravanBeast.spawn(second, hand);
            final List<Animal> again = CaravanBeast.spawn(second, hand);
            final Display.ItemDisplay cart = CaravanWagon.ensure(second, hand);
            final Display.ItemDisplay cartAgain = CaravanWagon.ensure(second, hand);
            final boolean same = one.size() == 1 && again.size() == 1 && one.get(0) == again.get(0);
            one.forEach(Animal::discard);
            final List<Animal> replaced = CaravanBeast.spawn(second, hand);
            check("13. a trip gets one horse and one wagon: asked again, the same ones; once the horse has gone, no other",
                    same && one.get(0) instanceof Horse && cart != null && cart == cartAgain && replaced.isEmpty(),
                    one + " / " + same + " / " + replaced + ", wagon " + cart + " / " + (cart == cartAgain));
            CaravanBeast.discard(server, second);
            CaravanWagon.discard(server, second);
            check("13. the horse and the wagon of a trip are taken away together", tagged().isEmpty() && cart.isRemoved(),
                    "tagged left " + tagged().size() + ", wagon removed " + cart.isRemoved());
            final int level3 = post.getBuildingLevel();
            post.setBuildingLevel(1);
            final List<Animal> pack = CaravanBeast.spawn(second, hand);
            final Display.ItemDisplay none = CaravanWagon.ensure(second, hand);
            check("13. a post of level 1 still sends the carter and the pack llama, and no wagon",
                    pack.size() == 1 && pack.get(0) instanceof Llama && none == null && CaravanBeast.marked(pack.get(0)),
                    pack + ", wagon " + none);
            CaravanBeast.discard(server, second);
            CaravanWagon.discard(server, second);
            post.setBuildingLevel(level3);
        } else {
            LOGGER.info("[postgate] NOTE: one-team-a-trip not checked (animals on {}, carter entity {})", animalsOn, hand);
        }
        Caravans.markReady(second.id);
        data.tick(server, now());
        final boolean left = Caravans.OUT.equals(second.phase) && second.guards.length == 0 && second.carter != t.carter;
        second.arrive = now();
        second.home = now() + 200_000L;
        data.tick(server, now());
        final int breadNow = count(warehouse, Items.BREAD);
        breadBeforePorch = breadNow;
        check("8. a second caravan the same hour (the other carter, no escort) delivers but mends no standing",
                left && Caravans.BACK.equals(second.phase) && Standing.between(millbrook, oak) == after,
                "left " + left + ", " + second.phase + ", standing " + Standing.between(millbrook, oak) + ", bread " + breadNow);
    }

    // ------------------------------------------------------------------ 10: home

    private void homecoming() {
        final Caravans data = Caravans.of(server);
        final List<Caravans.Trip> mine = Caravans.involving(level, oakford.getID());
        final List<Integer> everyone = new ArrayList<>();
        for (final Caravans.Trip t : mine) {
            for (final int id : t.everyone()) {
                everyone.add(id);
            }
            t.home = now();
        }
        data.tick(server, now());
        final List<String> still = new ArrayList<>();
        for (final int id : everyone) {
            final ICitizenData one = oakford.getCitizenManager().getCivilian(id);
            if (one == null || oakford.getTravellingManager().isTravelling(one) || Standing.onCampaign(one)) {
                still.add(one == null ? "#" + id : one.getName());
            }
        }
        check("10. at home: the carters and the escort travel no more, are off campaign, and the trips are gone",
                !mine.isEmpty() && still.isEmpty() && Caravans.involving(level, oakford.getID()).isEmpty()
                        && Caravans.byId(level, first.id) == null && Caravans.freeCarters(level, oakford, post).size() == 2,
                mine.size() + " trip(s), still away " + still + ", free carters " + Caravans.freeCarters(level, oakford, post).size());
    }

    // ------------------------------------------------------------------ 9: the porch

    private void startPorch() {
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, BREAD));
        CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), BREAD, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        third = sent.trip();
        if (third == null) {
            check("9. a third caravan goes", false, Terms.text(sent.reason()).getString());
            return;
        }
        // a server with animals off: no llama at all, the caravan goes without one
        final boolean off = animals(false);
        final AbstractEntityCitizen hand = carterEntity(third);
        final List<Animal> none = hand == null ? List.of() : CaravanBeast.spawn(third, hand);
        check("13. on a server with animals off the carter makes no animal (vanilla would discard it every tick)",
                off && hand != null && none.isEmpty() && tagged().isEmpty(), "animals off " + off + ", carter " + hand + ", animals " + none);
        Caravans.markReady(third.id);
        Caravans.of(server).tick(server, now());
        force(MILL, false);
        LOGGER.info("[postgate] Millbrook's chunks let go; the third caravan is {}", third.phase);
    }

    private void porch() {
        if (third == null) {
            return;
        }
        final boolean unloaded = !WorldUtil.isBlockLoaded(level, warehouse.getPosition());
        final int before = count(warehouse, Items.BREAD);
        third.arrive = now();
        third.home = now() + 200_000L;
        Caravans.of(server).tick(server, now());
        final List<ItemStack> waiting = Caravans.porch(level, millbrook.getID());
        check("9. with Millbrook not loaded the caravan's goods wait on its porch, not on the ground",
                unloaded && Caravans.BACK.equals(third.phase) && Plunder.count(waiting) == BREAD && count(waiting, Items.BREAD) == BREAD,
                "unloaded " + unloaded + " after " + (tick - stageTick) + " ticks, " + third.phase + ", porch " + Plunder.describe(waiting)
                        + ", warehouse bread before " + before);
    }

    private void porchDrained() {
        if (third == null) {
            return;
        }
        final boolean loaded = WorldUtil.isBlockLoaded(level, warehouse.getPosition());
        // the clock's own slow pass may have come round first, in the ticks the chunks took to load: the same drain
        final boolean waited = !Caravans.porch(level, millbrook.getID()).isEmpty();
        final int before = count(warehouse, Items.BREAD);
        Caravans.of(server).slowPass(server);
        final int after = count(warehouse, Items.BREAD);
        check("9. loaded again, the next slow pass empties the porch into the warehouse",
                loaded && Caravans.porch(level, millbrook.getID()).isEmpty() && breadBeforePorch >= 0 && after - breadBeforePorch == BREAD,
                "loaded " + loaded + ", bread " + breadBeforePorch + " before the caravan, " + before + " -> " + after
                        + (waited ? " (drained by this pass)" : " (drained by the clock's own pass)")
                        + ", porch " + Plunder.describe(Caravans.porch(level, millbrook.getID())));
        third.home = now();
        Caravans.of(server).tick(server, now());
    }

    // ------------------------------------------------------------------ 11: leaving with nobody near

    private void startUnloadedDeparture() {
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 16));
        CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        fourth = sent.trip();
        if (fourth == null) {
            check("11. a fourth caravan is ordered", false, Terms.text(sent.reason()).getString());
            return;
        }
        force(OAK, false);
        LOGGER.info("[postgate] Oakford's chunks let go with caravan {} {}", fourth.id, fourth.phase);
    }

    private void unloadedDeparture() {
        if (fourth == null) {
            return;
        }
        final boolean unloaded = !WorldUtil.isBlockLoaded(level, post.getPosition());
        Caravans.of(server).tick(server, now());
        final ICitizenData carter = oakford.getCitizenManager().getCivilian(fourth.carter);
        check("11. with Oakford not loaded the caravan leaves on paper, well before the timeout, and the carter travels",
                unloaded && Caravans.OUT.equals(fourth.phase) && fourth.departed - fourth.sent < Caravans.LEAVE_TIMEOUT
                        && carter != null && oakford.getTravellingManager().isTravelling(carter),
                "unloaded " + unloaded + ", " + fourth.phase + " after " + (fourth.departed - fourth.sent) + " ticks, carter travelling "
                        + (carter != null && oakford.getTravellingManager().isTravelling(carter)));
    }

    // ------------------------------------------------------------------ 12: refusals

    private void refusals() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        final int ash = ashgrove.getID();
        final String self = Caravans.cannotReach(level, oakford, oak);
        Standing.offend(oakford, ash, 100, "postgate");
        final boolean war = Standing.declare(oakford, ash, "plunder");
        final String atWar = Caravans.cannotReach(level, oakford, ash);
        final String leave = Terms.breakAlliance(level, oakford, mill);
        final String notice = Caravans.cannotReach(level, oakford, mill);
        final String stay = Terms.stay(level, oakford, mill);
        final String friendly = Caravans.cannotReach(level, oakford, mill);
        check("12. refused: to itself, to a colony at war, to an ally under notice; after stay, allowed again",
                self != null && self.startsWith("com.colonies_at_war.caravan.no.self")
                        && war && atWar != null && atWar.startsWith("com.colonies_at_war.caravan.no.war")
                        && leave == null && notice != null && notice.startsWith("com.colonies_at_war.caravan.no.notice")
                        && stay == null && friendly == null,
                self + " / " + war + " " + atWar + " / " + leave + " " + notice + " / " + stay + " " + friendly);
        final Caravans.Sent nothing = Caravans.send(level, oakford, post, mill, 0, Caravans.BY_BIRD);
        check("12. a bird asked for with nothing on the manifest is refused for that, not sent empty", nothing.trip() == null
                && nothing.reason().startsWith("com.colonies_at_war.caravan.no.manifest"), nothing.reason());

        final ServerLevel nether = server.getLevel(Level.NETHER);
        IColony farrow = null;
        try {
            if (nether != null) {
                nether.getChunk(0, 0);
                final BlockPos at = new BlockPos(8, 70, 8);
                farrow = IColonyManager.getInstance().createColony(nether, at,
                        FakePlayerFactory.get(nether, new GameProfile(UUID.nameUUIDFromBytes("farrow_owner".getBytes()), "farrow_owner")),
                        "Farrow", "Medieval Oak");
            }
        } catch (final Throwable t) {
            LOGGER.info("[postgate] no colony could be made in the Nether: {}", t.toString());
        }
        if (farrow == null) {
            LOGGER.info("[postgate] NOTE: the other-dimension refusal was not checked - no Nether colony in this rig");
        } else {
            final String across = Caravans.cannotReach(nether, farrow, mill);
            check("12. a caravan does not cross dimensions", across != null && across.startsWith("com.colonies_at_war.caravan.no.dimension"),
                    farrow.getName() + "=" + farrow.getID() + " in the Nether to " + mill + ": " + across);
        }
    }
}
