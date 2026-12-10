package me.lovkar.war.colony;

import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import me.lovkar.war.Warfare;
import me.lovkar.war.client.MarketWindow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's copy of the Market tab: the allies, the builders' waiting requests, the trades and
 * the asks. Read in exactly the order {@link MarketModule} writes it.
 */
public class MarketModuleView extends AbstractBuildingModuleView {

    /** An ally a trade or an ask may be proposed to; {@code cap} is its post's load in stacks, 0 without one. */
    public record Ally(int id, String name, boolean notice, int cap) {
    }

    /**
     * A builder's waiting request, and the call for help made for it if there is one ({@code posted} 0:
     * none). {@code by}: who took the call on, or while it is open every ally it was passed to.
     */
    public record Request(ItemStack item, int count, String who, String token, long posted, String state, String by, int hours) {
    }

    /** A trade, both halves. {@code here}: how much of this post's half has reached it. */
    public record Trade(long id, int a, int b, String aName, String bName, ItemStack give, int giveCount, ItemStack want,
                        int wantCount, String state, int hours, boolean packedA, boolean packedB, boolean sentA, boolean sentB,
                        int here) {
    }

    /** An ask or a call for help. {@code here}: how much of it has reached this post, when this post is gathering it. */
    public record Ask(long id, int from, String fromName, int to, String toName, String kind, ItemStack item, int count,
                      String state, int by, String byName, String who, int hours, int here) {
        public boolean help() {
            return "help".equals(kind);
        }
    }

    private int me;
    private String myName = "";
    private int cap;
    private boolean enabled;
    private final List<Ally> allies = new ArrayList<>();
    private final List<Request> requests = new ArrayList<>();
    private final List<Trade> trades = new ArrayList<>();
    private final List<Ask> asks = new ArrayList<>();

    @Override
    public void deserialize(final @NotNull RegistryFriendlyByteBuf buf) {
        allies.clear();
        requests.clear();
        trades.clear();
        asks.clear();
        me = buf.readVarInt();
        myName = buf.readUtf();
        cap = buf.readVarInt();
        enabled = buf.readBoolean();
        final int allyCount = buf.readVarInt();
        for (int i = 0; i < allyCount; i++) {
            allies.add(new Ally(buf.readVarInt(), buf.readUtf(), buf.readBoolean(), buf.readVarInt()));
        }
        final int requestCount = buf.readVarInt();
        for (int i = 0; i < requestCount; i++) {
            final ItemStack item = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            requests.add(new Request(item, buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readVarLong(), buf.readUtf(),
                    buf.readUtf(), buf.readVarInt()));
        }
        final int tradeCount = buf.readVarInt();
        for (int i = 0; i < tradeCount; i++) {
            final long id = buf.readVarLong();
            final int a = buf.readVarInt();
            final int b = buf.readVarInt();
            final String aName = buf.readUtf();
            final String bName = buf.readUtf();
            final ItemStack give = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            final int giveCount = buf.readVarInt();
            final ItemStack want = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            trades.add(new Trade(id, a, b, aName, bName, give, giveCount, want, buf.readVarInt(), buf.readUtf(), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt()));
        }
        final int askCount = buf.readVarInt();
        for (int i = 0; i < askCount; i++) {
            final long id = buf.readVarLong();
            final int from = buf.readVarInt();
            final String fromName = buf.readUtf();
            final int to = buf.readVarInt();
            final String toName = buf.readUtf();
            final String kind = buf.readUtf();
            final ItemStack item = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            asks.add(new Ask(id, from, fromName, to, toName, kind, item, buf.readVarInt(), buf.readUtf(), buf.readVarInt(),
                    buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readVarInt()));
        }
    }

    /** This colony's id. */
    public int me() {
        return me;
    }

    public String myName() {
        return myName;
    }

    /** This post's load in stacks; 0 while it is not built. */
    public int cap() {
        return cap;
    }

    public boolean enabled() {
        return enabled;
    }

    public List<Ally> allies() {
        return allies;
    }

    public Ally ally(final int id) {
        for (final Ally a : allies) {
            if (a.id() == id) {
                return a;
            }
        }
        return null;
    }

    public List<Request> requests() {
        return requests;
    }

    public List<Trade> trades() {
        return trades;
    }

    public List<Ask> asks() {
        return asks;
    }

    @Override
    public BOWindow getWindow() {
        return new MarketWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        return ResourceLocation.fromNamespaceAndPath("minecolonies", "textures/gui/modules/stock.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable("com.colonies_at_war.gui.market.tab");
    }
}
