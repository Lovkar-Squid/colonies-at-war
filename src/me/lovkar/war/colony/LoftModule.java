package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.IPersistentModule;
import me.lovkar.war.WarConfig;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Plunder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The loft: the Caravan Post's pigeons and eagles, which are home and which are out, what each takes
 * and how fast. It keeps nothing of its own - a bird is a trip in the {@link Caravans} data, and the
 * count at home is what the post's level keeps less the birds away - so there is nothing to save
 * here and nothing that can drift from the trips.
 */
public class LoftModule extends AbstractBuildingModule implements IPersistentModule {

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony colony = building == null ? null : building.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !(building instanceof BuildingCaravanPost post)) {
            buf.writeVarInt(0);
            buf.writeBoolean(false);
            buf.writeBoolean(false);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final long now = level.getServer().overworld().getGameTime();
        final List<Caravans.Trip> out = new ArrayList<>();
        for (final Caravans.Trip t : Caravans.involving(level, colony.getID())) {
            if (t.isBird() && t.from == colony.getID()) {
                out.add(t);
            }
        }
        buf.writeVarInt(post.getBuildingLevel());
        buf.writeBoolean(WarConfig.birds());
        buf.writeBoolean(Caravans.falconry(colony));
        buf.writeVarInt(Caravans.kept(post, Caravans.KIND_PIGEON));
        buf.writeVarInt(Caravans.birdsAtHome(level, post, Caravans.KIND_PIGEON));
        buf.writeVarInt(Caravans.kept(post, Caravans.KIND_EAGLE));
        buf.writeVarInt(Caravans.birdsAtHome(level, post, Caravans.KIND_EAGLE));
        buf.writeVarInt(WarConfig.pigeonItems());
        buf.writeVarInt(WarConfig.eagleStacks());
        buf.writeVarInt(WarConfig.eagleLevel());
        buf.writeVarInt(out.size());
        for (final Caravans.Trip t : out) {
            buf.writeUtf(t.kind);
            buf.writeUtf(t.toName);
            buf.writeBoolean(Caravans.OUT.equals(t.phase));
            buf.writeVarInt((int) Math.max(0, (Caravans.OUT.equals(t.phase) ? t.arrive : t.home) - now));
            buf.writeVarInt(Plunder.count(t.goods));
        }
    }
}
