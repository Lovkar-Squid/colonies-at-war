package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.client.AlliesWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The client's copy of the Allies tab: the colonies around, and the letters. Read in exactly the
 * order {@link AlliesModule} writes it.
 */
public class AlliesModuleView extends AbstractBuildingModuleView {

    /**
     * One colony and where this one stands with it. Hours are 0 when the thing is not so;
     * {@code noOffer} is why an alliance cannot be offered, as a reason {@code Terms.text} reads, or "".
     */
    public record Neighbour(int id, String name, String state, int standing, int blocks, int noticeHours, int noticeBy,
                            String offerKind, boolean offerMine, int offerHours, int untrustedHours, int betrayedHours,
                            String noOffer, int outRoad, int outItems, int outMinutes, int outLoading, int inRoad,
                            int inItems, int inMinutes, int inLoading, int deals) {
        public boolean allied() {
            return "allied".equals(state);
        }

        public boolean allianceOffered() {
            return "alliance".equals(offerKind);
        }
    }

    /**
     * One letter: when (to compare with a read mark), how many minutes ago, from whom, and what it says. It reads
     * as {@link Letters#text} reads it in chat, so a stored key (a bird's kind, a deal, "Millbrook and Farrow")
     * translates here too.
     */
    public record Letter(long t, int minutesAgo, String from, boolean important, String key, List<String> args) {
        public Component text() {
            return Letters.text(key, args);
        }
    }

    private int me;
    private String myName = "";
    private final List<Neighbour> neighbours = new ArrayList<>();
    private final List<Letter> letters = new ArrayList<>();
    /** Per reader: the time of the oldest letter they have not read; Long.MAX_VALUE when they have read all. */
    private final Map<UUID, Long> firstUnread = new HashMap<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        neighbours.clear();
        letters.clear();
        firstUnread.clear();
        me = buf.readVarInt();
        myName = buf.readUtf();
        final int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            neighbours.add(new Neighbour(buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readUtf(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
        }
        final int letterCount = buf.readVarInt();
        for (int i = 0; i < letterCount; i++) {
            final long t = buf.readVarLong();
            final int ago = buf.readVarInt();
            final String from = buf.readUtf();
            final boolean important = buf.readBoolean();
            final String key = buf.readUtf();
            final int argCount = buf.readVarInt();
            final List<String> args = new ArrayList<>();
            for (int a = 0; a < argCount; a++) {
                args.add(buf.readUtf());
            }
            letters.add(new Letter(t, ago, from, important, key, List.copyOf(args)));
        }
        final int readerCount = buf.readVarInt();
        for (int i = 0; i < readerCount; i++) {
            final UUID one = new UUID(buf.readLong(), buf.readLong());
            firstUnread.put(one, buf.readVarLong());
        }
    }

    public int me() {
        return me;
    }

    public String myName() {
        return myName;
    }

    public List<Neighbour> neighbours() {
        return neighbours;
    }

    /** The newest last. */
    public List<Letter> letters() {
        return letters;
    }

    /** Whether this player has not read this letter yet; someone the post knows no read mark of has read everything. */
    public boolean unread(final UUID player, final Letter letter) {
        final Long first = player == null ? null : firstUnread.get(player);
        return first != null && letter.t() >= first;
    }

    public int unreadCount(final UUID player) {
        int n = 0;
        for (final Letter l : letters) {
            if (unread(player, l)) {
                n++;
            }
        }
        return n;
    }

    @Override
    public BOWindow getWindow() {
        return new AlliesWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath("minecolonies", "textures/gui/modules/connection.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.allies.tab");
    }
}
