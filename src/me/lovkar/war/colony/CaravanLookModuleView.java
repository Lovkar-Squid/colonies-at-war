package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.Warfare;
import me.lovkar.war.client.CaravanLookWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** The client's copy of the post's Wagon tab: read in exactly the order {@link CaravanLookModule} writes it. */
public class CaravanLookModuleView extends AbstractBuildingModuleView {

    /** One look the server offers: its number, the end of its lang keys, the supporter rank it needs, and whether the owner's tier unlocks it. */
    public record Look(int id, String key, int rank, boolean unlocked) {
    }

    private int level;
    private int chosen;
    private int shown;
    private boolean looksOn;
    private int ownerRank;
    private final List<Look> looks = new ArrayList<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        looks.clear();
        level = buf.readVarInt();
        chosen = buf.readVarInt();
        shown = buf.readVarInt();
        looksOn = buf.readBoolean();
        ownerRank = buf.readVarInt();
        final int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            looks.add(new Look(buf.readVarInt(), buf.readUtf(), buf.readVarInt(), buf.readBoolean()));
        }
    }

    public int level() {
        return level;
    }

    /** The look the post has chosen (kept even while the owner's tier does not unlock it). */
    public int chosen() {
        return chosen;
    }

    /** The look its wagons wear now. */
    public int shown() {
        return shown;
    }

    /** Whether the server reads the supporter list at all ({@code supporterLooks}). */
    public boolean looksOn() {
        return looksOn;
    }

    /** 1 when the colony owner is a listed supporter (the server does not say which tier), else 0. */
    public int ownerRank() {
        return ownerRank;
    }

    public List<Look> looks() {
        return looks;
    }

    @Override
    public BOWindow getWindow() {
        return new CaravanLookWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "textures/gui/wagon.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.wagon.tab");
    }
}
