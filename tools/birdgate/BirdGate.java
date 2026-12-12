package me.lovkar.birdgate;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.BirdFlight;
import me.lovkar.war.campaign.BirdLooks;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.MantleWagon;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.AlliesModuleView;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanLookModule;
import me.lovkar.war.supporters.Supporters;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Rig gate for the loft (0.4.0, C5): pigeons and eagles.
 *
 * <p>Oakford has a Caravan Post (level 1, then raised) and a warehouse; Millbrook, 400 blocks east, has a
 * level-1 post with a carter and a warehouse; they are allies. In order: the loft's counts by post level
 * with and without Falconry; the bird models and items; a pigeon with 17 bread refused and with 16 sent
 * - its trip a third of a caravan's - its display in the air swapping its wings, climbing east and gone
 * at the end of its flight; a second refused while it is away; the bridge's rows, kinds and a robbery of
 * at most half; the landing at Millbrook and the way home; orphans swept; asks by bird and by caravan; an
 * eagle for two stacks and the refusal of three; and the save in mid-flight.</p>
 */
@Mod("birdgate")
public final class BirdGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("birdgate");
    private static final String BRIDGE = "me.lovkar.war.api.WarBridge";
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 140;
    private static final int TIMEOUT = 3600;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer oakOwner;
    private FakePlayer millOwner;
    private BuildingCaravanPost oakPost;
    private BuildingCaravanPost millPost;
    private IBuilding oakStore;
    private IBuilding millStore;
    private final List<long[]> forced = new ArrayList<>();
    private final Map<Integer, Runnable> later = new TreeMap<>();
    private int fails;
    private int checks;
    private boolean finished;

    /** The flight being watched: one sample a tick while its display is there. */
    private long watched = 0L;
    private final List<double[]> samples = new ArrayList<>();
    private final List<Boolean> poses = new ArrayList<>();
    private final List<Integer> cmds = new ArrayList<>();
    private int glowsSeen;
    private Caravans.Trip pigeon;
    private Caravans.Trip eagle;
    private int breadBefore;
    private double startX;
    private double startY;

    public BirdGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[birdgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
                if (oakPost == null || millPost == null || oakStore == null || millStore == null) {
                    check("the colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
            } else if (tick == RUN) {
                counts();
                models();
                pigeonOut();
            } else if (tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "tick " + tick);
                finish();
                return;
            }
            sample();
            lookSample();
            final Runnable step = later.remove(tick);
            if (step != null) {
                step.run();
            }
        } catch (final Throwable t) {
            LOGGER.error("[birdgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            Standing.nowForTests = -1L;
            WarConfig.allianceNeedsWarmForTests = null;
            WarConfig.helpByBirdForTests = null;
            Caravans.falconryForTests = null;
            Caravans.roadsForTests = null;
            WarConfig.supporterLooksForTests = null;
            WarConfig.caravanWagonEffectsForTests = null;
            Supporters.listingForTests = null;
            CaravanActionMessage.resetRateForTests();
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[birdgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[birdgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the two colonies

    private void setUp() {
        level = server.overworld();
        for (final int[] c : new int[][] {OAK, MILL}) {
            force(c);
        }
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        oakOwner = fake("oakford_owner", oak);
        millOwner = fake("millbrook_owner", mill);
        oakford = IColonyManager.getInstance().createColony(level, oak, oakOwner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, millOwner, "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null) {
            check("two colonies are created", false, oakford + " " + millbrook);
            return;
        }
        final Block townHall = block("blockhuttownhall");
        final Block store = block("blockhutwarehouse");
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        oakPost = post(hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1));
        millPost = post(hut(millbrook, mill.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1));
        oakStore = hut(oakford, oak.offset(-10, 0, 0), store, 1);
        millStore = hut(millbrook, mill.offset(-10, 0, 0), store, 1);

        WarConfig.allianceNeedsWarmForTests = false;
        WarConfig.helpByBirdForTests = true;
        Caravans.falconryForTests = false;
        Caravans.roadsForTests = 0.0;
        final String offered = Terms.offerAlliance(level, oakford, millbrook.getID());
        final String accepted = Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[birdgate] Oakford {} and Millbrook {} ally: {} / {} = {}", oakford.getID(), millbrook.getID(), offered, accepted,
                Standing.allied(oakford, millbrook.getID()));
    }

    private static Block block(final String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", id));
    }

    private static BuildingCaravanPost post(final IBuilding b) {
        return b instanceof BuildingCaravanPost p ? p : null;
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
            LOGGER.info("[birdgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[birdgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private void hire() {
        final WorkerBuildingModule module = millPost.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = millbrook.getCitizenManager().createAndRegisterCivilianData();
        millbrook.getCitizenManager().spawnOrCreateCitizen(data, level, millPost.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[birdgate] {} hired into Millbrook's post: {}; carters free {}", data.getName(), ok,
                Caravans.freeCarters(level, millbrook, millPost).size());
    }

    // ------------------------------------------------------------------ helpers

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

    private void put(final IBuilding b, final Item item, final int n) {
        int left = n;
        while (left > 0) {
            final int one = Math.min(left, item.getDefaultMaxStackSize());
            InventoryUtils.addItemStackToProvider(b, new ItemStack(item, one));
            left -= one;
        }
    }

    private void takeOut(final IBuilding b, final Item item) {
        for (final IItemHandler handler : InventoryUtils.getItemHandlersFromProvider(b)) {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (handler.getStackInSlot(slot).is(item)) {
                    handler.extractItem(slot, 64, false);
                }
            }
        }
    }

    private int as(final FakePlayer player, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
            LOGGER.info("[birdgate] /{} -> {}", command, result);
            return result;
        } catch (final CommandSyntaxException e) {
            LOGGER.info("[birdgate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    private boolean has(final IColony colony, final String key) {
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** The last argument of the newest letter with this key. */
    private String lastArg(final IColony colony, final String key) {
        String found = null;
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key) && !l.args().isEmpty()) {
                found = l.args().get(l.args().size() - 1);
            }
        }
        return found;
    }

    /** The first argument of the newest letter with this key. */
    private String firstArg(final IColony colony, final String key) {
        String found = null;
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key) && !l.args().isEmpty()) {
                found = l.args().get(0);
            }
        }
        return found;
    }

    private static String why(final String reason) {
        return reason == null ? "allowed" : Terms.text(reason).getString();
    }

    /** The newest letter with this key, or null. */
    private Letters.Letter newest(final IColony colony, final String key) {
        Letters.Letter found = null;
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key)) {
                found = l;
            }
        }
        return found;
    }

    /**
     * A letter as the Allies window's Letters page reads it: the client's own record, made from the key and the
     * arguments the post sends it (AlliesModule writes them as they are stored); "" for no letter.
     */
    private static String windowReads(final Letters.Letter l) {
        return l == null ? "" : new AlliesModuleView.Letter(l.t(), 0, "", l.important(), l.key(), l.args()).text().getString();
    }

    /** Whether a letter reads the same on the Letters page as in chat, with no lang key or control character left in it. */
    private static boolean readsClean(final Letters.Letter l) {
        final String window = windowReads(l);
        return l != null && window.equals(l.text().getString()) && !window.contains("com.colonies_at_war.")
                && window.indexOf('\u001f') < 0;
    }

    private static boolean starts(final String reason, final String key) {
        return reason != null && reason.startsWith(key);
    }

    private Object bridge(final String name, final Class<?>[] types, final Object... args) throws ReflectiveOperationException {
        final Method m = Class.forName(BRIDGE).getMethod(name, types);
        return m.invoke(null, args);
    }

    @SuppressWarnings("unchecked")
    private List<long[]> near(final String method) throws ReflectiveOperationException {
        return (List<long[]>) bridge(method, new Class<?>[] {ServerLevel.class, BlockPos.class, int.class}, level, oakPost.getPosition(), 2000);
    }

    private static long[] rowOf(final List<long[]> rows, final long id) {
        for (final long[] row : rows) {
            if (row[0] == id) {
                return row;
            }
        }
        return null;
    }

    private Caravans.Trip tripOf(final long id) {
        return Caravans.byId(level, id);
    }

    private CaravanBayModule oakBay() {
        return CaravanBayModule.of(oakPost);
    }

    private void bay(final IColony colony, final BuildingCaravanPost post) {
        Market.bayTick(level, colony, post, CaravanBayModule.of(post));
    }

    /** The trips that carry this dealing. */
    private List<Caravans.Trip> tripsFor(final String purpose, final long ref) {
        final List<Caravans.Trip> out = new ArrayList<>();
        for (final IColony c : new IColony[] {oakford, millbrook}) {
            for (final Caravans.Trip t : Caravans.involving(level, c.getID())) {
                if (purpose.equals(t.purpose) && t.ref == ref && !out.contains(t)) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /** A bird or a caravan lands now and its way home is held until told. */
    private void land(final Caravans.Trip t) {
        final Caravans data = Caravans.of(server);
        if (!t.isBird()) {
            Caravans.markReady(t.id);
            data.tick(server, now());
        }
        t.arrive = now();
        t.home = now() + 200_000L;
        data.tick(server, now());
    }

    /** Everything that is away is home: the clock's own way of ending a trip. */
    private void everyoneHome() {
        final Caravans data = Caravans.of(server);
        for (final IColony c : new IColony[] {oakford, millbrook}) {
            for (final Caravans.Trip t : Caravans.involving(level, c.getID())) {
                if (Caravans.LEAVING.equals(t.phase) && !t.isBird()) {
                    Caravans.markReady(t.id);
                }
            }
        }
        data.tick(server, now());
        for (final IColony c : new IColony[] {oakford, millbrook}) {
            for (final Caravans.Trip t : Caravans.involving(level, c.getID())) {
                t.arrive = Math.min(t.arrive, now());
                t.home = now();
            }
        }
        data.tick(server, now());
        data.tick(server, now());
    }

    // ------------------------------------------------------------------ 1: the loft by level

    private void counts() {
        final String kp = Caravans.KIND_PIGEON;
        final String ke = Caravans.KIND_EAGLE;
        final int[] l1 = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke), Caravans.birdsAtHome(level, oakPost, kp),
                Caravans.birdsAtHome(level, oakPost, ke)};
        oakPost.setBuildingLevel(2);
        Caravans.falconryForTests = true;
        final int[] l2 = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        Caravans.falconryForTests = false;
        final int[] l2plain = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        oakPost.setBuildingLevel(3);
        final int[] l3 = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        oakPost.setBuildingLevel(4);
        final int[] l4 = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        oakPost.setBuildingLevel(5);
        final int[] l5 = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        oakPost.setBuildingLevel(1);
        final int[] back = {Caravans.kept(oakPost, kp), Caravans.kept(oakPost, ke)};
        check("1. the loft keeps 1 pigeon and no eagle at level 1, all of them at home",
                l1[0] == 1 && l1[1] == 0 && l1[2] == 1 && l1[3] == 0, java.util.Arrays.toString(l1));
        check("1. level 2: one pigeon, and an eagle only with Falconry", l2[0] == 1 && l2[1] == 1 && l2plain[0] == 1 && l2plain[1] == 0,
                "falconry " + java.util.Arrays.toString(l2) + ", without " + java.util.Arrays.toString(l2plain));
        check("1. level 3: 2 pigeons; level 4: 2 pigeons and 1 eagle; level 5: 3 pigeons and 2 eagles",
                l3[0] == 2 && l3[1] == 0 && l4[0] == 2 && l4[1] == 1 && l5[0] == 3 && l5[1] == 2,
                java.util.Arrays.toString(l3) + " / " + java.util.Arrays.toString(l4) + " / " + java.util.Arrays.toString(l5));
        check("1. back to level 1 the count follows", back[0] == 1 && back[1] == 0, java.util.Arrays.toString(back));
    }

    // ------------------------------------------------------------------ the items and their models

    private void models() throws Exception {
        final boolean items = BuiltInRegistries.ITEM.containsKey(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "pigeon"))
                && BuiltInRegistries.ITEM.containsKey(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "eagle"));
        final StringBuilder said = new StringBuilder();
        boolean good = items;
        for (final String bird : new String[] {"pigeon", "eagle"}) {
            for (final String pose : new String[] {bird, bird + "_down"}) {
                final String path = "/assets/colonies_at_war/models/item/" + pose + ".json";
                try (java.io.InputStream in = BirdFlight.class.getResourceAsStream(path)) {
                    if (in == null) {
                        good = false;
                        said.append(pose).append(" missing; ");
                        continue;
                    }
                    final JsonObject model = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    final JsonArray elements = model.getAsJsonArray("elements");
                    final boolean flapOverride = !pose.endsWith("_down") ? model.has("overrides") : true;
                    good &= elements.size() >= 20 && flapOverride && model.has("textures");
                    // every face reads its own sprite: a UV the game works out from a cube outside the block
                    // would show another texture of the atlas on the wing; and the cubes stay where the format allows
                    int wrong = 0;
                    for (final com.google.gson.JsonElement el : elements) {
                        final JsonObject cube = el.getAsJsonObject();
                        for (final String end : new String[] {"from", "to"}) {
                            for (final com.google.gson.JsonElement v : cube.getAsJsonArray(end)) {
                                wrong += v.getAsDouble() < -16 || v.getAsDouble() > 32 ? 1 : 0;
                            }
                        }
                        if (cube.has("rotation")) {
                            final double angle = Math.abs(cube.getAsJsonObject("rotation").get("angle").getAsDouble());
                            wrong += angle == 0 || angle == 22.5 || angle == 45 ? 0 : 1;
                        }
                        for (final java.util.Map.Entry<String, com.google.gson.JsonElement> face : cube.getAsJsonObject("faces").entrySet()) {
                            final JsonArray uv = face.getValue().getAsJsonObject().getAsJsonArray("uv");
                            if (uv == null || uv.size() != 4) {
                                wrong++;
                                continue;
                            }
                            for (final com.google.gson.JsonElement v : uv) {
                                wrong += v.getAsDouble() < 0 || v.getAsDouble() > 16 ? 1 : 0;
                            }
                        }
                    }
                    good &= wrong == 0;
                    said.append(pose).append(' ').append(elements.size()).append(" cubes, ").append(wrong).append(" faults; ");
                }
            }
        }
        check("the pigeon and eagle items are registered and both poses of both have a cube model, every face on its own sprite", good, said);
        final ItemStack down = new ItemStack(Warfare.PIGEON.get());
        down.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(1));
        check("a stack with custom model data 1 is the wings-down pose, the plain one is wings up",
                BirdFlight.wingsDown(down) && !BirdFlight.wingsDown(new ItemStack(Warfare.PIGEON.get())), "");
        lookModels();
    }

    /** The numbers of every look and pose, ascending, as BirdLooks has them. */
    private static final int[] OVERRIDES = {BirdLooks.MERCHANT_DOWN, BirdLooks.COUNTRY_UP, BirdLooks.COUNTRY_DOWN, BirdLooks.PAINTED_UP,
            BirdLooks.PAINTED_DOWN, BirdLooks.MANTLE_UP, BirdLooks.MANTLE_DOWN, BirdLooks.MANTLE_GLOW, BirdLooks.MANTLE_WHOLE_UP,
            BirdLooks.MANTLE_WHOLE_DOWN};

    /** W9: each bird item's model lists every look's pose in ascending order, each a cube model of vanilla textures. */
    private void lookModels() throws Exception {
        final StringBuilder said = new StringBuilder();
        boolean good = BirdLooks.cmd(BirdLooks.MERCHANT, false, false) == 0 && BirdLooks.cmd(BirdLooks.MERCHANT, true, false) == 1
                && BirdLooks.cmd(7, true, true) == 1;
        for (final String bird : new String[] {"pigeon", "eagle"}) {
            final JsonObject item = json("/assets/colonies_at_war/models/item/" + bird + ".json");
            final JsonArray overrides = item == null ? new JsonArray() : item.getAsJsonArray("overrides");
            final String[] want = {bird + "_down", "country_" + bird, "country_" + bird + "_down", "painted_" + bird,
                    "painted_" + bird + "_down", "mantle_" + bird + "_body", "mantle_" + bird + "_body_down", "mantle_" + bird + "_glow",
                    "mantle_" + bird, "mantle_" + bird + "_down"};
            good &= overrides != null && overrides.size() == OVERRIDES.length;
            for (int i = 0; overrides != null && i < Math.min(overrides.size(), OVERRIDES.length); i++) {
                final JsonObject o = overrides.get(i).getAsJsonObject();
                final int n = o.getAsJsonObject("predicate").get("custom_model_data").getAsInt();
                final String model = o.get("model").getAsString();
                final JsonObject target = json("/assets/colonies_at_war/models/item/" + want[i] + ".json");
                final int cubes = target == null ? 0 : target.getAsJsonArray("elements").size();
                boolean vanilla = target != null;
                if (target != null) {
                    for (final Map.Entry<String, com.google.gson.JsonElement> t : target.getAsJsonObject("textures").entrySet()) {
                        vanilla &= t.getValue().getAsString().startsWith("minecraft:block/");
                    }
                }
                final boolean one = n == OVERRIDES[i] && model.equals("colonies_at_war:item/" + want[i]) && vanilla
                        && (want[i].endsWith("_glow") ? cubes == 3 : cubes >= 20);
                good &= one;
                if (!one) {
                    said.append(bird).append(" #").append(i).append(' ').append(n).append("->").append(model).append(' ').append(cubes)
                            .append(" cubes; ");
                }
            }
        }
        check("W9. each bird's model lists the looks' poses in ascending order (1, 10, 11, 20, 21, 30-34), each a cube model on vanilla"
                + " textures; Merchant keeps 0 and 1", good, said.length() == 0 ? java.util.Arrays.toString(OVERRIDES) : said);
    }

    private static JsonObject json(final String path) throws Exception {
        try (java.io.InputStream in = BirdFlight.class.getResourceAsStream(path)) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    // ------------------------------------------------------------------ 2, 3, 4: a pigeon sent

    private void pigeonOut() throws Exception {
        final int mill = millbrook.getID();
        final int caravanTicks = Caravans.tripTicks(oakPost, millbrook);
        final int expected = Math.max(600, (int) Math.round(caravanTicks * 0.35));
        check("2. a bird takes 0.35 of a caravan's time with a 0.5 minute floor, an eagle 0.25",
                Caravans.birdTicks("pigeon", caravanTicks) == expected && Caravans.birdTicks("pigeon", 600) == 600
                        && Caravans.birdTicks("eagle", 600) == 600 && Caravans.birdTicks("pigeon", 12000) == 4200
                        && Caravans.birdTicks("eagle", 12000) == 3000,
                "caravan " + caravanTicks + ", pigeon " + Caravans.birdTicks("pigeon", caravanTicks) + " (want " + expected + ")");

        // 17 bread is one over a pigeon's load
        put(oakPost, Items.BREAD, 17);
        final CaravanBayModule bay = oakBay();
        final String added = bay.add(mill, new ItemStack(Items.BREAD), 17, Caravans.SEND, 0L);
        final Caravans.Sent seventeen = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_BIRD);
        check("2. 17 bread is refused for a pigeon, with the limits in the reason, and nothing is taken from the post",
                added == null && seventeen.trip() == null && starts(seventeen.reason(), "com.colonies_at_war.bird.no.too_much")
                        && count(oakPost, Items.BREAD) == 17 && bay.linesFor(mill).size() == 1 && Caravans.birdsAtHome(level, oakPost) == 1,
                why(seventeen.reason()) + ", bread in the post " + count(oakPost, Items.BREAD));
        final Caravans.Sent noEagle = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_EAGLE);
        check("2. an eagle asked for at level 1 is refused: the loft keeps none", noEagle.trip() == null
                && starts(noEagle.reason(), "com.colonies_at_war.bird.no.eagle"), why(noEagle.reason()));
        bay.unload(mill, new ItemStack(Items.BREAD), 1);
        final CaravanActionMessage.Answer typed = CaravanActionMessage.act(oakOwner, oakPost.getPosition(), CaravanActionMessage.SEND,
                mill, "bird", 0);
        pigeon = null;
        for (final Caravans.Trip t : Caravans.involving(level, oakford.getID())) {
            if (t.isBird()) {
                pigeon = t;
            }
        }
        check("2. 16 bread goes: a pigeon, no carter, no escort, out at once, its trip a third of a caravan's and home as long again",
                typed.ok() && pigeon != null && Caravans.KIND_PIGEON.equals(pigeon.kind) && pigeon.carter == 0 && pigeon.guards.length == 0
                        && Caravans.OUT.equals(pigeon.phase) && pigeon.travel == expected && pigeon.arrive - pigeon.departed == expected
                        && pigeon.home - pigeon.arrive == expected && Plunder.count(pigeon.goods) == 16 && pigeon.id >= Caravans.FIRST_ID
                        && typed.text().getString().contains("pigeon"),
                typed.ok() + " " + (pigeon == null ? "no trip" : pigeon.kind + " " + pigeon.phase + " " + pigeon.travel + " "
                        + Plunder.describe(pigeon.goods)) + " \"" + typed.text().getString() + "\"");
        if (pigeon == null) {
            return;
        }

        // 3. away: one fewer at home, a second is refused with the time until it is back
        put(oakPost, Items.BREAD, 15);
        bay.add(mill, new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent second = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_BIRD);
        check("3. the pigeon is away: none at home, a second bird is refused and the reason says when one is back",
                Caravans.birdsAtHome(level, oakPost, "pigeon") == 0 && Caravans.birdsAway(level, oakford.getID(), "pigeon") == 1
                        && second.trip() == null && starts(second.reason(), "com.colonies_at_war.bird.no.away")
                        && Terms.text(second.reason()).getString().contains("seconds"),
                why(second.reason()));
        bay.clear(mill);
        takeOut(oakPost, Items.BREAD);

        // 4. the bridge, the way Colonist Thieves asks
        final long id = pigeon.id;
        final List<long[]> travellers = near("travellersNear");
        final List<long[]> convoys = near("convoysNear");
        final long[] row = rowOf(travellers, id);
        final String kind = (String) bridge("travellerKind", new Class<?>[] {ServerLevel.class, long.class}, level, id);
        final Object escort = bridge("convoyEscort", new Class<?>[] {ServerLevel.class, long.class}, level, id);
        check("4. convoysNear never lists a bird; travellersNear does, kind 2, no escort, one stack; travellerKind says pigeon",
                rowOf(convoys, id) == null && row != null && row.length == 9 && row[8] == 2 && row[3] == 0 && row[4] == 1
                        && row[1] == oakford.getID() && row[2] == mill && "pigeon".equals(kind) && Integer.valueOf(0).equals(escort),
                "row " + (row == null ? "none" : java.util.Arrays.toString(row)) + ", kind " + kind + ", escort " + escort);
        @SuppressWarnings("unchecked")
        final List<ItemStack> taken = (List<ItemStack>) bridge("robConvoy", new Class<?>[] {ServerLevel.class, long.class, int.class}, level, id, 5);
        @SuppressWarnings("unchecked")
        final List<ItemStack> again = (List<ItemStack>) bridge("robConvoy", new Class<?>[] {ServerLevel.class, long.class, int.class}, level, id, 5);
        check("4. robbing the pigeon takes at most half of its 16 bread, and no more the second time",
                Plunder.count(taken) == 8 && again.isEmpty() && Plunder.count(pigeon.goods) == 8 && pigeon.robbed == 8,
                "took " + Plunder.count(taken) + ", then " + Plunder.count(again) + ", left " + Plunder.count(pigeon.goods));

        // 6. the flight: watch it
        startFlight(pigeon);
    }

    /** From here every tick adds a sample of the bird's display until it is gone. */
    private void startFlight(final Caravans.Trip t) {
        watched = t.id;
        samples.clear();
        poses.clear();
        cmds.clear();
        glowsSeen = 0;
        final Display.ItemDisplay d = BirdFlight.displayFor(level, t.id);
        check("6. a pigeon's display entity is in the world at take-off, showing the pigeon token, wings down on the perch",
                d != null && d.getSlot(0).get().is(Warfare.PIGEON.get()) && BirdFlight.wingsDown(d.getSlot(0).get())
                        && d.getTags().contains(BirdFlight.TAG) && BirdFlight.flying() == 1,
                d == null ? "no display" : d.getSlot(0).get() + " at " + d.position());
        if (d != null) {
            startX = d.getX();
            startY = d.getY();
        }
        in(30, this::sweepDuringFlight);
        in(125, this::flightOver);
    }

    private void sample() {
        if (watched == 0L) {
            return;
        }
        final Display.ItemDisplay d = BirdFlight.displayFor(level, watched);
        if (d == null) {
            return;
        }
        samples.add(new double[] {samples.size(), d.getX(), d.getY(), d.getZ(), d.getYRot(), d.getXRot()});
        poses.add(BirdFlight.wingsDown(d.getSlot(0).get()));
        cmds.add(BirdFlight.cmdOf(d.getSlot(0).get()));
        glowsSeen = Math.max(glowsSeen, BirdFlight.glowing());
    }

    private void sweepDuringFlight() {
        final int swept = BirdFlight.sweep(level);
        final Display.ItemDisplay d = BirdFlight.displayFor(level, watched);
        check("6. the sweep leaves a bird that is flying alone", swept == 0 && d != null && !d.isRemoved(), "swept " + swept);
    }

    private void flightOver() {
        int swaps = 0;
        int longest = 0;
        int run = 0;
        for (int i = 1; i < poses.size(); i++) {
            run++;
            if (!poses.get(i).equals(poses.get(i - 1))) {
                swaps++;
                longest = Math.max(longest, run);
                run = 0;
            }
        }
        final double[] last = samples.isEmpty() ? new double[6] : samples.get(samples.size() - 1);
        final double[] at90 = samples.size() > 90 ? samples.get(90) : last;
        final double eastBy90 = at90[1] - startX;
        final double risenBy90 = at90[2] - startY;
        final double yaw = at90[4];
        final double side = Math.abs(at90[3] - samples.get(0)[3]);
        check("6. the pigeon beats its wings: it swaps between the two poses more than ten times, never holding one over eight ticks",
                swaps >= 10 && longest <= 8, swaps + " swaps in " + poses.size() + " ticks, longest hold " + longest);
        check("6. it climbs east towards Millbrook on a rising arc with a drift to the side, facing its bearing",
                eastBy90 > 15 && risenBy90 > 6 && side > 0.3 && Math.abs(Mathf.wrap(yaw + 90)) < 35,
                "east " + String.format("%.1f", eastBy90) + ", up " + String.format("%.1f", risenBy90) + ", drift " + String.format("%.2f", side)
                        + ", yaw " + String.format("%.0f", yaw));
        check("6. at the end of its flight the display is gone and no flight is left", BirdFlight.displayFor(level, watched) == null
                && BirdFlight.flying() == 0, samples.size() + " ticks in the air, flying " + BirdFlight.flying());
        check("W9. a Merchant pigeon (an owner who is no supporter) flies on 0.4.0's numbers only, 0 and 1, and has no glow",
                !cmds.isEmpty() && cmds.stream().allMatch(c -> c == 0 || c == 1) && cmds.contains(0) && cmds.contains(1) && glowsSeen == 0,
                new java.util.TreeSet<>(cmds) + ", glows " + glowsSeen);
        watched = 0L;
        orphans();
        arrival();
    }

    /** Never plays Math: only here to keep the yaw difference in range. */
    private static final class Mathf {
        static double wrap(final double degrees) {
            double d = degrees % 360.0;
            if (d > 180.0) {
                d -= 360.0;
            } else if (d < -180.0) {
                d += 360.0;
            }
            return d;
        }
    }

    private void orphans() {
        final BlockPos at = oakPost.getPosition().above(2);
        final Display.ItemDisplay stray = EntityType.ITEM_DISPLAY.create(level);
        stray.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final boolean joined = level.addFreshEntity(stray);
        stray.getPersistentData().putLong(BirdFlight.TAG, 424242L);          // marked after it joined, as a saved one is
        final int swept = BirdFlight.sweep(level);
        check("6. a marked display that is no flight of this run is swept away", joined && swept == 1 && stray.isRemoved(),
                "joined " + joined + ", swept " + swept + ", removed " + stray.isRemoved());
        final Display.ItemDisplay late = EntityType.ITEM_DISPLAY.create(level);
        late.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        late.getPersistentData().putLong(BirdFlight.TAG, 424243L);
        final boolean added = level.addFreshEntity(late);
        check("6. a marked display that loads with its chunk, no flight of this run, never joins", !added && level.getEntity(late.getUUID()) == null,
                "added " + added);
        final Display.ItemDisplay plain = EntityType.ITEM_DISPLAY.create(level);
        plain.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final boolean ordinary = level.addFreshEntity(plain);
        final int none = BirdFlight.sweep(level);
        check("6. an ordinary display of someone else's is left alone", ordinary && none == 0 && !plain.isRemoved(), "swept " + none);
        plain.discard();
    }

    // ------------------------------------------------------------------ 5: arrival, landing, the way home

    private void arrival() {
        final Caravans.Trip t = pigeon;
        breadBefore = count(millStore, Items.BREAD);
        land(t);
        final Display.ItemDisplay d = BirdFlight.displayFor(level, t.id);
        final double toPost = d == null ? -1 : Math.hypot(d.getX() - millPost.getPosition().getX(), d.getZ() - millPost.getPosition().getZ());
        check("5. the pigeon reaches Millbrook: what was left of the bread (8) is in its warehouse, a letter at both ends says pigeon, and"
                        + " a bird comes in to land at the post",
                count(millStore, Items.BREAD) - breadBefore == 8 && has(millbrook, "com.colonies_at_war.bird.letter.arrived.warehouse")
                        && has(oakford, "com.colonies_at_war.bird.letter.delivered") && has(oakford, "com.colonies_at_war.bird.letter.robbed_out")
                        && has(millbrook, "com.colonies_at_war.bird.letter.robbed_in") && Caravans.BACK.equals(t.phase)
                        && d != null && toPost < 70,
                "bread +" + (count(millStore, Items.BREAD) - breadBefore) + ", phase " + t.phase + ", landing "
                        + (d == null ? "none" : String.format("%.0f blocks off", toPost)));
        final String kindArg = lastArg(oakford, "com.colonies_at_war.bird.letter.delivered");
        final String leftArg = firstArg(oakford, "com.colonies_at_war.bird.letter.left");
        final String comingArg = firstArg(millbrook, "com.colonies_at_war.bird.letter.coming");
        check("5. a bird letter keeps the bird's lang key, not the English word: it reads as a translatable word, and a letter saved"
                        + " with the plain word in an earlier build still reads as that word",
                "com.colonies_at_war.bird.pigeon".equals(kindArg) && "com.colonies_at_war.bird.pigeon".equals(leftArg)
                        && "com.colonies_at_war.bird.pigeon".equals(comingArg)
                        && Letters.word(kindArg) instanceof net.minecraft.network.chat.Component c
                        && c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                        && "com.colonies_at_war.bird.pigeon".equals(tc.getKey())
                        && "pigeon".equals(Letters.word("pigeon")) && "Millbrook".equals(Letters.word("Millbrook")),
                "delivered " + kindArg + ", left " + leftArg + ", coming " + comingArg);
        final Letters.Letter delivered = newest(oakford, "com.colonies_at_war.bird.letter.delivered");
        final Letters.Letter left = newest(oakford, "com.colonies_at_war.bird.letter.left");
        final Letters.Letter coming = newest(millbrook, "com.colonies_at_war.bird.letter.coming");
        check("5. the Allies window's Letters page reads those letters as chat does: the word pigeon, not its lang key",
                readsClean(delivered) && readsClean(left) && readsClean(coming)
                        && windowReads(delivered).startsWith("Our pigeon reached ")
                        && windowReads(left).startsWith("Our pigeon took off for ")
                        && windowReads(coming).contains(" by pigeon; "),
                "\"" + windowReads(delivered) + "\" / \"" + windowReads(left) + "\" / \"" + windowReads(coming) + "\"");
        watched = t.id;
        samples.clear();
        poses.clear();
        in(94, () -> {
            final Display.ItemDisplay near = BirdFlight.displayFor(level, t.id);
            final double metres = near == null ? -1 : Math.hypot(near.getX() - millPost.getPosition().getX(), near.getZ() - millPost.getPosition().getZ());
            final boolean slowed = poses.size() > 40 && beatsIn(poses, 0, 25) > beatsIn(poses, poses.size() - 40, poses.size() - 15);
            check("6. the landing: the wings slow down as it comes in, and it settles on the post's perch",
                    slowed && metres >= 0 && metres < 3.5,
                    "beats " + beatsIn(poses, 0, 25) + " early, " + beatsIn(poses, Math.max(0, poses.size() - 40), Math.max(0, poses.size() - 15))
                            + " late, " + String.format("%.1f", metres) + " blocks from the perch");
        });
        in(170, () -> {
            check("6. the landed bird sits a moment and is gone", BirdFlight.displayFor(level, t.id) == null && BirdFlight.flying() == 0, "");
            watched = 0L;
            home();
        });
    }

    private static int beatsIn(final List<Boolean> poses, final int from, final int to) {
        int n = 0;
        for (int i = Math.max(1, from + 1); i < Math.min(poses.size(), to); i++) {
            if (!poses.get(i).equals(poses.get(i - 1))) {
                n++;
            }
        }
        return n;
    }

    private void home() {
        final Caravans.Trip t = pigeon;
        final int before = Caravans.birdsAtHome(level, oakPost, "pigeon");
        t.home = now();
        Caravans.of(server).tick(server, now());
        check("3. the pigeon is home: it is at the loft again and the trip is forgotten",
                before == 0 && Caravans.birdsAtHome(level, oakPost, "pigeon") == 1 && Caravans.involving(level, oakford.getID()).stream()
                        .noneMatch(x -> x.id == t.id) && BirdFlight.displayFor(level, t.id) != null,
                "at home " + before + " -> " + Caravans.birdsAtHome(level, oakPost, "pigeon"));
        in(170, () -> {
            check("6. the bird that came home lands on Oakford's loft and is gone", BirdFlight.flying() == 0, "flying " + BirdFlight.flying());
            asks();
        });
    }

    // ------------------------------------------------------------------ 5: asks, by bird and by caravan

    private Market.Ask newestAsk() {
        final List<Market.Ask> all = Market.asksOf(level, oakford);
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private void asks() {
        final int mill = millbrook.getID();
        final int before = count(oakStore, Items.BREAD);
        // 10 bread: small enough for a pigeon, helpByBird on
        as(oakOwner, "caravan ask " + mill + " minecraft:bread 10");
        final Market.Ask small = newestAsk();
        final int took = small == null ? 0 : as(millOwner, "caravan asks accept " + small.id);
        put(millPost, Items.BREAD, 10);
        bay(millbrook, millPost);
        List<Caravans.Trip> trips = small == null ? List.of() : tripsFor(Market.ASK, small.id);
        final boolean bird = trips.size() == 1 && trips.get(0).isBird() && Caravans.KIND_PIGEON.equals(trips.get(0).kind)
                && trips.get(0).carter == 0 && trips.get(0).guards.length == 0;
        trips.forEach(this::land);
        check("5. with helpByBird on, an ask of 10 bread is sent by Millbrook's pigeon by itself and arrives in Oakford's warehouse",
                small != null && took == 1 && bird && Market.DONE.equals(small.state) && count(oakStore, Items.BREAD) - before == 10
                        && has(oakford, "com.colonies_at_war.market.letter.ask_in.warehouse"),
                "ask " + (small == null ? "none" : small.state) + ", trips " + trips.size() + (trips.isEmpty() ? "" : " " + trips.get(0).kind)
                        + ", bread +" + (count(oakStore, Items.BREAD) - before));
        everyoneHome();

        // 32 bread is too many items for a pigeon: by caravan even with helpByBird on
        as(oakOwner, "caravan ask " + mill + " minecraft:bread 32");
        final Market.Ask big = newestAsk();
        final int took2 = big == null ? 0 : as(millOwner, "caravan asks accept " + big.id);
        put(millPost, Items.BREAD, 32);
        bay(millbrook, millPost);
        trips = big == null ? List.of() : tripsFor(Market.ASK, big.id);
        final boolean caravan = trips.size() == 1 && !trips.get(0).isBird() && Caravans.KIND_CARAVAN.equals(trips.get(0).kind);
        trips.forEach(this::land);
        check("5. an ask of 32 bread is too big for a pigeon: it goes by caravan, with a carter",
                big != null && took2 == 1 && caravan && Market.DONE.equals(big.state), "trips " + trips.size()
                        + (trips.isEmpty() ? "" : " " + trips.get(0).kind));
        everyoneHome();

        // helpByBird off: the small ask goes by caravan
        WarConfig.helpByBirdForTests = false;
        as(oakOwner, "caravan ask " + mill + " minecraft:bread 10");
        final Market.Ask off = newestAsk();
        final int took3 = off == null ? 0 : as(millOwner, "caravan asks accept " + off.id);
        put(millPost, Items.BREAD, 10);
        bay(millbrook, millPost);
        trips = off == null ? List.of() : tripsFor(Market.ASK, off.id);
        final boolean byCaravan = trips.size() == 1 && !trips.get(0).isBird();
        trips.forEach(this::land);
        check("5. with helpByBird off the same small ask goes by caravan", off != null && took3 == 1 && byCaravan,
                "trips " + trips.size() + (trips.isEmpty() ? "" : " " + trips.get(0).kind));
        everyoneHome();
        WarConfig.helpByBirdForTests = true;
        takeOut(millPost, Items.BREAD);
        in(180, this::eagleOut);                 // the birds of the asks have landed and gone by then
    }

    // ------------------------------------------------------------------ the eagle

    private void eagleOut() {
        oakPost.setBuildingLevel(4);
        final int mill = millbrook.getID();
        final CaravanBayModule bay = oakBay();
        put(oakPost, Items.IRON_INGOT, 192);
        bay.add(mill, new ItemStack(Items.IRON_INGOT), 192, Caravans.SEND, 0L);
        final Caravans.Sent three = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_BIRD);
        check("2. 3 stacks of iron are too much for any bird: refused with the limits, nothing taken",
                three.trip() == null && starts(three.reason(), "com.colonies_at_war.bird.no.too_much") && count(oakPost, Items.IRON_INGOT) == 192,
                why(three.reason()));
        bay.unload(mill, new ItemStack(Items.IRON_INGOT), 64);
        final Caravans.Sent two = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_BIRD);
        eagle = two.trip();
        final int caravanTicks = Caravans.tripTicks(oakPost, millbrook);
        check("2. 2 stacks of iron go by eagle (no pigeon takes them): a quarter of a caravan's time, no carter, no escort",
                eagle != null && Caravans.KIND_EAGLE.equals(eagle.kind) && eagle.carter == 0 && eagle.guards.length == 0
                        && eagle.travel == Caravans.birdTicks("eagle", caravanTicks) && eagle.travel < Caravans.birdTicks("pigeon", caravanTicks)
                        && Plunder.count(eagle.goods) == 128 && Caravans.birdsAtHome(level, oakPost, "eagle") == 0
                        && Caravans.birdsAtHome(level, oakPost, "pigeon") == 2,
                eagle == null ? why(two.reason()) : eagle.kind + " " + eagle.travel + " of " + caravanTicks + " " + Plunder.describe(eagle.goods));
        if (eagle == null) {
            finish();
            return;
        }
        put(oakPost, Items.IRON_INGOT, 64);
        bay.add(mill, new ItemStack(Items.IRON_INGOT), 128, Caravans.SEND, 0L);
        final Caravans.Sent another = Caravans.send(level, oakford, oakPost, mill, 0, Caravans.BY_BIRD);
        check("3. the eagle is away and the pigeons do not take two stacks: refused, the reason says when the eagle is back",
                another.trip() == null && starts(another.reason(), "com.colonies_at_war.bird.no.away"), why(another.reason()));
        bay.clear(mill);
        takeOut(oakPost, Items.IRON_INGOT);

        final List<long[]> travellers;
        try {
            travellers = near("travellersNear");
            final long[] row = rowOf(travellers, eagle.id);
            final String kind = (String) bridge("travellerKind", new Class<?>[] {ServerLevel.class, long.class}, level, eagle.id);
            check("4. the eagle's row is kind 3, no escort, two stacks; travellerKind says eagle", row != null && row[8] == 3 && row[3] == 0
                    && row[4] == 2 && "eagle".equals(kind), row == null ? "none" : java.util.Arrays.toString(row) + " " + kind);
        } catch (final ReflectiveOperationException e) {
            check("4. the bridge answers for an eagle", false, e.toString());
        }

        // 7. the save, in mid-flight
        final CompoundTag saved = Caravans.of(server).save(new CompoundTag(), server.registryAccess());
        final Caravans read = Caravans.FACTORY.deserializer().apply(saved, server.registryAccess());
        Caravans.Trip back = null;
        try {
            final java.lang.reflect.Field f = Caravans.class.getDeclaredField("trips");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            final List<Caravans.Trip> all = (List<Caravans.Trip>) f.get(read);
            for (final Caravans.Trip one : all) {
                if (one.id == eagle.id) {
                    back = one;
                }
            }
        } catch (final ReflectiveOperationException e) {
            LOGGER.info("[birdgate] could not look into the read-back data: {}", e.toString());
        }
        check("7. a save in mid-flight and a read-back keep the eagle: kind, phase, times, goods, no carter",
                back != null && Caravans.KIND_EAGLE.equals(back.kind) && Caravans.OUT.equals(back.phase) && back.arrive == eagle.arrive
                        && back.home == eagle.home && back.travel == eagle.travel && back.carter == 0 && back.guards.length == 0
                        && Plunder.count(back.goods) == 128 && back.isBird(),
                back == null ? "lost" : back.kind + " " + back.phase + " " + back.travel + " " + Plunder.describe(back.goods));

        // the eagle's flight is the pigeon's, bigger
        watched = eagle.id;
        samples.clear();
        poses.clear();
        final Display.ItemDisplay d = BirdFlight.displayFor(level, eagle.id);
        check("6. an eagle's display shows the eagle token", d != null && d.getSlot(0).get().is(Warfare.EAGLE.get()),
                d == null ? "no display" : d.getSlot(0).get() + "");
        in(140, () -> {
            check("6. and is gone when its flight is over", BirdFlight.displayFor(level, eagle.id) == null && BirdFlight.flying() == 0,
                    "flying " + BirdFlight.flying());
            watched = 0L;
            final int ironBefore = count(millStore, Items.IRON_INGOT);
            land(eagle);
            check("5. the eagle reaches Millbrook: 128 iron in its warehouse, a letter that says eagle", count(millStore, Items.IRON_INGOT) - ironBefore == 128
                            && has(millbrook, "com.colonies_at_war.bird.letter.arrived.warehouse"),
                    "iron +" + (count(millStore, Items.IRON_INGOT) - ironBefore));
            everyoneHome();
            check("3. the eagle is home again", Caravans.birdsAtHome(level, oakPost, "eagle") == 1 && Caravans.birdsAway(level, oakford.getID(), "eagle") == 0,
                    "eagles at home " + Caravans.birdsAtHome(level, oakPost, "eagle"));
            in(180, () -> looks(0));
        });
    }

    // ------------------------------------------------------------------ W9: the birds wear the post's caravan look

    private static final String SALT = "birdgate-salt";
    private static final int[] LOOKS = {BirdLooks.COUNTRY, BirdLooks.PAINTED, BirdLooks.MANTLE};
    private static final String[] LOOK_NAMES = {"merchant", "country", "painted", "mantle"};

    /** The flights of the look being watched: the cmds each bird wore, the glows' gaps, the most glows and marked displays seen. */
    private boolean lookWatch;
    private final java.util.Set<Integer> pigeonCmds = new java.util.TreeSet<>();
    private final java.util.Set<Integer> eagleCmds = new java.util.TreeSet<>();
    private double glowGap;
    private int glowRideFaults;
    private int lookGlowsMax;
    private int lookMarkedMax;

    private static Supporters.Listing listing(final UUID who, final int rank) {
        return rank <= 0 ? new Supporters.Listing(SALT, Map.of()) : new Supporters.Listing(SALT, Map.of(Supporters.hash(SALT, who), rank));
    }

    private int marked() {
        return level.getEntities(EntityType.ITEM_DISPLAY, e -> e.getPersistentData().contains(BirdFlight.TAG)).size();
    }

    /** One look: the two birds take off from Oakford, then land at Millbrook, and every pose wears the look's numbers. */
    private void looks(final int i) {
        if (i >= LOOKS.length) {
            tiers();
            return;
        }
        final int look = LOOKS[i];
        final String name = LOOK_NAMES[look];
        final boolean mantle = look == BirdLooks.MANTLE;
        WarConfig.supporterLooksForTests = true;
        WarConfig.caravanWagonEffectsForTests = "all";
        Supporters.listingForTests = listing(oakOwner.getUUID(), 2);
        final String chosen = CaravanLookModule.choose(oakPost, look);
        final int trails = BirdFlight.trailsSent();
        BirdFlight.takeOff(level, pigeon);
        BirdFlight.takeOff(level, eagle);
        final Display.ItemDisplay p = BirdFlight.displayFor(level, pigeon.id);
        final Display.ItemDisplay e = BirdFlight.displayFor(level, eagle.id);
        final int down = BirdLooks.cmd(look, true, true);
        final int up = BirdLooks.cmd(look, false, true);
        check("W9. " + name + ": a Colossus owner's post on the " + name + " look sends a pigeon and an eagle that take off in it (" + down + ")",
                chosen == null && CaravanLookModule.styleOf(oakPost) == look && BirdFlight.lookOf(level, pigeon) == look
                        && p != null && e != null && p.getSlot(0).get().is(Warfare.PIGEON.get()) && e.getSlot(0).get().is(Warfare.EAGLE.get())
                        && BirdFlight.cmdOf(p.getSlot(0).get()) == down && BirdFlight.cmdOf(e.getSlot(0).get()) == down,
                "chosen " + why(chosen) + ", pigeon " + (p == null ? "none" : BirdFlight.cmdOf(p.getSlot(0).get())) + ", eagle "
                        + (e == null ? "none" : BirdFlight.cmdOf(e.getSlot(0).get())));
        if (mantle) {
            final Display.ItemDisplay gp = BirdFlight.glowFor(level, pigeon.id);
            final Display.ItemDisplay ge = BirdFlight.glowFor(level, eagle.id);
            check("W9. mantle: each bird has one glow display riding on it, the glow model (" + BirdLooks.MANTLE_GLOW + ") at brightness 15,"
                            + " marked as a bird",
                    gp != null && ge != null && gp != ge && gp.getVehicle() == p && ge.getVehicle() == e && BirdFlight.glowing() == 2
                            && BirdFlight.cmdOf(gp.getSlot(0).get()) == BirdLooks.MANTLE_GLOW && gp.getSlot(0).get().is(Warfare.PIGEON.get())
                            && BirdFlight.cmdOf(ge.getSlot(0).get()) == BirdLooks.MANTLE_GLOW && ge.getSlot(0).get().is(Warfare.EAGLE.get())
                            && MantleWagon.brightnessOf(gp) == 15 && MantleWagon.brightnessOf(ge) == 15
                            && gp.getPersistentData().contains(BirdFlight.TAG) && marked() == 4,
                    "glows " + BirdFlight.glowing() + ", marked " + marked() + ", pigeon glow "
                            + (gp == null ? "none" : BirdFlight.cmdOf(gp.getSlot(0).get()) + " light " + MantleWagon.brightnessOf(gp)));
        }
        startLookWatch();
        in(25, () -> {
            final int sent = BirdFlight.trailsSent() - trails;
            check("W9. " + name + ": " + (mantle ? "a short trail of Mantle motes in the first second of the climb (two birds, at most 7 each)"
                    : "no trail of motes"), mantle ? sent > 0 && sent <= 14 : sent == 0, sent + " motes");
        });
        in(140, () -> {
            final int sent = BirdFlight.trailsSent() - trails;
            lookWatch = false;
            check("W9. " + name + ": in the air the pigeon and the eagle wear only the look's two poses (" + up + ", " + down + ")",
                    pigeonCmds.equals(java.util.Set.of(up, down)) && eagleCmds.equals(java.util.Set.of(up, down)),
                    "pigeon " + pigeonCmds + ", eagle " + eagleCmds);
            if (mantle) {
                check("W9. mantle: the glow keeps to its bird the whole climb (same place, yaw and pitch, riding on it), the trail only in"
                                + " the first second, and glow and bird are gone together",
                        glowGap < 1.0e-6 && glowRideFaults == 0 && lookGlowsMax == 2 && lookMarkedMax == 4 && sent <= 14
                                && BirdFlight.flying() == 0 && BirdFlight.glowing() == 0 && marked() == 0,
                        String.format(java.util.Locale.ROOT, "gap %.6f, ride faults %d, glows max %d, marked max %d, motes %d, now flying %d glows %d marked %d",
                                glowGap, glowRideFaults, lookGlowsMax, lookMarkedMax, sent, BirdFlight.flying(), BirdFlight.glowing(), marked()));
            }
            landLook(i, look, name, up, down);
        });
    }

    private void startLookWatch() {
        lookWatch = true;
        pigeonCmds.clear();
        eagleCmds.clear();
        glowGap = 0;
        glowRideFaults = 0;
        lookGlowsMax = 0;
        lookMarkedMax = 0;
    }

    /** Every tick while a look is watched: the numbers the birds wear and how close each glow keeps. */
    private void lookSample() {
        if (!lookWatch) {
            return;
        }
        for (final Caravans.Trip t : new Caravans.Trip[] {pigeon, eagle}) {
            final Display.ItemDisplay d = BirdFlight.displayFor(level, t.id);
            if (d == null) {
                continue;
            }
            (t == pigeon ? pigeonCmds : eagleCmds).add(BirdFlight.cmdOf(d.getSlot(0).get()));
            final Display.ItemDisplay g = BirdFlight.glowFor(level, t.id);
            if (g != null) {
                glowGap = Math.max(glowGap, g.position().distanceTo(d.position()));
                glowGap = Math.max(glowGap, Math.abs(g.getYRot() - d.getYRot()) + Math.abs(g.getXRot() - d.getXRot()));
                glowRideFaults += g.getVehicle() == d && !g.isRemoved() ? 0 : 1;
            }
        }
        lookGlowsMax = Math.max(lookGlowsMax, BirdFlight.glowing());
        lookMarkedMax = Math.max(lookMarkedMax, marked());
    }

    /** The same birds come in to land at Millbrook (a Merchant post): they wear Oakford's look, the sender's, on the way and the perch. */
    private void landLook(final int i, final int look, final String name, final int up, final int down) {
        final boolean mantle = look == BirdLooks.MANTLE;
        BirdFlight.land(level, pigeon, false);
        BirdFlight.land(level, eagle, false);
        startLookWatch();
        in(135, () -> {
            final Display.ItemDisplay p = BirdFlight.displayFor(level, pigeon.id);
            final Display.ItemDisplay e = BirdFlight.displayFor(level, eagle.id);
            final double off = p == null ? -1 : Math.hypot(p.getX() - millPost.getPosition().getX(), p.getZ() - millPost.getPosition().getZ());
            final Display.ItemDisplay gp = BirdFlight.glowFor(level, pigeon.id);
            check("W9. " + name + ": the birds that land at Millbrook (a Merchant post) wear Oakford's look, the sender's, on the way in and"
                            + " on the perch (" + down + ")" + (mantle ? ", the glow still on each" : ""),
                    p != null && e != null && off >= 0 && off < 3.5 && BirdFlight.cmdOf(p.getSlot(0).get()) == down
                            && BirdFlight.cmdOf(e.getSlot(0).get()) == down && pigeonCmds.equals(java.util.Set.of(up, down))
                            && eagleCmds.equals(java.util.Set.of(up, down)) && CaravanLookModule.styleOf(millPost) == BirdLooks.MERCHANT
                            && (!mantle || gp != null && gp.getVehicle() == p && gp.position().distanceTo(p.position()) < 1.0e-6
                                    && BirdFlight.glowFor(level, eagle.id) != null && glowGap < 1.0e-6 && glowRideFaults == 0),
                    "pigeon " + (p == null ? "none" : BirdFlight.cmdOf(p.getSlot(0).get()) + String.format(java.util.Locale.ROOT, " %.1f blocks from the post", off))
                            + ", eagle " + (e == null ? "none" : BirdFlight.cmdOf(e.getSlot(0).get())) + ", in the air " + pigeonCmds + " / " + eagleCmds
                            + (mantle ? String.format(java.util.Locale.ROOT, ", glow gap %.6f, faults %d", glowGap, glowRideFaults) : ""));
        });
        in(185, () -> {
            lookWatch = false;
            check("W9. " + name + ": the landed birds sit and are gone" + (mantle ? ", their glows with them" : ""),
                    BirdFlight.flying() == 0 && BirdFlight.glowing() == 0 && marked() == 0,
                    "flying " + BirdFlight.flying() + ", glows " + BirdFlight.glowing() + ", marked " + marked());
            looks(i + 1);
        });
    }

    /** An owner whose tier does not open the look, and an unreadable supporter list: Merchant birds; then the start-up sweep. */
    private void tiers() {
        // Mantle is chosen; a Waker owner does not open it
        Supporters.listingForTests = listing(oakOwner.getUUID(), 1);
        final int wakerMantle = BirdFlight.lookOf(level, pigeon);
        BirdFlight.takeOff(level, pigeon);
        final Display.ItemDisplay p = BirdFlight.displayFor(level, pigeon.id);
        // Country is open to a Waker; with the list unreadable (nobody listed) it is Merchant
        final String country = CaravanLookModule.choose(oakPost, BirdLooks.COUNTRY);
        final int wakerCountry = BirdFlight.lookOf(level, eagle);
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of());
        final int unread = BirdFlight.lookOf(level, eagle);
        BirdFlight.takeOff(level, eagle);
        final Display.ItemDisplay e = BirdFlight.displayFor(level, eagle.id);
        check("W9. Mantle chosen and the owner only a Waker: the pigeon takes off a Merchant pigeon (1), no glow",
                wakerMantle == BirdLooks.MERCHANT && p != null && BirdFlight.cmdOf(p.getSlot(0).get()) == BirdLooks.MERCHANT_DOWN
                        && BirdFlight.glowFor(level, pigeon.id) == null,
                "look " + wakerMantle + ", stack " + (p == null ? "none" : BirdFlight.cmdOf(p.getSlot(0).get())));
        check("W9. Country chosen by a Waker is Country; with the supporter list unreadable the eagle takes off a Merchant eagle (1)",
                country == null && wakerCountry == BirdLooks.COUNTRY && unread == BirdLooks.MERCHANT && e != null
                        && BirdFlight.cmdOf(e.getSlot(0).get()) == BirdLooks.MERCHANT_DOWN && BirdFlight.glowing() == 0,
                "waker " + wakerCountry + ", unreadable " + unread + ", stack " + (e == null ? "none" : BirdFlight.cmdOf(e.getSlot(0).get())));
        in(150, this::calmAndSweep);
    }

    /** caravanWagonEffects=calm: a Mantle bird keeps its glow and sends no motes. A restart forgets it: the sweep takes bird and glow. */
    private void calmAndSweep() {
        Supporters.listingForTests = listing(oakOwner.getUUID(), 3);
        CaravanLookModule.choose(oakPost, BirdLooks.MANTLE);
        WarConfig.caravanWagonEffectsForTests = "calm";
        final int trails = BirdFlight.trailsSent();
        final int before = BirdFlight.flying();
        BirdFlight.takeOff(level, eagle);
        in(12, () -> {
            final Display.ItemDisplay e = BirdFlight.displayFor(level, eagle.id);
            final Display.ItemDisplay g = BirdFlight.glowFor(level, eagle.id);
            check("W9. on calm a Mantle eagle (a Titan owner) flies with its glow and sends no motes",
                    before == 0 && e != null && g != null && BirdFlight.cmdOf(e.getSlot(0).get()) / 10 == 3 && BirdFlight.trailsSent() == trails,
                    "motes " + (BirdFlight.trailsSent() - trails) + ", glow " + (g != null));
            // as after a restart: the run knows no flight, and the start-up sweep finds the bird and its glow
            BirdFlight.forget();
            final int swept = BirdFlight.sweep(level);
            check("W9. after a restart the sweep takes the orphaned Mantle bird and its glow: two displays, none left",
                    swept == 2 && marked() == 0 && e.isRemoved() && g != null && g.isRemoved(), "swept " + swept + ", marked " + marked());
            in(20, this::finish);
        });
    }
}
