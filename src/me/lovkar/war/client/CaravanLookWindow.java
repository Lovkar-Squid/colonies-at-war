package me.lovkar.war.client;

import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.PaneBuilders;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.ItemIcon;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.CaravanLookModuleView;
import me.lovkar.war.item.WagonItem;
import me.lovkar.war.network.CaravanActionMessage;
import me.lovkar.war.supporters.WagonStyles;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The post's Wagon tab: the looks a wagon can have, one row each with a picture of the wagon at this post's level, its
 * name, a line about it and one button - Use, "In use", or a locked one whose tooltip says which tier unlocks it. Merchant is
 * always open; the others are a thank-you to supporters of Lovkar's mods, and a colony whose owner is not one sees them
 * locked. Cosmetic only. Every press is checked again on the server ({@link CaravanActionMessage}, which looks at the
 * colony owner's tier itself) and has its twin in {@code /caravan wagon <look>}.
 */
public class CaravanLookWindow extends AbstractModuleWindow<CaravanLookModuleView> {

    private static final ResourceLocation LAYOUT = ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/caravanlook.xml");

    /** Ticks the buttons wait after a press, for the server's answer to come back in the view. */
    private int sent = 0;

    public CaravanLookWindow(final CaravanLookModuleView view) {
        super(view, LAYOUT);
        final ButtonImage info = findPaneOfTypeByID("info", ButtonImage.class);
        if (info != null) {
            info.setHandler(clicked -> new WindowInfo(moduleView.getBuildingView()).open());
        }
        final ScrollingList list = findPaneOfTypeByID("looks", ScrollingList.class);
        if (list != null) {
            list.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.looks().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fill(moduleView.looks().get(index), row);
                }
            });
        }
        header();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (sent > 0) {
            sent--;
        }
        header();
    }

    private static Component name(final String key) {
        return Component.translatable("com.colonies_at_war.wagon.style." + key);
    }

    private void header() {
        final Text status = findPaneOfTypeByID("status", Text.class);
        if (status != null) {
            if (moduleView.level() <= 0) {
                status.setText(Component.translatable("com.colonies_at_war.gui.wagon.unbuilt").withStyle(ChatFormatting.DARK_RED));
            } else if (moduleView.level() < 2) {
                status.setText(Component.translatable("com.colonies_at_war.gui.wagon.level1").withStyle(ChatFormatting.DARK_RED));
            } else {
                final WagonStyles.Style now = WagonStyles.of(moduleView.shown());
                status.setText(Component.translatable("com.colonies_at_war.gui.wagon.status",
                        now == null ? WagonStyles.title(WagonStyles.TABLE.get(0)) : name(now.key()), moduleView.level())
                        .withStyle(ChatFormatting.BLACK));
            }
        }
        final Text note = findPaneOfTypeByID("note", Text.class);
        if (note != null) {
            note.setTextWrap(true);
            final String key;
            if (moduleView.level() < 2) {
                key = "com.colonies_at_war.gui.wagon.hint_level1";
            } else if (!moduleView.looksOn()) {
                key = "com.colonies_at_war.gui.wagon.off";
            } else if (moduleView.chosen() != moduleView.shown()) {
                key = "com.colonies_at_war.gui.wagon.lapsed";
            } else if (moduleView.ownerRank() > 0) {
                key = "com.colonies_at_war.gui.wagon.thanks";
            } else {
                key = "com.colonies_at_war.gui.wagon.hint";
            }
            note.setText(Component.translatable(key).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private void fill(final CaravanLookModuleView.Look look, final Pane row) {
        final boolean inUse = look.id() == moduleView.chosen() && look.unlocked();
        final ItemIcon icon = row.findPaneOfTypeByID("icon", ItemIcon.class);
        if (icon != null) {
            icon.setItem(WagonItem.stack(Warfare.WAGON.get(), look.id(), Math.max(2, moduleView.level()), 0));
        }
        final Text name = row.findPaneOfTypeByID("name", Text.class);
        if (name != null) {
            name.setText(name(look.key()).copy().withStyle(inUse ? ChatFormatting.DARK_GREEN : ChatFormatting.BLACK));
        }
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        if (what != null) {
            what.setTextWrap(true);
            what.setText(Component.translatable("com.colonies_at_war.wagon.desc." + look.key()).withStyle(ChatFormatting.DARK_GRAY));
        }
        final Text who = row.findPaneOfTypeByID("who", Text.class);
        if (who != null) {
            who.setText(look.rank() == 0 ? Component.translatable("com.colonies_at_war.gui.wagon.for_all").withStyle(ChatFormatting.DARK_GRAY)
                    : Component.translatable("com.colonies_at_war.gui.wagon.for_tier", WagonStyles.tierName(look.rank()))
                            .withStyle(look.unlocked() ? ChatFormatting.DARK_GREEN : ChatFormatting.DARK_RED));
        }
        final ButtonImage act = row.findPaneOfTypeByID("act", ButtonImage.class);
        if (act != null) {
            act.setText(Component.translatable(inUse ? "com.colonies_at_war.gui.wagon.in_use"
                    : look.unlocked() ? "com.colonies_at_war.gui.wagon.use" : "com.colonies_at_war.gui.wagon.locked"));
            act.setEnabled(sent == 0 && moduleView.level() >= 2 && look.unlocked() && !inUse);
            // always a tooltip: a row that is reused for another look must not keep the last one's
            final Component tip = look.unlocked()
                    ? Component.translatable(inUse ? "com.colonies_at_war.gui.wagon.tip_in_use" : "com.colonies_at_war.gui.wagon.tip_use")
                    : Component.translatable(moduleView.looksOn() ? "com.colonies_at_war.gui.wagon.tip_locked" : "com.colonies_at_war.gui.wagon.tip_off",
                            WagonStyles.tierName(look.rank()));
            PaneBuilders.tooltipBuilder().hoverPane(act).append(tip).build();
            act.setHandler(clicked -> {
                PacketDistributor.sendToServer(new CaravanActionMessage(buildingView.getID(), CaravanActionMessage.WAGON_STYLE, 0, 0L, "", look.id()));
                sent = 30;
            });
        }
    }
}
