package me.lovkar.war.client;

import me.lovkar.war.Count;
import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.ItemIcon;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.colony.LoftModuleView;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The loft, from the post: how many pigeons and eagles it keeps and how many are home, what each
 * carries, why there is no eagle yet when there is none, and every bird of the post that is away
 * with where it is going and when it lands. Nothing to press: a bird goes from the bay's By bird
 * button, from the Market by itself, or from {@code /caravan send ... bird}.
 */
public class LoftWindow extends AbstractModuleWindow<LoftModuleView> {

    private static final ResourceLocation LAYOUT = ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/loft.xml");

    public LoftWindow(final LoftModuleView view) {
        super(view, LAYOUT);
        final ButtonImage info = findPaneOfTypeByID("info", ButtonImage.class);
        if (info != null) {
            info.setHandler(clicked -> new WindowInfo(moduleView.getBuildingView()).open());
        }
        final ScrollingList list = findPaneOfTypeByID("away", ScrollingList.class);
        if (list != null) {
            list.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.away().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fill(moduleView.away().get(index), row);
                }
            });
        }
        header();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        header();
    }

    private static Component name(final String kind) {
        return Component.translatable(Caravans.kindKey(kind));
    }

    private void header() {
        final Text status = findPaneOfTypeByID("status", Text.class);
        if (status != null) {
            status.setTextWrap(true);
            if (moduleView.level() <= 0) {
                status.setText(Component.translatable("com.colonies_at_war.gui.loft.unbuilt").withStyle(ChatFormatting.DARK_RED));
            } else if (!moduleView.enabled()) {
                status.setText(Component.translatable("com.colonies_at_war.gui.loft.off").withStyle(ChatFormatting.DARK_RED));
            } else {
                status.setText(Component.translatable("com.colonies_at_war.gui.loft.status", moduleView.level())
                        .withStyle(ChatFormatting.BLACK));
            }
        }
        final Text pigeons = findPaneOfTypeByID("pigeons", Text.class);
        if (pigeons != null) {
            pigeons.setText(Component.translatable("com.colonies_at_war.gui.loft.pigeons", moduleView.pigeonsHome(), moduleView.pigeons())
                    .withStyle(ChatFormatting.BLACK));
        }
        final Text pigeonNote = findPaneOfTypeByID("pigeonnote", Text.class);
        if (pigeonNote != null) {
            pigeonNote.setTextWrap(true);
            pigeonNote.setText(Component.translatable("com.colonies_at_war.gui.loft.pigeon_note", Count.of(Count.Noun.ITEM, moduleView.pigeonItems()))
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        final Text eagles = findPaneOfTypeByID("eagles", Text.class);
        if (eagles != null) {
            eagles.setText(Component.translatable("com.colonies_at_war.gui.loft.eagles", moduleView.eaglesHome(), moduleView.eagles())
                    .withStyle(ChatFormatting.BLACK));
        }
        final Text eagleNote = findPaneOfTypeByID("eaglenote", Text.class);
        if (eagleNote != null) {
            eagleNote.setTextWrap(true);
            eagleNote.setText(moduleView.eagles() > 0
                    ? Component.translatable("com.colonies_at_war.gui.loft.eagle_note", moduleView.eagleStacks())
                            .withStyle(ChatFormatting.DARK_GRAY)
                    : Component.translatable(moduleView.falconry() ? "com.colonies_at_war.gui.loft.no_eagle_falconry"
                            : "com.colonies_at_war.gui.loft.no_eagle", moduleView.eagleLevel()).withStyle(ChatFormatting.DARK_GRAY));
        }
        final ItemIcon pigeonIcon = findPaneOfTypeByID("pigeonicon", ItemIcon.class);
        if (pigeonIcon != null) {
            pigeonIcon.setItem(new ItemStack(Warfare.PIGEON.get()));
        }
        final ItemIcon eagleIcon = findPaneOfTypeByID("eagleicon", ItemIcon.class);
        if (eagleIcon != null) {
            eagleIcon.setItem(new ItemStack(Warfare.EAGLE.get()));
        }
    }

    private void fill(final LoftModuleView.Away bird, final Pane row) {
        final Text where = row.findPaneOfTypeByID("where", Text.class);
        if (where != null) {
            where.setText(Component.translatable(bird.outbound() ? "com.colonies_at_war.gui.loft.away.out" : "com.colonies_at_war.gui.loft.away.back",
                    name(bird.kind()), bird.to(), Math.max(5, Math.round(bird.ticksLeft() / 100f) * 5)).withStyle(ChatFormatting.BLACK));
        }
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        if (what != null) {
            what.setText(bird.items() > 0
                    ? Component.translatable("com.colonies_at_war.gui.loft.away.load", Count.of(Count.Noun.ITEM, bird.items())).withStyle(ChatFormatting.DARK_GRAY)
                    : Component.translatable("com.colonies_at_war.gui.loft.away.empty").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
