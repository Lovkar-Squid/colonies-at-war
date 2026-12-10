package me.lovkar.war.campaign;

import com.minecolonies.api.colony.IColony;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.BuilderRequests;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Standing;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * What allies do for each other with their Caravan Posts: trade, ask, and help each other's builders.
 *
 * <p><b>A trade</b> is two loads that cross: Oakford gives 32 iron, Millbrook gives 32 bread. Once
 * Millbrook accepts, each post gets a line on its manifest and the couriers gather it as they gather
 * any load. A half that is complete is taken out of its post into the trade's keeping - packed - so
 * nobody can quietly take it back while waiting for the other side. When both halves are packed each
 * becomes a caravan as soon as its post has a carter free; from then on neither side can call it off.
 * Until then either may, or it runs out after {@code tradeHours}, and whatever was packed goes home to
 * its own post.</p>
 *
 * <p><b>An ask</b> is one-sided: Oakford asks Millbrook for 32 bread. If Millbrook takes it on, its
 * post gets the line and the caravan goes by itself when the goods are in - so an ally who accepted
 * and logged off still delivers.</p>
 *
 * <p><b>Help</b> is an ask that a builder made: a builder's waiting request is passed to every ally at
 * once, the first to take it on sends it, and it goes straight into the builder's hut
 * ({@link BuilderRequests}).</p>
 *
 * <p>All of it is between allies only, and never while either has given notice: the next look of the
 * clock calls off whatever is still open between a pair that has stopped being allies, with the
 * goods sent home. Caravans already on the road finish. Ids count up from 1 and are shared by trades
 * and asks, so "{@code /caravan asks accept 7}" can only mean one thing.</p>
 */
public final class Market extends SavedData {

    public static final String NAME = "colonies_at_war_market";

    /** Purposes, as the bay lines and the trips carry them. */
    public static final String TRADE = "trade";
    public static final String ASK = "ask";
    public static final String HELP = "help";
    /** An ask's kind: plain goods, or a builder's request. */
    public static final String GOODS = "goods";

    /** A trade's states. */
    public static final String OFFERED = "offered";
    public static final String ACCEPTED = "accepted";
    public static final String DONE = "done";
    public static final String CANCELLED = "cancelled";
    /** An ask's states: open, accepted, done and cancelled, and these two. */
    public static final String OPEN = "open";
    public static final String SENT = "sent";
    public static final String EXPIRED = "expired";

    /** The most items one side of a trade, or an ask, may be for. */
    public static final int MOST_ITEMS = 4096;
    private static final int EVERY = 20;
    private static final int SLOW = 600;
    /** Finished dealings stay listed for this long, then are forgotten. */
    private static final long KEEP_DONE = 24L * WarConfig.HOUR;

    public static final SavedData.Factory<Market> FACTORY = new SavedData.Factory<>(Market::new, Market::read);

    /** Two loads that cross: A gives {@code give} of {@code giveKind} to B, B gives {@code want} of {@code wantKind} to A. */
    public static final class Trade {
        public long id;
        public int a;
        public int b;
        public ItemStack giveKind = ItemStack.EMPTY;
        public int give;
        public ItemStack wantKind = ItemStack.EMPTY;
        public int want;
        public String state = OFFERED;
        /** When the offer, or once accepted the packing, runs out (the alliance clock). */
        public long until;
        /** A's half and B's half, packed and waiting: only here between packing and the caravan. */
        public List<ItemStack> stagedA = new ArrayList<>();
        public List<ItemStack> stagedB = new ArrayList<>();
        public boolean packedA;
        public boolean packedB;
        /** 1 once A's half has arrived (or come home), 2 for B's, 3 for both: then it is done. */
        public int landed;
        /** When it was done or called off; finished trades are forgotten a day later. */
        public long closed;
        public String aName = "";
        public String bName = "";

        public boolean open() {
            return OFFERED.equals(state) || ACCEPTED.equals(state);
        }

        public boolean bothPacked() {
            return packedA && packedB;
        }

        public boolean involves(final int colony) {
            return a == colony || b == colony;
        }

        /** Whether this colony's half is packed. */
        public boolean packed(final int colony) {
            return colony == a ? packedA : packedB;
        }

        /** Whether this colony's half is on its way: packed, and out of the trade's keeping. */
        public boolean sent(final int colony) {
            return colony == a ? packedA && stagedA.isEmpty() : packedB && stagedB.isEmpty();
        }

        public String other(final int colony) {
            return colony == a ? bName : aName;
        }

        public int otherId(final int colony) {
            return colony == a ? b : a;
        }
    }

    /** An ask for goods, or a builder's request passed to the allies (then {@code to} is 0 until one takes it). */
    public static final class Ask {
        public long id;
        public int from;
        public int to;
        public String kind = GOODS;
        public ItemStack item = ItemStack.EMPTY;
        public int count;
        /** For help: the builder's hut, as a long, and the request's token. */
        public long builder;
        public String token = "";
        public String state = OPEN;
        /** Who took it on, or 0. */
        public int by;
        public long until;
        public long closed;
        public String fromName = "";
        /** The ally asked, for an ask; for a call for help every ally it was passed to, joined by {@code \u001f}. */
        public String toName = "";
        public String byName = "";
        /** For help: whose request it is, "Bob". */
        public String who = "";

        public boolean help() {
            return HELP.equals(kind);
        }

        /** Open, accepted or on the road: it counts against the asker's limit. */
        public boolean active() {
            return OPEN.equals(state) || ACCEPTED.equals(state) || SENT.equals(state);
        }

        /** Open or accepted: it may still be called off. */
        public boolean waiting() {
            return OPEN.equals(state) || ACCEPTED.equals(state);
        }

        /** The purpose the line and the trip carry. */
        public String purpose() {
            return help() ? HELP : ASK;
        }
    }

    /** What an order did: the id it made or touched, or the reason it was refused; {@code names} for the answer. */
    public record Done(long id, String reason, String names) {
        static Done no(final String reason) {
            return new Done(0L, reason, "");
        }
    }

    private long next = 1L;
    private final List<Trade> trades = new ArrayList<>();
    private final List<Ask> asks = new ArrayList<>();

    // ------------------------------------------------------------------ the data

    public static Market of(final MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    private static Market of(final ServerLevel level) {
        return of(level.getServer());
    }

    private static long now(final ServerLevel level) {
        return Standing.now(level);
    }

    private static long hours(final int hours) {
        return hours * WarConfig.HOUR;
    }

    /** "32 Iron Ingot", for letters and answers. */
    public static String goods(final ItemStack kind, final int count) {
        return count + " " + (kind == null || kind.isEmpty() ? "?" : kind.getHoverName().getString());
    }

    /** What a market caravan brought, for its letters: "32 Bread" (one kind, as every dealing carries), or a short list. */
    static String what(final List<ItemStack> goods) {
        final java.util.Map<String, Integer> kinds = new java.util.LinkedHashMap<>();
        for (final ItemStack stack : goods) {
            if (stack != null && !stack.isEmpty()) {
                kinds.merge(stack.getHoverName().getString(), stack.getCount(), Integer::sum);
            }
        }
        if (kinds.isEmpty()) {
            return Plunder.describe(goods);
        }
        final List<String> parts = new ArrayList<>();
        for (final java.util.Map.Entry<String, Integer> kind : kinds.entrySet()) {
            if (parts.size() == 4) {
                parts.add("...");
                break;
            }
            parts.add(kind.getValue() + " " + kind.getKey());
        }
        return String.join(", ", parts);
    }

    /**
     * "Millbrook", "Millbrook and Farrow", "Millbrook, Ashgrove and Farrow", as a letter argument: the "and" is
     * the lang key {@code market.and} with the two halves (as {@link Terms#reason} writes it), which
     * {@code Letters.word} reads when the letter is read, so it translates; one name stays plain text.
     */
    static String inWords(final List<String> names) {
        if (names.size() <= 1) {
            return names.isEmpty() ? "" : names.get(0);
        }
        return Terms.reason("com.colonies_at_war.market.and", String.join(", ", names.subList(0, names.size() - 1)),
                names.get(names.size() - 1));
    }

    private static String nameOf(final ServerLevel level, final int id) {
        final IColony c = Standing.colony(level, id);
        return c == null ? "colony " + id : c.getName();
    }

    private static ServerLevel levelOf(final MinecraftServer server, final int colony) {
        final IColony c = Standing.colony(server.overworld(), colony);
        return c != null && c.getWorld() instanceof ServerLevel level ? level : server.overworld();
    }

    public Trade trade(final long id) {
        for (final Trade t : trades) {
            if (t.id == id) {
                return t;
            }
        }
        return null;
    }

    public Ask ask(final long id) {
        for (final Ask a : asks) {
            if (a.id == id) {
                return a;
            }
        }
        return null;
    }

    /** Every trade this colony is in, oldest first, as kept (do not change them). */
    public static List<Trade> tradesOf(final MinecraftServer server, final int colony) {
        final List<Trade> out = new ArrayList<>();
        for (final Trade t : of(server).trades) {
            if (t.involves(colony)) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * Every ask this colony made, every ask made of it, and every call for help it may answer or has
     * taken on, oldest first, as kept. An ally's call for help another ally has taken stays in the
     * list until it arrives, so the window can say "taken by Millbrook".
     */
    public static List<Ask> asksOf(final ServerLevel level, final IColony colony) {
        final List<Ask> out = new ArrayList<>();
        final int id = colony.getID();
        for (final Ask a : of(level).asks) {
            if (a.from == id || a.to == id || a.by == id
                    || a.help() && a.active() && Standing.allied(colony, a.from) && !Standing.inNotice(colony, a.from)) {
                out.add(a);
            }
        }
        return out;
    }

    /** The asker's active asks and calls for help: what the {@code asksOpen} limit counts. */
    private int activeAsksOf(final int colony) {
        int n = 0;
        for (final Ask a : asks) {
            if (a.from == colony && a.active()) {
                n++;
            }
        }
        return n;
    }

    private int openTradesBetween(final int one, final int two) {
        int n = 0;
        for (final Trade t : trades) {
            if (t.open() && t.involves(one) && t.involves(two)) {
                n++;
            }
        }
        return n;
    }

    /** The open dealings between two colonies: what the Allies tab counts. */
    public static int openBetween(final MinecraftServer server, final int one, final int two) {
        final Market data = of(server);
        int n = data.openTradesBetween(one, two);
        for (final Ask a : data.asks) {
            if (a.waiting() || SENT.equals(a.state)) {
                final int other = a.to != 0 ? a.to : a.by;
                if (a.from == one && other == two || a.from == two && other == one) {
                    n++;
                }
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ the rules

    /**
     * Why {@code mine} may not deal with colony {@code theirs} - trade, ask, help - or null when it
     * may: caravans on, a colony that exists, not itself, the same dimension, allied, no notice.
     */
    public static String cannotDeal(final ServerLevel level, final IColony mine, final int theirs) {
        if (!WarConfig.caravans()) {
            return Terms.reason("com.colonies_at_war.caravan.no.off");
        }
        if (mine == null) {
            return Terms.reason("com.colonies_at_war.caravan.stand_in_colony");
        }
        final IColony them = Standing.colony(level, theirs);
        if (them == null) {
            return Terms.reason("com.colonies_at_war.caravan.no.such", theirs);
        }
        if (theirs == mine.getID()) {
            return Terms.reason("com.colonies_at_war.market.no.self");
        }
        if (!them.getDimension().equals(mine.getDimension())) {
            return Terms.reason("com.colonies_at_war.caravan.no.dimension", them.getName());
        }
        if (!Standing.allied(mine, theirs)) {
            return Terms.reason("com.colonies_at_war.market.no.not_ally", them.getName());
        }
        if (Standing.inNotice(mine, theirs)) {
            return Terms.reason("com.colonies_at_war.market.no.notice", them.getName());
        }
        return null;
    }

    /** A colony's built Caravan Post, or null. */
    private static BuildingCaravanPost postOf(final IColony colony) {
        final BuildingCaravanPost post = colony == null ? null : BuildingCaravanPost.of(colony);
        return post != null && post.getBuildingLevel() > 0 ? post : null;
    }

    /** Why a load of this size could not go in one caravan of that post, or null. */
    private static String tooBig(final BuildingCaravanPost post, final ItemStack kind, final int count, final boolean ours,
                                 final String whose) {
        final int cap = BuildingCaravanPost.stacks(post);
        if (CaravanBayModule.stacksOf(kind, count) <= cap) {
            return null;
        }
        return ours ? Terms.reason("com.colonies_at_war.market.no.too_big", goods(kind, count), cap)
                : Terms.reason("com.colonies_at_war.market.no.too_big_theirs", goods(kind, count), whose, cap);
    }

    private static String badGoods(final ItemStack kind, final int count) {
        if (kind == null || kind.isEmpty()) {
            return Terms.reason("com.colonies_at_war.caravan.no.item");
        }
        if (count <= 0 || count > MOST_ITEMS) {
            return Terms.reason("com.colonies_at_war.market.no.count", MOST_ITEMS);
        }
        return null;
    }

    /** A letter for the record only: the side that did it already has its answer on screen. */
    private static void letter(final ServerLevel level, final int colony, final int other, final String key, final Object... args) {
        Letters.write(level, colony, other, key, false, args);
    }

    /** A letter and, for managers who are online, a message. */
    private static void tell(final ServerLevel level, final int colony, final int other, final String key, final boolean important,
                             final Object... args) {
        Caravans.notify(level, Standing.colony(level, colony), colony, other, key, important, args);
    }

    // ------------------------------------------------------------------ trades

    /**
     * {@code mine} offers {@code give} of {@code giveKind} for {@code want} of {@code wantKind}.
     * Refused unless they are allies with no notice running, the pair has fewer than
     * {@code tradesPerPair} open, and the give fits one of mine's caravans.
     */
    public static Done offerTrade(final ServerLevel level, final IColony mine, final int theirs, final ItemStack giveKind,
                                  final int give, final ItemStack wantKind, final int want) {
        String no = cannotDeal(level, mine, theirs);
        if (no == null) {
            no = badGoods(giveKind, give);
        }
        if (no == null) {
            no = badGoods(wantKind, want);
        }
        if (no != null) {
            return Done.no(no);
        }
        final IColony them = Standing.colony(level, theirs);
        final BuildingCaravanPost post = postOf(mine);
        if (post == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        no = tooBig(post, giveKind, give, true, "");
        if (no != null) {
            return Done.no(no);
        }
        final Market data = of(level);
        if (data.openTradesBetween(mine.getID(), theirs) >= WarConfig.tradesPerPair()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.trades", WarConfig.tradesPerPair(), them.getName()));
        }
        final Trade t = new Trade();
        t.id = data.next++;
        t.a = mine.getID();
        t.b = theirs;
        t.giveKind = giveKind.copyWithCount(1);
        t.give = give;
        t.wantKind = wantKind.copyWithCount(1);
        t.want = want;
        t.state = OFFERED;
        t.until = now(level) + hours(WarConfig.tradeHours());
        t.aName = mine.getName();
        t.bName = them.getName();
        data.trades.add(t);
        data.setDirty();
        tell(level, theirs, t.a, "com.colonies_at_war.market.letter.trade_offered", true, t.aName, goods(t.giveKind, give),
                goods(t.wantKind, want), WarConfig.tradeHours(), t.id);
        letter(level, t.a, theirs, "com.colonies_at_war.market.letter.trade_offer_sent", t.bName, goods(t.giveKind, give),
                goods(t.wantKind, want), WarConfig.tradeHours());
        touch(mine);
        touch(them);
        Warfare.LOGGER.info("[market] trade #{} offered: {} gives {} for {}'s {}", t.id, t.aName, goods(t.giveKind, give),
                t.bName, goods(t.wantKind, want));
        return new Done(t.id, null, t.bName);
    }

    /** {@code mine} - the side the offer was made to - accepts trade {@code id}: both posts get their line. */
    public static Done acceptTrade(final ServerLevel level, final IColony mine, final long id) {
        final Market data = of(level);
        final Trade t = data.trade(id);
        if (t == null || mine == null || !t.involves(mine.getID())) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.trade", id));
        }
        if (t.a == mine.getID()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.own_trade", t.bName));
        }
        if (!OFFERED.equals(t.state)) {
            return Done.no(Terms.reason(ACCEPTED.equals(t.state) ? "com.colonies_at_war.market.no.trade_accepted"
                    : "com.colonies_at_war.market.no.trade_over", id));
        }
        String no = cannotDeal(level, mine, t.a);
        if (no != null) {
            return Done.no(no);
        }
        final BuildingCaravanPost ours = postOf(mine);
        if (ours == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        no = tooBig(ours, t.wantKind, t.want, true, "");
        if (no != null) {
            return Done.no(no);
        }
        final IColony them = Standing.colony(level, t.a);
        final BuildingCaravanPost theirs = postOf(them);
        if (theirs == null) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.their_post", t.aName));
        }
        no = tooBig(theirs, t.giveKind, t.give, false, t.aName);
        if (no != null) {
            return Done.no(no);
        }
        final CaravanBayModule theirBay = CaravanBayModule.of(theirs);
        final CaravanBayModule ourBay = CaravanBayModule.of(ours);
        if (theirBay == null || ourBay == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        no = theirBay.addMarket(t.b, t.giveKind, t.give, TRADE, t.id);
        if (no != null) {
            return Done.no(no);
        }
        no = ourBay.addMarket(t.a, t.wantKind, t.want, TRADE, t.id);
        if (no != null) {
            theirBay.drop(TRADE, t.id);
            return Done.no(no);
        }
        t.state = ACCEPTED;
        t.until = now(level) + hours(WarConfig.tradeHours());
        data.setDirty();
        tell(level, t.a, t.b, "com.colonies_at_war.market.letter.trade_accepted", true, t.bName, goods(t.giveKind, t.give),
                goods(t.wantKind, t.want), WarConfig.tradeHours());
        letter(level, t.b, t.a, "com.colonies_at_war.market.letter.trade_you_accepted", t.aName, goods(t.wantKind, t.want),
                goods(t.giveKind, t.give), WarConfig.tradeHours());
        touch(mine);
        touch(them);
        Warfare.LOGGER.info("[market] trade #{} accepted by {}: both posts are gathering", t.id, t.bName);
        return new Done(t.id, null, t.aName);
    }

    /** Either side calls trade {@code id} off - not once both halves are packed. Packed goods go home. */
    public static Done cancelTrade(final ServerLevel level, final IColony mine, final long id) {
        final Market data = of(level);
        final Trade t = data.trade(id);
        if (t == null || mine == null || !t.involves(mine.getID())) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.trade", id));
        }
        if (!t.open()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.trade_over", id));
        }
        if (t.bothPacked()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.packed", t.other(mine.getID())));
        }
        data.endTrade(level, t, "com.colonies_at_war.market.letter.trade_cancelled", mine.getName());
        return new Done(t.id, null, t.other(mine.getID()));
    }

    /**
     * The end of a trade that did not happen: the lines torn up in both bays, whatever was packed
     * back to its own post (or that post's porch; with the post gone, into the warehouse), and a letter
     * to both sides.
     */
    private void endTrade(final ServerLevel level, final Trade t, final String key, final String why) {
        final MinecraftServer server = level.getServer();
        final IColony a = Standing.colony(level, t.a);
        final IColony b = Standing.colony(level, t.b);
        dropLines(a, TRADE, t.id);
        dropLines(b, TRADE, t.id);
        final int backA = Plunder.count(t.stagedA);
        final int backB = Plunder.count(t.stagedB);
        final int whereA = home(levelOf(server, t.a), a, t.a, t.stagedA);
        final int whereB = home(levelOf(server, t.b), b, t.b, t.stagedB);
        t.stagedA = new ArrayList<>();
        t.stagedB = new ArrayList<>();
        t.packedA = false;
        t.packedB = false;
        t.state = CANCELLED;
        t.closed = now(level);
        setDirty();
        // each side reads the deal its own way round: what it gives, then what it gets
        // "32 Iron Ingot for 32 Bread" is the key market.deal with its two halves, as inWords keeps its "and"
        tell(level, t.a, t.b, key, false, t.bName, Terms.reason("com.colonies_at_war.market.deal", goods(t.giveKind, t.give),
                goods(t.wantKind, t.want)), why);
        tell(level, t.b, t.a, key, false, t.aName, Terms.reason("com.colonies_at_war.market.deal", goods(t.wantKind, t.want),
                goods(t.giveKind, t.give)), why);
        returned(level, t.a, t.b, backA, whereA);
        returned(level, t.b, t.a, backB, whereB);
        touch(a);
        touch(b);
        Warfare.LOGGER.info("[market] trade #{} between {} and {} is off ({}): {} item(s) back to {}, {} to {}", t.id, t.aName,
                t.bName, why, backA, t.aName, backB, t.bName);
    }

    /**
     * A packed half goes home: back into its own post (or onto its porch), as the plan says - but a colony whose
     * post is torn down has no post to take it, so it goes the way every return goes, into the warehouse, else
     * the porch. 0: the warehouse, 1: the post, 2: some of it waits on the porch.
     */
    private static int home(final ServerLevel level, final IColony colony, final int id, final List<ItemStack> goods) {
        if (goods == null || goods.isEmpty()) {
            return 1;
        }
        if (colony != null && postOf(colony) == null) {
            return Caravans.store(level, colony, id, goods);
        }
        return Caravans.backToPost(level, colony, id, goods) ? 1 : 2;
    }

    /** The letter that says where returned goods went, when there were any. */
    private static void returned(final ServerLevel level, final int colony, final int other, final int items, final int where) {
        if (items <= 0) {
            return;
        }
        letter(level, colony, other, switch (where) {
            case 2 -> "com.colonies_at_war.market.letter.returned_porch";
            case 1 -> "com.colonies_at_war.market.letter.returned";
            default -> "com.colonies_at_war.market.letter.returned_warehouse";
        }, items);
    }

    private static void dropLines(final IColony colony, final String purpose, final long ref) {
        final BuildingCaravanPost post = colony == null ? null : BuildingCaravanPost.of(colony);
        final CaravanBayModule bay = CaravanBayModule.of(post);
        if (bay != null) {
            bay.drop(purpose, ref);
        }
    }

    // ------------------------------------------------------------------ asks

    /** {@code mine} asks ally {@code theirs} for {@code count} of {@code kind}. */
    public static Done ask(final ServerLevel level, final IColony mine, final int theirs, final ItemStack kind, final int count) {
        String no = cannotDeal(level, mine, theirs);
        if (no == null) {
            no = badGoods(kind, count);
        }
        if (no != null) {
            return Done.no(no);
        }
        final IColony them = Standing.colony(level, theirs);
        final BuildingCaravanPost post = postOf(them);
        if (post == null) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.their_post", them.getName()));
        }
        no = tooBig(post, kind, count, false, them.getName());
        if (no != null) {
            return Done.no(no);
        }
        final Market data = of(level);
        if (data.activeAsksOf(mine.getID()) >= WarConfig.asksOpen()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.asks", WarConfig.asksOpen()));
        }
        final Ask a = new Ask();
        a.id = data.next++;
        a.from = mine.getID();
        a.to = theirs;
        a.kind = GOODS;
        a.item = kind.copyWithCount(1);
        a.count = count;
        a.state = OPEN;
        a.until = now(level) + hours(WarConfig.askHours());
        a.fromName = mine.getName();
        a.toName = them.getName();
        data.asks.add(a);
        data.setDirty();
        tell(level, theirs, a.from, "com.colonies_at_war.market.letter.ask_received", true, a.fromName, goods(a.item, count),
                WarConfig.askHours(), a.id);
        letter(level, a.from, theirs, "com.colonies_at_war.market.letter.ask_sent", them.getName(), goods(a.item, count),
                WarConfig.askHours());
        touch(mine);
        touch(them);
        Warfare.LOGGER.info("[market] ask #{}: {} asks {} for {}", a.id, a.fromName, them.getName(), goods(a.item, count));
        return new Done(a.id, null, them.getName());
    }

    /**
     * {@code mine} passes builder request {@code which} to its allies: every ally with no notice
     * running gets a letter, and the first to take it on sends it.
     */
    public static Done postHelp(final ServerLevel level, final IColony mine, final BuilderRequests.Open which) {
        if (!WarConfig.caravans()) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.off"));
        }
        if (mine == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.stand_in_colony"));
        }
        final Market data = of(level);
        for (final Ask a : data.asks) {
            if (a.help() && a.active() && a.from == mine.getID() && a.token.equals(which.token())) {
                return Done.no(Terms.reason("com.colonies_at_war.market.no.asked", goods(which.item(), which.count())));
            }
        }
        if (data.activeAsksOf(mine.getID()) >= WarConfig.asksOpen()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.asks", WarConfig.asksOpen()));
        }
        final List<Integer> allies = new ArrayList<>();
        for (final int ally : Standing.alliesOf(mine)) {
            if (!Standing.inNotice(mine, ally) && Standing.colony(level, ally) != null) {
                allies.add(ally);
            }
        }
        if (allies.isEmpty()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.allies"));
        }
        final Ask a = new Ask();
        a.id = data.next++;
        a.from = mine.getID();
        a.to = 0;
        a.kind = HELP;
        a.item = which.item().copyWithCount(1);
        a.count = which.count();
        a.builder = which.builder().asLong();
        a.token = which.token();
        a.who = which.who();
        a.state = OPEN;
        a.until = now(level) + hours(WarConfig.askHours());
        a.fromName = mine.getName();
        data.asks.add(a);
        data.setDirty();
        final List<String> names = new ArrayList<>();
        for (final int ally : allies) {
            names.add(nameOf(level, ally));
            tell(level, ally, a.from, "com.colonies_at_war.market.letter.help_posted", true, a.fromName, goods(a.item, a.count),
                    a.who, WarConfig.askHours(), a.id);
            touch(Standing.colony(level, ally));
        }
        a.toName = String.join("\u001f", names);
        letter(level, a.from, 0, "com.colonies_at_war.market.letter.help_sent", goods(a.item, a.count), a.who, inWords(names));
        touch(mine);
        Warfare.LOGGER.info("[market] help #{}: {} passes {}'s request for {} to {}", a.id, a.fromName, a.who,
                goods(a.item, a.count), names);
        return new Done(a.id, null, String.join("\u001f", names));
    }

    /**
     * {@code mine} takes on ask or call for help {@code id}: its post gets the line, and the caravan
     * goes by itself once the goods are in.
     */
    public static Done acceptAsk(final ServerLevel level, final IColony mine, final long id, final boolean help) {
        final Market data = of(level);
        final Ask a = data.ask(id);
        if (a == null || mine == null || a.help() != help) {
            return Done.no(Terms.reason(help ? "com.colonies_at_war.market.no.help" : "com.colonies_at_war.market.no.ask", id));
        }
        if (a.from == mine.getID()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.own_ask"));
        }
        if (!a.help() && a.to != mine.getID()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.ask", id));
        }
        if (!OPEN.equals(a.state)) {
            if (a.active() && a.by != 0) {
                return Done.no(Terms.reason("com.colonies_at_war.market.no.taken", a.byName));
            }
            return Done.no(Terms.reason("com.colonies_at_war.market.no.ask_over", id));
        }
        String no = cannotDeal(level, mine, a.from);
        if (no != null) {
            return Done.no(no);
        }
        final BuildingCaravanPost post = postOf(mine);
        if (post == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        no = tooBig(post, a.item, a.count, true, "");
        if (no != null) {
            return Done.no(no);
        }
        final CaravanBayModule bay = CaravanBayModule.of(post);
        if (bay == null) {
            return Done.no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        no = bay.addMarket(a.from, a.item, a.count, a.purpose(), a.id);
        if (no != null) {
            return Done.no(no);
        }
        a.state = ACCEPTED;
        a.by = mine.getID();
        a.byName = mine.getName();
        a.until = now(level) + hours(WarConfig.askHours());
        data.setDirty();
        if (a.help()) {
            tell(level, a.from, a.by, "com.colonies_at_war.market.letter.help_taken", true, a.byName, goods(a.item, a.count), a.who);
            letter(level, a.by, a.from, "com.colonies_at_war.market.letter.help_you_took", a.fromName, goods(a.item, a.count), a.who);
        } else {
            tell(level, a.from, a.by, "com.colonies_at_war.market.letter.ask_accepted", true, a.byName, goods(a.item, a.count));
            letter(level, a.by, a.from, "com.colonies_at_war.market.letter.ask_you_accepted", a.fromName, goods(a.item, a.count));
        }
        touch(mine);
        touch(Standing.colony(level, a.from));
        touchHelpers(level, a);
        Warfare.LOGGER.info("[market] {} #{} taken on by {}: {} for {}", a.kind, a.id, a.byName, goods(a.item, a.count), a.fromName);
        return new Done(a.id, null, a.fromName);
    }

    /**
     * Ask or help {@code id} called off. The asker ends it; the ally who took it on gives it up -
     * an ask is then over, a call for help is open to the other allies again. Not once it is on the road.
     */
    public static Done cancelAsk(final ServerLevel level, final IColony mine, final long id, final boolean help) {
        final Market data = of(level);
        final Ask a = data.ask(id);
        if (a == null || mine == null || a.help() != help || a.from != mine.getID() && a.by != mine.getID() && a.to != mine.getID()) {
            return Done.no(Terms.reason(help ? "com.colonies_at_war.market.no.help" : "com.colonies_at_war.market.no.ask", id));
        }
        if (SENT.equals(a.state)) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.on_road", goods(a.item, a.count)));
        }
        if (!a.waiting()) {
            return Done.no(Terms.reason("com.colonies_at_war.market.no.ask_over", id));
        }
        if (a.from == mine.getID()) {
            data.endAsk(level, a, CANCELLED, a.help() ? "com.colonies_at_war.market.letter.help_cancelled"
                    : "com.colonies_at_war.market.letter.ask_cancelled", mine.getName());
            return new Done(a.id, null, a.by != 0 ? a.byName : nameOf(level, a.to));
        }
        if (a.help() && a.by == mine.getID()) {
            dropLines(mine, HELP, a.id);
            final String gaveUp = a.byName;
            a.state = OPEN;
            a.by = 0;
            a.byName = "";
            a.until = now(level) + hours(WarConfig.askHours());
            data.setDirty();
            tell(level, a.from, mine.getID(), "com.colonies_at_war.market.letter.help_given_up", true, gaveUp, goods(a.item, a.count), a.who);
            touch(mine);
            touch(Standing.colony(level, a.from));
            touchHelpers(level, a);
            Warfare.LOGGER.info("[market] help #{}: {} gave it up; open to {}'s allies again", a.id, gaveUp, a.fromName);
            return new Done(a.id, null, a.fromName);
        }
        if (!a.help()) {
            data.endAsk(level, a, CANCELLED, "com.colonies_at_war.market.letter.ask_cancelled", mine.getName());
            return new Done(a.id, null, a.fromName);
        }
        return Done.no(Terms.reason("com.colonies_at_war.market.no.help", id));
    }

    /** An ask or a call for help that will not be sent: its line torn up, a letter to both sides. */
    private void endAsk(final ServerLevel level, final Ask a, final String state, final String key, final String why) {
        final int other = a.by != 0 ? a.by : a.to;
        if (a.by != 0) {
            dropLines(Standing.colony(level, a.by), a.purpose(), a.id);
        }
        a.state = state;
        a.closed = now(level);
        setDirty();
        final String what = goods(a.item, a.count);
        tell(level, a.from, other, key, false, other == 0 ? "-" : nameOf(level, other), what, why);
        if (other != 0) {
            tell(level, other, a.from, key, false, a.fromName, what, why);
        }
        touch(Standing.colony(level, a.from));
        touch(Standing.colony(level, other));
        touchHelpers(level, a);
        Warfare.LOGGER.info("[market] {} #{} from {} for {} is {} ({})", a.kind, a.id, a.fromName, what, state, why);
    }

    // ------------------------------------------------------------------ the bay: packing and sending

    /**
     * A post's bay, every colony tick while it is loaded: a trade line that is complete is packed
     * into the trade's keeping; an ask or help line that is complete goes as a caravan if a carter
     * is free. Lines whose dealing is over are torn up.
     */
    public static void bayTick(final ServerLevel level, final IColony colony, final BuildingCaravanPost post, final CaravanBayModule bay) {
        final Market data = of(level);
        for (final CaravanBayModule.Line line : bay.lines()) {
            if (Caravans.SEND.equals(line.purpose)) {
                continue;
            }
            try {
                if (TRADE.equals(line.purpose)) {
                    data.packTrade(level, colony, bay, line);
                } else if (ASK.equals(line.purpose) || HELP.equals(line.purpose)) {
                    data.sendAsk(level, colony, post, bay, line);
                } else {
                    bay.drop(line.purpose, line.ref);
                }
            } catch (final Throwable t) {
                Warfare.LOGGER.warn("[market] {} line #{} at {} could not move on: {}", line.purpose, line.ref, colony.getName(), t.toString());
            }
        }
    }

    private void packTrade(final ServerLevel level, final IColony colony, final CaravanBayModule bay, final CaravanBayModule.Line line) {
        final Trade t = trade(line.ref);
        final int me = colony.getID();
        if (t == null || !ACCEPTED.equals(t.state) || !t.involves(me) || t.packed(me)) {
            bay.drop(TRADE, line.ref);
            return;
        }
        if (bay.loaded(line) < line.count) {
            return;
        }
        final List<ItemStack> goods = bay.takeLine(line);
        if (goods.isEmpty()) {
            return;
        }
        if (me == t.a) {
            t.stagedA = goods;
            t.packedA = true;
        } else {
            t.stagedB = goods;
            t.packedB = true;
        }
        setDirty();
        final int other = t.otherId(me);
        final String ours = me == t.a ? goods(t.giveKind, t.give) : goods(t.wantKind, t.want);
        if (t.bothPacked()) {
            tell(level, other, me, "com.colonies_at_war.market.letter.trade_both_packed", false, colony.getName(), t.id);
            letter(level, me, other, "com.colonies_at_war.market.letter.trade_both_packed", t.other(me), t.id);
        } else {
            tell(level, other, me, "com.colonies_at_war.market.letter.trade_packed", false, colony.getName(), ours, t.id);
        }
        touch(colony);
        touch(Standing.colony(level, other));
        Warfare.LOGGER.info("[market] trade #{}: {} packed its half ({}){}", t.id, colony.getName(), ours,
                t.bothPacked() ? " - both halves packed" : ", waiting for " + t.other(me));
    }

    private void sendAsk(final ServerLevel level, final IColony colony, final BuildingCaravanPost post, final CaravanBayModule bay,
                         final CaravanBayModule.Line line) {
        final Ask a = ask(line.ref);
        if (a == null || !ACCEPTED.equals(a.state) || a.by != colony.getID()) {
            bay.drop(line.purpose, line.ref);
            return;
        }
        if (bay.loaded(line) < line.count) {
            return;
        }
        // a small load goes by the loft's bird when there is one home that takes it ("helpByBird"); the rest waits for a carter
        final String bird = Caravans.birdFor(level, colony, post, a.from, line.kind, line.count);
        if (bird == null && Caravans.cannotDispatch(level, colony, post, a.from) != null) {
            return;                                    // no carter free yet: next tick
        }
        final List<ItemStack> goods = bay.takeLine(line);
        if (goods.isEmpty()) {
            return;
        }
        final Caravans.Sent sent = bird != null
                ? Caravans.dispatchBird(level, colony, post, a.from, bird, goods, a.purpose(), a.id)
                : Caravans.dispatch(level, colony, post, a.from, goods, a.purpose(), a.id);
        if (sent.trip() == null) {
            Caravans.backToPost(level, colony, colony.getID(), goods);
            bay.addMarket(a.from, a.item, a.count, a.purpose(), a.id);
            Warfare.LOGGER.info("[market] {} #{} could not set out yet: {}", a.kind, a.id, Terms.text(sent.reason()).getString());
            return;
        }
        a.state = SENT;
        setDirty();
        touch(colony);
        touch(Standing.colony(level, a.from));
    }

    /** The server's clock: both-packed trades go as soon as a carter is free; every 30 seconds the slow look. */
    private static int ticks = 0;

    public static void onServerTick(final ServerTickEvent.Post event) {
        if (++ticks % EVERY != 0) {
            return;
        }
        final MinecraftServer server = event.getServer();
        final Market data;
        try {
            data = of(server);
        } catch (final Throwable t) {
            return;
        }
        data.tick(server);
        if (ticks % SLOW == 0) {
            data.slowPass(server);
        }
    }

    /** Every packed half of a trade whose other half is packed too sets out as soon as its post has a carter free. */
    public void tick(final MinecraftServer server) {
        for (final Trade t : new ArrayList<>(trades)) {
            if (!ACCEPTED.equals(t.state) || !t.bothPacked()) {
                continue;
            }
            try {
                final ServerLevel level = levelOf(server, t.a);
                final IColony a = Standing.colony(level, t.a);
                final IColony b = Standing.colony(level, t.b);
                if (a != null && Standing.atWar(a, t.b)) {
                    // packed and then at war: nothing will be let through, so it all goes home
                    endTrade(level, t, "com.colonies_at_war.market.letter.trade_war", "war");
                    continue;
                }
                if (!t.stagedA.isEmpty()) {
                    sendHalf(level, t, a, t.b, true);
                }
                if (!t.stagedB.isEmpty()) {
                    sendHalf(level, t, b, t.a, false);
                }
            } catch (final Throwable e) {
                Warfare.LOGGER.warn("[market] trade #{} could not set out: {}", t.id, e.toString());
            }
        }
    }

    private void sendHalf(final ServerLevel level, final Trade t, final IColony from, final int to, final boolean isA) {
        if (from == null) {
            return;
        }
        final BuildingCaravanPost post = postOf(from);
        if (post == null || Caravans.cannotDispatch(level, from, post, to) != null) {
            return;
        }
        final List<ItemStack> goods = isA ? t.stagedA : t.stagedB;
        final Caravans.Sent sent = Caravans.dispatch(level, from, post, to, new ArrayList<>(goods), TRADE, t.id);
        if (sent.trip() == null) {
            return;
        }
        if (isA) {
            t.stagedA = new ArrayList<>();
        } else {
            t.stagedB = new ArrayList<>();
        }
        setDirty();
        touch(from);
        Warfare.LOGGER.info("[market] trade #{}: {}'s half is on its way", t.id, from.getName());
    }

    /**
     * Every 600 ticks: dealings between colonies that are no longer allies (or have given notice) are
     * called off with their goods sent home, and offers, packing and asks that ran out of time expire.
     * A trade with both halves packed is only ended when it never could go: a colony in it is gone, or
     * a half that has not left has lost its post; a half already on the road is left to arrive. Finished
     * dealings a day old are forgotten.
     */
    public void slowPass(final MinecraftServer server) {
        for (final Trade t : new ArrayList<>(trades)) {
            if (!t.open()) {
                continue;
            }
            try {
                final ServerLevel level = levelOf(server, t.a);
                final IColony a = Standing.colony(level, t.a);
                final IColony b = Standing.colony(level, t.b);
                if (t.bothPacked()) {
                    // nobody may call it off now - but a half that has not left and never can, because its
                    // colony is gone or its post torn down, would be held for ever (whether the other half has
                    // left or not): the trade is off, and every half still here goes home. A half already on
                    // the road finishes its walk.
                    if (a == null || b == null) {
                        endTrade(level, t, "com.colonies_at_war.market.letter.trade_gone", "gone");
                    } else if (!t.stagedA.isEmpty() && postOf(a) == null) {
                        endTrade(level, t, "com.colonies_at_war.market.letter.trade_no_post", t.aName);
                    } else if (!t.stagedB.isEmpty() && postOf(b) == null) {
                        endTrade(level, t, "com.colonies_at_war.market.letter.trade_no_post", t.bName);
                    }
                    continue;
                }
                if (a == null || b == null) {
                    endTrade(level, t, "com.colonies_at_war.market.letter.trade_gone", "gone");
                } else if (!Standing.allied(a, t.b) || Standing.inNotice(a, t.b)) {
                    endTrade(level, t, "com.colonies_at_war.market.letter.trade_alliance", "alliance");
                } else if (now(level) >= t.until) {
                    endTrade(level, t, OFFERED.equals(t.state) ? "com.colonies_at_war.market.letter.trade_offer_expired"
                            : "com.colonies_at_war.market.letter.trade_expired", "time");
                }
            } catch (final Throwable e) {
                Warfare.LOGGER.warn("[market] trade #{} could not be looked at: {}", t.id, e.toString());
            }
        }
        for (final Ask a : new ArrayList<>(asks)) {
            if (!a.waiting()) {
                continue;
            }
            try {
                final ServerLevel level = levelOf(server, a.from);
                final IColony from = Standing.colony(level, a.from);
                final int other = a.by != 0 ? a.by : a.to;
                if (from == null || other != 0 && Standing.colony(level, other) == null) {
                    endAsk(level, a, CANCELLED, a.help() ? "com.colonies_at_war.market.letter.help_alliance"
                            : "com.colonies_at_war.market.letter.ask_alliance", "gone");
                } else if (other != 0 && (!Standing.allied(from, other) || Standing.inNotice(from, other))) {
                    endAsk(level, a, CANCELLED, a.help() ? "com.colonies_at_war.market.letter.help_alliance"
                            : "com.colonies_at_war.market.letter.ask_alliance", "alliance");
                } else if (a.help() && OPEN.equals(a.state) && BuilderRequests.loaded(from, BlockPos.of(a.builder))
                        && BuilderRequests.find(from, BlockPos.of(a.builder), a.token) == null) {
                    endAsk(level, a, CANCELLED, "com.colonies_at_war.market.letter.help_not_needed", "filled");
                } else if (now(level) >= a.until) {
                    endAsk(level, a, EXPIRED, a.help() ? "com.colonies_at_war.market.letter.help_expired"
                            : "com.colonies_at_war.market.letter.ask_expired", "time");
                }
            } catch (final Throwable e) {
                Warfare.LOGGER.warn("[market] ask #{} could not be looked at: {}", a.id, e.toString());
            }
        }
        final long now = Standing.now(server.overworld());
        if (trades.removeIf(t -> !t.open() && t.closed > 0 && now - t.closed > KEEP_DONE)
                | asks.removeIf(a -> !a.active() && a.closed > 0 && now - a.closed > KEEP_DONE)) {
            setDirty();
        }
    }

    // ------------------------------------------------------------------ arrivals

    /**
     * A trade half, an ask or a call for help has reached colony {@code to}: the goods go where
     * they belong - a builder's hut for help, else the warehouse, the post or the porch - and both
     * sides get the letter that fits. Returns where they went as {@link Caravans} counts it
     * (0 warehouse, 1 post, 2 porch; 3 the builder).
     */
    static int deliver(final ServerLevel level, final IColony them, final Caravans.Trip t, final List<ItemStack> goods) {
        final Market data = of(level);
        final String what = what(goods);
        switch (t.purpose) {
            case HELP -> {
                final Ask a = data.ask(t.ref);
                if (a != null && a.help()) {
                    final BuilderRequests.Filled filled = BuilderRequests.fill(level, them, BlockPos.of(a.builder), a.token, goods);
                    final int where = filled.rest().isEmpty() ? 3 : Caravans.store(level, them, t.to, filled.rest());
                    a.state = DONE;
                    a.closed = now(level);
                    data.setDirty();
                    touchHelpers(level, a);
                    if (filled.path() == BuilderRequests.Path.BUILDER) {
                        tell(level, t.to, t.from, "com.colonies_at_war.market.letter.help_in", true, t.fromName, what, a.who);
                        tell(level, t.from, t.to, "com.colonies_at_war.market.letter.help_out", false, t.toName, what, a.who);
                    } else if (filled.path() == BuilderRequests.Path.WAITING) {
                        // the builder still waits, but his hut could not take it now: the couriers carry it on
                        tell(level, t.to, t.from, switch (where) {
                            case 2 -> "com.colonies_at_war.market.letter.help_wait.porch";
                            case 1 -> "com.colonies_at_war.market.letter.help_wait.post";
                            default -> "com.colonies_at_war.market.letter.help_wait.warehouse";
                        }, true, t.fromName, what, a.who);
                        tell(level, t.from, t.to, "com.colonies_at_war.market.letter.help_out_stores", false, t.toName, what, a.who);
                    } else {
                        tell(level, t.to, t.from, switch (where) {
                            case 2 -> "com.colonies_at_war.market.letter.help_gone.porch";
                            case 1 -> "com.colonies_at_war.market.letter.help_gone.post";
                            default -> "com.colonies_at_war.market.letter.help_gone.warehouse";
                        }, true, t.fromName, what, a.who);
                        tell(level, t.from, t.to, "com.colonies_at_war.market.letter.help_out_late", false, t.toName, what, a.who);
                    }
                    Warfare.LOGGER.info("[market] help #{} for {}'s builder {} arrived with {} - path: {} ({} into the builder's hut)",
                            a.id, t.toName, a.who, what, switch (filled.path()) {
                                case BUILDER -> "builder";
                                case WAITING -> "still waiting, the hut out of reach - to the stores";
                                default -> "gone, to the stores";
                            }, filled.given());
                    return filled.path() == BuilderRequests.Path.BUILDER ? 3 : where;
                }
                return plain(level, them, t, goods, what);
            }
            case ASK -> {
                final Ask a = data.ask(t.ref);
                final int where = Caravans.store(level, them, t.to, goods);
                if (a != null) {
                    a.state = DONE;
                    a.closed = now(level);
                    data.setDirty();
                }
                tell(level, t.to, t.from, switch (where) {
                    case 2 -> "com.colonies_at_war.market.letter.ask_in.porch";
                    case 1 -> "com.colonies_at_war.market.letter.ask_in.post";
                    default -> "com.colonies_at_war.market.letter.ask_in.warehouse";
                }, true, t.fromName, what);
                tell(level, t.from, t.to, "com.colonies_at_war.market.letter.ask_out", false, t.toName, what);
                Warfare.LOGGER.info("[market] ask #{}: {} reached {}", t.ref, what, t.toName);
                return where;
            }
            case TRADE -> {
                final Trade tr = data.trade(t.ref);
                final int where = Caravans.store(level, them, t.to, goods);
                tell(level, t.to, t.from, switch (where) {
                    case 2 -> "com.colonies_at_war.market.letter.trade_in.porch";
                    case 1 -> "com.colonies_at_war.market.letter.trade_in.post";
                    default -> "com.colonies_at_war.market.letter.trade_in.warehouse";
                }, true, t.fromName, what);
                tell(level, t.from, t.to, "com.colonies_at_war.market.letter.trade_out", false, t.toName, what);
                if (tr != null) {
                    data.landed(level, tr, t.from);
                }
                Warfare.LOGGER.info("[market] trade #{}: {}'s half reached {} with {}", t.ref, t.fromName, t.toName, what);
                return where;
            }
            default -> {
                return plain(level, them, t, goods, what);
            }
        }
    }

    private static int plain(final ServerLevel level, final IColony them, final Caravans.Trip t, final List<ItemStack> goods,
                             final String what) {
        final int where = Caravans.store(level, them, t.to, goods);
        Warfare.LOGGER.info("[market] {} #{} has no dealing any more; {} went to {}'s stores", t.purpose, t.ref, what, t.toName);
        return where;
    }

    /** One half of a trade has arrived, or come home: when both have, the trade is done. */
    private void landed(final ServerLevel level, final Trade t, final int from) {
        t.landed |= from == t.a ? 1 : 2;
        if (t.landed == 3 && ACCEPTED.equals(t.state)) {
            t.state = DONE;
            t.closed = now(level);
            letter(level, t.a, t.b, "com.colonies_at_war.market.letter.trade_done", t.bName, goods(t.giveKind, t.give),
                    goods(t.wantKind, t.want));
            letter(level, t.b, t.a, "com.colonies_at_war.market.letter.trade_done", t.aName, goods(t.wantKind, t.want),
                    goods(t.giveKind, t.give));
            Warfare.LOGGER.info("[market] trade #{} between {} and {} is done", t.id, t.aName, t.bName);
        }
        setDirty();
    }

    /**
     * A market caravan found no welcome and turned back: its dealing is over, and the goods come home
     * with it. A trade half that turned back means the trade did not happen as agreed: it is called off
     * rather than counted done when the other half lands, and a half still waiting to leave goes home.
     */
    static void turnedBack(final ServerLevel level, final Caravans.Trip t) {
        final Market data = of(level);
        if (TRADE.equals(t.purpose)) {
            final Trade tr = data.trade(t.ref);
            if (tr != null) {
                if (ACCEPTED.equals(tr.state)) {
                    data.endTrade(level, tr, Standing.colony(level, t.to) == null ? "com.colonies_at_war.market.letter.trade_gone"
                            : "com.colonies_at_war.market.letter.trade_war", "turned back");
                }
                data.landed(level, tr, t.from);
            }
        } else {
            final Ask a = data.ask(t.ref);
            if (a != null && a.active()) {
                // both sides get a letter, and their windows are told: the asker was only left with "called off"
                data.endAsk(level, a, CANCELLED, a.help() ? "com.colonies_at_war.market.letter.help_turned_back"
                        : "com.colonies_at_war.market.letter.ask_turned_back", "turned back");
            }
        }
    }

    /** The post's windows are told something changed. */
    private static void touch(final IColony colony) {
        final BuildingCaravanPost post = colony == null ? null : BuildingCaravanPost.of(colony);
        if (post != null) {
            post.markDirty();
        }
    }

    /**
     * A call for help shows on every ally's Deals page: when one takes it, gives it up, or it ends,
     * the others' windows are told too, so nobody is left looking at an Accept that is gone.
     */
    private static void touchHelpers(final ServerLevel level, final Ask a) {
        final IColony from = a.help() ? Standing.colony(level, a.from) : null;
        if (from == null) {
            return;
        }
        for (final int ally : Standing.alliesOf(from)) {
            touch(Standing.colony(level, ally));
        }
    }

    // ------------------------------------------------------------------ saving

    @Override
    public @NotNull CompoundTag save(final @NotNull CompoundTag tag, final HolderLookup.@NotNull Provider provider) {
        tag.putLong("next", next);
        final ListTag tradeList = new ListTag();
        for (final Trade t : trades) {
            final CompoundTag one = new CompoundTag();
            one.putLong("id", t.id);
            one.putInt("a", t.a);
            one.putInt("b", t.b);
            one.put("giveKind", t.giveKind.copyWithCount(1).save(provider));
            one.putInt("give", t.give);
            one.put("wantKind", t.wantKind.copyWithCount(1).save(provider));
            one.putInt("want", t.want);
            one.putString("state", t.state);
            one.putLong("until", t.until);
            one.put("stagedA", saveStacks(t.stagedA, provider));
            one.put("stagedB", saveStacks(t.stagedB, provider));
            one.putByte("packedA", (byte) (t.packedA ? 1 : 0));
            one.putByte("packedB", (byte) (t.packedB ? 1 : 0));
            one.putInt("landed", t.landed);
            one.putLong("closed", t.closed);
            one.putString("aName", t.aName == null ? "" : t.aName);
            one.putString("bName", t.bName == null ? "" : t.bName);
            tradeList.add(one);
        }
        tag.put("trades", tradeList);
        final ListTag askList = new ListTag();
        for (final Ask a : asks) {
            final CompoundTag one = new CompoundTag();
            one.putLong("id", a.id);
            one.putInt("from", a.from);
            one.putInt("to", a.to);
            one.putString("kind", a.kind);
            one.put("item", a.item.copyWithCount(1).save(provider));
            one.putInt("count", a.count);
            one.putLong("builder", a.builder);
            one.putString("token", a.token == null ? "" : a.token);
            one.putString("state", a.state);
            one.putInt("by", a.by);
            one.putLong("until", a.until);
            one.putLong("closed", a.closed);
            one.putString("fromName", a.fromName == null ? "" : a.fromName);
            one.putString("toName", a.toName == null ? "" : a.toName);
            one.putString("byName", a.byName == null ? "" : a.byName);
            one.putString("who", a.who == null ? "" : a.who);
            askList.add(one);
        }
        tag.put("asks", askList);
        return tag;
    }

    /** Never one over its size: a stack of 100 is saved as 64 and 36. */
    private static ListTag saveStacks(final List<ItemStack> stacks, final HolderLookup.Provider provider) {
        final ListTag list = new ListTag();
        for (final ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            final int max = Math.max(1, stack.getMaxStackSize());
            int left = stack.getCount();
            while (left > 0) {
                final int n = Math.min(max, left);
                list.add(stack.copyWithCount(n).save(provider));
                left -= n;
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

    private static String stateOr(final String read, final String fallback, final String... known) {
        for (final String k : known) {
            if (k.equals(read)) {
                return read;
            }
        }
        return fallback;
    }

    private static Market read(final CompoundTag tag, final HolderLookup.Provider provider) {
        final Market out = new Market();
        out.next = Math.max(1L, tag.getLong("next"));
        for (final Tag raw : tag.getList("trades", Tag.TAG_COMPOUND)) {
            final CompoundTag one = (CompoundTag) raw;
            final Trade t = new Trade();
            t.id = one.getLong("id");
            t.a = one.getInt("a");
            t.b = one.getInt("b");
            t.giveKind = ItemStack.parseOptional(provider, one.getCompound("giveKind"));
            t.give = one.getInt("give");
            t.wantKind = ItemStack.parseOptional(provider, one.getCompound("wantKind"));
            t.want = one.getInt("want");
            t.state = stateOr(one.getString("state"), CANCELLED, OFFERED, ACCEPTED, DONE, CANCELLED);
            t.until = one.getLong("until");
            t.stagedA = readStacks(one.getList("stagedA", Tag.TAG_COMPOUND), provider);
            t.stagedB = readStacks(one.getList("stagedB", Tag.TAG_COMPOUND), provider);
            t.packedA = one.getByte("packedA") != 0;
            t.packedB = one.getByte("packedB") != 0;
            t.landed = one.getInt("landed");
            t.closed = one.getLong("closed");
            t.aName = one.getString("aName");
            t.bName = one.getString("bName");
            if (t.id > 0) {
                out.trades.add(t);
                out.next = Math.max(out.next, t.id + 1);
            }
        }
        for (final Tag raw : tag.getList("asks", Tag.TAG_COMPOUND)) {
            final CompoundTag one = (CompoundTag) raw;
            final Ask a = new Ask();
            a.id = one.getLong("id");
            a.from = one.getInt("from");
            a.to = one.getInt("to");
            a.kind = HELP.equals(one.getString("kind")) ? HELP : GOODS;
            a.item = ItemStack.parseOptional(provider, one.getCompound("item"));
            a.count = one.getInt("count");
            a.builder = one.getLong("builder");
            a.token = one.getString("token");
            a.state = stateOr(one.getString("state"), CANCELLED, OPEN, ACCEPTED, SENT, DONE, CANCELLED, EXPIRED);
            a.by = one.getInt("by");
            a.until = one.getLong("until");
            a.closed = one.getLong("closed");
            a.fromName = one.getString("fromName");
            a.toName = one.getString("toName");
            a.byName = one.getString("byName");
            a.who = one.getString("who");
            if (a.id > 0) {
                out.asks.add(a);
                out.next = Math.max(out.next, a.id + 1);
            }
        }
        return out;
    }

    /** Read back from what {@link #save} wrote: for the rig's save check. */
    public static Market readForTests(final CompoundTag tag, final HolderLookup.Provider provider) {
        return read(tag, provider);
    }

    /** Every trade and ask, as kept: for the rig. */
    public List<Trade> tradesForTests() {
        return trades;
    }

    public List<Ask> asksForTests() {
        return asks;
    }
}
