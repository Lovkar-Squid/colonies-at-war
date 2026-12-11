package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.Warfare;
import me.lovkar.war.client.CaravanBayWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's copy of the Caravan Post's bay: the post's numbers, the neighbours it can send to,
 * the manifest, the carters and the trips on the road. Read in exactly the order the bay module
 * writes it; the window only ever reads this.
 */
public class CaravanBayModuleView extends AbstractBuildingModuleView {

    /** A neighbour: how far, how long one way, and why a caravan may not go there now ("" when it may). */
    public record Place(int id, String name, boolean ally, int blocks, int ticks, String reason, String bird, int birdTicks,
                        String birdReason) {
        public boolean open() {
            return reason.isEmpty();
        }

        /** Whether a bird of the loft could take what is loaded for this neighbour right now. */
        public boolean birdOpen() {
            return !bird.isEmpty();
        }
    }

    /** A manifest line: where, what, how many, how many are in the post, and for which dealing ({@code send}: a gift). */
    public record Line(int to, ItemStack kind, int count, int loaded, String purpose, long ref) {
        public boolean complete() {
            return loaded >= count;
        }

        /** A gift: the player's to load and unload. The rest are the Market's and go by themselves. */
        public boolean gift() {
            return "send".equals(purpose);
        }
    }

    /** A carter, and the line the window shows for him. */
    public record Carter(String name, String key, String arg, boolean free) {
    }

    /** A trip from this post, or coming to this colony. */
    public record Trip(long id, boolean outgoing, String other, String phase, int ticksLeft, int guards, int items,
                       int robbed, int setOutWith, String kind) {
        /** A pigeon's or an eagle's trip rather than a caravan's. */
        public boolean bird() {
            return "pigeon".equals(kind) || "eagle".equals(kind);
        }
    }

    private int level;
    private int cap;
    private int slots;
    private int guardsFit;
    private boolean assignedGuards;
    private int porch;
    private boolean enabled;
    private int pigeonsHome;
    private int pigeons;
    private int eaglesHome;
    private int eagles;
    private final List<Place> places = new ArrayList<>();
    private final List<Line> lines = new ArrayList<>();
    private final List<Carter> carters = new ArrayList<>();
    private final List<Trip> trips = new ArrayList<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        places.clear();
        lines.clear();
        carters.clear();
        trips.clear();
        level = buf.readVarInt();
        cap = buf.readVarInt();
        slots = buf.readVarInt();
        guardsFit = buf.readVarInt();
        assignedGuards = buf.readBoolean();
        porch = buf.readVarInt();
        enabled = buf.readBoolean();
        pigeonsHome = buf.readVarInt();
        pigeons = buf.readVarInt();
        eaglesHome = buf.readVarInt();
        eagles = buf.readVarInt();
        final int placeCount = buf.readVarInt();
        for (int i = 0; i < placeCount; i++) {
            places.add(new Place(buf.readVarInt(), buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readUtf()));
        }
        final int lineCount = buf.readVarInt();
        for (int i = 0; i < lineCount; i++) {
            final int to = buf.readVarInt();
            final ItemStack kind = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            lines.add(new Line(to, kind, buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readVarLong()));
        }
        final int carterCount = buf.readVarInt();
        for (int i = 0; i < carterCount; i++) {
            carters.add(new Carter(buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readBoolean()));
        }
        final int tripCount = buf.readVarInt();
        for (int i = 0; i < tripCount; i++) {
            trips.add(new Trip(buf.readVarLong(), buf.readBoolean(), buf.readUtf(), buf.readUtf(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf()));
        }
    }

    public int level() {
        return level;
    }

    /** Stacks one caravan carries. */
    public int cap() {
        return cap;
    }

    /** The post's guard slots at its level: the most guards one caravan takes. */
    public int slots() {
        return slots;
    }

    /** Guards fit to go right now: the post's assigned ones, or with none assigned the War Room's it would borrow. */
    public int guardsFit() {
        return guardsFit;
    }

    /** Whether the post has guards assigned in its Guards tab (else the War Room lends its own). */
    public boolean assignedGuards() {
        return assignedGuards;
    }

    /** Items waiting on this colony's porch for room. */
    public int porch() {
        return porch;
    }

    /** Whether the server lets caravans go at all. */
    public boolean enabled() {
        return enabled;
    }

    /** Pigeons in the loft now, and how many it keeps. */
    public int pigeonsHome() {
        return pigeonsHome;
    }

    public int pigeons() {
        return pigeons;
    }

    public int eaglesHome() {
        return eaglesHome;
    }

    public int eagles() {
        return eagles;
    }

    public List<Place> places() {
        return places;
    }

    public Place place(final int id) {
        for (final Place p : places) {
            if (p.id() == id) {
                return p;
            }
        }
        return null;
    }

    public List<Line> lines() {
        return lines;
    }

    public List<Line> linesFor(final int to) {
        final List<Line> out = new ArrayList<>();
        for (final Line line : lines) {
            if (line.to() == to) {
                out.add(line);
            }
        }
        return out;
    }

    /** The gift lines for {@code to}, in stacks: what Send takes, as the server counts it. */
    public int wantedStacks(final int to) {
        int stacks = 0;
        for (final Line line : linesFor(to)) {
            if (line.gift()) {
                stacks += CaravanBayModule.stacksOf(line.kind(), line.count());
            }
        }
        return stacks;
    }

    public int loadedStacks(final int to) {
        int stacks = 0;
        for (final Line line : linesFor(to)) {
            if (line.gift()) {
                stacks += CaravanBayModule.stacksOf(line.kind(), Math.min(line.loaded(), line.count()));
            }
        }
        return stacks;
    }

    /** The gift lines for {@code to}, in items: how much of the load asked for is in the post. */
    public int loadedItems(final int to) {
        int items = 0;
        for (final Line line : linesFor(to)) {
            if (line.gift()) {
                items += Math.min(line.loaded(), line.count());
            }
        }
        return items;
    }

    /** The gift lines for {@code to}, in items: the load the manifest asks for. */
    public int wantedItems(final int to) {
        int items = 0;
        for (final Line line : linesFor(to)) {
            if (line.gift()) {
                items += line.count();
            }
        }
        return items;
    }

    public List<Carter> carters() {
        return carters;
    }

    public int freeCarters() {
        int free = 0;
        for (final Carter c : carters) {
            if (c.free()) {
                free++;
            }
        }
        return free;
    }

    public List<Trip> trips() {
        return trips;
    }

    @Override
    public BOWindow getWindow() {
        return new CaravanBayWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "textures/gui/convoy.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.caravan.tab");
    }
}
