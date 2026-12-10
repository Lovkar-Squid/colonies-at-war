package me.lovkar.war.network;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.MessageUtils;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.Rights;
import me.lovkar.war.colony.Standing;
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
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the Caravan Post's bay may ask for: put goods on the manifest for a neighbour, take them
 * off, tear a neighbour's lines up, send the caravan.
 *
 * <p>Every one is checked again here, whatever the window thought: the block must be a Caravan
 * Post, the player must be its colony's owner or an officer ({@link Rights#canAct}), and nobody
 * sends more than 20 of these in ten seconds - the rest are dropped. {@link #perform} is the one
 * place the work is done; {@code /caravan load|unload|clear|send} call it too, so the window and
 * the commands cannot drift apart.</p>
 *
 * @param post   the Caravan Post
 * @param verb   what to do
 * @param colony the neighbour it concerns
 * @param ref    a trade or an ask, later; 0 for a gift
 * @param text   the item, for a load; caravan or bird, for a send
 * @param number how many items, or how many guards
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

    private static final int MOST_TEXT = 64;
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
            final String no = refusal(player, message.post(), true);
            if (no != null) {
                if (!"rate".equals(no)) {
                    say(player, Terms.text(no));
                }
                return;
            }
            say(player, perform(player, message.post(), message.verb(), message.colony(), message.text(), message.number()));
        });
    }

    /**
     * Whether this player may do this to the post at {@code post}: it is a Caravan Post, they may act
     * for its colony, and they are inside the rate limit. An allowed call counts against the limit.
     */
    public static boolean allowed(final ServerPlayer player, final BlockPos post, final String verb) {
        if (!LOAD.equals(verb) && !UNLOAD.equals(verb) && !CLEAR.equals(verb) && !SEND.equals(verb)) {
            return false;
        }
        return refusal(player, post, true) == null;
    }

    /** The rate limit, emptied: for the rig. */
    public static void resetRateForTests() {
        RECENT.clear();
    }

    /** Null when allowed; "rate" when over the limit; else a reason to show. */
    private static String refusal(final ServerPlayer player, final BlockPos post, final boolean count) {
        if (player == null || post == null) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        final ServerLevel level = player.serverLevel();
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, post);
        final IBuilding building = colony == null ? null : colony.getServerBuildingManager().getBuilding(post);
        if (!(building instanceof BuildingCaravanPost)) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        if (!Rights.canAct(player, colony)) {
            return Terms.reason("com.colonies_at_war.caravan.no_right", colony.getName());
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
                                    final String text, final int number) {
        return act(player, post, verb, colony, text, number).text();
    }

    /** {@link #perform}, with whether it was done: the commands answer a failure as a failure. */
    public static Answer act(final ServerPlayer player, final BlockPos post, final String verb, final int colony,
                             final String text, final int number) {
        final ServerLevel level = player.serverLevel();
        final IColony mine = IColonyManager.getInstance().getColonyByPosFromWorld(level, post);
        final IBuilding building = mine == null ? null : mine.getServerBuildingManager().getBuilding(post);
        if (!(building instanceof BuildingCaravanPost postBuilding)) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        final CaravanBayModule bay = CaravanBayModule.of(postBuilding);
        if (bay == null) {
            return no(Terms.reason("com.colonies_at_war.caravan.no.post"));
        }
        final IColony them = Standing.colony(level, colony);
        final String theirName = them == null ? "colony " + colony : them.getName();
        final String what = text == null ? "" : text.length() > MOST_TEXT ? text.substring(0, MOST_TEXT) : text;
        switch (verb == null ? "" : verb) {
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
                return yes(Component.translatable("com.colonies_at_war.caravan.done.load", count, kind.getHoverName().getString(),
                        theirName, bay.wantedStacks(colony), BuildingCaravanPost.stacks(postBuilding)));
            }
            case UNLOAD -> {
                final Item item = item(what);
                if (item == null) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.item"));
                }
                final ItemStack kind = new ItemStack(item);
                final int off = bay.unload(colony, kind, Math.max(0, Math.min(MOST_ITEMS, number)));
                if (off <= 0) {
                    return no(Terms.reason("com.colonies_at_war.caravan.no.not_on", kind.getHoverName().getString(), theirName));
                }
                return yes(Component.translatable("com.colonies_at_war.caravan.done.unload", off, kind.getHoverName().getString(),
                        theirName, bay.wantedStacks(colony), BuildingCaravanPost.stacks(postBuilding)));
            }
            case CLEAR -> {
                bay.clear(colony);
                return yes(Component.translatable("com.colonies_at_war.caravan.done.clear", theirName));
            }
            case SEND -> {
                final int guards = Math.max(0, Math.min(MOST_GUARDS, number));
                final String how = what.isEmpty() ? Caravans.BY_CARAVAN : what;
                final Caravans.Sent sent = Caravans.send(level, mine, postBuilding, colony, guards, how);
                if (sent.trip() == null) {
                    return no(sent.reason());
                }
                final Caravans.Trip t = sent.trip();
                final String carter = mine.getCitizenManager().getCivilian(t.carter) == null
                        ? "The carter" : mine.getCitizenManager().getCivilian(t.carter).getName();
                return yes(Component.translatable("com.colonies_at_war.caravan.done.send", carter, t.toName,
                        Plunder.describe(t.goods), CaravanBayModule.escortWords(t.guards.length), Math.max(1, Math.round(t.travel / 1200f))));
            }
            default -> {
                return no(Terms.reason("com.colonies_at_war.caravan.no.verb"));
            }
        }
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
