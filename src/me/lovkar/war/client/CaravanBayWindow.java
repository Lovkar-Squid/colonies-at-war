package me.lovkar.war.client;

import me.lovkar.war.Count;
import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.ItemIcon;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.controls.TextField;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanBayModuleView;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Caravan Post's bay, in two pages.
 *
 * <p><b>Load</b>: pick a neighbour with the arrows - how far, how long, ally or not - and fill its
 * manifest from the shelf below, a stack at a press; the couriers bring it from the warehouse. Then
 * choose how many of the War Room's fit guards ride along and Send. When it cannot go yet, the
 * line beside Send says why, in the same words the server would.</p>
 *
 * <p><b>Road</b>: each carter and what he is doing, every caravan out from here or on its way here
 * with when it is due, its escort and whether thieves had it, and anything left on the porch.</p>
 */
public class CaravanBayWindow extends AbstractModuleWindow<CaravanBayModuleView> {

    private static final ResourceLocation LAYOUT =
            ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/caravanbay.xml");
    private static final int MOST_FOUND = 80;

    /** What a colony sends a neighbour when nobody has typed anything: food, timber, stone, metal, cloth. */
    private static final List<Item> SHELF = List.of(Items.BREAD, Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_CHICKEN,
            Items.BAKED_POTATO, Items.APPLE, Items.WHEAT, Items.CARROT, Items.POTATO, Items.OAK_LOG, Items.SPRUCE_LOG,
            Items.OAK_PLANKS, Items.COBBLESTONE, Items.STONE_BRICKS, Items.COAL, Items.IRON_INGOT, Items.GOLD_INGOT,
            Items.COPPER_INGOT, Items.LEATHER, Items.WHITE_WOOL, Items.STRING, Items.PAPER, Items.GLASS, Items.TORCH,
            Items.EMERALD, Items.DIAMOND);

    private final List<ItemStack> found = new ArrayList<>();
    private String looked = null;
    /** The neighbour the load page is about, by colony id; -1 until the view has places. */
    private int selected = -1;
    /** Guards to send; -1 until the view has said how many could go. */
    private int escort = -1;
    private boolean roadPage = false;
    /** Ticks to leave a pressed button grey before the view's answer is trusted again. */
    private int sent = 0;

    public CaravanBayWindow(final CaravanBayModuleView view) {
        super(view, LAYOUT);

        final ButtonImage info = findPaneOfTypeByID("info", ButtonImage.class);
        if (info != null) {
            info.setHandler(clicked -> new WindowInfo(moduleView.getBuildingView()).open());
        }
        final ButtonImage load = findPaneOfTypeByID("pageload", ButtonImage.class);
        if (load != null) {
            load.setHandler(clicked -> page(false));
        }
        final ButtonImage road = findPaneOfTypeByID("pageroad", ButtonImage.class);
        if (road != null) {
            road.setHandler(clicked -> page(true));
        }
        final ButtonImage prev = findPaneOfTypeByID("prev", ButtonImage.class);
        if (prev != null) {
            prev.setHandler(clicked -> step(-1));
        }
        final ButtonImage next = findPaneOfTypeByID("next", ButtonImage.class);
        if (next != null) {
            next.setHandler(clicked -> step(1));
        }
        final ScrollingList manifest = findPaneOfTypeByID("manifest", ScrollingList.class);
        if (manifest != null) {
            manifest.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.linesFor(selected).size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    final List<CaravanBayModuleView.Line> lines = moduleView.linesFor(selected);
                    if (index < lines.size()) {
                        fillLine(lines.get(index), row);
                    }
                }
            });
        }
        final ScrollingList items = findPaneOfTypeByID("items", ScrollingList.class);
        if (items != null) {
            items.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return found.size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fillShelf(found.get(index), row);
                }
            });
        }
        final ScrollingList carters = findPaneOfTypeByID("carters", ScrollingList.class);
        if (carters != null) {
            carters.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.carters().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fillCarter(moduleView.carters().get(index), row);
                }
            });
        }
        final ScrollingList trips = findPaneOfTypeByID("trips", ScrollingList.class);
        if (trips != null) {
            trips.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.trips().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fillTrip(moduleView.trips().get(index), row);
                }
            });
        }
        final ButtonImage clear = findPaneOfTypeByID("clear", ButtonImage.class);
        if (clear != null) {
            clear.setHandler(clicked -> {
                send(CaravanActionMessage.CLEAR, "", 0);
                clicked.setEnabled(false);
                sent = 20;
            });
        }
        final ButtonImage fewer = findPaneOfTypeByID("fewerguards", ButtonImage.class);
        if (fewer != null) {
            fewer.setHandler(clicked -> escort = Math.max(0, escort - 1));
        }
        final ButtonImage more = findPaneOfTypeByID("moreguards", ButtonImage.class);
        if (more != null) {
            more.setHandler(clicked -> escort = Math.min(moduleView.slots(), escort + 1));
        }
        final ButtonImage go = findPaneOfTypeByID("send", ButtonImage.class);
        if (go != null) {
            go.setHandler(clicked -> {
                send(CaravanActionMessage.SEND, "caravan", Math.max(0, escort));
                clicked.setEnabled(false);
                sent = 40;
            });
        }
        final ButtonImage bird = findPaneOfTypeByID("sendbird", ButtonImage.class);
        if (bird != null) {
            bird.setHandler(clicked -> {
                send(CaravanActionMessage.SEND, "bird", 0);
                clicked.setEnabled(false);
                sent = 40;
            });
        }
        look("");
        page(false);
        refresh();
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

    private void page(final boolean road) {
        roadPage = road;
        final Pane load = findPaneByID("loadpage");
        final Pane trips = findPaneByID("roadpage");
        if (load != null) {
            load.setVisible(!road);
        }
        if (trips != null) {
            trips.setVisible(road);
        }
        final ButtonImage loadButton = findPaneOfTypeByID("pageload", ButtonImage.class);
        if (loadButton != null) {
            loadButton.setEnabled(road);
        }
        final ButtonImage roadButton = findPaneOfTypeByID("pageroad", ButtonImage.class);
        if (roadButton != null) {
            roadButton.setEnabled(!road);
        }
    }

    /** The next or previous neighbour, round the list. */
    private void step(final int by) {
        final List<CaravanBayModuleView.Place> places = moduleView.places();
        if (places.isEmpty()) {
            return;
        }
        int at = 0;
        for (int i = 0; i < places.size(); i++) {
            if (places.get(i).id() == selected) {
                at = i;
            }
        }
        selected = places.get(Math.floorMod(at + by, places.size())).id();
    }

    /** The neighbour to show first: the nearest one something is loading for, else the nearest open one. */
    private void choose() {
        if (moduleView.place(selected) != null) {
            return;
        }
        selected = -1;
        for (final CaravanBayModuleView.Place p : moduleView.places()) {
            if (!moduleView.linesFor(p.id()).isEmpty()) {
                selected = p.id();
                return;
            }
        }
        for (final CaravanBayModuleView.Place p : moduleView.places()) {
            if (p.open()) {
                selected = p.id();
                return;
            }
        }
    }

    private static int minutes(final int ticks) {
        return Math.max(1, (ticks + 1199) / 1200);
    }

    /** A bird's time left, in seconds to the nearest five: its trips are short. */
    private static int seconds(final int ticks) {
        return Math.max(5, Math.round(ticks / 100f) * 5);
    }

    private void refresh() {
        choose();
        if (escort < 0 && (moduleView.slots() > 0 || moduleView.level() > 0)) {
            escort = Math.min(moduleView.slots(), moduleView.guardsFit());
        }
        escort = Math.max(0, Math.min(moduleView.slots(), escort));
        final CaravanBayModuleView.Place place = moduleView.place(selected);

        final Text status = findPaneOfTypeByID("status", Text.class);
        if (status != null) {
            status.setText(moduleView.level() <= 0
                    ? Component.translatable("com.colonies_at_war.gui.caravan.unbuilt").withStyle(ChatFormatting.DARK_RED)
                    : Component.translatable("com.colonies_at_war.gui.caravan.status", moduleView.level(),
                            Count.of(Count.Noun.STACK, moduleView.cap()), Count.of(Count.Noun.GUARD, moduleView.slots())).withStyle(ChatFormatting.BLACK));
        }
        final Text dest = findPaneOfTypeByID("dest", Text.class);
        final Text destInfo = findPaneOfTypeByID("destinfo", Text.class);
        if (dest != null && destInfo != null) {
            if (place == null) {
                dest.setText(Component.translatable("com.colonies_at_war.gui.caravan.no_places").withStyle(ChatFormatting.DARK_GRAY));
                destInfo.setText(Component.empty());
            } else {
                dest.setText((place.ally()
                        ? Component.translatable("com.colonies_at_war.gui.caravan.dest_ally", place.name())
                        : Component.literal(place.name())).withStyle(ChatFormatting.BLACK));
                // the reason itself is too long for this line; it is written out beside Send and By bird
                destInfo.setText(place.open()
                        ? Component.translatable("com.colonies_at_war.gui.caravan.dest_info", place.blocks(), minutes(place.ticks()))
                                .withStyle(ChatFormatting.DARK_GRAY)
                        : Component.translatable("com.colonies_at_war.gui.caravan.dest_closed").withStyle(ChatFormatting.DARK_RED));
            }
        }
        final Text loadInfo = findPaneOfTypeByID("loadinfo", Text.class);
        if (loadInfo != null) {
            if (place == null || moduleView.linesFor(selected).isEmpty()) {
                // what a caravan carries is on the level line above, and the list below says it is empty: each said once
                loadInfo.setText(Component.empty());
            } else {
                // counted in items, so "32 of 64" never reads as a whole stack: a half-loaded stack is not "1 of 1"
                final int loaded = moduleView.loadedItems(selected);
                final int wanted = moduleView.wantedItems(selected);
                loadInfo.setText(loaded >= wanted
                        ? Component.translatable("com.colonies_at_war.gui.caravan.loaded_all",
                                Count.of(Count.Noun.STACK, moduleView.wantedStacks(selected)), place.name()).withStyle(ChatFormatting.DARK_GREEN)
                        : Component.translatable("com.colonies_at_war.gui.caravan.loaded", loaded, Count.of(Count.Noun.ITEM, wanted), place.name())
                                .withStyle(ChatFormatting.BLACK));
            }
        }
        final Text guards = findPaneOfTypeByID("escort", Text.class);
        if (guards != null) {
            // the number the player chose stays; the line says how many of them can really go: the post's assigned guards,
            // or with none assigned the War Room's
            final int fit = moduleView.guardsFit();
            guards.setText((escort <= fit
                    ? Component.translatable(moduleView.assignedGuards() ? "com.colonies_at_war.gui.caravan.escort_post"
                            : "com.colonies_at_war.gui.caravan.escort", escort, moduleView.slots(), fit)
                    : fit <= 0 ? Component.translatable("com.colonies_at_war.gui.caravan.escort_none", escort)
                    : Component.translatable("com.colonies_at_war.gui.caravan.escort_short", escort, fit))
                    .withStyle(ChatFormatting.BLACK));
        }
        final ButtonImage fewer = findPaneOfTypeByID("fewerguards", ButtonImage.class);
        if (fewer != null) {
            fewer.setEnabled(escort > 0);
        }
        final ButtonImage more = findPaneOfTypeByID("moreguards", ButtonImage.class);
        if (more != null) {
            more.setEnabled(escort < moduleView.slots());
        }
        final ButtonImage prev = findPaneOfTypeByID("prev", ButtonImage.class);
        if (prev != null) {
            prev.setEnabled(moduleView.places().size() > 1);
        }
        final ButtonImage next = findPaneOfTypeByID("next", ButtonImage.class);
        if (next != null) {
            next.setEnabled(moduleView.places().size() > 1);
        }
        final Component no = whyNot(place);
        final Text why = findPaneOfTypeByID("why", Text.class);
        if (why != null) {
            why.setTextWrap(true);
            // "Ready" only when the whole manifest is here: with part of it here, Send takes that part and the rest stays
            why.setText(no == null
                    ? (moduleView.loadedItems(selected) >= moduleView.wantedItems(selected)
                            ? Component.translatable("com.colonies_at_war.gui.caravan.ready",
                                    Count.of(Count.Noun.STACK, moduleView.loadedStacks(selected)), place == null ? "" : place.name())
                                    .withStyle(ChatFormatting.DARK_GREEN)
                            : Component.translatable("com.colonies_at_war.gui.caravan.part",
                                    moduleView.loadedItems(selected), Count.of(Count.Noun.ITEM, moduleView.wantedItems(selected)))
                                    .withStyle(ChatFormatting.BLACK))
                    : no.copy().withStyle(ChatFormatting.DARK_GRAY));
        }
        final ButtonImage go = findPaneOfTypeByID("send", ButtonImage.class);
        if (go != null && sent == 0) {
            go.setEnabled(no == null);
        }
        final boolean birdGo = birdWhyNot(place) == null;
        final ButtonImage bird = findPaneOfTypeByID("sendbird", ButtonImage.class);
        if (bird != null && sent == 0) {
            bird.setEnabled(birdGo);
        }
        final Text birdInfo = findPaneOfTypeByID("birdinfo", Text.class);
        if (birdInfo != null) {
            final Component why2 = birdWhyNot(place);
            // the same reason as the Send line gives (nothing here yet, say) is said once, there
            final boolean twice = why2 != null && no != null && why2.getString().equals(no.getString());
            birdInfo.setText(twice || why2 != null && moduleView.wantedStacks(selected) <= 0 ? Component.empty() : why2 == null
                    ? Component.translatable("com.colonies_at_war.gui.caravan.bird_ready",
                            Component.translatable(Caravans.kindKey(place.bird())), minutes(place.birdTicks()),
                            moduleView.pigeonsHome(), moduleView.eaglesHome()).withStyle(ChatFormatting.DARK_GREEN)
                    : why2.copy().withStyle(ChatFormatting.DARK_GRAY));
        }
        final ButtonImage clear = findPaneOfTypeByID("clear", ButtonImage.class);
        if (clear != null && sent == 0) {
            clear.setEnabled(!moduleView.linesFor(selected).isEmpty());
        }
        final Text porch = findPaneOfTypeByID("porch", Text.class);
        if (porch != null) {
            porch.setTextWrap(true);
            porch.setText(moduleView.porch() > 0
                    ? Component.translatable("com.colonies_at_war.gui.caravan.porch", Count.of(Count.Noun.ITEM, moduleView.porch())).withStyle(ChatFormatting.DARK_RED)
                    : Component.empty());
        }
    }

    /** Why Send is grey, in the server's order and words; null when it would go. */
    private Component whyNot(final CaravanBayModuleView.Place place) {
        if (!moduleView.enabled()) {
            return Component.translatable("com.colonies_at_war.caravan.no.off");
        }
        if (place == null) {
            return Component.translatable("com.colonies_at_war.gui.caravan.no_places");
        }
        if (!place.open()) {
            return Terms.text(place.reason());
        }
        if (moduleView.level() <= 0) {
            return Component.translatable("com.colonies_at_war.caravan.no.post");
        }
        if (moduleView.carters().isEmpty()) {
            return Component.translatable("com.colonies_at_war.caravan.no.carter");
        }
        if (moduleView.freeCarters() == 0) {
            return Component.translatable("com.colonies_at_war.caravan.no.carter_busy");
        }
        if (moduleView.wantedStacks(selected) <= 0) {
            return Component.translatable("com.colonies_at_war.gui.caravan.load_first");
        }
        if (moduleView.loadedStacks(selected) <= 0) {
            return Component.translatable("com.colonies_at_war.caravan.no.loaded", place.name());
        }
        return null;
    }

    /** Why By bird is grey, in the server's order and words; null when it would go. */
    private Component birdWhyNot(final CaravanBayModuleView.Place place) {
        if (!moduleView.enabled()) {
            return Component.translatable("com.colonies_at_war.caravan.no.off");
        }
        if (place == null) {
            return Component.translatable("com.colonies_at_war.gui.caravan.no_places");
        }
        if (!place.open()) {
            return Terms.text(place.reason());
        }
        if (!place.birdOpen()) {
            return place.birdReason().isEmpty() ? Component.translatable("com.colonies_at_war.bird.no.birds")
                    : Terms.text(place.birdReason());
        }
        return null;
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

    private boolean roomFor(final ItemStack kind) {
        final CaravanBayModuleView.Place place = moduleView.place(selected);
        return place != null && place.open() && moduleView.wantedStacks(selected) < moduleView.cap();
    }

    private void fillLine(final CaravanBayModuleView.Line line, final Pane row) {
        final ItemIcon icon = row.findPaneOfTypeByID("icon", ItemIcon.class);
        if (icon != null) {
            icon.setRenderItemDecorations(false);
            icon.setItem(line.kind());
        }
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        if (what != null) {
            what.setText(Component.literal(line.count() + " ").append(line.kind().getHoverName()).withStyle(ChatFormatting.BLACK));
        }
        final Text have = row.findPaneOfTypeByID("have", Text.class);
        if (have != null) {
            final int here = Math.min(line.loaded(), line.count());
            if (!line.gift()) {
                // a trade's half, an ask or a builder's help: the Market's line, packed or sent by itself
                have.setText(Component.translatable(switch (line.purpose()) {
                    case "trade" -> "com.colonies_at_war.gui.caravan.line_trade";
                    case "help" -> "com.colonies_at_war.gui.caravan.line_help";
                    default -> "com.colonies_at_war.gui.caravan.line_ask";
                }, line.ref(), here, line.count()).withStyle(ChatFormatting.DARK_BLUE));
            } else {
                have.setText(line.complete()
                        ? Component.translatable("com.colonies_at_war.gui.caravan.here").withStyle(ChatFormatting.DARK_GREEN)
                        : Component.translatable("com.colonies_at_war.gui.caravan.coming", here, line.count())
                                .withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        final int stack = Math.max(1, line.kind().getMaxStackSize());
        final ButtonImage less = row.findPaneOfTypeByID("less", ButtonImage.class);
        if (less != null) {
            less.setVisible(line.gift());
            less.setEnabled(sent == 0);
            less.setHandler(clicked -> {
                send(CaravanActionMessage.UNLOAD, idOf(line.kind()), stack);
                sent = 10;
            });
        }
        final ButtonImage more = row.findPaneOfTypeByID("more", ButtonImage.class);
        if (more != null) {
            more.setVisible(line.gift());
            more.setEnabled(sent == 0 && roomFor(line.kind()));
            more.setHandler(clicked -> {
                send(CaravanActionMessage.LOAD, idOf(line.kind()), stack);
                sent = 10;
            });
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
        final ButtonImage load = row.findPaneOfTypeByID("load", ButtonImage.class);
        if (load != null) {
            load.setEnabled(sent == 0 && roomFor(stack));
            load.setHandler(clicked -> {
                send(CaravanActionMessage.LOAD, idOf(stack), Math.max(1, stack.getMaxStackSize()));
                sent = 10;
            });
        }
    }

    private void fillCarter(final CaravanBayModuleView.Carter carter, final Pane row) {
        final Text who = row.findPaneOfTypeByID("who", Text.class);
        if (who != null) {
            who.setText(Component.literal(carter.name()).withStyle(ChatFormatting.BLACK));
        }
        final Text doing = row.findPaneOfTypeByID("doing", Text.class);
        if (doing != null) {
            doing.setText(Component.translatable(carter.key(), carter.arg())
                    .withStyle(carter.free() ? ChatFormatting.DARK_GREEN : ChatFormatting.DARK_BLUE));
        }
    }

    private void fillTrip(final CaravanBayModuleView.Trip trip, final Pane row) {
        final Text where = row.findPaneOfTypeByID("where", Text.class);
        if (where != null) {
            final Component line;
            if (trip.bird()) {
                final Component bird = Component.translatable(Caravans.kindKey(trip.kind()));
                line = trip.outgoing()
                        ? switch (trip.phase()) {
                            case "out" -> Component.translatable("com.colonies_at_war.gui.caravan.bird.out", bird, trip.other(),
                                    seconds(trip.ticksLeft()));
                            case "back" -> Component.translatable("com.colonies_at_war.gui.caravan.bird.back", bird, trip.other(),
                                    seconds(trip.ticksLeft()));
                            default -> Component.translatable("com.colonies_at_war.gui.caravan.bird.leaving", bird, trip.other());
                        }
                        : switch (trip.phase()) {
                            case "out" -> Component.translatable("com.colonies_at_war.gui.caravan.bird.incoming", bird, trip.other(),
                                    seconds(trip.ticksLeft()));
                            default -> Component.translatable("com.colonies_at_war.gui.caravan.bird.arrived", bird, trip.other());
                        };
            } else if (trip.outgoing()) {
                line = switch (trip.phase()) {
                    case "out" -> Component.translatable("com.colonies_at_war.gui.caravan.trip.out", trip.other(), minutes(trip.ticksLeft()));
                    case "back" -> Component.translatable("com.colonies_at_war.gui.caravan.trip.back", trip.other(), minutes(trip.ticksLeft()));
                    default -> Component.translatable("com.colonies_at_war.gui.caravan.trip.leaving", trip.other());
                };
            } else {
                line = switch (trip.phase()) {
                    case "out" -> Component.translatable("com.colonies_at_war.gui.caravan.trip.incoming", trip.other(),
                            minutes(trip.ticksLeft()));
                    case "back" -> Component.translatable("com.colonies_at_war.gui.caravan.trip.arrived", trip.other());
                    default -> Component.translatable("com.colonies_at_war.gui.caravan.trip.incoming_leaving", trip.other());
                };
            }
            where.setText(line.copy().withStyle(ChatFormatting.BLACK));
        }
        final Text how = row.findPaneOfTypeByID("how", Text.class);
        if (how != null && trip.bird()) {
            how.setText(trip.robbed() > 0
                    ? Component.translatable("com.colonies_at_war.gui.caravan.bird.load_robbed", Count.of(Count.Noun.ITEM, trip.items()), trip.robbed(),
                            Count.of(Count.Noun.ITEM, trip.setOutWith())).withStyle(ChatFormatting.DARK_RED)
                    : Component.translatable("com.colonies_at_war.gui.caravan.bird.load", Count.of(Count.Noun.ITEM, trip.items()))
                            .withStyle(ChatFormatting.DARK_GRAY));
        } else if (how != null) {
            how.setText((trip.robbed() > 0
                    ? Component.translatable("com.colonies_at_war.gui.caravan.trip.load_robbed", CaravanBayModule.escortWords(trip.guards()),
                            Count.of(Count.Noun.ITEM, trip.items()), trip.robbed(), Count.of(Count.Noun.ITEM, trip.setOutWith())).withStyle(ChatFormatting.DARK_RED)
                    : Component.translatable("com.colonies_at_war.gui.caravan.trip.load", CaravanBayModule.escortWords(trip.guards()), Count.of(Count.Noun.ITEM, trip.items()))
                            .withStyle(ChatFormatting.DARK_GRAY)));
        }
    }

    private static String idOf(final ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private void send(final String verb, final String text, final int number) {
        if (selected < 0 && !CaravanActionMessage.SEND.equals(verb)) {
            return;
        }
        PacketDistributor.sendToServer(new CaravanActionMessage(buildingView.getID(), verb, selected, 0L, text, number));
    }
}
