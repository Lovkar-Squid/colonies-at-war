package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.Rank;
import me.lovkar.war.Warfare;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Who may do what for a colony, by MineColonies' own ranks.
 *
 * <p><b>Act</b> - offer, accept, refuse, leave or stay in an alliance, and the caravan's verbs to
 * come - needs a colony manager's rank: the owner or an officer. <b>View</b> - lists, letters,
 * the windows - needs {@link Action#ACCESS_HUTS}. An operator (permission 2) may act for the
 * colony they stand in, and that is logged. A hostile rank can do nothing.</p>
 */
public final class Rights {
    private Rights() {
    }

    /** Whether this player is a manager (owner or officer) of the colony. */
    public static boolean isManager(final IColony colony, final UUID player) {
        if (colony == null || player == null) {
            return false;
        }
        try {
            final Rank rank = colony.getPermissions().getRank(player);
            return rank != null && rank.isColonyManager() && !rank.isHostile();
        } catch (final Throwable t) {
            return false;
        }
    }

    /** An operator: permission level 2 or more. */
    public static boolean isOp(final ServerPlayer player) {
        return player != null && player.hasPermissions(2);
    }

    /** The colony at the player's feet, or null. */
    public static IColony colonyAt(final ServerPlayer player) {
        if (player == null) {
            return null;
        }
        try {
            return IColonyManager.getInstance().getColonyByPosFromWorld(player.level(), player.blockPosition());
        } catch (final Throwable t) {
            return null;
        }
    }

    private static boolean standsIn(final ServerPlayer player, final IColony colony) {
        final IColony here = colonyAt(player);
        return here != null && colony != null && here.getID() == colony.getID()
                && here.getDimension().equals(colony.getDimension());
    }

    /**
     * Whether this player may act for the colony: a manager, or an operator standing in it. An
     * operator acting for a colony that is not theirs is logged.
     */
    public static boolean canAct(final ServerPlayer player, final IColony colony) {
        if (player == null || colony == null) {
            return false;
        }
        if (isManager(colony, player.getUUID())) {
            return true;
        }
        if (isOp(player) && standsIn(player, colony)) {
            Warfare.LOGGER.info("[caravan] op {} acted for {}", player.getGameProfile().getName(), colony.getName());
            return true;
        }
        return false;
    }

    /** Whether this player may see the colony's dealings: hut access, or the right to act. */
    public static boolean canView(final ServerPlayer player, final IColony colony) {
        if (player == null || colony == null) {
            return false;
        }
        if (isManager(colony, player.getUUID()) || isOp(player) && standsIn(player, colony)) {
            return true;
        }
        try {
            return colony.getPermissions().hasPermission(player, Action.ACCESS_HUTS);
        } catch (final Throwable t) {
            return false;
        }
    }

    /**
     * "My colony", for {@code /caravan}: the colony at the player's position if they are a manager
     * there (or an operator); otherwise the only colony in this dimension where they are a manager;
     * otherwise null ("stand in your colony").
     */
    public static IColony myColony(final ServerPlayer player) {
        if (player == null) {
            return null;
        }
        final IColony here = colonyAt(player);
        if (here != null && (isManager(here, player.getUUID()) || isOp(player))) {
            return here;
        }
        IColony only = null;
        try {
            for (final IColony colony : IColonyManager.getInstance().getColonies(player.level())) {
                if (isManager(colony, player.getUUID())) {
                    if (only != null) {
                        return null;
                    }
                    only = colony;
                }
            }
        } catch (final Throwable t) {
            return null;
        }
        return only;
    }

    /** The colony whose dealings a view command shows: the one they stand in if they may see it, else {@link #myColony}. */
    public static IColony viewColony(final ServerPlayer player) {
        final IColony here = colonyAt(player);
        if (here != null && canView(player, here)) {
            return here;
        }
        return myColony(player);
    }

    /** Every colony, in every dimension, where this player is a manager. */
    public static List<IColony> managed(final ServerPlayer player) {
        final List<IColony> out = new ArrayList<>();
        if (player == null) {
            return out;
        }
        try {
            for (final IColony colony : IColonyManager.getInstance().getAllColonies()) {
                if (isManager(colony, player.getUUID())) {
                    out.add(colony);
                }
            }
        } catch (final Throwable ignored) {
            // no colony manager: no colonies
        }
        return out;
    }
}
