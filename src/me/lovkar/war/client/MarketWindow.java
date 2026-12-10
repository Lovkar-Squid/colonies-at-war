package me.lovkar.war.client;

import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.ItemIcon;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.controls.TextField;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.MarketModule;
import me.lovkar.war.colony.MarketModuleView;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Caravan Post's Market tab, in three pages.
 *
 * <p><b>Builders</b>: what this colony's builders are waiting for, each with "Ask allies" - one
 * press passes the request to every ally, and the first to take it on sends it by caravan straight
 * into the builder's hut. Once asked, the row says how it stands.</p>
 *
 * <p><b>Deals</b>: every trade, ask and call for help this colony is in, and those it may answer -
 * the ones waiting for this colony first, with Accept, then its own, then the finished ones of the
 * last day. Each says where it stands in a few words: "packed, waiting for Millbrook".</p>
 *
 * <p><b>Propose</b>: pick an ally with the arrows, Trade or Ask, then what you give and what you want
 * from the shelf below (the bay's search), how many, and Propose. When it cannot go, the line beside
 * the button says why, in the server's words.</p>
 */
public class MarketWindow extends AbstractModuleWindow<MarketModuleView> {

    private static final ResourceLocation LAYOUT = ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/market.xml");
    private static final int MOST_FOUND = 80;
    private static final List<Item> SHELF = List.of(Items.BREAD, Items.COOKED_BEEF, Items.BAKED_POTATO, Items.APPLE, Items.WHEAT,
            Items.CARROT, Items.OAK_LOG, Items.SPRUCE_LOG, Items.OAK_PLANKS, Items.SPRUCE_PLANKS, Items.COBBLESTONE,
            Items.STONE_BRICKS, Items.BRICKS, Items.GLASS, Items.COAL, Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT,
            Items.LEATHER, Items.WHITE_WOOL, Items.STRING, Items.PAPER, Items.TORCH, Items.EMERALD, Items.DIAMOND);

    private static final int BUILDERS = 0;
    private static final int DEALS = 1;
    private static final int PROPOSE = 2;

    /** One row of the Deals page: a trade or an ask, and how near the top it goes. */
    private record Deal(MarketModuleView.Trade trade, MarketModuleView.Ask ask, int rank) {
    }

    private final List<Deal> deals = new ArrayList<>();
    private final List<ItemStack> found = new ArrayList<>();
    private String looked = null;
    private int page = BUILDERS;
    private int selected = -1;
    private boolean asking = false;
    private ItemStack give = ItemStack.EMPTY;
    private ItemStack want = ItemStack.EMPTY;
    /** Ticks to leave a pressed button grey before the view's answer is trusted again. */
    private int sent = 0;

    public MarketWindow(final MarketModuleView view) {
        super(view, LAYOUT);
        button("info", () -> new WindowInfo(moduleView.getBuildingView()).open());
        button("pagebuilders", () -> page(BUILDERS));
        button("pagedeals", () -> page(DEALS));
        button("pagepropose", () -> page(PROPOSE));
        button("prev", () -> step(-1));
        button("next", () -> step(1));
        button("modetrade", () -> asking = false);
        button("modeask", () -> asking = true);
        button("propose", this::propose);
        list("requests", () -> moduleView.requests().size(), (i, row) -> fillRequest(i, row));
        list("deals", deals::size, (i, row) -> fillDeal(deals.get(i), row));
        list("items", found::size, (i, row) -> fillShelf(found.get(i), row));
        final TextField giveCount = findPaneOfTypeByID("givecount", TextField.class);
        if (giveCount != null) {
            giveCount.setText("64");
        }
        final TextField wantCount = findPaneOfTypeByID("wantcount", TextField.class);
        if (wantCount != null) {
            wantCount.setText("64");
        }
        look("");
        page(moduleView.requests().isEmpty() && waitingForUs() > 0 ? DEALS : BUILDERS);
        refresh();
    }

    private void button(final String id, final Runnable action) {
        final ButtonImage b = findPaneOfTypeByID(id, ButtonImage.class);
        if (b != null) {
            b.setHandler(clicked -> action.run());
        }
    }

    private interface Filler {
        void fill(int index, Pane row);
    }

    private void list(final String id, final java.util.function.IntSupplier count, final Filler filler) {
        final ScrollingList list = findPaneOfTypeByID(id, ScrollingList.class);
        if (list == null) {
            return;
        }
        list.setDataProvider(new ScrollingList.DataProvider() {
            @Override
            public int getElementCount() {
                return count.getAsInt();
            }

            @Override
            public void updateElement(final int index, final Pane row) {
                if (index < count.getAsInt()) {
                    filler.fill(index, row);
                }
            }
        });
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        final TextField search = findPaneOfTypeByID("search", TextField.class);
        if (search != null) {
            look(search.getText());
        }
        if (sent > 0) {
            sent--;
        }
        refresh();
    }

    private void page(final int which) {
        page = which;
        show("builderspage", which == BUILDERS);
        show("dealspage", which == DEALS);
        show("proposepage", which == PROPOSE);
        enable("pagebuilders", which != BUILDERS);
        enable("pagedeals", which != DEALS);
        enable("pagepropose", which != PROPOSE);
    }

    private void show(final String id, final boolean visible) {
        final Pane pane = findPaneByID(id);
        if (pane != null) {
            pane.setVisible(visible);
        }
    }

    private void enable(final String id, final boolean enabled) {
        final ButtonImage b = findPaneOfTypeByID(id, ButtonImage.class);
        if (b != null) {
            b.setEnabled(enabled);
        }
    }

    private void text(final String id, final Component text) {
        final Text t = findPaneOfTypeByID(id, Text.class);
        if (t != null) {
            t.setText(text);
        }
    }

    // ------------------------------------------------------------------ what is shown

    /** Trades offered to us, asks made of us and allies' calls for help nobody has taken: they wait for us. */
    private int waitingForUs() {
        int n = 0;
        for (final MarketModuleView.Trade t : moduleView.trades()) {
            if ("offered".equals(t.state()) && t.b() == moduleView.me()) {
                n++;
            }
        }
        for (final MarketModuleView.Ask a : moduleView.asks()) {
            if ("open".equals(a.state()) && a.from() != moduleView.me()) {
                n++;
            }
        }
        return n;
    }

    private int openDeals() {
        int n = 0;
        for (final MarketModuleView.Trade t : moduleView.trades()) {
            if ("offered".equals(t.state()) || "accepted".equals(t.state())) {
                n++;
            }
        }
        for (final MarketModuleView.Ask a : moduleView.asks()) {
            if ("open".equals(a.state()) || "accepted".equals(a.state()) || "sent".equals(a.state())) {
                n++;
            }
        }
        return n;
    }

    private void sortDeals() {
        deals.clear();
        final int me = moduleView.me();
        for (final MarketModuleView.Trade t : moduleView.trades()) {
            final int rank = "offered".equals(t.state()) && t.b() == me ? 0
                    : "offered".equals(t.state()) || "accepted".equals(t.state()) ? 1 : 2;
            deals.add(new Deal(t, null, rank));
        }
        for (final MarketModuleView.Ask a : moduleView.asks()) {
            final boolean live = "open".equals(a.state()) || "accepted".equals(a.state()) || "sent".equals(a.state());
            final int rank = "open".equals(a.state()) && a.from() != me ? 0 : live ? 1 : 2;
            deals.add(new Deal(null, a, rank));
        }
        // newest first within a rank: ids count up
        deals.sort((x, y) -> x.rank() != y.rank() ? Integer.compare(x.rank(), y.rank()) : Long.compare(id(y), id(x)));
    }

    private static long id(final Deal d) {
        return d.trade() != null ? d.trade().id() : d.ask().id();
    }

    private void refresh() {
        sortDeals();
        choose();
        final int waiting = waitingForUs();
        text("status", moduleView.allies().isEmpty()
                ? Component.translatable("com.colonies_at_war.gui.market.no_allies").withStyle(ChatFormatting.DARK_GRAY)
                : waiting > 0
                ? Component.translatable("com.colonies_at_war.gui.market.status_waiting", moduleView.allies().size(), openDeals(), waiting)
                        .withStyle(ChatFormatting.DARK_BLUE)
                : Component.translatable("com.colonies_at_war.gui.market.status", moduleView.allies().size(), openDeals())
                        .withStyle(ChatFormatting.BLACK));
        final ButtonImage deals = findPaneOfTypeByID("pagedeals", ButtonImage.class);
        if (deals != null) {
            deals.setText(waiting > 0 ? Component.translatable("com.colonies_at_war.gui.market.page_deals_new", waiting)
                    : Component.translatable("com.colonies_at_war.gui.market.page_deals"));
        }
        refreshPropose();
    }

    // ------------------------------------------------------------------ Builders

    private void fillRequest(final int index, final Pane row) {
        final MarketModuleView.Request r = moduleView.requests().get(index);
        final ItemIcon icon = row.findPaneOfTypeByID("icon", ItemIcon.class);
        if (icon != null) {
            icon.setItem(r.item());
        }
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        if (what != null) {
            what.setText(Component.literal(r.count() + " ").append(r.item().getHoverName()).withStyle(ChatFormatting.BLACK));
        }
        final Text who = row.findPaneOfTypeByID("who", Text.class);
        if (who != null) {
            who.setText(Component.translatable("com.colonies_at_war.gui.market.for_builder", r.who()).withStyle(ChatFormatting.DARK_GRAY));
        }
        final Text state = row.findPaneOfTypeByID("state", Text.class);
        if (state != null) {
            state.setText(r.posted() == 0
                    ? Component.translatable("com.colonies_at_war.gui.market.not_asked").withStyle(ChatFormatting.DARK_GRAY)
                    : Component.translatable("com.colonies_at_war.gui.market.asked", r.posted())
                            .append(MarketModule.askState(true, r.state(), true, false, r.by(), r.by(), r.hours()))
                            .withStyle(ChatFormatting.DARK_BLUE));
        }
        final ButtonImage ask = row.findPaneOfTypeByID("askallies", ButtonImage.class);
        if (ask != null) {
            final boolean anyone = moduleView.allies().stream().anyMatch(a -> !a.notice());
            ask.setText(Component.translatable(r.posted() == 0 ? "com.colonies_at_war.gui.market.ask_allies"
                    : "com.colonies_at_war.gui.market.asked_button"));
            ask.setEnabled(sent == 0 && r.posted() == 0 && anyone && moduleView.enabled());
            ask.setHandler(clicked -> {
                send(CaravanActionMessage.HELP_POST, 0, 0L, r.token(), index + 1);
                sent = 40;
            });
        }
    }

    // ------------------------------------------------------------------ Deals

    private void fillDeal(final Deal deal, final Pane row) {
        final int me = moduleView.me();
        final ItemIcon icon = row.findPaneOfTypeByID("icon", ItemIcon.class);
        final Text title = row.findPaneOfTypeByID("title", Text.class);
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        final Text state = row.findPaneOfTypeByID("state", Text.class);
        final ButtonImage yes = row.findPaneOfTypeByID("yes", ButtonImage.class);
        final ButtonImage no = row.findPaneOfTypeByID("no", ButtonImage.class);
        if (icon == null || title == null || what == null || state == null || yes == null || no == null) {
            return;
        }
        state.setTextWrap(true);
        if (deal.trade() != null) {
            final MarketModuleView.Trade t = deal.trade();
            final boolean a = t.a() == me;
            final String other = a ? t.bName() : t.aName();
            final ItemStack mineKind = a ? t.give() : t.want();
            final int mineCount = a ? t.giveCount() : t.wantCount();
            final ItemStack theirKind = a ? t.want() : t.give();
            final int theirCount = a ? t.wantCount() : t.giveCount();
            icon.setItem(theirKind);
            title.setText(Component.translatable("com.colonies_at_war.gui.market.trade_title", t.id(), other)
                    .withStyle(ChatFormatting.BLACK));
            what.setText(Component.translatable("com.colonies_at_war.gui.market.trade_what",
                    Component.literal(mineCount + " ").append(mineKind.getHoverName()),
                    Component.literal(theirCount + " ").append(theirKind.getHoverName())).withStyle(ChatFormatting.DARK_GRAY));
            final boolean packedMine = a ? t.packedA() : t.packedB();
            final MutableComponent words = MarketModule.tradeState(t.state(), a, packedMine, a ? t.packedB() : t.packedA(),
                    a ? t.sentA() : t.sentB(), a ? t.sentB() : t.sentA(), other, t.hours()).copy();
            if ("accepted".equals(t.state()) && !packedMine) {
                words.append(Component.translatable("com.colonies_at_war.gui.market.here", t.here(), mineCount));
            }
            state.setText(words.withStyle(colour(t.state())));
            final boolean offeredToUs = "offered".equals(t.state()) && t.b() == me;
            final boolean open = "offered".equals(t.state()) || "accepted".equals(t.state());
            final boolean bothPacked = t.packedA() && t.packedB();
            show(yes, offeredToUs, "com.colonies_at_war.gui.market.accept", () -> send(CaravanActionMessage.TRADE_ACCEPT, 0, t.id(), "", 0));
            show(no, open && !bothPacked, offeredToUs ? "com.colonies_at_war.gui.market.refuse" : "com.colonies_at_war.gui.market.cancel",
                    () -> send(CaravanActionMessage.TRADE_CANCEL, 0, t.id(), "", 0));
            return;
        }
        final MarketModuleView.Ask k = deal.ask();
        final boolean mine = k.from() == me;
        icon.setItem(k.item());
        if (k.help()) {
            title.setText((mine ? Component.translatable("com.colonies_at_war.gui.market.help_title_out", k.id(), k.who())
                    : Component.translatable("com.colonies_at_war.gui.market.help_title_in", k.id(), k.fromName())).withStyle(ChatFormatting.BLACK));
        } else {
            title.setText((mine ? Component.translatable("com.colonies_at_war.gui.market.ask_title_out", k.id(), k.toName())
                    : Component.translatable("com.colonies_at_war.gui.market.ask_title_in", k.id(), k.fromName())).withStyle(ChatFormatting.BLACK));
        }
        what.setText((k.help() && !mine
                ? Component.translatable("com.colonies_at_war.gui.market.help_what", Component.literal(k.count() + " ").append(k.item().getHoverName()), k.who())
                : Component.literal(k.count() + " ").append(k.item().getHoverName())).withStyle(ChatFormatting.DARK_GRAY));
        final String other = mine ? (k.by() != 0 ? k.byName() : k.toName()) : k.fromName();
        final MutableComponent words = MarketModule.askState(k.help(), k.state(), mine, k.by() == me, other, k.byName(), k.hours()).copy();
        if ("accepted".equals(k.state()) && k.by() == me) {
            words.append(Component.translatable("com.colonies_at_war.gui.market.here", k.here(), k.count()));
        }
        state.setText(words.withStyle(colour(k.state())));
        final boolean openToUs = "open".equals(k.state()) && !mine;
        final boolean waiting = "open".equals(k.state()) || "accepted".equals(k.state());
        final String accept = k.help() ? CaravanActionMessage.HELP_ACCEPT : CaravanActionMessage.ASK_ACCEPT;
        final String cancel = k.help() ? CaravanActionMessage.HELP_CANCEL : CaravanActionMessage.ASK_CANCEL;
        show(yes, openToUs, "com.colonies_at_war.gui.market.accept", () -> send(accept, 0, k.id(), "", 0));
        final boolean mayCancel = waiting && (mine || k.by() == me || !k.help() && k.to() == me);
        show(no, mayCancel, mine ? "com.colonies_at_war.gui.market.cancel"
                        : k.by() == me ? "com.colonies_at_war.gui.market.give_up" : "com.colonies_at_war.gui.market.refuse",
                () -> send(cancel, 0, k.id(), "", 0));
    }

    private void show(final ButtonImage button, final boolean visible, final String label, final Runnable action) {
        button.setVisible(visible);
        button.setEnabled(visible && sent == 0);
        button.setText(Component.translatable(label));
        button.setHandler(clicked -> {
            action.run();
            sent = 30;
        });
    }

    private static ChatFormatting colour(final String state) {
        return switch (state) {
            case "done" -> ChatFormatting.DARK_GREEN;
            case "cancelled", "expired" -> ChatFormatting.DARK_RED;
            default -> ChatFormatting.DARK_BLUE;
        };
    }

    // ------------------------------------------------------------------ Propose

    private void choose() {
        if (moduleView.ally(selected) != null) {
            return;
        }
        selected = -1;
        for (final MarketModuleView.Ally a : moduleView.allies()) {
            if (!a.notice()) {
                selected = a.id();
                return;
            }
        }
        if (!moduleView.allies().isEmpty()) {
            selected = moduleView.allies().get(0).id();
        }
    }

    private void step(final int by) {
        final List<MarketModuleView.Ally> allies = moduleView.allies();
        if (allies.isEmpty()) {
            return;
        }
        int at = 0;
        for (int i = 0; i < allies.size(); i++) {
            if (allies.get(i).id() == selected) {
                at = i;
            }
        }
        selected = allies.get(Math.floorMod(at + by, allies.size())).id();
    }

    private static int count(final String id, final MarketWindow window) {
        final TextField field = window.findPaneOfTypeByID(id, TextField.class);
        if (field == null) {
            return 0;
        }
        final String digits = field.getText().replaceAll("[^0-9]", "");
        if (digits.isEmpty() || digits.length() > 5) {
            return digits.isEmpty() ? 0 : Integer.MAX_VALUE;
        }
        return Integer.parseInt(digits);
    }

    private void refreshPropose() {
        final MarketModuleView.Ally ally = moduleView.ally(selected);
        text("ally", ally == null
                ? Component.translatable("com.colonies_at_war.gui.market.no_ally").withStyle(ChatFormatting.DARK_GRAY)
                : Component.literal(ally.name()).withStyle(ally.notice() ? ChatFormatting.DARK_RED : ChatFormatting.BLACK));
        enable("prev", moduleView.allies().size() > 1);
        enable("next", moduleView.allies().size() > 1);
        enable("modetrade", asking);
        enable("modeask", !asking);
        show("giverow", !asking);
        final ItemIcon giveIcon = findPaneOfTypeByID("giveicon", ItemIcon.class);
        if (giveIcon != null) {
            giveIcon.setItem(give);
        }
        final ItemIcon wantIcon = findPaneOfTypeByID("wanticon", ItemIcon.class);
        if (wantIcon != null) {
            wantIcon.setItem(want);
        }
        text("givename", give.isEmpty() ? Component.translatable("com.colonies_at_war.gui.market.pick").withStyle(ChatFormatting.DARK_GRAY)
                : give.getHoverName().copy().withStyle(ChatFormatting.BLACK));
        text("wantname", want.isEmpty() ? Component.translatable("com.colonies_at_war.gui.market.pick").withStyle(ChatFormatting.DARK_GRAY)
                : want.getHoverName().copy().withStyle(ChatFormatting.BLACK));
        text("pickhint", Component.translatable(asking ? "com.colonies_at_war.gui.market.pick_hint_ask"
                : "com.colonies_at_war.gui.market.pick_hint").withStyle(ChatFormatting.BLACK));
        final ButtonImage propose = findPaneOfTypeByID("propose", ButtonImage.class);
        if (propose != null) {
            propose.setText(Component.translatable(asking ? "com.colonies_at_war.gui.market.ask_button"
                    : "com.colonies_at_war.gui.market.propose_button"));
        }
        final Component no = whyNot(ally);
        final Text why = findPaneOfTypeByID("why", Text.class);
        if (why != null) {
            why.setTextWrap(true);
            why.setText(no == null
                    ? (asking ? Component.translatable("com.colonies_at_war.gui.market.ready_ask", count("wantcount", this),
                            want.getHoverName(), ally == null ? "" : ally.name())
                            : Component.translatable("com.colonies_at_war.gui.market.ready_trade", count("givecount", this),
                            give.getHoverName(), count("wantcount", this), want.getHoverName())).withStyle(ChatFormatting.DARK_GREEN)
                    : no.copy().withStyle(ChatFormatting.DARK_GRAY));
        }
        if (propose != null && sent == 0) {
            propose.setEnabled(no == null);
        }
    }

    /** Why Propose is grey, in the server's words where it has them; null when it would go. */
    private Component whyNot(final MarketModuleView.Ally ally) {
        if (!moduleView.enabled()) {
            return Component.translatable("com.colonies_at_war.caravan.no.off");
        }
        if (ally == null) {
            return Component.translatable("com.colonies_at_war.gui.market.no_allies");
        }
        if (ally.notice()) {
            return Component.translatable("com.colonies_at_war.market.no.notice", ally.name());
        }
        if (want.isEmpty() || !asking && give.isEmpty()) {
            return Component.translatable(asking ? "com.colonies_at_war.gui.market.pick_want" : "com.colonies_at_war.gui.market.pick_both");
        }
        final int wantCount = count("wantcount", this);
        final int giveCount = count("givecount", this);
        if (wantCount <= 0 || wantCount > 4096 || !asking && (giveCount <= 0 || giveCount > 4096)) {
            return Component.translatable("com.colonies_at_war.market.no.count", 4096);
        }
        if (asking) {
            if (ally.cap() <= 0) {
                return Component.translatable("com.colonies_at_war.market.no.their_post", ally.name());
            }
            if (CaravanBayModule.stacksOf(want, wantCount) > ally.cap()) {
                return Component.translatable("com.colonies_at_war.market.no.too_big_theirs",
                        wantCount + " " + want.getHoverName().getString(), ally.name(), ally.cap());
            }
            return null;
        }
        if (moduleView.cap() <= 0) {
            return Component.translatable("com.colonies_at_war.caravan.no.post");
        }
        if (CaravanBayModule.stacksOf(give, giveCount) > moduleView.cap()) {
            return Component.translatable("com.colonies_at_war.market.no.too_big", giveCount + " " + give.getHoverName().getString(),
                    moduleView.cap());
        }
        return null;
    }

    private void propose() {
        final MarketModuleView.Ally ally = moduleView.ally(selected);
        if (ally == null || whyNot(ally) != null) {
            return;
        }
        if (asking) {
            send(CaravanActionMessage.ASK, ally.id(), 0L, idOf(want), count("wantcount", this));
        } else {
            send(CaravanActionMessage.TRADE_OFFER, ally.id(), count("wantcount", this), idOf(give) + " " + idOf(want),
                    count("givecount", this));
        }
        final ButtonImage propose = findPaneOfTypeByID("propose", ButtonImage.class);
        if (propose != null) {
            propose.setEnabled(false);
        }
        sent = 40;
    }

    /** The shelf: what matches the search, or the usual goods when there is none. */
    private void look(final String typed) {
        final String query = typed == null ? "" : typed.trim().toLowerCase(Locale.ROOT);
        if (query.equals(looked)) {
            return;
        }
        looked = query;
        found.clear();
        if (query.isEmpty()) {
            for (final Item item : SHELF) {
                found.add(new ItemStack(item));
            }
            return;
        }
        for (final Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) {
                continue;
            }
            final ItemStack stack = new ItemStack(item);
            final String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
            final ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (name.contains(query) || id.getPath().contains(query)) {
                found.add(stack);
                if (found.size() >= MOST_FOUND) {
                    break;
                }
            }
        }
    }

    private void fillShelf(final ItemStack stack, final Pane row) {
        final ItemIcon icon = row.findPaneOfTypeByID("icon", ItemIcon.class);
        if (icon != null) {
            icon.setItem(stack);
        }
        final Text name = row.findPaneOfTypeByID("name", Text.class);
        if (name != null) {
            name.setText(stack.getHoverName().copy().withStyle(ChatFormatting.BLACK));
        }
        final ButtonImage giveButton = row.findPaneOfTypeByID("pickgive", ButtonImage.class);
        if (giveButton != null) {
            giveButton.setVisible(!asking);
            giveButton.setHandler(clicked -> give = stack.copyWithCount(1));
        }
        final ButtonImage wantButton = row.findPaneOfTypeByID("pickwant", ButtonImage.class);
        if (wantButton != null) {
            wantButton.setHandler(clicked -> want = stack.copyWithCount(1));
        }
    }

    private static String idOf(final ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private void send(final String verb, final int colony, final long ref, final String text, final int number) {
        PacketDistributor.sendToServer(new CaravanActionMessage(buildingView.getID(), verb, colony, ref, text, number));
    }
}
