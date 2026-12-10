package me.lovkar.marketgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.api.WarBridge;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.AlliesModuleView;
import me.lovkar.war.colony.BuilderRequests;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.MarketModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rig gate for the Market (0.4.0, C4): trades held in escrow, asks, and a builder's waiting request
 * passed to the allies and answered by caravan.
 *
 * <p>Oakford has a town hall, a level-3 Caravan Post with two carters, a Builder's Hut with a builder
 * and a warehouse. Millbrook, 400 blocks east, has a town hall, a level-2 post with one carter and a
 * warehouse, and is Oakford's ally; so is Farrow, which has no post. Ashgrove is nobody's ally. Goods
 * are put straight into the posts; the bay's own colony tick is stood in for by calling
 * {@code Market.bayTick}, and a caravan is walked out and brought in by setting its clock, as the
 * post gate does. Then, in order: a whole trade, one called off, one run out, Ashgrove refused, an
 * ask, a builder's request filled by an ally, one whose request went away on the road, the limits,
 * the save, a notice and a betrayal calling everything off, and who may press what.</p>
 */
@Mod("marketgate")
public final class MarketGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("marketgate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 140;
    private static final int TIMEOUT = 2400;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};
    private static final int[] ASH = {8, 1208};
    private static final int[] FAR = {408, 1208};

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private IColony ashgrove;
    private IColony farrow;
    private FakePlayer oakOwner;
    private FakePlayer officer;
    private FakePlayer millOwner;
    private FakePlayer millFriend;
    private FakePlayer op;
    private BuildingCaravanPost oakPost;
    private BuildingCaravanPost millPost;
    private IBuilding oakStore;
    private IBuilding millStore;
    private IBuilding builderHut;
    private ICitizenData builder;
    private final List<long[]> forced = new ArrayList<>();
    private int fails;
    private int checks;
    private boolean finished;

    public MarketGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[marketgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
            if (tick == SETUP) {
                setUp();
            } else if (tick == HIRE) {
                if (oakPost == null || millPost == null || oakStore == null || millStore == null || builderHut == null) {
                    check("the colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
            } else if (tick == RUN) {
                trade();
                cancel();
                expiry();
                strangers();
                ask();
                help();
                helpGone();
                helpWaiting();
                noPost();
                limits();
                saveAndReadBack();
                rights();
                endings();
                lettersPage();
                finish();
            } else if (tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "tick " + tick);
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[marketgate] the probe broke at tick {}", tick, t);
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
            CaravanActionMessage.resetRateForTests();
            if (op != null) {
                server.getPlayerList().deop(op.getGameProfile());
            }
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[marketgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[marketgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the four colonies

    private void setUp() {
        level = server.overworld();
        for (final int[] c : new int[][] {OAK, MILL, ASH, FAR}) {
            force(c);
        }
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        final BlockPos ash = surface(ASH[0], ASH[1]);
        final BlockPos far = surface(FAR[0], FAR[1]);
        oakOwner = fake("oakford_owner", oak);
        officer = fake("oakford_officer", oak);
        millOwner = fake("millbrook_owner", mill);
        millFriend = fake("millbrook_friend", mill);
        op = fake("rig_op", mill);
        oakford = IColonyManager.getInstance().createColony(level, oak, oakOwner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, millOwner, "Millbrook", "Medieval Oak");
        ashgrove = IColonyManager.getInstance().createColony(level, ash, fake("ashgrove_owner", ash), "Ashgrove", "Medieval Oak");
        farrow = IColonyManager.getInstance().createColony(level, far, fake("farrow_owner", far), "Farrow", "Medieval Oak");
        if (oakford == null || millbrook == null || ashgrove == null || farrow == null) {
            check("four colonies are created", false, oakford + " " + millbrook + " " + ashgrove + " " + farrow);
            return;
        }
        oakford.getPermissions().addPlayer(officer.getGameProfile(), oakford.getPermissions().getRankOfficer());
        millbrook.getPermissions().addPlayer(millFriend.getGameProfile(), millbrook.getPermissions().getRankFriend());
        server.getPlayerList().op(op.getGameProfile());
        final Block townHall = block("blockhuttownhall");
        final Block store = block("blockhutwarehouse");
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        hut(ashgrove, ash, townHall, 1);
        hut(farrow, far, townHall, 1);
        oakPost = post(hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 3));
        millPost = post(hut(millbrook, mill.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 2));
        oakStore = hut(oakford, oak.offset(-10, 0, 0), store, 1);
        millStore = hut(millbrook, mill.offset(-10, 0, 0), store, 1);
        builderHut = hut(oakford, oak.offset(0, 0, 12), block("blockhutbuilder"), 1);

        WarConfig.allianceNeedsWarmForTests = false;
        WarConfig.helpByBirdForTests = false;          // these asks go by caravan; birdgate has the ones that go by bird
        ally(oakford, millbrook);
        ally(oakford, farrow);
        LOGGER.info("[marketgate] Oakford {} = {}, Millbrook {} = {}, Ashgrove {}, Farrow {} = {}", oakford.getID(),
                Standing.allied(oakford, millbrook.getID()), millbrook.getID(), Standing.allied(millbrook, oakford.getID()),
                ashgrove.getID(), farrow.getID(), Standing.allied(oakford, farrow.getID()));
    }

    private void ally(final IColony a, final IColony b) {
        final String offered = Terms.offerAlliance(level, a, b.getID());
        final String accepted = Terms.accept(level, b, a.getID());
        LOGGER.info("[marketgate] {} and {} ally: {} / {}", a.getName(), b.getName(), offered, accepted);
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
            LOGGER.info("[marketgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[marketgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private ICitizenData hireInto(final IColony colony, final IBuilding building, final BlockPos at) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCitizen(data, level, at);
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[marketgate] {} hired into {} of {}: {} -> {}", data.getName(), building.getClass().getSimpleName(),
                colony.getName(), ok, data.getJob() == null ? "no job" : data.getJob().getClass().getSimpleName());
        return data;
    }

    private void hire() {
        for (int i = 0; i < 2; i++) {
            hireInto(oakford, oakPost, oakPost.getPosition().offset(-2, 1, 2 + i));
        }
        hireInto(millbrook, millPost, millPost.getPosition().offset(-2, 1, 2));
        builder = hireInto(oakford, builderHut, builderHut.getPosition().offset(2, 1, 2));
        LOGGER.info("[marketgate] carters: Oakford {} free, Millbrook {} free", Caravans.freeCarters(level, oakford, oakPost).size(),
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

    private int run(final net.minecraft.commands.CommandSourceStack source, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, source);
            LOGGER.info("[marketgate] /{} -> {}", command, result);
            return result;
        } catch (final CommandSyntaxException e) {
            LOGGER.info("[marketgate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    private int as(final FakePlayer player, final String command) {
        return run(player.createCommandSourceStack(), command);
    }

    private Market market() {
        return Market.of(server);
    }

    private Market.Trade newestTrade() {
        final List<Market.Trade> all = Market.tradesOf(server, oakford.getID());
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private Market.Ask newestAsk() {
        final List<Market.Ask> all = Market.asksOf(level, oakford);
        return all.isEmpty() ? null : all.get(all.size() - 1);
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

    /** Walk a caravan out, put it on the road and bring it in at once, as the post gate does. */
    private void land(final Caravans.Trip t) {
        final Caravans data = Caravans.of(server);
        Caravans.markReady(t.id);
        data.tick(server, now());
        t.arrive = now();
        t.home = now() + 200_000L;
        data.tick(server, now());
    }

    /** Every carter home, the trips forgotten: the posts' carters are free again. */
    private void everyoneHome() {
        final Caravans data = Caravans.of(server);
        for (final IColony c : new IColony[] {oakford, millbrook}) {
            for (final Caravans.Trip t : Caravans.involving(level, c.getID())) {
                if (Caravans.LEAVING.equals(t.phase)) {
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

    private boolean has(final IColony colony, final String key) {
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static String why(final String reason) {
        return reason == null ? "allowed" : Terms.text(reason).getString();
    }

    /**
     * A letter as the Allies window's Letters page reads it: the client's own record, made from the key and the
     * arguments the post sends it (AlliesModule writes them as they are stored).
     */
    private static String windowReads(final Letters.Letter l) {
        return new AlliesModuleView.Letter(l.t(), 0, "", l.important(), l.key(), l.args()).text().getString();
    }

    /** Whether a letter reads the same on the Letters page as in chat, with no lang key or control character left in it. */
    private static boolean readsClean(final Letters.Letter l) {
        final String window = windowReads(l);
        return window.equals(l.text().getString()) && !window.contains("com.colonies_at_war.") && window.indexOf('\u001f') < 0;
    }

    private static String printable(final String text) {
        return text.replace('\u001f', '|');
    }

    // ------------------------------------------------------------------ 1: a whole trade

    private void trade() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        final int offered = as(oakOwner, "caravan trade offer " + mill + " minecraft:iron_ingot 32 minecraft:bread 32");
        final Market.Trade t = newestTrade();
        check("1. Oakford offers Millbrook 32 iron for 32 bread with /caravan trade offer",
                offered == 1 && t != null && Market.OFFERED.equals(t.state) && t.a == oak && t.b == mill && t.give == 32
                        && t.giveKind.is(Items.IRON_INGOT) && t.want == 32 && t.wantKind.is(Items.BREAD)
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_offered"),
                offered + ", " + (t == null ? "no trade" : "#" + t.id + " " + t.state));
        if (t == null) {
            return;
        }
        final int accepted = as(millOwner, "caravan trade accept " + t.id);
        final CaravanBayModule oakBay = CaravanBayModule.of(oakPost);
        final CaravanBayModule millBay = CaravanBayModule.of(millPost);
        check("1. Millbrook accepts with /caravan trade accept: a trade line in both bays, each for its own half",
                accepted == 1 && Market.ACCEPTED.equals(t.state) && oakBay.lineFor(Market.TRADE, t.id) != null
                        && oakBay.lineFor(Market.TRADE, t.id).kind.is(Items.IRON_INGOT) && millBay.lineFor(Market.TRADE, t.id) != null
                        && millBay.lineFor(Market.TRADE, t.id).kind.is(Items.BREAD) && oakBay.wantedStacks(mill) == 0,
                accepted + ", " + t.state + ", Oakford line " + oakBay.lineFor(Market.TRADE, t.id) + ", Millbrook line "
                        + millBay.lineFor(Market.TRADE, t.id) + ", gift stacks " + oakBay.wantedStacks(mill));

        put(oakPost, Items.IRON_INGOT, 32);
        bay(oakford, oakPost);
        check("1. Oakford's half is complete: packed - the iron is gone from the post and held by the trade, no caravan yet",
                t.packedA && !t.packedB && count(oakPost, Items.IRON_INGOT) == 0 && count(t.stagedA, Items.IRON_INGOT) == 32
                        && tripsFor(Market.TRADE, t.id).isEmpty() && oakBay.lineFor(Market.TRADE, t.id) == null
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_packed"),
                "packed " + t.packedA + "/" + t.packedB + ", post iron " + count(oakPost, Items.IRON_INGOT) + ", held "
                        + Plunder.describe(t.stagedA) + ", trips " + tripsFor(Market.TRADE, t.id).size());
        put(millPost, Items.BREAD, 32);
        bay(millbrook, millPost);
        final boolean both = t.bothPacked();
        market().tick(server);
        final List<Caravans.Trip> trips = tripsFor(Market.TRADE, t.id);
        check("1. Millbrook's half packed too: both halves set out at once, two caravans, the trade holds nothing",
                both && trips.size() == 2 && t.stagedA.isEmpty() && t.stagedB.isEmpty() && count(millPost, Items.BREAD) == 0
                        && trips.stream().allMatch(x -> x.guards.length == 0),
                "both " + both + ", trips " + trips.size() + ", held " + Plunder.describe(t.stagedA) + " / " + Plunder.describe(t.stagedB));
        final String late = Market.cancelTrade(level, oakford, t.id).reason();
        check("1. once both are packed nobody can call it off", late != null && late.startsWith("com.colonies_at_war.market.no."),
                why(late));
        final int ironBefore = count(millStore, Items.IRON_INGOT);
        final int breadBefore = count(oakStore, Items.BREAD);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        check("1. both arrive: 32 iron in Millbrook's warehouse, 32 bread in Oakford's, the trade is done",
                count(millStore, Items.IRON_INGOT) - ironBefore == 32 && count(oakStore, Items.BREAD) - breadBefore == 32
                        && Market.DONE.equals(t.state) && t.landed == 3 && has(oakford, "com.colonies_at_war.market.letter.trade_done")
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_in.warehouse"),
                "iron " + ironBefore + " -> " + count(millStore, Items.IRON_INGOT) + ", bread " + breadBefore + " -> "
                        + count(oakStore, Items.BREAD) + ", " + t.state + ", landed " + t.landed);
        everyoneHome();
    }

    // ------------------------------------------------------------------ 2: called off before both are packed

    private void cancel() {
        final int mill = millbrook.getID();
        final Market.Done made = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 32, new ItemStack(Items.BREAD), 32);
        final Market.Done took = Market.acceptTrade(level, millbrook, made.id());
        final Market.Trade t = market().trade(made.id());
        put(oakPost, Items.IRON_INGOT, 32);
        bay(oakford, oakPost);
        final boolean packed = t != null && t.packedA && count(oakPost, Items.IRON_INGOT) == 0;
        final int cancelled = as(oakOwner, "caravan trade cancel " + made.id());
        check("2. a trade called off before both halves are packed: the packed iron is back in Oakford's post, both lines torn up,"
                        + " both told",
                made.reason() == null && took.reason() == null && packed && cancelled == 1 && t != null && Market.CANCELLED.equals(t.state)
                        && t.stagedA.isEmpty() && count(oakPost, Items.IRON_INGOT) == 32
                        && CaravanBayModule.of(oakPost).lineFor(Market.TRADE, t.id) == null
                        && CaravanBayModule.of(millPost).lineFor(Market.TRADE, t.id) == null
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_cancelled")
                        && has(oakford, "com.colonies_at_war.market.letter.returned"),
                why(made.reason()) + " / " + why(took.reason()) + ", packed " + packed + ", cancel " + cancelled + ", "
                        + (t == null ? "none" : t.state) + ", post iron " + count(oakPost, Items.IRON_INGOT));
        takeOut(oakPost, Items.IRON_INGOT);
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

    // ------------------------------------------------------------------ 3: run out

    private void expiry() {
        final int mill = millbrook.getID();
        final Market.Done made = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 32, new ItemStack(Items.BREAD), 32);
        Market.acceptTrade(level, millbrook, made.id());
        final Market.Trade t = market().trade(made.id());
        put(oakPost, Items.IRON_INGOT, 32);
        bay(oakford, oakPost);
        final boolean packed = t != null && t.packedA;
        market().slowPass(server);
        final boolean stillOpen = t != null && Market.ACCEPTED.equals(t.state);
        Standing.nowForTests = Standing.now(level) + WarConfig.tradeHours() * WarConfig.HOUR + 20;
        try {
            market().slowPass(server);
        } finally {
            Standing.nowForTests = -1L;
        }
        check("3. a trade not packed in tradeHours runs out on the slow pass: the same returns and letters",
                packed && stillOpen && t != null && Market.CANCELLED.equals(t.state) && count(oakPost, Items.IRON_INGOT) == 32
                        && has(oakford, "com.colonies_at_war.market.letter.trade_expired")
                        && CaravanBayModule.of(millPost).lineFor(Market.TRADE, t.id) == null,
                "packed " + packed + ", open before the hours " + stillOpen + ", " + (t == null ? "none" : t.state) + ", post iron "
                        + count(oakPost, Items.IRON_INGOT));
        takeOut(oakPost, Items.IRON_INGOT);
        final Market.Done offer = Market.offerTrade(level, oakford, mill, new ItemStack(Items.APPLE), 1, new ItemStack(Items.BREAD), 1);
        Standing.nowForTests = Standing.now(level) + WarConfig.tradeHours() * WarConfig.HOUR + 20;
        try {
            market().slowPass(server);
        } finally {
            Standing.nowForTests = -1L;
        }
        final Market.Trade o = market().trade(offer.id());
        check("3. an offer nobody accepts runs out too", o != null && Market.CANCELLED.equals(o.state)
                && has(millbrook, "com.colonies_at_war.market.letter.trade_offer_expired"), o == null ? "none" : o.state);
    }

    // ------------------------------------------------------------------ 4: not allies

    private void strangers() {
        final int oak = oakford.getID();
        final int ash = ashgrove.getID();
        final String trade = Market.offerTrade(level, ashgrove, oak, new ItemStack(Items.IRON_INGOT), 8, new ItemStack(Items.BREAD), 8).reason();
        final String ask = Market.ask(level, ashgrove, oak, new ItemStack(Items.BREAD), 8).reason();
        final String back = Market.offerTrade(level, oakford, ash, new ItemStack(Items.IRON_INGOT), 8, new ItemStack(Items.BREAD), 8).reason();
        final String self = Market.ask(level, oakford, oak, new ItemStack(Items.BREAD), 8).reason();
        check("4. Ashgrove, nobody's ally, is refused a trade and an ask, and so is Oakford toward it - with the reason",
                trade != null && trade.startsWith("com.colonies_at_war.market.no.not_ally") && ask != null
                        && ask.startsWith("com.colonies_at_war.market.no.not_ally") && back != null
                        && back.startsWith("com.colonies_at_war.market.no.not_ally") && self != null
                        && self.startsWith("com.colonies_at_war.market.no.self"),
                why(trade) + " / " + why(ask) + " / " + why(back) + " / " + why(self));
    }

    // ------------------------------------------------------------------ 5: an ask

    private void ask() {
        final int mill = millbrook.getID();
        final int asked = as(oakOwner, "caravan ask " + mill + " minecraft:bread 32");
        final Market.Ask a = newestAsk();
        final int list = as(millOwner, "caravan asks");
        final int took = a == null ? 0 : as(millOwner, "caravan asks accept " + a.id);
        put(millPost, Items.BREAD, 32);
        bay(millbrook, millPost);
        final List<Caravans.Trip> trips = a == null ? List.of() : tripsFor(Market.ASK, a.id);
        final boolean sent = a != null && Market.SENT.equals(a.state);
        final int before = count(oakStore, Items.BREAD);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        check("5. Oakford asks Millbrook for 32 bread, Millbrook takes it on, it sends itself and arrives in Oakford's warehouse",
                asked == 1 && a != null && list >= 1 && took == 1 && sent && trips.size() == 1 && Market.DONE.equals(a.state)
                        && count(oakStore, Items.BREAD) - before == 32
                        && has(oakford, "com.colonies_at_war.market.letter.ask_in.warehouse"),
                "ask " + asked + ", list " + list + ", accept " + took + ", sent " + sent + ", trips " + trips.size() + ", "
                        + (a == null ? "none" : a.state) + ", bread " + before + " -> " + count(oakStore, Items.BREAD));
        everyoneHome();
    }

    // ------------------------------------------------------------------ 6 and 7: a builder's request

    private BuilderRequests.Open openFor(final IToken<?> token) {
        final String id = token.getIdentifier().toString();
        for (final BuilderRequests.Open one : BuilderRequests.open(oakford)) {
            if (one.token().equals(id)) {
                return one;
            }
        }
        return null;
    }

    private int index(final IToken<?> token) {
        final List<BuilderRequests.Open> all = BuilderRequests.open(oakford);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).token().equals(token.getIdentifier().toString())) {
                return i + 1;
            }
        }
        return 0;
    }

    private void help() {
        final IToken<?> token = builderHut.createRequest(builder, new Stack(new ItemStack(Items.OAK_PLANKS), 20, 20), false);
        final BuilderRequests.Open listed = token == null ? null : openFor(token);
        check("6. the builder's request for 20 oak planks is listed as a waiting stack request, with the builder's name",
                listed != null && listed.count() == 20 && listed.item().is(Items.OAK_PLANKS) && listed.who().equals(builder.getName())
                        && listed.builder().equals(builderHut.getPosition()),
                listed == null ? "not listed: " + BuilderRequests.open(oakford) : listed.toString());
        if (listed == null) {
            return;
        }
        final int n = index(token);
        final int shown = as(oakOwner, "caravan help list");
        final int posted = as(officer, "caravan help post " + n);
        Market.Ask a = null;
        for (final Market.Ask one : Market.asksOf(level, oakford)) {
            if (one.help() && one.token.equals(listed.token())) {
                a = one;
            }
        }
        final String reads = a == null ? "" : MarketModule.askState(a, oakford.getID(), 48).getString();
        check("6. Oakford's officer passes it to the allies with /caravan help post: an open call, a letter to Millbrook and Farrow,"
                        + " and Oakford's row names them",
                shown >= 1 && posted == 1 && a != null && Market.OPEN.equals(a.state) && a.to == 0
                        && has(millbrook, "com.colonies_at_war.market.letter.help_posted")
                        && has(farrow, "com.colonies_at_war.market.letter.help_posted")
                        && !has(ashgrove, "com.colonies_at_war.market.letter.help_posted")
                        && reads.equals("asked Millbrook and Farrow - 48 h left"),
                "list " + shown + ", post " + posted + ", " + (a == null ? "no call" : "#" + a.id + " " + a.state) + ", \"" + reads + "\"");
        String sentArg = null;
        String sentText = "";
        String sentWindow = "";
        boolean sentClean = false;
        for (final Letters.Letter l : Letters.all(server, oakford.getID())) {
            if (l.key().equals("com.colonies_at_war.market.letter.help_sent") && l.args().size() == 3) {
                sentArg = l.args().get(2);
                sentText = l.text().getString();
                sentWindow = windowReads(l);
                sentClean = readsClean(l);
            }
        }
        check("6. Oakford's letter keeps the list of allies as the lang key market.and with the two names, not an English \"and\","
                        + " and reads \"Millbrook and Farrow\"",
                sentArg != null && sentArg.startsWith("com.colonies_at_war.market.and") && !sentArg.contains(" and ")
                        && sentText.contains("Millbrook and Farrow may take it on"),
                "arg " + (sentArg == null ? "none" : sentArg.replace('\u001f', '|')) + ", reads \"" + sentText + "\"");
        check("6. the Allies window's Letters page reads that letter as chat does: \"Millbrook and Farrow\", no lang key",
                sentClean && sentWindow.contains("Millbrook and Farrow may take it on"), "window \"" + printable(sentWindow) + "\"");
        if (a == null) {
            return;
        }
        final String twice = Market.postHelp(level, oakford, listed).reason();
        check("6. the same request cannot be passed on twice", twice != null && twice.startsWith("com.colonies_at_war.market.no.asked"),
                why(twice));
        final int took = as(millOwner, "caravan help accept " + a.id);
        final String second = Market.acceptAsk(level, farrow, a.id, true).reason();
        final Market.Ask seen = a;
        final boolean farrowSees = Market.asksOf(level, farrow).stream().anyMatch(x -> x.id == seen.id);
        final String farrowReads = MarketModule.askState(a, farrow.getID(), 0).getString();
        check("8. a second ally to accept the same call is refused: taken by Millbrook, and Farrow's Deals page says so",
                took == 1 && Market.ACCEPTED.equals(a.state) && a.by == millbrook.getID() && second != null
                        && second.equals(Terms.reason("com.colonies_at_war.market.no.taken", millbrook.getName())) && farrowSees
                        && farrowReads.equals("taken by Millbrook"),
                "accept " + took + ", " + a.state + ", Farrow: " + why(second) + ", Farrow's page: " + farrowSees + " \"" + farrowReads + "\"");
        put(millPost, Items.OAK_PLANKS, 20);
        bay(millbrook, millPost);
        final List<Caravans.Trip> trips = tripsFor(Market.HELP, a.id);
        final int hutBefore = count(builderHut, Items.OAK_PLANKS);
        final int storeBefore = count(oakStore, Items.OAK_PLANKS);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        final int toHut = count(builderHut, Items.OAK_PLANKS) - hutBefore;
        final int toStore = count(oakStore, Items.OAK_PLANKS) - storeBefore;
        final boolean stillOpen = BuilderRequests.find(oakford, builderHut.getPosition(), listed.token()) != null;
        final String path = toHut == 20 ? "builder" : toStore == 20 ? "warehouse" : "neither";
        LOGGER.info("[marketgate] help path taken: {} (hut +{}, warehouse +{}), request still open {}, state {}", path, toHut, toStore,
                stillOpen, oakford.getRequestManager().getRequestForToken(token) == null ? "gone"
                        : oakford.getRequestManager().getRequestForToken(token).getState());
        check("6. Millbrook's caravan brings the planks: the request is no longer open and the builder's hut holds the 20 planks"
                        + " (path: builder)",
                trips.size() == 1 && Market.DONE.equals(a.state) && !stillOpen && toHut == 20
                        && has(oakford, "com.colonies_at_war.market.letter.help_in")
                        && has(millbrook, "com.colonies_at_war.market.letter.help_out"),
                "trips " + trips.size() + ", " + a.state + ", path " + path + ", still open " + stillOpen);
        everyoneHome();
    }

    private void helpGone() {
        final IToken<?> token = builderHut.createRequest(builder, new Stack(new ItemStack(Items.COBBLESTONE), 10, 10), false);
        final BuilderRequests.Open listed = token == null ? null : openFor(token);
        if (listed == null) {
            check("7. a second request to pass on", false, BuilderRequests.open(oakford));
            return;
        }
        final Market.Done posted = Market.postHelp(level, oakford, listed);
        final Market.Done took = Market.acceptAsk(level, millbrook, posted.id(), true);
        final Market.Ask a = market().ask(posted.id());
        put(millPost, Items.COBBLESTONE, 10);
        bay(millbrook, millPost);
        final List<Caravans.Trip> trips = tripsFor(Market.HELP, posted.id());
        oakford.getRequestManager().updateRequestState(token, RequestState.CANCELLED);
        final boolean gone = BuilderRequests.find(oakford, builderHut.getPosition(), listed.token()) == null;
        final int storeBefore = count(oakStore, Items.COBBLESTONE);
        final int hutBefore = count(builderHut, Items.COBBLESTONE);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        check("7. a call whose request was cancelled on the road: the cobblestone goes to Oakford's warehouse and the letter says so",
                posted.reason() == null && took.reason() == null && a != null && trips.size() == 1 && gone
                        && count(oakStore, Items.COBBLESTONE) - storeBefore == 10 && count(builderHut, Items.COBBLESTONE) == hutBefore
                        && has(oakford, "com.colonies_at_war.market.letter.help_gone.warehouse")
                        && has(millbrook, "com.colonies_at_war.market.letter.help_out_late"),
                why(posted.reason()) + " / " + why(took.reason()) + ", trips " + trips.size() + ", gone " + gone + ", warehouse "
                        + storeBefore + " -> " + count(oakStore, Items.COBBLESTONE));
        everyoneHome();
    }

    /** 7. The request still waits, but the builder's hut is full: the goods go to the stores, the letter says the courier carries them on. */
    private void helpWaiting() {
        final IToken<?> token = builderHut.createRequest(builder, new Stack(new ItemStack(Items.GLASS), 12, 12), false);
        final BuilderRequests.Open listed = token == null ? null : openFor(token);
        if (listed == null) {
            check("7. a third request to pass on", false, BuilderRequests.open(oakford));
            return;
        }
        final Market.Done posted = Market.postHelp(level, oakford, listed);
        final Market.Done took = Market.acceptAsk(level, millbrook, posted.id(), true);
        put(millPost, Items.GLASS, 12);
        bay(millbrook, millPost);
        final List<Caravans.Trip> trips = tripsFor(Market.HELP, posted.id());
        int stuffed = 0;
        while (stuffed < 400 && InventoryUtils.addItemStackToProviderWithResult(builderHut, new ItemStack(Items.DIRT, 64)).isEmpty()) {
            stuffed++;
        }
        final int storeBefore = count(oakStore, Items.GLASS);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        final Market.Ask a = market().ask(posted.id());
        final boolean waits = BuilderRequests.find(oakford, builderHut.getPosition(), listed.token()) != null;
        check("7. help for a builder whose hut cannot take it (full): the glass goes to Oakford's warehouse, the request still waits,"
                        + " and the letters say a courier carries it on",
                posted.reason() == null && took.reason() == null && trips.size() == 1 && a != null && Market.DONE.equals(a.state)
                        && waits && count(oakStore, Items.GLASS) - storeBefore == 12 && count(builderHut, Items.GLASS) == 0
                        && has(oakford, "com.colonies_at_war.market.letter.help_wait.warehouse")
                        && has(millbrook, "com.colonies_at_war.market.letter.help_out_stores"),
                why(posted.reason()) + " / " + why(took.reason()) + ", trips " + trips.size() + ", hut stuffed with " + stuffed
                        + " stacks, still waits " + waits + ", warehouse " + storeBefore + " -> " + count(oakStore, Items.GLASS));
        takeOut(builderHut, Items.DIRT);
        oakford.getRequestManager().updateRequestState(token, RequestState.CANCELLED);
        everyoneHome();
    }

    /** 2. Both halves packed and neither gone, then a post is torn down: the trade can never go, so both halves go home. */
    private void noPost() {
        final int mill = millbrook.getID();
        final Market.Done made = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 8, new ItemStack(Items.BREAD), 8);
        Market.acceptTrade(level, millbrook, made.id());
        final Market.Trade t = market().trade(made.id());
        put(oakPost, Items.IRON_INGOT, 8);
        put(millPost, Items.BREAD, 8);
        bay(oakford, oakPost);
        bay(millbrook, millPost);
        final boolean both = t != null && t.bothPacked();
        final int porchBefore = count(Caravans.porch(level, mill), Items.BREAD);
        final int breadBefore = count(millStore, Items.BREAD);
        millPost.setBuildingLevel(0);
        try {
            market().slowPass(server);
        } finally {
            millPost.setBuildingLevel(2);
        }
        final int breadHome = count(millStore, Items.BREAD) - breadBefore;
        final int breadPorch = count(Caravans.porch(level, mill), Items.BREAD) - porchBefore;
        check("2. both halves packed, then Millbrook's post is gone before either left: the trade is off, the iron back in Oakford's"
                        + " post, the bread in Millbrook's warehouse (its post is gone), both told",
                made.reason() == null && both && Market.CANCELLED.equals(t.state) && t.stagedA.isEmpty() && t.stagedB.isEmpty()
                        && count(oakPost, Items.IRON_INGOT) == 8 && breadHome == 8 && breadPorch == 0
                        && has(oakford, "com.colonies_at_war.market.letter.returned")
                        && has(millbrook, "com.colonies_at_war.market.letter.returned_warehouse")
                        && has(oakford, "com.colonies_at_war.market.letter.trade_no_post")
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_no_post"),
                why(made.reason()) + ", both packed " + both + ", " + (t == null ? "none" : t.state) + ", post iron "
                        + count(oakPost, Items.IRON_INGOT) + ", Millbrook's bread: warehouse +" + breadHome + ", porch +" + breadPorch);
        takeOut(oakPost, Items.IRON_INGOT);
        takeOut(millStore, Items.BREAD);
        halfOnTheRoad();
    }

    /**
     * 2. Both halves packed, Oakford's has set out, then Millbrook's post is torn down before its half left: the
     * trade is off and the half still here goes home, while the half on the road is not touched and arrives.
     */
    private void halfOnTheRoad() {
        final int mill = millbrook.getID();
        final Market.Done made = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 8, new ItemStack(Items.BREAD), 8);
        Market.acceptTrade(level, millbrook, made.id());
        final Market.Trade t = market().trade(made.id());
        put(oakPost, Items.IRON_INGOT, 8);
        put(millPost, Items.BREAD, 8);
        bay(oakford, oakPost);
        bay(millbrook, millPost);
        final boolean both = t != null && t.bothPacked();
        final int porchBefore = count(Caravans.porch(level, mill), Items.BREAD);
        final int breadBefore = count(millStore, Items.BREAD);
        final int ironBefore = count(millStore, Items.IRON_INGOT);
        long lastLetter = Long.MIN_VALUE;
        for (final Letters.Letter l : Letters.all(server, oakford.getID())) {
            lastLetter = Math.max(lastLetter, l.t());
        }
        millPost.setBuildingLevel(0);
        final List<Caravans.Trip> trips;
        final boolean onlyOakfordWent;
        final boolean stuck;
        try {
            market().tick(server);
            trips = tripsFor(Market.TRADE, made.id());
            onlyOakfordWent = t != null && t.stagedA.isEmpty() && !t.stagedB.isEmpty() && trips.size() == 1;
            market().slowPass(server);
            stuck = t != null && Market.ACCEPTED.equals(t.state);
        } finally {
            millPost.setBuildingLevel(2);
        }
        final boolean off = t != null && Market.CANCELLED.equals(t.state) && t.stagedA.isEmpty() && t.stagedB.isEmpty();
        final boolean stillGoing = trips.size() == 1 && Caravans.involving(level, oakford.getID()).contains(trips.get(0));
        String dealArg = "";
        String dealText = "";
        String dealWindow = "";
        boolean dealClean = false;
        // only the letters this test wrote (a box's letters are a tick apart at least): the trade before it ended the
        // same way, with the same goods
        for (final Letters.Letter l : Letters.all(server, oakford.getID())) {
            if (l.t() > lastLetter && l.key().equals("com.colonies_at_war.market.letter.trade_no_post") && l.args().size() >= 2) {
                dealArg = l.args().get(1);
                dealText = l.text().getString();
                dealWindow = windowReads(l);
                dealClean = readsClean(l);
            }
        }
        final boolean dealKeyed = dealArg.startsWith("com.colonies_at_war.market.deal") && !dealArg.contains(" for ")
                && dealText.contains("your 8 Iron Ingot for 8 Bread");
        final int breadHome = count(millStore, Items.BREAD) - breadBefore;
        final int breadPorch = count(Caravans.porch(level, mill), Items.BREAD) - porchBefore;
        check("2. one half on the road, then the other post is torn down before its half left: the trade is off, the bread back"
                        + " in Millbrook's warehouse exactly once (not on the porch), the half on the road untouched, both told",
                made.reason() == null && both && onlyOakfordWent && !stuck && off && stillGoing
                        && breadHome == 8 && breadPorch == 0 && dealKeyed
                        && has(millbrook, "com.colonies_at_war.market.letter.trade_no_post"),
                why(made.reason()) + ", both packed " + both + ", only Oakford's half went " + onlyOakfordWent + ", still held "
                        + stuck + ", " + (t == null ? "none" : t.state) + ", Millbrook's bread: warehouse +" + breadHome
                        + ", porch +" + breadPorch + ", letter \"" + dealText + "\"");
        check("2. the Allies window's Letters page reads the trade-end letter as chat does: \"your 8 Iron Ingot for 8 Bread\","
                        + " no lang key", dealClean && dealWindow.contains("your 8 Iron Ingot for 8 Bread"),
                "window \"" + printable(dealWindow) + "\"");
        takeOut(millStore, Items.BREAD);
        for (final Caravans.Trip one : trips) {
            land(one);
        }
        check("2. the half that was on the road still arrives: 8 iron in Millbrook's warehouse, and the trade stays off, not done",
                count(millStore, Items.IRON_INGOT) - ironBefore == 8 && t != null && Market.CANCELLED.equals(t.state),
                "iron " + ironBefore + " -> " + count(millStore, Items.IRON_INGOT) + ", " + (t == null ? "none" : t.state));
        everyoneHome();
    }

    // ------------------------------------------------------------------ 8: limits

    private void limits() {
        final int mill = millbrook.getID();
        final List<Long> made = new ArrayList<>();
        for (int i = 0; i < WarConfig.tradesPerPair(); i++) {
            final Market.Done d = Market.offerTrade(level, oakford, mill, new ItemStack(Items.APPLE), 1 + i, new ItemStack(Items.BREAD), 1);
            if (d.reason() == null) {
                made.add(d.id());
            }
        }
        final String fourth = Market.offerTrade(level, millbrook, oakford.getID(), new ItemStack(Items.APPLE), 9, new ItemStack(Items.BREAD), 1).reason();
        check("8. three open trades between the pair, and the fourth - from either side - is refused",
                made.size() == 3 && WarConfig.tradesPerPair() == 3 && fourth != null
                        && fourth.startsWith("com.colonies_at_war.market.no.trades"),
                made.size() + " made, the fourth: " + why(fourth));
        for (final long id : made) {
            Market.cancelTrade(level, oakford, id);
        }
        final List<Long> asks = new ArrayList<>();
        for (int i = 0; i < WarConfig.asksOpen(); i++) {
            final Market.Done d = Market.ask(level, oakford, mill, new ItemStack(Items.BREAD), 1 + i);
            if (d.reason() == null) {
                asks.add(d.id());
            }
        }
        final String sixth = Market.ask(level, oakford, mill, new ItemStack(Items.BREAD), 9).reason();
        check("8. five open asks, and the sixth is refused", asks.size() == 5 && sixth != null
                && sixth.startsWith("com.colonies_at_war.market.no.asks"), asks.size() + " made, the sixth: " + why(sixth));
        final String tooMany = Market.ask(level, millbrook, oakford.getID(), new ItemStack(Items.BREAD), Market.MOST_ITEMS + 1).reason();
        final String tooBig = Market.offerTrade(level, millbrook, oakford.getID(), new ItemStack(Items.COBBLESTONE), 64 * 64,
                new ItemStack(Items.BREAD), 1).reason();
        check("8. more than 4096 items, or more than one caravan holds, is refused",
                tooMany != null && tooMany.startsWith("com.colonies_at_war.market.no.count") && tooBig != null
                        && tooBig.startsWith("com.colonies_at_war.market.no.too_big"),
                why(tooMany) + " / " + why(tooBig));
        for (final long id : asks) {
            Market.cancelAsk(level, oakford, id, false);
        }
    }

    // ------------------------------------------------------------------ 10: the save

    private void saveAndReadBack() {
        final int mill = millbrook.getID();
        final Market.Done made = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 70, new ItemStack(Items.BREAD), 16);
        Market.acceptTrade(level, millbrook, made.id());
        put(oakPost, Items.IRON_INGOT, 70);
        bay(oakford, oakPost);
        final Market.Done asked = Market.ask(level, oakford, mill, new ItemStack(Items.BREAD), 12);
        Market.acceptAsk(level, millbrook, asked.id(), false);
        final Market data = market();
        final CompoundTag saved = data.save(new CompoundTag(), server.registryAccess());
        final Market back = Market.readForTests(saved, server.registryAccess());
        final List<String> diff = new ArrayList<>();
        for (final Market.Trade x : data.tradesForTests()) {
            final Market.Trade y = back.trade(x.id);
            if (y == null || x.a != y.a || x.b != y.b || x.give != y.give || x.want != y.want || !x.state.equals(y.state)
                    || x.until != y.until || x.packedA != y.packedA || x.packedB != y.packedB || x.landed != y.landed
                    || Plunder.count(x.stagedA) != Plunder.count(y.stagedA) || Plunder.count(x.stagedB) != Plunder.count(y.stagedB)
                    || !ItemStack.isSameItem(x.giveKind, y.giveKind) || !ItemStack.isSameItem(x.wantKind, y.wantKind)
                    || !x.aName.equals(y.aName) || !x.bName.equals(y.bName)) {
                diff.add("trade #" + x.id);
            }
        }
        for (final Market.Ask x : data.asksForTests()) {
            final Market.Ask y = back.ask(x.id);
            if (y == null || x.from != y.from || x.to != y.to || !x.kind.equals(y.kind) || x.count != y.count || !x.state.equals(y.state)
                    || x.by != y.by || x.until != y.until || x.builder != y.builder || !x.token.equals(y.token)
                    || !ItemStack.isSameItem(x.item, y.item) || !x.fromName.equals(y.fromName) || !x.who.equals(y.who)) {
                diff.add("ask #" + x.id);
            }
        }
        final Market.Trade staged = back.trade(made.id());
        boolean small = true;
        for (final Tag raw : saved.getList("trades", Tag.TAG_COMPOUND)) {
            final ListTag list = ((CompoundTag) raw).getList("stagedA", Tag.TAG_COMPOUND);
            for (final Tag s : list) {
                small &= ((CompoundTag) s).getInt("count") <= 64;
            }
        }
        final Market empty = Market.readForTests(new CompoundTag(), server.registryAccess());
        check("10. save and read back: every trade and ask with its state and clock, 70 packed iron kept as stacks of at most 64,"
                        + " and nothing saved reads as empty",
                made.reason() == null && asked.reason() == null && diff.isEmpty() && staged != null && staged.packedA
                        && count(staged.stagedA, Items.IRON_INGOT) == 70 && staged.stagedA.size() >= 2
                        && staged.stagedA.stream().allMatch(x -> x.getCount() <= x.getMaxStackSize()) && small
                        && empty.tradesForTests().isEmpty() && empty.asksForTests().isEmpty()
                        && back.tradesForTests().size() == data.tradesForTests().size(),
                why(made.reason()) + ", differ " + diff + ", read back " + (staged == null ? "none" : Plunder.describe(staged.stagedA))
                        + ", stacks small " + small);
    }

    // ------------------------------------------------------------------ 11: rights

    private void rights() {
        CaravanActionMessage.resetRateForTests();
        final BlockPos mill = millPost.getPosition();
        final BlockPos oak = oakPost.getPosition();
        final boolean friend = CaravanActionMessage.allowed(millFriend, mill, CaravanActionMessage.TRADE_ACCEPT);
        final boolean friendReads = CaravanActionMessage.allowed(millFriend, mill, CaravanActionMessage.LETTERS_READ);
        op.setPos(millbrook.getCenter().getX() + 0.5, millbrook.getCenter().getY(), millbrook.getCenter().getZ() + 0.5);
        final boolean opHere = CaravanActionMessage.allowed(op, mill, CaravanActionMessage.TRADE_ACCEPT);
        final boolean officerHelp = CaravanActionMessage.allowed(officer, oak, CaravanActionMessage.HELP_POST);
        final boolean stranger = CaravanActionMessage.allowed(millOwner, oak, CaravanActionMessage.HELP_POST);
        final Market.Trade open = newestTrade();
        final int friendTyped = open == null ? 0 : as(millFriend, "caravan trade accept " + open.id);
        check("11. Millbrook's friend may not accept a trade (but may mark letters read), an op standing in Millbrook may,"
                        + " Oakford's officer may pass on a builder's request, Millbrook's owner may not at Oakford's post",
                !friend && friendReads && opHere && officerHelp && !stranger && friendTyped == 0,
                "friend " + friend + ", friend reads " + friendReads + ", op " + opHere + ", officer " + officerHelp + ", stranger "
                        + stranger + ", friend typed " + friendTyped);
        CaravanActionMessage.resetRateForTests();
    }

    // ------------------------------------------------------------------ 9: notice and betrayal

    private void endings() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        // the trade from the save check is accepted with 70 iron packed; the ask from it is taken on
        final Market.Trade t = newestTrade();
        Market.Ask a = null;
        for (final Market.Ask one : Market.asksOf(level, oakford)) {
            if (!one.help() && one.waiting()) {
                a = one;
            }
        }
        final int ironBefore = count(oakPost, Items.IRON_INGOT);
        final String notice = Terms.breakAlliance(level, oakford, mill);
        final String newTrade = Market.offerTrade(level, oakford, mill, new ItemStack(Items.APPLE), 1, new ItemStack(Items.BREAD), 1).reason();
        market().slowPass(server);
        check("9. notice given: no new trade, and the open trade and ask between them are called off on the next pass, the packed"
                        + " iron back in Oakford's post",
                notice == null && newTrade != null && newTrade.startsWith("com.colonies_at_war.market.no.notice") && t != null
                        && Market.CANCELLED.equals(t.state) && a != null && Market.CANCELLED.equals(a.state)
                        && count(oakPost, Items.IRON_INGOT) - ironBefore == 70
                        && has(oakford, "com.colonies_at_war.market.letter.trade_alliance")
                        && has(millbrook, "com.colonies_at_war.market.letter.ask_alliance"),
                why(notice) + ", new trade: " + why(newTrade) + ", trade " + (t == null ? "none" : t.state) + ", ask "
                        + (a == null ? "none" : a.state) + ", iron " + ironBefore + " -> " + count(oakPost, Items.IRON_INGOT));
        takeOut(oakPost, Items.IRON_INGOT);

        final String stay = Terms.stay(level, oakford, mill);
        final Market.Done again = Market.offerTrade(level, oakford, mill, new ItemStack(Items.IRON_INGOT), 32, new ItemStack(Items.BREAD), 32);
        Market.acceptTrade(level, millbrook, again.id());
        put(oakPost, Items.IRON_INGOT, 32);
        bay(oakford, oakPost);
        final Market.Done help = Market.ask(level, oakford, mill, new ItemStack(Items.BREAD), 4);
        final Market.Trade u = market().trade(again.id());
        final boolean packed = u != null && u.packedA && count(oakPost, Items.IRON_INGOT) == 0;
        WarBridge.offend(oakford, mill, 10, "rob");
        final boolean broken = !Standing.allied(oakford, mill);
        market().slowPass(server);
        final Market.Ask b = market().ask(help.id());
        check("9. betrayal: the alliance is broken and the open trade and ask are called off on the next pass, the iron back",
                stay == null && again.reason() == null && packed && broken && u != null && Market.CANCELLED.equals(u.state)
                        && b != null && Market.CANCELLED.equals(b.state) && count(oakPost, Items.IRON_INGOT) == 32,
                why(stay) + ", packed " + packed + ", broken " + broken + ", trade " + (u == null ? "none" : u.state) + ", ask "
                        + (b == null ? "none" : b.state) + ", iron " + count(oakPost, Items.IRON_INGOT) + ", Millbrook thinks "
                        + Standing.between(millbrook, oak));
    }

    // ------------------------------------------------------------------ 12: the Letters page

    /** Every letter the run left in the four boxes, read the way the Allies window reads it. */
    private void lettersPage() {
        int letters = 0;
        int keyed = 0;
        String bad = null;
        for (final IColony c : new IColony[] {oakford, millbrook, ashgrove, farrow}) {
            for (final Letters.Letter l : Letters.all(server, c.getID())) {
                letters++;
                if (l.args().stream().anyMatch(arg -> arg.startsWith("com.colonies_at_war."))) {
                    keyed++;
                }
                if (bad == null && !readsClean(l)) {
                    bad = c.getName() + " " + l.key() + ": window \"" + printable(windowReads(l)) + "\", chat \""
                            + l.text().getString() + "\"";
                }
            }
        }
        check("12. every letter left in the four boxes reads on the Allies window's Letters page as it does in chat, with no lang"
                        + " key or control character in it", letters > 0 && keyed > 0 && bad == null,
                letters + " letter(s), " + keyed + " with a keyed word" + (bad == null ? "" : ", first wrong: " + bad));
    }
}
