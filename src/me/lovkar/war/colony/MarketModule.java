package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.IBuildingModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import me.lovkar.war.WarConfig;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Terms;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The Caravan Post's Market tab: what the colony's builders are waiting for, every trade, ask and
 * call for help it is in or may answer, and the allies it may propose one to. It keeps nothing of
 * its own - the {@link Market} does - and only tells the window.
 *
 * <p>The state words ("packed, waiting for Millbrook") are made here, from plain values, so the
 * window and {@code /caravan asks} say exactly the same thing.</p>
 *
 * <p>Every change to a dealing marks the post for sending. A builder's new request does not, so once
 * a colony tick this looks whether the builders' list changed, and sends the window again if so.</p>
 */
public class MarketModule extends AbstractBuildingModule implements IBuildingModule, ITickingModule {

    /** How many of a colony's waiting builder requests the window is told about. */
    public static final int MOST_REQUESTS = 40;
    /** How many dealings the window is told about, the newest. */
    public static final int MOST_DEALINGS = 60;

    /** What the builders' list looked like last time; when it changes the post is marked for sending. */
    private int seen = 0;

    @Override
    public void onColonyTick(final @NotNull IColony colony) {
        if (building == null) {
            return;
        }
        try {
            // the hours left on every dealing count down with the alliance clock: once an hour the window hears it
            int now = colony.getWorld() instanceof ServerLevel level ? (int) (Standing.now(level) / WarConfig.HOUR) : 1;
            for (final BuilderRequests.Open one : BuilderRequests.open(colony)) {
                now = now * 31 + one.token().hashCode();
                now = now * 31 + one.count();
            }
            if (now != seen) {
                seen = now;
                building.markDirty();
            }
        } catch (final Throwable ignored) {
            // a window a moment stale is no harm
        }
    }

    // ------------------------------------------------------------------ the words

    /**
     * A trade's state, as seen from one side: offered (by whom, how long left), gathering, packed and
     * waiting for the other side, both packed, on the road, done or called off.
     */
    public static Component tradeState(final String state, final boolean iOffered, final boolean packedMine,
                                       final boolean packedTheirs, final boolean sentMine, final boolean sentTheirs,
                                       final String other, final long hours) {
        return switch (state) {
            case Market.OFFERED -> iOffered
                    ? Component.translatable("com.colonies_at_war.market.state.offered_out", other, hours)
                    : Component.translatable("com.colonies_at_war.market.state.offered_in", hours);
            case Market.ACCEPTED -> {
                if (packedMine && packedTheirs) {
                    yield sentMine && sentTheirs ? Component.translatable("com.colonies_at_war.market.state.both_road")
                            : Component.translatable("com.colonies_at_war.market.state.both_packed");
                }
                if (packedMine) {
                    yield Component.translatable("com.colonies_at_war.market.state.packed_mine", other, hours);
                }
                if (packedTheirs) {
                    yield Component.translatable("com.colonies_at_war.market.state.packed_theirs", other, hours);
                }
                yield Component.translatable("com.colonies_at_war.market.state.gathering", hours);
            }
            case Market.DONE -> Component.translatable("com.colonies_at_war.market.state.trade_done");
            default -> Component.translatable("com.colonies_at_war.market.state.called_off");
        };
    }

    /** {@link #tradeState} for a trade as the server keeps it. */
    public static Component tradeState(final Market.Trade t, final int me, final long hours) {
        final int other = t.otherId(me);
        return tradeState(t.state, t.a == me, t.packed(me), t.packed(other), t.sent(me), t.sent(other), t.other(me), hours);
    }

    /**
     * An ask's or a call for help's state, as seen from one side: waiting to be taken on, being
     * gathered (by whom), on the road, arrived, called off, run out.
     *
     * @param mineAsked whether this colony asked
     * @param mineTook  whether this colony took it on
     * @param other     for the asker the ally asked, or for a call still open every ally asked joined by
     *                  {@code \u001f} (or who took it on); for anyone else the asker
     * @param by        who took it on, or ""
     */
    public static Component askState(final boolean help, final String state, final boolean mineAsked, final boolean mineTook,
                                     final String other, final String by, final long hours) {
        return switch (state) {
            case Market.OPEN -> mineAsked
                    ? help ? other.isEmpty() ? Component.translatable("com.colonies_at_war.market.state.help_open_any", hours)
                            : Component.translatable("com.colonies_at_war.market.state.help_open_out", names(other), hours)
                            : Component.translatable("com.colonies_at_war.market.state.ask_open_out", other, hours)
                    : help ? Component.translatable("com.colonies_at_war.market.state.help_open_in", hours)
                            : Component.translatable("com.colonies_at_war.market.state.ask_open_in", hours);
            case Market.ACCEPTED -> mineTook ? Component.translatable("com.colonies_at_war.market.state.gathering_mine", hours)
                    : mineAsked ? Component.translatable("com.colonies_at_war.market.state.gathering_theirs", by, hours)
                    : Component.translatable("com.colonies_at_war.market.state.taken", by);
            case Market.SENT -> mineAsked ? Component.translatable("com.colonies_at_war.market.state.coming", by)
                    : mineTook ? Component.translatable("com.colonies_at_war.market.state.on_road")
                    : Component.translatable("com.colonies_at_war.market.state.taken", by);
            case Market.DONE -> Component.translatable("com.colonies_at_war.market.state.arrived");
            case Market.EXPIRED -> Component.translatable("com.colonies_at_war.market.state.expired");
            default -> Component.translatable("com.colonies_at_war.market.state.called_off");
        };
    }

    /** "Millbrook", "Millbrook and Farrow", "Ashgrove, Millbrook and Farrow": names joined by {@code \u001f}, in words. */
    public static Component names(final String joined) {
        final String[] all = joined.split("\u001f");
        if (all.length <= 1) {
            return Component.literal(joined);
        }
        final String head = String.join(", ", java.util.Arrays.copyOf(all, all.length - 1));
        return Component.translatable("com.colonies_at_war.market.and", head, all[all.length - 1]);
    }

    /** {@link #askState} for an ask as the server keeps it. */
    public static Component askState(final Market.Ask a, final int me, final long hours) {
        final boolean mineAsked = a.from == me;
        final String other = mineAsked ? (a.by != 0 ? a.byName : a.toName) : a.fromName;
        return askState(a.help(), a.state, mineAsked, a.by == me, other, a.byName, hours);
    }

    // ------------------------------------------------------------------ what the window is told

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony mine = building == null ? null : building.getColony();
        if (mine == null || !(mine.getWorld() instanceof ServerLevel level)) {
            buf.writeVarInt(0);
            buf.writeUtf("");
            buf.writeVarInt(0);
            buf.writeBoolean(false);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final int me = mine.getID();
        final List<Integer> allies = new ArrayList<>();
        for (final int ally : Standing.alliesOf(mine)) {
            if (Standing.colony(level, ally) != null) {
                allies.add(ally);
            }
        }
        final List<BuilderRequests.Open> requests = BuilderRequests.open(mine);
        if (requests.size() > MOST_REQUESTS) {
            requests.subList(MOST_REQUESTS, requests.size()).clear();
        }
        final List<Market.Ask> asks = Market.asksOf(level, mine);
        final List<Market.Trade> trades = Market.tradesOf(level.getServer(), me);
        trim(asks);
        trim(trades);
        final CaravanBayModule bay = CaravanBayModule.of(building);

        buf.writeVarInt(me);
        buf.writeUtf(mine.getName());
        buf.writeVarInt(building.getBuildingLevel() > 0 ? BuildingCaravanPost.stacks(building) : 0);
        buf.writeBoolean(WarConfig.caravans());
        buf.writeVarInt(allies.size());
        for (final int ally : allies) {
            final IColony them = Standing.colony(level, ally);
            final BuildingCaravanPost post = BuildingCaravanPost.of(them);
            buf.writeVarInt(ally);
            buf.writeUtf(them.getName());
            buf.writeBoolean(Standing.inNotice(mine, ally));
            buf.writeVarInt(post != null && post.getBuildingLevel() > 0 ? BuildingCaravanPost.stacks(post) : 0);
        }
        buf.writeVarInt(requests.size());
        for (final BuilderRequests.Open one : requests) {
            final Market.Ask posted = posted(asks, me, one.token());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, one.item());
            buf.writeVarInt(one.count());
            buf.writeUtf(one.who());
            buf.writeUtf(one.token());
            buf.writeVarLong(posted == null ? 0L : posted.id);
            buf.writeUtf(posted == null ? "" : posted.state);
            // who took it on, or while it is open the allies it was passed to
            buf.writeUtf(posted == null ? "" : posted.by != 0 ? posted.byName : posted.toName);
            buf.writeVarInt(posted == null ? 0 : (int) Terms.hoursLeft(level, posted.until));
        }
        buf.writeVarInt(trades.size());
        for (final Market.Trade t : trades) {
            final CaravanBayModule.Line line = bay == null ? null : bay.lineFor(Market.TRADE, t.id);
            buf.writeVarLong(t.id);
            buf.writeVarInt(t.a);
            buf.writeVarInt(t.b);
            buf.writeUtf(t.aName);
            buf.writeUtf(t.bName);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, t.giveKind);
            buf.writeVarInt(t.give);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, t.wantKind);
            buf.writeVarInt(t.want);
            buf.writeUtf(t.state);
            buf.writeVarInt((int) Terms.hoursLeft(level, t.until));
            buf.writeBoolean(t.packedA);
            buf.writeBoolean(t.packedB);
            buf.writeBoolean(t.sent(t.a));
            buf.writeBoolean(t.sent(t.b));
            buf.writeVarInt(line == null ? 0 : Math.min(bay.loaded(line), line.count));
        }
        buf.writeVarInt(asks.size());
        for (final Market.Ask a : asks) {
            final CaravanBayModule.Line line = bay == null ? null : bay.lineFor(a.purpose(), a.id);
            buf.writeVarLong(a.id);
            buf.writeVarInt(a.from);
            buf.writeUtf(a.fromName);
            buf.writeVarInt(a.to);
            buf.writeUtf(a.toName);
            buf.writeUtf(a.kind);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, a.item);
            buf.writeVarInt(a.count);
            buf.writeUtf(a.state);
            buf.writeVarInt(a.by);
            buf.writeUtf(a.byName);
            buf.writeUtf(a.who);
            buf.writeVarInt((int) Terms.hoursLeft(level, a.until));
            buf.writeVarInt(line == null ? 0 : Math.min(bay.loaded(line), line.count));
        }
    }

    /** The call for help this colony made for that request, if one is still going. */
    private static Market.Ask posted(final List<Market.Ask> asks, final int me, final String token) {
        for (final Market.Ask a : asks) {
            if (a.help() && a.from == me && a.active() && a.token.equals(token)) {
                return a;
            }
        }
        return null;
    }

    /** At most {@link #MOST_DEALINGS}, the newest. */
    private static <T> void trim(final List<T> list) {
        if (list.size() > MOST_DEALINGS) {
            list.subList(0, list.size() - MOST_DEALINGS).clear();
        }
    }

}
