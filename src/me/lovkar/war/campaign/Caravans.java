package me.lovkar.war.campaign;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.IWareHouse;
import com.minecolonies.api.colony.managers.interfaces.ITravellingManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.EntityUtils;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.api.util.WorldUtil;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.BuildingWarRoom;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.JobCarter;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.colony.WarResearch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caravans on the road: the trips a Caravan Post's carters are on, and the clock that carries them.
 *
 * <p>A caravan is the War Room's convoy grown up. The goods are gathered in the post's bay by the
 * couriers, packed by the carter, walked out past the post with a pack llama and the guards the
 * War Room spares - and from there the road is a number. The carter and his escort leave the
 * world the way the warband does, through MineColonies' travelling manager, and the trip is a row
 * here with a departure, an arrival and a time to be home. Nothing is drawn between the two
 * colonies, so a caravan works the same whether anybody is near either end.</p>
 *
 * <p>A trip is {@code leaving} while the carter loads and walks out (at most a minute; if his end
 * is not loaded it leaves on paper at once), {@code out} on the road, and {@code back} once it
 * has arrived, until the men are home. The goods live in the trip and nowhere else from the
 * moment they leave the post: the llama's chest is for the eye. At the far end they go into the
 * warehouse, else the receiving post, else onto that colony's <b>porch</b>, which empties itself
 * into whichever of the two is loaded and has room - never onto the ground.</p>
 *
 * <p>Ids start at {@link #FIRST_ID}, far above anything the War Room's convoys will ever reach,
 * so the bridge ({@code WarBridge}) can tell a caravan from a convoy by its number alone.</p>
 */
public final class Caravans extends SavedData {

    public static final String NAME = "colonies_at_war_caravans";
    /** The first caravan id: 2^40. War Room convoys count up from 1 and never get near it. */
    public static final long FIRST_ID = 1L << 40;

    public static final String KIND_CARAVAN = "caravan";
    public static final String LEAVING = "leaving";
    public static final String OUT = "out";
    public static final String BACK = "back";
    /** The purpose of a load sent by hand: a gift. */
    public static final String SEND = "send";
    public static final String BY_CARAVAN = "caravan";
    public static final String BY_BIRD = "bird";

    /** At most this long between the order to send and the caravan being on the road. */
    public static final int LEAVE_TIMEOUT = 1200;
    /** A caravan mends standing with the same colony at most once in this many hours. */
    private static final int STANDING_HOURS = 24;
    /** The same message to the same colony's managers about the same pair, at most once in this long. */
    private static final long QUIET = 1200L;
    private static final int EVERY = 20;
    private static final int SLOW = 600;

    /** Set only by the rig probe: the roads research of every colony, instead of reading it. */
    public static Double roadsForTests = null;

    public static final SavedData.Factory<Caravans> FACTORY = new SavedData.Factory<>(Caravans::new, Caravans::read);

    /** One caravan, from the order to send until its men are home. */
    public static final class Trip {
        public long id;
        public String kind = KIND_CARAVAN;
        public int from;
        public int to;
        /** A Waking World kingdom, later: always "" in 0.4.0, and saved so that it can be a value then. */
        public String toKingdom = "";
        public String dim = Level.OVERWORLD.location().toString();
        /** The sending post's position, as a long. */
        public long post;
        /** Where it goes: the receiver's post, or its centre if it has none, as a long. */
        public long dest;
        public int carter;
        public int[] guards = new int[0];
        /** The goods, every stack at most a full stack. Only here from the moment they left the post. */
        public List<ItemStack> goods = new ArrayList<>();
        /** Items the caravan set out with, pinned when it was sent: thieves may take half of it, no more. */
        public int setOutWith;
        public int robbed;
        public String purpose = SEND;
        public long ref;
        public long departed;
        public long arrive;
        public long home;
        public String phase = LEAVING;
        /** When it was ordered out (game time); the leaving timeout counts from here. */
        public long sent;
        /** Ticks one way, worked out when it was sent. */
        public int travel;
        /** Guards asked for, when the order was given; fewer may have been fit. */
        public int asked;
        public String fromName = "";
        public String toName = "";

        /** Where a caravan on the road is now: on the straight line from its post to where it goes, by the clock. */
        public BlockPos whereNow(final long now) {
            final BlockPos a = BlockPos.of(post);
            final BlockPos b = BlockPos.of(dest);
            final double f = arrive <= departed ? 1.0 : Math.max(0.0, Math.min(1.0, (now - departed) / (double) (arrive - departed)));
            return BlockPos.containing(a.getX() + (b.getX() - a.getX()) * f, a.getY() + (b.getY() - a.getY()) * f,
                    a.getZ() + (b.getZ() - a.getZ()) * f);
        }

        /** Out, and not yet due: what the bridge lists and what a thief may rob. */
        public boolean onTheRoad(final long now) {
            return OUT.equals(phase) && now < arrive;
        }

        public boolean involves(final int colony, final int citizen) {
            if (from != colony) {
                return false;
            }
            if (carter == citizen) {
                return true;
            }
            for (final int g : guards) {
                if (g == citizen) {
                    return true;
                }
            }
            return false;
        }

        /** Carter first, then the escort. */
        public int[] everyone() {
            final int[] all = new int[guards.length + 1];
            all[0] = carter;
            System.arraycopy(guards, 0, all, 1, guards.length);
            return all;
        }
    }

    /** What {@link #send} did: the trip, or the reason there is none. */
    public record Sent(Trip trip, String reason) {
    }

    private long next = FIRST_ID;
    private final List<Trip> trips = new ArrayList<>();
    /** Goods that reached a colony with nowhere loaded to put them, by colony ("12", or "12@minecraft:the_nether"). */
    private final Map<String, List<ItemStack>> porch = new LinkedHashMap<>();
    /** When a caravan last mended standing between two colonies, "from->to". */
    private final Map<String, Long> standingAt = new HashMap<>();

    /** Transient: trips whose carter has walked them out and that may leave now. */
    private static final Set<Long> READY = ConcurrentHashMap.newKeySet();
    /** Transient: when each message last went to managers, so the same one is not repeated a minute later. */
    private static final Map<String, Long> TOLD = new ConcurrentHashMap<>();

    // ------------------------------------------------------------------ the data

    public static Caravans of(final MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    private static Caravans of(final ServerLevel level) {
        return of(level.getServer());
    }

    private static long now(final MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    private static String dimOf(final Level level) {
        return level.dimension().location().toString();
    }

    private static ServerLevel levelOf(final MinecraftServer server, final String dim) {
        try {
            return server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)));
        } catch (final Throwable t) {
            return null;
        }
    }

    private static IColony colony(final ServerLevel level, final int id) {
        if (level == null || id == 0) {
            return null;
        }
        try {
            return IColonyManager.getInstance().getColonyByDimension(id, level.dimension());
        } catch (final Throwable t) {
            return null;
        }
    }

    private static String nameOf(final ServerLevel level, final int id) {
        final IColony c = Standing.colony(level, id);
        return c == null ? "colony " + id : c.getName();
    }

    // ------------------------------------------------------------------ the rules

    /**
     * One way, in ticks. The base is a minute per 200 blocks between the posts (never under the
     * minimum), each post level past the first takes {@code caravanLevelSpeedup} off it, and roads
     * research takes 10 or 25 percent off what is left - still never under the minimum.
     */
    public static int tripTicks(final double flatBlocks, final int postLevel, final double roads) {
        final double min = WarConfig.caravanMinimumMinutes();
        final double base = Math.max(min, Math.max(0.0, flatBlocks) / 200.0 * WarConfig.caravanMinutesPer200());
        final int l = Math.max(1, Math.min(BuildingCaravanPost.MAX_LEVEL, postLevel));
        final double level = 1.0 - WarConfig.caravanLevelSpeedup() * (l - 1);
        final double r = Math.max(0.0, Math.min(0.25, roads));
        final double minutes = Math.max(min, base * level * (1.0 - r));
        return (int) Math.round(minutes * 1200);
    }

    /** What a colony's roads research takes off the trip: 0, 0.10 or 0.25. */
    public static double roads(final IColony colony) {
        if (roadsForTests != null) {
            return Math.max(0.0, Math.min(0.25, roadsForTests));
        }
        return Math.max(0.0, Math.min(0.25, WarResearch.strength(colony, WarResearch.ROADS)));
    }

    /** Stacks the Axles research adds to every caravan: 0, 2 or 4. */
    public static int axles(final IColony colony) {
        return Math.max(0, Math.min(4, (int) Math.round(WarResearch.strength(colony, WarResearch.AXLES))));
    }

    /** Flat distance, the way every road in this mod is measured: height is not the road's business. */
    private static double flat(final BlockPos a, final BlockPos b) {
        final double dx = a.getX() - b.getX();
        final double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Where a caravan to this colony goes: its post, or its centre if it has none. */
    public static BlockPos destinationOf(final IColony them) {
        final BuildingCaravanPost post = BuildingCaravanPost.of(them);
        return post != null && post.getBuildingLevel() > 0 ? post.getPosition() : them.getCenter();
    }

    /** One way, in ticks, from this post to that colony, with the sender's research. */
    public static int tripTicks(final BuildingCaravanPost post, final IColony them) {
        return tripTicks(flat(post.getPosition(), destinationOf(them)), post.getBuildingLevel(), roads(post.getColony()));
    }

    /**
     * Why {@code mine} may not send a caravan to colony {@code to}, as a reason ({@link Terms#reason}),
     * or null when it may. In this order: caravans turned off, no such colony, itself, another
     * dimension, at war, in notice, and - if the server says so - not an ally.
     */
    public static String cannotReach(final ServerLevel level, final IColony mine, final int to) {
        if (!WarConfig.caravans()) {
            return Terms.reason("com.colonies_at_war.caravan.no.off");
        }
        if (mine == null) {
            return Terms.reason("com.colonies_at_war.caravan.stand_in_colony");
        }
        final IColony them = Standing.colony(level, to);
        if (them == null) {
            return Terms.reason("com.colonies_at_war.caravan.no.such", to);
        }
        if (to == mine.getID() && them.getDimension().equals(mine.getDimension())) {
            return Terms.reason("com.colonies_at_war.caravan.no.self");
        }
        if (!them.getDimension().equals(mine.getDimension())) {
            return Terms.reason("com.colonies_at_war.caravan.no.dimension", them.getName());
        }
        if (Standing.atWar(mine, to)) {
            return Terms.reason("com.colonies_at_war.caravan.no.war", them.getName());
        }
        if (Standing.inNotice(mine, to)) {
            return Terms.reason("com.colonies_at_war.caravan.no.notice", them.getName());
        }
        if (!WarConfig.caravansToNonAllies() && !Standing.allied(mine, to)) {
            return Terms.reason("com.colonies_at_war.caravan.no.not_ally", them.getName());
        }
        return null;
    }

    /** Whether this citizen is the carter, or the Courier-voiced carter's sort of man, of this post. */
    private static boolean isCarter(final ICitizenData citizen) {
        return citizen != null && citizen.getJob() instanceof JobCarter;
    }

    /** The post's carters who could take a caravan now: hired, at home, on no trip and no campaign. */
    public static List<ICitizenData> freeCarters(final ServerLevel level, final IColony mine, final IBuilding post) {
        final List<ICitizenData> out = new ArrayList<>();
        if (post == null || mine == null) {
            return out;
        }
        final ITravellingManager travel = mine.getTravellingManager();
        for (final ICitizenData one : post.getAllAssignedCitizen()) {
            if (!isCarter(one) || travel.isTravelling(one) || holds(level, mine.getID(), one.getId()) || Standing.onCampaign(one)) {
                continue;
            }
            out.add(one);
        }
        return out;
    }

    /** The post's carters, hired or not at home. */
    public static List<ICitizenData> carters(final IBuilding post) {
        final List<ICitizenData> out = new ArrayList<>();
        if (post == null) {
            return out;
        }
        for (final ICitizenData one : post.getAllAssignedCitizen()) {
            if (isCarter(one)) {
                out.add(one);
            }
        }
        return out;
    }

    /**
     * Send what is loaded for colony {@code to}: up to the post's load, with up to {@code guards}
     * of the War Room's fit guards (at most the post's escort). The carter then loads and walks it
     * out; the clock does the rest. The reason it cannot go comes back instead, in this order:
     * the destination ({@link #cannotReach}), birds (not kept yet), no post, no carter, no carter
     * free, nothing on the manifest, nothing arrived.
     */
    public static Sent send(final ServerLevel level, final IColony mine, final BuildingCaravanPost post, final int to,
                            final int guards, final String how) {
        final String no = cannotReach(level, mine, to);
        if (no != null) {
            return new Sent(null, no);
        }
        if (BY_BIRD.equals(how)) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.bird"));
        }
        if (post == null || post.getBuildingLevel() <= 0) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        if (carters(post).isEmpty()) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.carter"));
        }
        final List<ICitizenData> free = freeCarters(level, mine, post);
        if (free.isEmpty()) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.carter_busy"));
        }
        final IColony them = Standing.colony(level, to);
        final CaravanBayModule bay = CaravanBayModule.of(post);
        if (bay == null || bay.wantedStacks(to) <= 0) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.manifest", them.getName()));
        }
        if (bay.loadedStacks(to) <= 0) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.loaded", them.getName()));
        }

        final Caravans data = of(level);
        final ICitizenData carter = free.get(0);
        final int wanted = Math.max(0, Math.min(guards, BuildingCaravanPost.escortMax(post.getBuildingLevel())));
        final List<ICitizenData> escort = new ArrayList<>();
        List<ItemStack> goods = new ArrayList<>();
        try {
            escort.addAll(Campaigns.escortFor(mine, wanted));
            goods = bay.take(to, BuildingCaravanPost.stacks(post));
            if (goods.isEmpty()) {
                return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.loaded", them.getName()));
            }
            for (final ICitizenData guard : escort) {
                Standing.setOnCampaign(guard, true);
            }
            final Trip t = new Trip();
            t.id = data.next++;
            t.from = mine.getID();
            t.to = to;
            t.dim = dimOf(level);
            t.post = post.getPosition().asLong();
            final BlockPos dest = destinationOf(them);
            t.dest = dest.asLong();
            t.carter = carter.getId();
            t.guards = escort.stream().mapToInt(ICitizenData::getId).toArray();
            t.goods = goods;
            t.setOutWith = Plunder.count(goods);
            t.purpose = SEND;
            t.sent = now(level.getServer());
            t.travel = tripTicks(flat(post.getPosition(), dest), post.getBuildingLevel(), roads(mine));
            t.asked = wanted;
            t.fromName = mine.getName();
            t.toName = them.getName();
            t.phase = LEAVING;
            data.trips.add(t);
            data.setDirty();
            post.markDirty();
            Warfare.LOGGER.info("[caravan] {} ordered a caravan to {}: {}, carter {}, {} guard(s) of {} asked, {} ticks each way",
                    t.fromName, t.toName, Plunder.describe(goods), carter.getName(), escort.size(), wanted, t.travel);
            return new Sent(t, null);
        } catch (final Throwable t) {
            // whatever was taken goes back where it was, and nobody is kept from their work
            putBack(level, mine, post, goods);
            for (final ICitizenData guard : escort) {
                Standing.setOnCampaign(guard, false);
            }
            Warfare.LOGGER.warn("[caravan] {} could not send a caravan to {}: {}", mine.getName(), to, t.toString());
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.failed"));
        }
    }

    private static void putBack(final ServerLevel level, final IColony mine, final IBuilding post, final List<ItemStack> goods) {
        if (goods == null || goods.isEmpty()) {
            return;
        }
        final Caravans data = of(level);
        for (final ItemStack stack : goods) {
            ItemStack rest = stack.copy();
            try {
                if (post != null) {
                    rest = InventoryUtils.addItemStackToProviderWithResult(post, rest);
                }
            } catch (final Throwable ignored) {
                // the porch, then
            }
            if (!rest.isEmpty()) {
                data.addToPorch(porchKey(mine.getID(), dimOf(level)), rest);
            }
        }
        data.setDirty();
    }

    /**
     * Why a load the {@link Market} keeps could not set out from this post to colony {@code to} now,
     * or null when it could: caravans on, a colony there in this dimension and not at war with us,
     * a built post, a carter hired and one free. The alliance is the Market's business, not this.
     */
    public static String cannotDispatch(final ServerLevel level, final IColony mine, final BuildingCaravanPost post, final int to) {
        if (!WarConfig.caravans()) {
            return Terms.reason("com.colonies_at_war.caravan.no.off");
        }
        if (mine == null) {
            return Terms.reason("com.colonies_at_war.caravan.stand_in_colony");
        }
        final IColony them = Standing.colony(level, to);
        if (them == null) {
            return Terms.reason("com.colonies_at_war.caravan.no.such", to);
        }
        if (!them.getDimension().equals(mine.getDimension())) {
            return Terms.reason("com.colonies_at_war.caravan.no.dimension", them.getName());
        }
        if (Standing.atWar(mine, to)) {
            return Terms.reason("com.colonies_at_war.caravan.no.war", them.getName());
        }
        if (post == null || post.getBuildingLevel() <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        if (carters(post).isEmpty()) {
            return Terms.reason("com.colonies_at_war.caravan.no.carter");
        }
        if (freeCarters(level, mine, post).isEmpty()) {
            return Terms.reason("com.colonies_at_war.caravan.no.carter_busy");
        }
        return null;
    }

    /**
     * A trade half, an ask or a builder's help sets out by itself: these goods, already out of the
     * post, with the first free carter and no escort - nobody was asked for guards, and the War Room
     * is not stripped behind its owner's back. From here it is a caravan like any other: the carter
     * loads it and walks it out, and the clock does the rest. On a refusal the goods are untouched
     * and the caller keeps them.
     */
    public static Sent dispatch(final ServerLevel level, final IColony mine, final BuildingCaravanPost post, final int to,
                                final List<ItemStack> goods, final String purpose, final long ref) {
        final String no = cannotDispatch(level, mine, post, to);
        if (no != null) {
            return new Sent(null, no);
        }
        if (goods == null || goods.isEmpty()) {
            return new Sent(null, Terms.reason("com.colonies_at_war.caravan.no.loaded", nameOf(level, to)));
        }
        final IColony them = Standing.colony(level, to);
        final Caravans data = of(level);
        final ICitizenData carter = freeCarters(level, mine, post).get(0);
        final List<ItemStack> load = new ArrayList<>();
        for (final ItemStack stack : goods) {
            load.addAll(split(stack));
        }
        final Trip t = new Trip();
        t.id = data.next++;
        t.from = mine.getID();
        t.to = to;
        t.dim = dimOf(level);
        t.post = post.getPosition().asLong();
        final BlockPos dest = destinationOf(them);
        t.dest = dest.asLong();
        t.carter = carter.getId();
        t.guards = new int[0];
        t.goods = load;
        t.setOutWith = Plunder.count(load);
        t.purpose = purpose == null ? SEND : purpose;
        t.ref = ref;
        t.sent = now(level.getServer());
        t.travel = tripTicks(flat(post.getPosition(), dest), post.getBuildingLevel(), roads(mine));
        t.asked = 0;
        t.fromName = mine.getName();
        t.toName = them.getName();
        t.phase = LEAVING;
        data.trips.add(t);
        data.setDirty();
        post.markDirty();
        Warfare.LOGGER.info("[caravan] {} sends a caravan to {} by itself ({} #{}): {}, carter {}, {} ticks each way",
                t.fromName, t.toName, t.purpose, ref, Plunder.describe(load), carter.getName(), t.travel);
        return new Sent(t, null);
    }

    /**
     * Goods that go back where they came from: into the colony's post if it is loaded and has room,
     * else onto its porch. True when none had to wait on the porch.
     */
    static boolean backToPost(final ServerLevel level, final IColony colony, final int id, final List<ItemStack> goods) {
        if (goods == null || goods.isEmpty()) {
            return true;
        }
        final Caravans data = of(level);
        final BuildingCaravanPost post = colony == null ? null : BuildingCaravanPost.of(colony);
        boolean all = true;
        for (final ItemStack stack : goods) {
            ItemStack rest = stack.copy();
            try {
                if (post != null && post.getBuildingLevel() > 0 && WorldUtil.isBlockLoaded(level, post.getPosition())) {
                    rest = InventoryUtils.addItemStackToProviderWithResult(post, rest);
                }
            } catch (final Throwable ignored) {
                // the porch, then
            }
            if (!rest.isEmpty()) {
                data.addToPorch(porchKey(id, dimOf(level)), rest);
                all = false;
            }
        }
        data.setDirty();
        if (colony != null) {
            touch(colony);
        }
        return all;
    }

    /** Into the colony's warehouse, else its post, else its porch: see {@link #deliver}. */
    static int store(final ServerLevel level, final IColony colony, final int id, final List<ItemStack> goods) {
        return of(level).deliver(level, colony, id, goods);
    }

    /** The carter has walked the caravan out: it may leave on the clock's next look. */
    public static void markReady(final long tripId) {
        READY.add(tripId);
    }

    /** Whether the carter has walked this caravan out and it waits only for the clock's next look. */
    public static boolean isReady(final long tripId) {
        return READY.contains(tripId);
    }

    /**
     * The caravan takes the road: the men leave the world (the Nether Worker's way), the llama goes,
     * and the clock starts. Only a trip still {@code leaving}; calling it twice does nothing.
     */
    public static boolean leave(final MinecraftServer server, final Trip t, final long now) {
        if (t == null || !LEAVING.equals(t.phase)) {
            return false;
        }
        final Caravans data = of(server);
        final ServerLevel level = levelOf(server, t.dim);
        t.departed = now;
        t.arrive = now + Math.max(1, t.travel);
        t.home = t.arrive + Math.max(1, t.travel);
        t.phase = OUT;
        READY.remove(t.id);
        final IColony mine = colony(level, t.from);
        if (mine != null) {
            final ITravellingManager travel = mine.getTravellingManager();
            final BlockPos post = BlockPos.of(t.post);
            final int away = 2 * Math.max(1, t.travel) + 2400;
            final List<Integer> kept = new ArrayList<>();
            for (final int id : t.guards) {
                final ICitizenData guard = mine.getCitizenManager().getCivilian(id);
                if (guard == null) {
                    continue;                      // died before the caravan left
                }
                if (!(guard.getWorkBuilding() instanceof BuildingWarRoom) || !Standing.isGuard(guard)) {
                    Standing.setOnCampaign(guard, false);   // let go from the War Room meanwhile
                    continue;
                }
                kept.add(id);
            }
            t.guards = kept.stream().mapToInt(Integer::intValue).toArray();
            for (final int id : t.everyone()) {
                final ICitizenData one = mine.getCitizenManager().getCivilian(id);
                if (one == null) {
                    continue;
                }
                try {
                    Standing.setOnCampaign(one, true);
                    travel.startTravellingTo(one, post, away);
                    one.getEntity().ifPresent(e -> e.remove(Entity.RemovalReason.DISCARDED));
                } catch (final Throwable e) {
                    Warfare.LOGGER.warn("[caravan] {} could not take the road: {}", one.getName(), e.toString());
                }
            }
        }
        CaravanBeast.discard(server, t);
        data.setDirty();
        final int minutes = minutes(t.travel);
        final String goods = Plunder.describe(t.goods);
        if (level != null) {
            Campaigns.log(level).add(level, t.from, t.to, t.fromName + "'s caravan set out for " + t.toName + " with " + goods
                    + (t.guards.length == 0 ? ", no escort" : ", " + t.guards.length + (t.guards.length == 1 ? " guard" : " guards")));
            if (t.guards.length == 0) {
                notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.left_alone", false, t.toName, goods, minutes);
            } else if (t.guards.length < t.asked) {
                notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.left_short", false, t.toName, goods,
                        t.guards.length, t.asked, minutes);
            } else if (t.guards.length == 1) {
                notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.left_one", false, t.toName, goods, minutes);
            } else {
                notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.left", false, t.toName, goods,
                        t.guards.length, minutes);
            }
            notify(level, colony(level, t.to), t.to, t.from, "com.colonies_at_war.caravan.letter.coming", false, t.fromName, goods, minutes);
        }
        touch(mine);
        Warfare.LOGGER.info("[caravan] {}'s caravan to {} is on the road ({} ticks, {} guard(s))", t.fromName, t.toName,
                t.travel, t.guards.length);
        return true;
    }

    /** Minutes, rounded, at least one: for letters. */
    private static int minutes(final int ticks) {
        return Math.max(1, Math.round(ticks / 1200f));
    }

    // ------------------------------------------------------------------ the clock

    private static int ticks = 0;

    public static void onServerTick(final ServerTickEvent.Post event) {
        if (++ticks % EVERY != 0) {
            return;
        }
        final MinecraftServer server = event.getServer();
        final Caravans data;
        try {
            data = of(server);
        } catch (final Throwable t) {
            return;
        }
        data.tick(server, now(server));
        if (ticks % SLOW == 0) {
            data.slowPass(server);
        }
    }

    /** Leaving timeouts, arrivals and homecomings, one trip at a time, each on its own. */
    public void tick(final MinecraftServer server, final long now) {
        boolean changed = false;
        for (final Trip t : new ArrayList<>(trips)) {
            try {
                switch (t.phase) {
                    case LEAVING -> {
                        if (READY.contains(t.id) || now - t.sent >= LEAVE_TIMEOUT || !carterHere(server, t)) {
                            changed |= leave(server, t, now);
                        }
                    }
                    case OUT -> {
                        if (now >= t.arrive) {
                            arrive(server, t, now);
                            changed = true;
                            if (now >= t.home) {
                                home(server, t);     // a server that was off for the whole trip catches up in one pass
                            }
                        }
                    }
                    default -> {
                        if (now >= t.home) {
                            home(server, t);
                            changed = true;
                        }
                    }
                }
            } catch (final Throwable e) {
                Warfare.LOGGER.warn("[caravan] trip {} could not move on: {}", t.id, e.toString(), e);
            }
        }
        if (changed) {
            setDirty();
        }
    }

    /** Whether the trip's carter is standing in loaded ground to walk it out himself. */
    private static boolean carterHere(final MinecraftServer server, final Trip t) {
        final ServerLevel level = levelOf(server, t.dim);
        final IColony mine = colony(level, t.from);
        if (mine == null) {
            return false;
        }
        final ICitizenData carter = mine.getCitizenManager().getCivilian(t.carter);
        if (carter == null) {
            return false;
        }
        final AbstractEntityCitizen entity = carter.getEntity().orElse(null);
        return entity != null && entity.isAlive() && WorldUtil.isEntityBlockLoaded(entity.level(), entity.blockPosition());
    }

    private void arrive(final MinecraftServer server, final Trip t, final long now) {
        t.phase = BACK;
        final ServerLevel level = levelOf(server, t.dim);
        final IColony them = colony(level, t.to);
        final IColony mine = colony(level, t.from);
        final boolean war = them != null && Standing.atWar(them, t.from);
        if (level == null || them == null || war) {
            // nobody there to take it, or an enemy now: the goods come home with the carter
            if (level != null) {
                notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.turned_back", true, t.toName);
                Campaigns.log(level).add(level, t.from, t.to, t.fromName + "'s caravan found no welcome at " + t.toName
                        + " and turned back with the goods");
            }
            Warfare.LOGGER.info("[caravan] {}'s caravan to {} turned back ({})", t.fromName, t.toName, war ? "at war" : "no colony");
            if (level != null && !SEND.equals(t.purpose)) {
                Market.turnedBack(level, t);
            }
            return;
        }
        final List<ItemStack> goods = t.goods;
        final String what = Plunder.describe(goods);
        // a gift goes to the stores; a trade half, an ask or a builder's help is the Market's to place and to write about
        final boolean gift = SEND.equals(t.purpose);
        final int where = gift ? deliver(level, them, t.to, goods) : Market.deliver(level, them, t, goods);
        t.goods = new ArrayList<>();
        final boolean arrived = !goods.isEmpty();
        if (arrived) {
            final String pair = t.from + "->" + t.to;
            final Long last = standingAt.get(pair);
            if (last == null || now - last >= STANDING_HOURS * WarConfig.HOUR) {
                Standing.mend(them, t.from, WarConfig.caravanStanding());
                standingAt.put(pair, now);
            }
        }
        final String place = switch (where) {
            case 2 -> "com.colonies_at_war.caravan.letter.arrived.porch";
            case 1 -> "com.colonies_at_war.caravan.letter.arrived.post";
            default -> "com.colonies_at_war.caravan.letter.arrived.warehouse";
        };
        if (arrived && gift) {
            notify(level, them, t.to, t.from, place, true, t.fromName, what);
            notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.delivered", false, t.toName, what);
        }
        if (t.robbed > 0) {
            notify(level, them, t.to, t.from, "com.colonies_at_war.caravan.letter.robbed_in", true, t.fromName, t.robbed, t.setOutWith);
            notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.robbed_out", true, t.toName, t.robbed, t.setOutWith);
        }
        Campaigns.log(level).add(level, t.from, t.to, t.fromName + "'s caravan reached " + t.toName + " with " + what
                + (t.robbed > 0 ? " - robbed on the road of " + t.robbed + " of " + t.setOutWith + " items" : ""));
        touch(them);
        Warfare.LOGGER.info("[caravan] {}'s caravan reached {} with {} ({})", t.fromName, t.toName, what,
                where == 3 ? "to the builder" : where == 2 ? "on the porch" : where == 1 ? "into the post" : "into the warehouse");
    }

    private void home(final MinecraftServer server, final Trip t) {
        final ServerLevel level = levelOf(server, t.dim);
        final IColony mine = colony(level, t.from);
        trips.remove(t);
        READY.remove(t.id);
        if (mine == null || level == null) {
            if (!t.goods.isEmpty()) {
                addToPorch(porchKey(t.from, t.dim), t.goods);
            }
            Warfare.LOGGER.warn("[caravan] {}'s caravan came home to no colony", t.fromName);
            return;
        }
        final IBuilding post = mine.getServerBuildingManager().getBuilding(BlockPos.of(t.post));
        final BlockPos door = post != null ? post.getPosition() : mine.getCenter();
        int back = 0;
        for (final int id : t.everyone()) {
            final ICitizenData one = mine.getCitizenManager().getCivilian(id);
            if (one == null) {
                continue;
            }
            try {
                mine.getTravellingManager().finishTravellingFor(one);
            } catch (final Throwable e) {
                Warfare.LOGGER.warn("[caravan] {} could not stop travelling: {}", one.getName(), e.toString());
            }
            try {
                one.setNextRespawnPosition(EntityUtils.getSpawnPoint(level, door));
            } catch (final Throwable e) {
                Warfare.LOGGER.debug("[caravan] no spawn point by the post for {}: {}", one.getName(), e.toString());
            }
            try {
                one.updateEntityIfNecessary();
            } catch (final Throwable e) {
                Warfare.LOGGER.debug("[caravan] {} could not be brought back yet: {}", one.getName(), e.toString());
            }
            try {
                one.getEntity().ifPresent(e -> e.setInvisible(false));
            } catch (final Throwable ignored) {
                // the sweep makes him visible later
            }
            Standing.setOnCampaign(one, false);
            back++;
        }
        final List<ItemStack> leftover = t.goods;
        t.goods = new ArrayList<>();
        if (!leftover.isEmpty()) {
            deliver(level, mine, t.from, leftover);
            notify(level, mine, t.from, t.to, "com.colonies_at_war.caravan.letter.home_goods", true, t.toName, Plunder.describe(leftover));
        } else {
            tellOnce(level, mine, t.from, t.to, "com.colonies_at_war.caravan.msg.home", MessageUtils.MessagePriority.NORMAL, t.toName);
        }
        touch(mine);
        Warfare.LOGGER.info("[caravan] {}'s caravan is home from {} - {} of {} back", t.fromName, t.toName, back, t.everyone().length);
    }

    /**
     * Into the colony's warehouses that are loaded, then its post if that is loaded, then the porch.
     * Never onto the ground.
     *
     * @return 0 when everything went into a warehouse, 1 when some went into the post, 2 when some is on the porch
     */
    private int deliver(final ServerLevel level, final IColony colony, final int id, final List<ItemStack> goods) {
        int worst = 0;
        for (final ItemStack stack : goods) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemStack rest = stack.copy();
            try {
                for (final IWareHouse warehouse : colony.getServerBuildingManager().getWareHouses()) {
                    if (rest.isEmpty()) {
                        break;
                    }
                    if (warehouse != null && WorldUtil.isBlockLoaded(level, warehouse.getPosition())) {
                        rest = InventoryUtils.addItemStackToProviderWithResult(warehouse, rest);
                    }
                }
                final BuildingCaravanPost post = BuildingCaravanPost.of(colony);
                if (!rest.isEmpty() && post != null && post.getBuildingLevel() > 0 && WorldUtil.isBlockLoaded(level, post.getPosition())) {
                    final int before = rest.getCount();
                    rest = InventoryUtils.addItemStackToProviderWithResult(post, rest);
                    if (rest.getCount() < before) {
                        worst = Math.max(worst, 1);
                    }
                }
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] could not store {} at {}: {}", stack, colony.getName(), t.toString());
            }
            if (!rest.isEmpty()) {
                addToPorch(porchKey(id, dimOf(level)), rest);
                worst = 2;
            }
        }
        setDirty();
        return worst;
    }

    private static String porchKey(final int colony, final String dim) {
        return Level.OVERWORLD.location().toString().equals(dim) ? String.valueOf(colony) : colony + "@" + dim;
    }

    private void addToPorch(final String key, final ItemStack stack) {
        final List<ItemStack> list = porch.computeIfAbsent(key, k -> new ArrayList<>());
        list.addAll(split(stack));
    }

    private void addToPorch(final String key, final List<ItemStack> stacks) {
        for (final ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) {
                addToPorch(key, stack);
            }
        }
    }

    /** A stack as full stacks, never one over its size: what may be saved. */
    private static List<ItemStack> split(final ItemStack stack) {
        final List<ItemStack> out = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return out;
        }
        final int max = Math.max(1, stack.getMaxStackSize());
        int left = stack.getCount();
        while (left > 0) {
            final int n = Math.min(max, left);
            out.add(stack.copyWithCount(n));
            left -= n;
        }
        return out;
    }

    /**
     * Every 600 ticks: porches empty into whatever is loaded, pack llamas left behind by a restart or a
     * crash are taken away, and carters who came back invisible are made visible.
     */
    public void slowPass(final MinecraftServer server) {
        boolean changed = false;
        for (final String key : new ArrayList<>(porch.keySet())) {
            try {
                changed |= drainPorch(server, key);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] porch {} could not be emptied: {}", key, t.toString());
            }
        }
        for (final ServerLevel level : server.getAllLevels()) {
            try {
                CaravanBeast.sweep(level);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] llama sweep: {}", t.toString());
            }
            try {
                visibleCarters(level);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] carter sweep: {}", t.toString());
            }
        }
        if (changed) {
            setDirty();
        }
    }

    private boolean drainPorch(final MinecraftServer server, final String key) {
        final List<ItemStack> waiting = porch.get(key);
        if (waiting == null || waiting.isEmpty()) {
            porch.remove(key);
            return waiting != null;
        }
        final int at = key.indexOf('@');
        final int id = Integer.parseInt(at < 0 ? key : key.substring(0, at));
        final String dim = at < 0 ? Level.OVERWORLD.location().toString() : key.substring(at + 1);
        final ServerLevel level = levelOf(server, dim);
        final IColony colony = colony(level, id);
        if (colony == null) {
            return false;
        }
        final int before = Plunder.count(waiting);
        porch.remove(key);
        deliver(level, colony, id, waiting);
        final List<ItemStack> after = porch.get(key);
        final int left = after == null ? 0 : Plunder.count(after);
        if (left < before) {
            Warfare.LOGGER.info("[caravan] {}'s porch emptied into its stores: {} item(s) in, {} still waiting",
                    colony.getName(), before - left, left);
            touch(colony);
            return true;
        }
        return false;
    }

    /** A carter who came back invisible and is on no trip: MineColonies leaves that to the job that sent him. */
    private static void visibleCarters(final ServerLevel level) {
        for (final IColony colony : IColonyManager.getInstance().getColonies(level)) {
            final BuildingCaravanPost post = BuildingCaravanPost.of(colony);
            if (post == null) {
                continue;
            }
            for (final ICitizenData carter : carters(post)) {
                if (holds(level, colony.getID(), carter.getId()) || colony.getTravellingManager().isTravelling(carter)) {
                    continue;
                }
                carter.getEntity().ifPresent(e -> {
                    if (e.isInvisible()) {
                        e.setInvisible(false);
                        Standing.setOnCampaign(carter, false);
                        Warfare.LOGGER.info("[caravan] carter {} of {} came back invisible - fixed", carter.getName(), colony.getName());
                    }
                });
            }
        }
    }

    // ------------------------------------------------------------------ reading

    /** Whether this citizen of this colony is on a caravan - leaving, out or coming back. */
    public static boolean holds(final ServerLevel level, final int colony, final int citizen) {
        final String dim = dimOf(level);
        for (final Trip t : of(level).trips) {
            if (dim.equals(t.dim) && t.involves(colony, citizen)) {
                return true;
            }
        }
        return false;
    }

    /** The trip this carter is on, or null. */
    public static Trip tripFor(final ServerLevel level, final int colony, final int citizen) {
        final String dim = dimOf(level);
        for (final Trip t : of(level).trips) {
            if (dim.equals(t.dim) && t.from == colony && t.carter == citizen) {
                return t;
            }
        }
        return null;
    }

    /** The caravan this guard is the escort of while it is still leaving, or null. */
    public static Trip escorting(final ServerLevel level, final int colony, final int citizen) {
        final String dim = dimOf(level);
        for (final Trip t : of(level).trips) {
            if (LEAVING.equals(t.phase) && dim.equals(t.dim) && t.carter != citizen && t.involves(colony, citizen)) {
                return t;
            }
        }
        return null;
    }

    /** The trip with this id, or null. */
    public static Trip byId(final ServerLevel level, final long id) {
        if (id < FIRST_ID) {
            return null;
        }
        for (final Trip t : of(level).trips) {
            if (t.id == id) {
                return t;
            }
        }
        return null;
    }

    /** The caravans on the road out in this level's dimension, as a copy: what the bridge lists. */
    public static List<Trip> onTheRoad(final ServerLevel level) {
        final List<Trip> out = new ArrayList<>();
        final long now = now(level.getServer());
        final String dim = dimOf(level);
        for (final Trip t : of(level).trips) {
            if (dim.equals(t.dim) && t.onTheRoad(now)) {
                out.add(t);
            }
        }
        return out;
    }

    /** Every trip from or to this colony in this level's dimension, oldest first. */
    public static List<Trip> involving(final ServerLevel level, final int colony) {
        final List<Trip> out = new ArrayList<>();
        final String dim = dimOf(level);
        for (final Trip t : of(level).trips) {
            if (dim.equals(t.dim) && (t.from == colony || t.to == colony)) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * Thieves take goods off a caravan on the road - the War Room convoy's rule: at most
     * {@code maxStacks} stacks, the last loaded first, a stack split when only part of it fits, and
     * never past half of what it set out with over every robbery of the trip. What is taken is gone
     * from the trip, and the letters at the far end say so.
     */
    public static List<ItemStack> rob(final ServerLevel level, final long id, final int maxStacks) {
        final List<ItemStack> taken = new ArrayList<>();
        final Caravans data = of(level);
        final Trip t = byId(level, id);
        if (t == null || maxStacks <= 0 || !t.onTheRoad(now(level.getServer())) || !dimOf(level).equals(t.dim)) {
            return taken;
        }
        if (t.setOutWith <= 0) {
            t.setOutWith = Plunder.count(t.goods) + t.robbed;
        }
        int left = t.setOutWith / 2 - t.robbed;
        for (int i = t.goods.size() - 1; i >= 0 && left > 0 && taken.size() < maxStacks; i--) {
            final ItemStack stack = t.goods.get(i);
            final ItemStack part = stack.split(Math.min(stack.getCount(), left));
            if (stack.isEmpty()) {
                t.goods.remove(i);
            }
            if (!part.isEmpty()) {
                left -= part.getCount();
                t.robbed += part.getCount();
                taken.add(part);
            }
        }
        if (!taken.isEmpty()) {
            data.setDirty();
            Warfare.LOGGER.info("[caravan] {}'s caravan to {} robbed on the road of {} ({} of {} items taken so far)",
                    t.fromName, t.toName, Plunder.describe(taken), t.robbed, t.setOutWith);
        }
        return taken;
    }

    /** What waits on this colony's porch, as copies. */
    public static List<ItemStack> porch(final MinecraftServer server, final int colony) {
        final List<ItemStack> out = new ArrayList<>();
        final String plain = String.valueOf(colony);
        for (final Map.Entry<String, List<ItemStack>> e : of(server).porch.entrySet()) {
            if (e.getKey().equals(plain) || e.getKey().startsWith(plain + "@")) {
                for (final ItemStack stack : e.getValue()) {
                    out.add(stack.copy());
                }
            }
        }
        return out;
    }

    /** What waits on the porch of this colony of this level's dimension, as copies. */
    public static List<ItemStack> porch(final ServerLevel level, final int colony) {
        final List<ItemStack> out = new ArrayList<>();
        final List<ItemStack> waiting = of(level).porch.get(porchKey(colony, dimOf(level)));
        if (waiting != null) {
            for (final ItemStack stack : waiting) {
                out.add(stack.copy());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ messages

    /** The post's window is told something changed. */
    private static void touch(final IColony colony) {
        final BuildingCaravanPost post = BuildingCaravanPost.of(colony);
        if (post != null) {
            post.markDirty();
        }
    }

    /**
     * A letter always; the managers who are online a message too, unless the same one about the
     * same two colonies went to them in the last minute.
     */
    static void notify(final ServerLevel level, final IColony colony, final int id, final int other, final String key,
                       final boolean important, final Object... args) {
        Letters.write(level, id, other, key, important, args);
        tellOnce(level, colony, id, other, key,
                important ? MessageUtils.MessagePriority.IMPORTANT : MessageUtils.MessagePriority.NORMAL, args);
    }

    private static void tellOnce(final ServerLevel level, final IColony colony, final int id, final int other, final String key,
                                 final MessageUtils.MessagePriority priority, final Object... args) {
        if (colony == null || level == null) {
            return;
        }
        final long now = now(level.getServer());
        final String said = key + "|" + id + "|" + other;
        final Long last = TOLD.get(said);
        if (last != null && now - last < QUIET && now >= last) {
            return;
        }
        TOLD.put(said, now);
        final Object[] text = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            text[i] = String.valueOf(args[i]);
        }
        try {
            MessageUtils.format(Component.translatable(key, text)).withPriority(priority).sendTo(colony).forManagers();
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not message {}: {}", colony.getName(), t.toString());
        }
    }

    /** Forgotten when the server stops: the transient maps belong to one run. */
    public static void forget() {
        READY.clear();
        TOLD.clear();
        CaravanBeast.forget();
        me.lovkar.war.ai.CaravanEscort.forget();
    }

    // ------------------------------------------------------------------ saving

    @Override
    public @NotNull CompoundTag save(final @NotNull CompoundTag tag, final HolderLookup.@NotNull Provider provider) {
        tag.putLong("next", next);
        final ListTag list = new ListTag();
        for (final Trip t : trips) {
            final CompoundTag one = new CompoundTag();
            one.putLong("id", t.id);
            one.putString("kind", t.kind);
            one.putInt("from", t.from);
            one.putInt("to", t.to);
            one.putString("toKingdom", t.toKingdom == null ? "" : t.toKingdom);
            one.putString("dim", t.dim);
            one.putLong("post", t.post);
            one.putLong("dest", t.dest);
            one.putInt("carter", t.carter);
            one.putIntArray("guards", t.guards);
            one.put("goods", saveStacks(t.goods, provider));
            one.putInt("setOutWith", t.setOutWith);
            one.putInt("robbed", t.robbed);
            one.putString("purpose", t.purpose == null ? SEND : t.purpose);
            one.putLong("ref", t.ref);
            one.putLong("departed", t.departed);
            one.putLong("arrive", t.arrive);
            one.putLong("home", t.home);
            one.putString("phase", t.phase);
            one.putLong("sent", t.sent);
            one.putInt("travel", t.travel);
            one.putInt("asked", t.asked);
            one.putString("fromName", t.fromName == null ? "" : t.fromName);
            one.putString("toName", t.toName == null ? "" : t.toName);
            list.add(one);
        }
        tag.put("trips", list);
        final CompoundTag porches = new CompoundTag();
        for (final Map.Entry<String, List<ItemStack>> e : porch.entrySet()) {
            if (!e.getValue().isEmpty()) {
                porches.put(e.getKey(), saveStacks(e.getValue(), provider));
            }
        }
        tag.put("porch", porches);
        final CompoundTag standing = new CompoundTag();
        for (final Map.Entry<String, Long> e : standingAt.entrySet()) {
            standing.putLong(e.getKey(), e.getValue());
        }
        tag.put("standingAt", standing);
        return tag;
    }

    private static ListTag saveStacks(final List<ItemStack> stacks, final HolderLookup.Provider provider) {
        final ListTag list = new ListTag();
        for (final ItemStack stack : stacks) {
            for (final ItemStack part : split(stack)) {
                list.add(part.save(provider));
            }
        }
        return list;
    }

    private static List<ItemStack> readStacks(final ListTag list, final HolderLookup.Provider provider) {
        final List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            final ItemStack stack = ItemStack.parseOptional(provider, list.getCompound(i));
            if (!stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }

    private static Caravans read(final CompoundTag tag, final HolderLookup.Provider provider) {
        final Caravans out = new Caravans();
        out.next = Math.max(FIRST_ID, tag.getLong("next"));
        for (final Tag raw : tag.getList("trips", Tag.TAG_COMPOUND)) {
            final CompoundTag one = (CompoundTag) raw;
            final Trip t = new Trip();
            t.id = one.getLong("id");
            t.kind = one.contains("kind") ? one.getString("kind") : KIND_CARAVAN;
            t.from = one.getInt("from");
            t.to = one.getInt("to");
            t.toKingdom = one.getString("toKingdom");
            t.dim = one.contains("dim") ? one.getString("dim") : Level.OVERWORLD.location().toString();
            t.post = one.getLong("post");
            t.dest = one.getLong("dest");
            t.carter = one.getInt("carter");
            t.guards = one.getIntArray("guards");
            t.goods = readStacks(one.getList("goods", Tag.TAG_COMPOUND), provider);
            t.setOutWith = one.getInt("setOutWith");
            t.robbed = one.getInt("robbed");
            t.purpose = one.contains("purpose") ? one.getString("purpose") : SEND;
            t.ref = one.getLong("ref");
            t.departed = one.getLong("departed");
            t.arrive = one.getLong("arrive");
            t.home = one.getLong("home");
            final String phase = one.getString("phase");
            // a phase this version does not know is read as on the road, with its times kept
            t.phase = LEAVING.equals(phase) || BACK.equals(phase) ? phase : OUT;
            t.sent = one.getLong("sent");
            t.travel = one.getInt("travel");
            t.asked = one.getInt("asked");
            t.fromName = one.getString("fromName");
            t.toName = one.getString("toName");
            if (t.id >= FIRST_ID) {
                out.trips.add(t);
                out.next = Math.max(out.next, t.id + 1);
            }
        }
        final CompoundTag porches = tag.getCompound("porch");
        for (final String key : porches.getAllKeys()) {
            final List<ItemStack> stacks = readStacks(porches.getList(key, Tag.TAG_COMPOUND), provider);
            if (!stacks.isEmpty()) {
                out.porch.put(key, stacks);
            }
        }
        final CompoundTag standing = tag.getCompound("standingAt");
        for (final String key : standing.getAllKeys()) {
            out.standingAt.put(key, standing.getLong(key));
        }
        return out;
    }
}
