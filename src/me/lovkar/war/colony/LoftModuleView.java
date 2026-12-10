package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.Warfare;
import me.lovkar.war.client.LoftWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** The client's copy of the loft: read in exactly the order {@link LoftModule} writes it. */
public class LoftModuleView extends AbstractBuildingModuleView {

    /** A bird of this post that is away: which, where to, going out or coming home, how long until, what it carries. */
    public record Away(String kind, String to, boolean outbound, int ticksLeft, int items) {
    }

    private int level;
    private boolean enabled;
    private boolean falconry;
    private int pigeons;
    private int pigeonsHome;
    private int eagles;
    private int eaglesHome;
    private int pigeonItems;
    private int eagleStacks;
    private int eagleLevel;
    private final List<Away> away = new ArrayList<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        away.clear();
        level = buf.readVarInt();
        enabled = buf.readBoolean();
        falconry = buf.readBoolean();
        pigeons = buf.readVarInt();
        pigeonsHome = buf.readVarInt();
        eagles = buf.readVarInt();
        eaglesHome = buf.readVarInt();
        pigeonItems = buf.readVarInt();
        eagleStacks = buf.readVarInt();
        eagleLevel = buf.readVarInt();
        final int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            away.add(new Away(buf.readUtf(), buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt()));
        }
    }

    public int level() {
        return level;
    }

    /** Whether the server keeps birds at all. */
    public boolean enabled() {
        return enabled;
    }

    /** Whether the colony has the Falconry research, which brings the first eagle from post level 2. */
    public boolean falconry() {
        return falconry;
    }

    public int pigeons() {
        return pigeons;
    }

    public int pigeonsHome() {
        return pigeonsHome;
    }

    public int eagles() {
        return eagles;
    }

    public int eaglesHome() {
        return eaglesHome;
    }

    /** Items in the one stack a pigeon carries. */
    public int pigeonItems() {
        return pigeonItems;
    }

    /** Whole stacks an eagle carries. */
    public int eagleStacks() {
        return eagleStacks;
    }

    /** The post level that keeps the first eagle without Falconry. */
    public int eagleLevel() {
        return eagleLevel;
    }

    public List<Away> away() {
        return away;
    }

    @Override
    public BOWindow getWindow() {
        return new LoftWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "textures/gui/loft.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.loft.tab");
    }
}
