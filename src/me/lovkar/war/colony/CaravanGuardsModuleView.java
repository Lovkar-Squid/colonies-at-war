package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.Warfare;
import me.lovkar.war.client.CaravanGuardsWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** The client's copy of the post's Guards tab: read in exactly the order {@link CaravanGuardsModule} writes it. */
public class CaravanGuardsModuleView extends AbstractBuildingModuleView {

    /**
     * One guard of the colony: his citizen id and name, his job's and hut's names (the hut's own name when the
     * player gave it one, else its type's key), the hut's level, what he is doing ({@link CaravanGuardsModule#HOME}
     * and the rest), whether he is assigned here and whether to another post.
     */
    public record Guard(int id, String name, String jobKey, String hutName, String hutKey, int hutLevel, int state,
                        boolean here, boolean elsewhere) {
    }

    private int level;
    private int slots;
    private int assigned;
    private int lent;
    private final List<Guard> guards = new ArrayList<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        guards.clear();
        level = buf.readVarInt();
        slots = buf.readVarInt();
        assigned = buf.readVarInt();
        lent = buf.readVarInt();
        final int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            guards.add(new Guard(buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readVarInt(),
                    buf.readVarInt(), buf.readBoolean(), buf.readBoolean()));
        }
    }

    public int level() {
        return level;
    }

    /** How many guards the post may have assigned at its level. */
    public int slots() {
        return slots;
    }

    /** How many are assigned now; more than {@link #slots} after the post was levelled down. */
    public int assigned() {
        return assigned;
    }

    /** With nobody assigned: how many of the War Room's guards a caravan would take now. */
    public int lent() {
        return lent;
    }

    /** Whether one more guard fits. */
    public boolean room() {
        return assigned < slots;
    }

    /** The colony's guards, the assigned ones first. */
    public List<Guard> guards() {
        return guards;
    }

    @Override
    public BOWindow getWindow() {
        return new CaravanGuardsWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "textures/gui/guards.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.guards.tab");
    }
}
