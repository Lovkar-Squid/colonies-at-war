package me.lovkar.war.network;

import me.lovkar.war.Count;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.util.MessageUtils;
import me.lovkar.war.Warfare;
import me.lovkar.war.wall.WallOrders;
import me.lovkar.war.wall.WallPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * What the War Room's wall panel may ask for: raise it, mend it, or take a piece off the plan.
 *
 * <p>One packet for all of it, because they are the same decision with a different verb, and
 * because every one of them is re-checked here anyway - who is asking, whether they may manage the
 * colony's huts, and whether the piece is one the colony actually planned. A client that invents a
 * position gets nothing.</p>
 */
public record WallActionMessage(BlockPos building, String what, BlockPos piece, int level)
        implements CustomPacketPayload {

    /** Raise every piece to {@code level}. */
    public static final String UPGRADE_ALL = "upgrade_all";
    /** Rebuild whatever is broken or missing, at the level it is already meant to be. */
    public static final String REPAIR_ALL = "repair_all";
    /** Raise one piece. */
    public static final String UPGRADE_ONE = "upgrade_one";
    /** Stop calling one piece part of the wall. The blocks stay where they are. */
    public static final String FORGET_ONE = "forget_one";

    public static final CustomPacketPayload.Type<WallActionMessage> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "wall_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WallActionMessage> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> {
                buf.writeBlockPos(msg.building());
                buf.writeUtf(msg.what());
                buf.writeBlockPos(msg.piece());
                buf.writeVarInt(msg.level());
            }, buf -> new WallActionMessage(buf.readBlockPos(), buf.readUtf(),
                    buf.readBlockPos(), buf.readVarInt()));

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final WallActionMessage message, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            final ServerLevel level = player.serverLevel();
            final IColony colony = IColonyManager.getInstance()
                    .getColonyByPosFromWorld(level, message.building());
            if (colony == null || !colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS)) {
                return;
            }
            final WallPlan plan = WallPlan.of(level);
            final int id = colony.getID();
            final int want = Math.max(1, Math.min(5, message.level()));

            switch (message.what()) {
                case UPGRADE_ALL -> {
                    plan.wantAll(id, want);
                    final int asked = order(level, colony, plan.all(id), want);
                    Warfare.LOGGER.info("[wall] {} raised the whole wall of {} to level {} ({} order(s))",
                            player.getGameProfile().getName(), colony.getName(), want, asked);
                    MessageUtils.format(Component.translatable(
                            "com.colonies_at_war.gui.walls.ordered", Count.of(Count.Noun.PIECE, asked), want)).sendTo(player);
                }
                case REPAIR_ALL -> {
                    final int asked = repairAll(level, colony);
                    MessageUtils.format(Component.translatable(
                            "com.colonies_at_war.gui.walls.mending", Count.of(Count.Noun.PIECE, asked))).sendTo(player);
                }
                case UPGRADE_ONE -> upgradeOne(level, colony, message.piece(), want);
                case FORGET_ONE -> forgetOne(level, colony, message.piece());
                default -> {
                    // a verb this version does not know: do nothing rather than guess
                }
            }
        });
    }

    /**
     * Mend the wall: every planned piece that is broken or missing is asked for again, at the level
     * it is already meant to be. The wall panel's "repair" and {@code /war repair} both come here.
     *
     * @return how many pieces were ordered
     */
    public static int repairAll(final ServerLevel level, final IColony colony) {
        int asked = 0;
        for (final WallPlan.Piece piece : WallPlan.of(level).all(colony.getID())) {
            if (WallOrders.raise(level, colony, piece,
                    WallOrders.builtLevel(level, piece.pos()) > 0
                            ? WorkOrderType.REPAIR : WorkOrderType.BUILD)) {
                asked++;
            }
        }
        return asked;
    }

    /**
     * Raise one planned piece to {@code want}. The wall panel's per-piece raise and
     * {@code /war raise <level> at <pos>} both come here.
     *
     * @return how many orders were made (0 or 1), or -1 when the colony planned no piece there
     */
    public static int upgradeOne(final ServerLevel level, final IColony colony, final BlockPos pos, final int want) {
        final WallPlan plan = WallPlan.of(level);
        final WallPlan.Piece piece = plan.at(colony.getID(), pos);
        if (piece == null) {
            return -1;
        }
        plan.want(colony.getID(), piece.pos(), want);
        return order(level, colony, List.of(piece.at(want)), want);
    }

    /**
     * Stop calling one piece part of the wall, and take back its work order. The blocks stay. The
     * wall panel's per-piece forget and {@code /war forget at <pos>} both come here.
     *
     * @return whether the colony had planned a piece there
     */
    public static boolean forgetOne(final ServerLevel level, final IColony colony, final BlockPos pos) {
        WallOrders.cancel(colony, pos);
        return WallPlan.of(level).forget(colony.getID(), pos);
    }

    /** Ask for every piece that is not already at the level it should be. */
    private static int order(final ServerLevel level, final IColony colony,
                             final List<WallPlan.Piece> pieces, final int want) {
        int asked = 0;
        for (final WallPlan.Piece piece : new ArrayList<>(pieces)) {
            final int built = WallOrders.builtLevel(level, piece.pos());
            if (built == want) {
                continue;                          // already what it should be
            }
            final WorkOrderType type = built > 0 ? WorkOrderType.UPGRADE : WorkOrderType.BUILD;
            if (WallOrders.raise(level, colony, piece.at(want), type)) {
                asked++;
            }
        }
        return asked;
    }
}
