package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The Caravan Post's Allies tab: every colony in this dimension (the nearest
 * {@value #MOST_COLONIES}) and where this colony stands with it - allied or not, notice and when it
 * runs out, offers either way, a betrayal remembered and for how long, why an alliance cannot be
 * offered, and what is on the road between the two. Below that the colony's last
 * {@value #MOST_LETTERS} letters, with who of its people has read them.
 *
 * <p>It keeps nothing: {@link Standing}, {@link Letters}, {@link Caravans} and the {@link Market}
 * do. Once a second it looks whether any of that changed for this colony and, if so, the window is
 * sent again.</p>
 */
public class AlliesModule extends AbstractBuildingModule implements ITickingModule {

    /** How many colonies the tab lists, the nearest. */
    public static final int MOST_COLONIES = 64;
    /** How many letters it shows, the newest. */
    public static final int MOST_LETTERS = 10;
    /** How many of the colony's people the window is told the read marks of. */
    public static final int MOST_READERS = 32;

    /** What the window last saw, roughly; when it changes the post is marked for sending. */
    private long seen = Long.MIN_VALUE;

    @Override
    public void onColonyTick(final @NotNull IColony colony) {
        if (building == null || !(colony.getWorld() instanceof ServerLevel level)) {
            return;
        }
        try {
            final long now = fingerprint(level, colony);
            if (now != seen) {
                seen = now;
                building.markDirty();
            }
        } catch (final Throwable ignored) {
            // a window a moment stale is no harm
        }
    }

    /**
     * A number that changes when a letter comes, a caravan moves, a standing moves (a caravan's
     * welcome, a raid) or an hour of the alliance clock passes, so the hours left stay true.
     */
    private static long fingerprint(final ServerLevel level, final IColony colony) {
        final List<Letters.Letter> letters = Letters.all(level.getServer(), colony.getID());
        long f = letters.isEmpty() ? 0 : letters.get(letters.size() - 1).t();
        f = f * 31 + letters.size();
        for (final Caravans.Trip t : Caravans.involving(level, colony.getID())) {
            f = f * 31 + t.id;
            f = f * 31 + t.phase.hashCode();
        }
        f = f * 31 + Standing.now(level) / me.lovkar.war.WarConfig.HOUR;
        for (final IColony other : nearest(level, colony)) {
            f = f * 31 + Standing.between(colony, other.getID());
        }
        return f;
    }

    /** The other colonies of this dimension, nearest first, at most {@value #MOST_COLONIES}: the tab's rows. */
    private static List<IColony> nearest(final ServerLevel level, final IColony mine) {
        final List<IColony> others = new ArrayList<>();
        for (final IColony other : IColonyManager.getInstance().getColonies(level)) {
            if (other != null && other.getID() != mine.getID()) {
                others.add(other);
            }
        }
        others.sort(Comparator.comparingDouble((IColony c) -> c.getCenter().distSqr(mine.getCenter())).thenComparingInt(IColony::getID));
        if (others.size() > MOST_COLONIES) {
            others.subList(MOST_COLONIES, others.size()).clear();
        }
        return others;
    }

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony mine = building == null ? null : building.getColony();
        if (mine == null || !(mine.getWorld() instanceof ServerLevel level)) {
            buf.writeVarInt(0);
            buf.writeUtf("");
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final int me = mine.getID();
        final long now = Standing.now(level);
        final long gameNow = level.getServer().overworld().getGameTime();
        final List<IColony> others = nearest(level, mine);
        final List<Caravans.Trip> trips = Caravans.involving(level, me);
        final List<Letters.Letter> all = Letters.all(level.getServer(), me);
        final List<Letters.Letter> letters = new ArrayList<>(all.subList(Math.max(0, all.size() - MOST_LETTERS), all.size()));
        final List<UUID> readers = new ArrayList<>();
        try {
            for (final UUID one : mine.getPermissions().getPlayers().keySet()) {
                if (readers.size() < MOST_READERS && Rights.isManager(mine, one)) {
                    readers.add(one);
                }
            }
        } catch (final Throwable ignored) {
            // nobody's read marks, then: every letter shows as read
        }

        buf.writeVarInt(me);
        buf.writeUtf(mine.getName());
        buf.writeVarInt(others.size());
        for (final IColony them : others) {
            final int id = them.getID();
            final Standing.Offer offer = Standing.offerBetween(mine, id);
            final String no = Terms.cannotOfferAlliance(mine, id);
            final long untrusted = Standing.untrustedUntil(mine, id);
            final long betrayed = Standing.untrustedUntil(them, me);
            final long notice = Standing.noticeUntil(mine, id);
            int outRoad = 0;
            int outItems = 0;
            int outMinutes = 0;
            int outLoading = 0;
            int inRoad = 0;
            int inItems = 0;
            int inMinutes = 0;
            int inLoading = 0;
            for (final Caravans.Trip t : trips) {
                final boolean out = t.from == me && t.to == id;
                final boolean in = t.to == me && t.from == id;
                if (!out && !in) {
                    continue;
                }
                final int minutes = (int) Math.max(1, (t.arrive - gameNow + 1199) / 1200);
                if (Caravans.LEAVING.equals(t.phase)) {
                    if (out) {
                        outLoading++;
                    } else {
                        inLoading++;
                    }
                } else if (Caravans.OUT.equals(t.phase)) {
                    if (out) {
                        outRoad++;
                        outItems += Plunder.count(t.goods);
                        outMinutes = outMinutes == 0 ? minutes : Math.min(outMinutes, minutes);
                    } else {
                        inRoad++;
                        inItems += Plunder.count(t.goods);
                        inMinutes = inMinutes == 0 ? minutes : Math.min(inMinutes, minutes);
                    }
                }
            }
            buf.writeVarInt(id);
            buf.writeUtf(them.getName());
            buf.writeUtf(Standing.state(mine, id).name().toLowerCase(Locale.ROOT));
            buf.writeVarInt(Standing.between(mine, id));
            buf.writeVarInt((int) Math.sqrt(them.getCenter().distSqr(mine.getCenter())));
            buf.writeVarInt(notice > 0 ? (int) Terms.hoursLeft(level, notice) : 0);
            buf.writeVarInt(Standing.noticeBy(mine, id));
            buf.writeUtf(offer == null ? "" : offer.kind());
            buf.writeBoolean(offer != null && offer.from() == me);
            buf.writeVarInt(offer == null ? 0 : (int) Terms.hoursLeft(level, offer.until()));
            buf.writeVarInt(untrusted > 0 ? (int) Terms.hoursLeft(level, untrusted) : 0);
            buf.writeVarInt(betrayed > 0 ? (int) Terms.hoursLeft(level, betrayed) : 0);
            buf.writeUtf(no == null ? "" : no);
            buf.writeVarInt(outRoad);
            buf.writeVarInt(outItems);
            buf.writeVarInt(outMinutes);
            buf.writeVarInt(outLoading);
            buf.writeVarInt(inRoad);
            buf.writeVarInt(inItems);
            buf.writeVarInt(inMinutes);
            buf.writeVarInt(inLoading);
            buf.writeVarInt(Market.openBetween(level.getServer(), me, id));
        }
        buf.writeVarInt(letters.size());
        for (final Letters.Letter l : letters) {
            final IColony from = l.from() == 0 ? null : Standing.colony(level, l.from());
            buf.writeVarLong(l.t());
            buf.writeVarInt((int) Math.max(0, (now - l.t()) / 1200));
            buf.writeUtf(from == null ? "" : from.getName());
            buf.writeBoolean(l.important());
            buf.writeUtf(l.key());
            buf.writeVarInt(l.args().size());
            for (final String arg : l.args()) {
                buf.writeUtf(arg);
            }
        }
        buf.writeVarInt(readers.size());
        for (final UUID one : readers) {
            final List<Letters.Letter> unread = Letters.unread(level.getServer(), me, one);
            buf.writeLong(one.getMostSignificantBits());
            buf.writeLong(one.getLeastSignificantBits());
            buf.writeVarLong(unread.isEmpty() ? Long.MAX_VALUE : unread.get(0).t());
        }
    }
}
