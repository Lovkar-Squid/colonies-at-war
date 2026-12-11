package me.lovkar.war.network;

import me.lovkar.war.Count;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.MessageUtils;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Actor;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuilderRequests;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.CaravanLookModule;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Rights;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.supporters.WagonStyles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the Caravan Post's tabs may ask for. The bay: put goods on the manifest for a neighbour, take
 * them off, tear a neighbour's lines up, send the caravan. The Allies tab: offer, accept, refuse,
 * leave and stay, and mark the letters read. The Market tab: offer, accept and call off a trade, ask
 * an ally for goods, pass a builder's request to the allies, and take on or call off an ask or a call
 * for help. The Guards tab: assign a guard of the colony to the post, or take him off.
 *
 * <p>Every one is checked again here, whatever the window thought: the block must be a Caravan
 * Post, the player must be its colony's owner or an officer ({@link Rights#canAct}) - marking the
 * letters read needs only the right to see them - and nobody sends more than 20 of these in ten
 * seconds; the rest are dropped. {@link #perform} is the one place the work is done; the
 * {@code /caravan} commands call it too, so the windows and the commands cannot drift apart.</p>
 *
 * @param post   the Caravan Post
 * @param verb   what to do
 * @param colony the neighbour it concerns
 * @param ref    the trade or the ask it is about; for a trade offer, how many are wanted back
 * @param text   the item, for a load or an ask; caravan or bird, for a send; "give want" item ids for
 *               a trade offer; a builder request's token, for a call for help
 * @param number how many items (for a trade offer, how many are given), how many guards, which
 *               builder request in the list, counted from 1, or the citizen id of a guard to assign
 */
public record CaravanActionMessage(BlockPos post, String verb, int colony, long ref, String text, int number)
        implements CustomPacketPayload {

    /** {@code number} of the item {@code text} on the manifest for colony {@code colony}. */
    public static final String LOAD = "load";
    /** {@code number} of the item {@code text} off colony {@code colony}'s lines; the whole line for 0. */
    public static final String UNLOAD = "unload";
    /** Every gift line for colony {@code colony}, torn up. */
    public static final String CLEAR = "clear";
    /** The caravan for colony {@code colony}, with {@code number} guards, by {@code text} (caravan). */
    public static final String SEND = "send";
    /** An alliance offered to colony {@code colony}. */
    public static final String ALLY_OFFER = "ally_offer";
    /** Colony {@code colony}'s offer of an alliance accepted. */
    public static final String ALLY_ACCEPT = "ally_accept";
    /** Colony {@code colony}'s offer refused, or our own offer to it withdrawn. */
    public static final String ALLY_REFUSE = "ally_refuse";
    /** Notice given to ally {@code colony}. */
    public static final String ALLY_LEAVE = "ally_leave";
    /** Our notice to ally {@code colony} taken back. */
    public static final String ALLY_STAY = "ally_stay";
    /** The post's colony's letters, marked read for this player. */
    public static final String LETTERS_READ = "letters_read";
    /** A trade offered to colony {@code colony}: {@code number} of the first item in {@code text} for {@code ref} of the second. */
    public static final String TRADE_OFFER = "trade_offer";
    /** Trade {@code ref} accepted. */
    public static final String TRADE_ACCEPT = "trade_accept";
    /** Trade {@code ref} called off. */
    public static final String TRADE_CANCEL = "trade_cancel";
    /** Colony {@code colony} asked for {@code number} of the item {@code text}. */
    public static final String ASK = "ask";
    /** Ask {@code ref} taken on. */
    public static final String ASK_ACCEPT = "ask_accept";
    /** Ask {@code ref} called off. */
    public static final String ASK_CANCEL = "ask_cancel";
    /** A builder's request passed to the allies: the one with token {@code text}, else the {@code number}th. */
    public static final String HELP_POST = "help_post";
    /** Call for help {@code ref} taken on. */
    public static final String HELP_ACCEPT = "help_accept";
    /** Call for help {@code ref} called off by the asker, or given up by the ally who took it. */
    public static final String HELP_CANCEL = "help_cancel";
    /** The colony's guard with citizen id {@code number} assigned to this post's Guards tab (moved here from another post). */
    public static final String GUARD_ASSIGN = "guard_assign";
    /** The guard with citizen id {@code number} taken off this post's Guards tab. */
    public static final String GUARD_UNASSIGN = "guard_unassign";
    /** The Wagon tab: the post's wagons get the look with style number {@code number} (0 Merchant, 1 Country, 2 Painted; supporters' looks need the colony owner's tier). */
    public static final String WAGON_STYLE = "wagon_style";

    /** Two item ids, for a trade offer, have room; anything longer is cut. */
    private static final int MOST_TEXT = 192;
    private static final int MOST_ACTIONS = 20;
    private static final int WINDOW_TICKS = 200;
    private static final int MOST_ITEMS = 4096;
    private static final int MOST_GUARDS = 64;

    /** When each player's last actions were, by server tick: the rate limit. */
    private static final Map<UUID, Deque<Integer>> RECENT = new ConcurrentHashMap<>();

    public static final CustomPacketPayload.Type<CaravanActionMessage> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "caravan_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CaravanActionMessage> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> {
                buf.writeBlockPos(msg.post());
                buf.writeUtf(msg.verb(), 16);
                buf.writeVarInt(msg.colony());
                buf.writeVarLong(msg.ref());
                buf.writeUtf(msg.text(), MOST_TEXT);
                buf.writeVarInt(msg.number());
            }, buf -> new CaravanActionMessage(buf.readBlockPos(), buf.readUtf(16), buf.readVarInt(), buf.readVarLong(),
                    buf.readUtf(MOST_TEXT), buf.readVarInt()));

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final CaravanActionMessage message, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            final String no = refusal(player, message.post(), true, !LETTERS_READ.equals(message.verb()));
            if (no != null) {
                if (!"rate".equals(no)) {
                    say(player, Terms.text(no));
                }
                return;
            }
            say(player, perform(player, message.post(), message.verb(), message.colony(), message.ref(), message.text(),
                    message.number()));
        });
    }

    /**
     * Whether this player may do this to the post at {@code post}: it is a Caravan Post, they may act
     * for its colony, and they are inside the rate limit. An allowed call counts against the limit.
     */
    public static boolean allowed(final ServerPlayer player, final BlockPos post, final String verb) {
        if (!VERBS.contains(verb)) {
            return false;
        }
        return refusal(player, post, true, !LETTERS_READ.equals(verb)) == null;
    }

    /** Every verb the tabs may send; anything else is dropped before it is looked at. */
    private static final java.util.Set<String> VERBS = java.util.Set.of(LOAD, UNLOAD, CLEAR, SEND, ALLY_OFFER, ALLY_ACCEPT,
            ALLY_REFUSE, ALLY_LEAVE, ALLY_STAY, LETTERS_READ, TRADE_OFFER, TRADE_ACCEPT, TRADE_CANCEL, ASK, ASK_ACCEPT,
            ASK_CANCEL, HELP_POST, HELP_ACCEPT, HELP_CANCEL, GUARD_ASSIGN, GUARD_UNASSIGN, WAGON_STYLE);

    /** The rate limit, emptied: for the rig. */
    public static void resetRateForTests() {
        forget();
    }

    /** The rate limit's memory, emptied when the server stops: the tick count starts again at 0 with the next one. */
    public static void forget() {
        RECENT.clear();
    }

    /** Null when allowed; "rate" when over the limit; else a reason to show. {@code act}: the right to act, else to see. */
    private static String refusal(final ServerPlayer player, final BlockPos post, final boolean count, final boolean act) {
        if (player == null || post == null) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        final ServerLevel level = player.serverLevel();
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, post);
        final IBuilding building = colony == null ? null : colony.getServerBuildingManager().getBuilding(post);
        if (!(building instanceof BuildingCaravanPost)) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        if (act ? !Rights.canAct(player, colony) : !Rights.canView(player, colony)) {
            return Terms.reason(act ? "com.colonies_at_war.caravan.no_right" : "com.colonies_at_war.caravan.no_view", colony.getName());
        }
        if (count && !withinRate(player)) {
            Warfare.LOGGER.debug("[caravan] {} sent more than {} caravan actions in {} ticks - dropped",
                    player.getGameProfile().getName(), MOST_ACTIONS, WINDOW_TICKS);
            return "rate";
        }
        return null;
    }

    private static boolean withinRate(final ServerPlayer player) {
        final int now = player.getServer() == null ? 0 : player.getServer().getTickCount();
        final Deque<Integer> recent = RECENT.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        synchronized (recent) {
            if (!recent.isEmpty() && recent.peekLast() > now) {
                recent.clear();     // the tick count went back: a new server run in the same game
            }
            while (!recent.isEmpty() && now - recent.peekFirst() >= WINDOW_TICKS) {
                recent.pollFirst();
            }
            if (recent.size() >= MOST_ACTIONS) {
                return false;
            }
            recent.addLast(now);
            return true;
        }
    }

    /** What came of an action: whether it was done, and the line to show. */
    public record Answer(boolean ok, Component text) {
    }

    /**
     * Do it. The caller has already checked who may ({@link #allowed}, or the command's own rank
     * check); this checks only what is asked for.
     */
    public static Component perform(final ServerPlayer player, final BlockPos post, final String verb, final int colony,
                                    final long ref, final String text, final int number) {
        return act(player, post, verb, colony, ref, text, number).text();
    }

    /** {@link #perform}, with whether it was done: the commands answer a failure as a failure. */
    public static Answer act(final ServerPlayer player, final BlockPos post, final String verb, final int colony,
                             final String text, final int number) {
        return act(player, post, verb, colony, 0L, text, number);
    }

    /** {@link #perform}, with whether it was done, for the post at {@code post}. */
    public static Answer act(final ServerPlayer player, final BlockPos post, final String verb, final int colony,
                             final long ref, final String text, final int number) {
        final ServerLevel level = player.serverLevel();
        final IColony mine = IColonyManager.getInstance().getColonyByPosFromWorld(level, post);
        final IBuilding building = mine == null ? null : mine.getServerBuildingManager().getBuilding(post);
        if (!(building instanceof BuildingCaravanPost postBuilding)) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        return actFor(player, mine, postBuilding, verb, colony, ref, text, number);
    }

    /**
     * The work itself, for colony {@code mine} and its post, which may be null for what needs none:
     * the alliance verbs, the letters, an ask, a call for help. The commands come in here with the
     * player's own colony.
     */
    public static Answer actFor(final ServerPlayer player, final IColony mine, final BuildingCaravanPost postBuilding,
                                final String verb, final int colony, final long ref, final String text, final int number) {
        // the player has the answer on screen: the letters this raises go to the other managers' chat only
        return Actor.as(player.getUUID(), () -> doFor(player, mine, postBuilding, verb, colony, ref, text, number));
    }

    private static Answer doFor(final ServerPlayer player, final IColony mine, final BuildingCaravanPost postBuilding,
                                final String verb, final int colony, final long ref, final String text, final int number) {
        final ServerLevel level = player.serverLevel();
        if (mine == null) {
            return no(Terms.reason("com.colonies_at_war.caravan.stand_in_colony"));
        }
        final String what = text == null ? "" : text.length() > MOST_TEXT ? text.substring(0, MOST_TEXT) : text;
        final String v = verb == null ? "" : verb;
        switch (v) {
            case ALLY_OFFER, ALLY_ACCEPT, ALLY_REFUSE, ALLY_LEAVE, ALLY_STAY -> {
                return ally(mine, v.substring("ally_".length()), colony);
            }
            case LETTERS_READ -> {
                final int unread = Letters.unread(level.getServer(), mine.getID(), player.getUUID()).size();
                Letters.markRead(level.getServer(), mine.getID(), player.getUUID());
                touchPost(mine);
                return yes(Component.translatable("com.colonies_at_war.letters.marked", unread, mine.getName()));
            }
            case TRADE_OFFER, TRADE_ACCEPT, TRADE_CANCEL, ASK, ASK_ACCEPT, ASK_CANCEL, HELP_POST, HELP_ACCEPT, HELP_CANCEL -> {
                return market(level, mine, v, colony, ref, what, number);
            }
            case GUARD_ASSIGN, GUARD_UNASSIGN -> {
                return guards(mine, postBuilding, v, number);
            }
            case WAGON_STYLE -> {
                return wagonStyle(mine, postBuilding, number);
            }
            default -> {
                // the bay's own verbs, below
            }
        }
        final CaravanBayModule bay = CaravanBayModule.of(postBuilding);
        if (postBuilding == null || bay == null) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        final IColony them = Standing.colony(level, colony);
        // a colony that is gone has no name: the answer says "colony 12" in the reader's own language
        final Component theirName = them == null ? Component.translatable("com.colonies_at_war.colony_n", colony)
                : Component.literal(them.getName());
        switch (v) {
            case LOAD -> {
                final Item item = item(what);
                if (item == null) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.item"));
                }
                final int count = Math.max(1, Math.min(MOST_ITEMS, number));
                final ItemStack kind = new ItemStack(item);
                final String no = bay.add(colony, kind, count, Caravans.SEND, 0L);
                if (no != null) {
                    return no(no);
                }
                // a kind already on the manifest (left from a trip that took only part of it) adds up: say the total
                final int inAll = bay.countFor(colony, kind);
                return yes(Component.translatable(inAll > count ? "com.colonies_at_war.caravan.done.load_total" : "com.colonies_at_war.caravan.done.load",
                        count, kind.getHoverName().getString(), theirName, bay.wantedStacks(colony),
                        Count.of(Count.Noun.STACK, BuildingCaravanPost.stacks(postBuilding)), inAll));
            }
            case UNLOAD -> {
                final Item item = item(what);
                if (item == null) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.item"));
                }
                final ItemStack kind = new ItemStack(item);
                final int off = bay.unload(colony, kind, Math.max(0, Math.min(MOST_ITEMS, number)));
                if (off <= 0) {
                    return new Answer(false, Component.translatable("com.colonies_at_war.caravan.no.not_on", kind.getHoverName().getString(), theirName));
                }
                return yes(Component.translatable("com.colonies_at_war.caravan.done.unload", off, kind.getHoverName().getString(),
                        theirName, bay.wantedStacks(colony), Count.of(Count.Noun.STACK, BuildingCaravanPost.stacks(postBuilding))));
            }
            case CLEAR -> {
                bay.clear(colony);
                return yes(Component.translatable("com.colonies_at_war.caravan.done.clear", theirName));
            }
            case SEND -> {
                final int guards = number < 0 ? -1 : Math.min(MOST_GUARDS, number);
                final String how = what.isEmpty() ? Caravans.BY_CARAVAN : what;
                final Caravans.Sent sent = Caravans.send(level, mine, postBuilding, colony, guards, how);
                if (sent.trip() == null) {
                    return no(sent.reason());
                }
                final Caravans.Trip t = sent.trip();
                if (t.isBird()) {
                    return yes(Component.translatable("com.colonies_at_war.bird.done.send", Component.translatable(Caravans.kindKey(t.kind)),
                            t.toName, Letters.word(Plunder.inWords(t.goods)), Caravans.span(t.travel)).append(left(bay, colony, theirName)));
                }
                final Component carter = mine.getCitizenManager().getCivilian(t.carter) == null
                        ? Component.translatable("com.colonies_at_war.caravan.the_carter")
                        : Component.literal(mine.getCitizenManager().getCivilian(t.carter).getName());
                return yes(Component.translatable("com.colonies_at_war.caravan.done.send", carter, t.toName,
                        Letters.word(Plunder.inWords(t.goods)), CaravanBayModule.escortWords(t.guards.length), Math.max(1, Math.round(t.travel / 1200f)))
                        .append(left(bay, colony, theirName)));
            }
            default -> {
                return no(Terms.reason("com.colonies_at_war.caravan.no.verb"));
            }
        }
    }

    /**
     * The Guards tab's two verbs, for the post's window and for {@code /caravan guards assign|unassign}: the guard
     * with citizen id {@code citizen} onto or off this post's list. Who may has already been checked; the post must
     * be one of {@code mine}'s, and {@link CaravanGuardsModule#assign} checks the rest - a guard of this colony, not
     * already here, a free slot for the post's level.
     */
    public static Answer guards(final IColony mine, final BuildingCaravanPost post, final String verb, final int citizen) {
        if (post == null || mine == null || post.getColony() == null || post.getColony().getID() != mine.getID()) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        final boolean assign = GUARD_ASSIGN.equals(verb);
        final CaravanGuardsModule.Done done = assign ? CaravanGuardsModule.assign(post, citizen) : CaravanGuardsModule.unassign(post, citizen);
        if (done.reason() != null) {
            return no(done.reason());
        }
        final CaravanGuardsModule module = CaravanGuardsModule.of(post);
        final int count = module == null ? 0 : module.count();
        final int slots = BuildingCaravanPost.slots(post.getBuildingLevel());
        post.markDirty();
        if (done.from() != null) {
            done.from().markDirty();
        }
        final String name = done.guard() == null ? String.valueOf(citizen) : done.guard().getName();
        return yes(Component.translatable(!assign ? "com.colonies_at_war.guards.done.unassign"
                : done.from() != null ? "com.colonies_at_war.guards.done.move" : "com.colonies_at_war.guards.done.assign", name, count, slots));
    }

    /**
     * The Wagon tab's verb, for the post's window and for {@code /caravan wagon <look>}: the post's wagons get this look.
     * Who may has already been checked; the post must be one of {@code mine}'s, and {@link CaravanLookModule#choose} checks
     * the rest - that there is such a look and that the colony owner's tier unlocks it (checked here, on the server, whatever
     * the window showed).
     */
    public static Answer wagonStyle(final IColony mine, final BuildingCaravanPost post, final int style) {
        if (post == null || mine == null || post.getColony() == null || post.getColony().getID() != mine.getID()) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        final String why = CaravanLookModule.choose(post, style);
        if (why != null) {
            return no(why);
        }
        post.markDirty();
        final WagonStyles.Style row = WagonStyles.of(style);
        return yes(Component.translatable("com.colonies_at_war.wagon.done", Component.translatable("com.colonies_at_war.wagon.style." + row.key())));
    }

    /** What stays on the manifest for a colony after a trip left, as a sentence to add; nothing when it was all taken. */
    private static Component left(final CaravanBayModule bay, final int colony, final Component theirName) {
        final List<String> rest = new ArrayList<>();
        for (final CaravanBayModule.Line line : bay.linesFor(colony)) {
            if (CaravanBayModule.gift(line)) {
                rest.add(line.count + " " + line.kind.getHoverName().getString());
            }
        }
        return rest.isEmpty() ? Component.empty()
                : Component.literal(" ").append(Component.translatable("com.colonies_at_war.caravan.done.left", theirName, String.join(", ", rest)));
    }

    /**
     * The alliance verbs: offer, accept, refuse, leave, stay - for the post's Allies tab and for
     * {@code /caravan ally}, which both come here. Who may has already been checked.
     */
    public static Answer ally(final IColony mine, final String verb, final int theirs) {
        if (!(mine.getWorld() instanceof ServerLevel level)) {
            return no(Terms.reason("com.colonies_at_war.ally.no.colony"));
        }
        final IColony them = IColonyManager.getInstance().getColonyByDimension(theirs, level.dimension());
        if (them == null || theirs == mine.getID()) {
            return no(Terms.reason(theirs == mine.getID() ? "com.colonies_at_war.ally.no.self" : "com.colonies_at_war.ally.no.such", theirs));
        }
        final String no;
        switch (verb) {
            case "offer" -> no = Terms.offerAlliance(level, mine, theirs);
            case "accept", "refuse" -> {
                final Standing.Offer offer = Standing.offerBetween(mine, theirs);
                if (offer == null || offer.isPeace()) {
                    no = Terms.reason("com.colonies_at_war.ally.no.offer", them.getName());
                } else if ("accept".equals(verb) && offer.from() == mine.getID()) {
                    no = Terms.reason("com.colonies_at_war.ally.no.own", them.getName());
                } else {
                    no = "accept".equals(verb) ? Terms.accept(level, mine, theirs) : Terms.refuse(level, mine, theirs);
                }
            }
            case "leave" -> no = Terms.breakAlliance(level, mine, theirs);
            case "stay" -> no = Terms.stay(level, mine, theirs);
            default -> no = Terms.reason("com.colonies_at_war.ally.no.colony");
        }
        if (no != null) {
            return no(no);
        }
        touchPost(mine);
        touchPost(them);
        return yes(switch (verb) {
            case "offer" -> Component.translatable("com.colonies_at_war.ally.done.offer", them.getName(), WarConfig.allyOfferHours());
            case "accept" -> Component.translatable("com.colonies_at_war.ally.done.accept", them.getName());
            case "refuse" -> Component.translatable("com.colonies_at_war.ally.done.refuse", them.getName());
            case "leave" -> Standing.allied(mine, theirs)
                    ? Component.translatable("com.colonies_at_war.ally.done.leave", them.getName(),
                            Terms.hoursLeft(level, Standing.noticeUntil(mine, theirs)))
                    : Component.translatable("com.colonies_at_war.ally.done.left", them.getName());
            default -> Component.translatable("com.colonies_at_war.ally.done.stay", them.getName());
        });
    }

    private static void touchPost(final IColony colony) {
        final BuildingCaravanPost post = colony == null ? null : BuildingCaravanPost.of(colony);
        if (post != null) {
            post.markDirty();
        }
    }

    /** The Market's verbs: trades, asks and calls for help. */
    private static Answer market(final ServerLevel level, final IColony mine, final String verb, final int colony, final long ref,
                                 final String text, final int number) {
        final Market data = Market.of(level.getServer());
        switch (verb) {
            case TRADE_OFFER -> {
                final String[] ids = text.trim().split("\\s+");
                final Item give = ids.length == 2 ? item(ids[0]) : null;
                final Item want = ids.length == 2 ? item(ids[1]) : null;
                if (give == null || want == null) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.item"));
                }
                final int giveCount = Math.max(0, Math.min(Market.MOST_ITEMS + 1, number));
                final int wantCount = (int) Math.max(0, Math.min(Market.MOST_ITEMS + 1, ref));
                final Market.Done done = Market.offerTrade(level, mine, colony, new ItemStack(give), giveCount, new ItemStack(want), wantCount);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                return yes(Component.translatable("com.colonies_at_war.market.done.offer", done.names(),
                        Market.goods(new ItemStack(give), giveCount), Market.goods(new ItemStack(want), wantCount),
                        WarConfig.tradeHours(), done.id()));
            }
            case TRADE_ACCEPT -> {
                final Market.Done done = Market.acceptTrade(level, mine, ref);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                final Market.Trade t = data.trade(done.id());
                return yes(Component.translatable("com.colonies_at_war.market.done.trade_accept", done.id(), done.names(),
                        Market.goods(t.wantKind, t.want), Market.goods(t.giveKind, t.give)));
            }
            case TRADE_CANCEL -> {
                final Market.Done done = Market.cancelTrade(level, mine, ref);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                return yes(Component.translatable("com.colonies_at_war.market.done.trade_cancel", done.id(), done.names()));
            }
            case ASK -> {
                final Item item = item(text);
                if (item == null) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.item"));
                }
                final int count = Math.max(0, Math.min(Market.MOST_ITEMS + 1, number));
                final Market.Done done = Market.ask(level, mine, colony, new ItemStack(item), count);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                return yes(Component.translatable("com.colonies_at_war.market.done.ask", done.names(),
                        Market.goods(new ItemStack(item), count), done.id(), WarConfig.askHours()));
            }
            case ASK_ACCEPT, HELP_ACCEPT -> {
                final boolean help = HELP_ACCEPT.equals(verb);
                final Market.Done done = Market.acceptAsk(level, mine, ref, help);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                final Market.Ask a = data.ask(done.id());
                return yes(help
                        ? Component.translatable("com.colonies_at_war.market.done.help_accept", done.id(), Market.goods(a.item, a.count),
                                a.who, done.names())
                        : Component.translatable("com.colonies_at_war.market.done.ask_accept", done.id(), Market.goods(a.item, a.count),
                                done.names()));
            }
            case ASK_CANCEL, HELP_CANCEL -> {
                final boolean help = HELP_CANCEL.equals(verb);
                final Market.Done done = Market.cancelAsk(level, mine, ref, help);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                final Market.Ask a = data.ask(done.id());
                if (help && a != null && Market.OPEN.equals(a.state) && a.from != mine.getID()) {
                    return yes(Component.translatable("com.colonies_at_war.market.done.help_given_up", done.id(), done.names()));
                }
                return yes(Component.translatable(help ? "com.colonies_at_war.market.done.help_cancel"
                        : "com.colonies_at_war.market.done.ask_cancel", done.id()));
            }
            case HELP_POST -> {
                final List<BuilderRequests.Open> open = BuilderRequests.open(mine);
                BuilderRequests.Open which = null;
                for (final BuilderRequests.Open one : open) {
                    if (!text.isEmpty() && one.token().equals(text)) {
                        which = one;
                    }
                }
                if (which == null && text.isEmpty() && number >= 1 && number <= open.size()) {
                    which = open.get(number - 1);
                }
                if (which == null) {
                    return no(text.isEmpty() ? Terms.reason("com.colonies_at_war.market.no.request", number)
                            : Terms.reason("com.colonies_at_war.market.no.request_gone"));
                }
                final Market.Done done = Market.postHelp(level, mine, which);
                if (done.reason() != null) {
                    return no(done.reason());
                }
                return yes(Component.translatable("com.colonies_at_war.market.done.help_post", names(done.names()),
                        Market.goods(which.item(), which.count()), which.who(), done.id()));
            }
            default -> {
                return no(Terms.reason("com.colonies_at_war.caravan.no.verb"));
            }
        }
    }

    /** "Millbrook", "Millbrook and Ashgrove", "Millbrook, Ashgrove and Farrow". */
    private static Component names(final String joined) {
        return me.lovkar.war.colony.MarketModule.names(joined);
    }

    private static Item item(final String id) {
        final ResourceLocation key = ResourceLocation.tryParse(id == null ? "" : id);
        if (key == null) {
            return null;
        }
        final Optional<Item> item = BuiltInRegistries.ITEM.getOptional(key);
        return item.isEmpty() || item.get() == Items.AIR ? null : item.get();
    }

    private static Answer yes(final Component text) {
        return new Answer(true, text);
    }

    private static Answer no(final String reason) {
        return new Answer(false, Terms.text(reason));
    }

    private static void say(final ServerPlayer player, final Component text) {
        try {
            MessageUtils.format(text).sendTo(player);
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not answer {}: {}", player.getGameProfile().getName(), t.toString());
        }
    }
}
