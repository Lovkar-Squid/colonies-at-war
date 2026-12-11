package me.lovkar.war.client;

import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.CaravanGuardsModuleView;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The post's Guards tab: "Guards 2/4", what that means now, and every guard of the colony with his job, his hut,
 * what he is doing and one button - Assign, Unassign, or Move here for a guard of another post. The assigned ones
 * come first. Every press is checked again on the server ({@link CaravanActionMessage}) and has its twin in
 * {@code /caravan guards assign|unassign <citizen>}.
 */
public class CaravanGuardsWindow extends AbstractModuleWindow<CaravanGuardsModuleView> {

    private static final ResourceLocation LAYOUT = ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/caravanguards.xml");

    /** Ticks the buttons wait after a press, for the server's answer to come back in the view. */
    private int sent = 0;

    public CaravanGuardsWindow(final CaravanGuardsModuleView view) {
        super(view, LAYOUT);
        final ButtonImage info = findPaneOfTypeByID("info", ButtonImage.class);
        if (info != null) {
            info.setHandler(clicked -> new WindowInfo(moduleView.getBuildingView()).open());
        }
        final ScrollingList list = findPaneOfTypeByID("guards", ScrollingList.class);
        if (list != null) {
            list.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.guards().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    fill(moduleView.guards().get(index), row);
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

    private void header() {
        final Text status = findPaneOfTypeByID("status", Text.class);
        if (status != null) {
            status.setText(moduleView.level() <= 0
                    ? Component.translatable("com.colonies_at_war.gui.guards.unbuilt").withStyle(ChatFormatting.DARK_RED)
                    : Component.translatable("com.colonies_at_war.gui.guards.status", moduleView.assigned(), moduleView.slots(),
                            moduleView.level()).withStyle(moduleView.assigned() > moduleView.slots() ? ChatFormatting.DARK_RED : ChatFormatting.BLACK));
        }
        final Text note = findPaneOfTypeByID("note", Text.class);
        if (note != null) {
            note.setTextWrap(true);
            if (moduleView.level() <= 0) {
                note.setText(Component.empty());
            } else if (moduleView.assigned() > moduleView.slots()) {
                note.setText(Component.translatable("com.colonies_at_war.gui.guards.over", moduleView.assigned(), moduleView.slots())
                        .withStyle(ChatFormatting.DARK_RED));
            } else if (moduleView.assigned() == 0) {
                note.setText(Component.translatable("com.colonies_at_war.gui.guards.none", moduleView.lent(), moduleView.slots())
                        .withStyle(ChatFormatting.DARK_GRAY));
            } else {
                note.setText(Component.translatable("com.colonies_at_war.gui.guards.hint").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    /** "At home, fit to ride", and "; assigned to another post" for a guard of another post. */
    private static Component state(final CaravanGuardsModuleView.Guard guard) {
        final Component state = Component.translatable(switch (guard.state()) {
            case CaravanGuardsModule.CARAVAN -> "com.colonies_at_war.gui.guards.state.caravan";
            case CaravanGuardsModule.WOUNDED -> "com.colonies_at_war.gui.guards.state.wounded";
            case CaravanGuardsModule.AWAY -> "com.colonies_at_war.gui.guards.state.away";
            default -> "com.colonies_at_war.gui.guards.state.home";
        });
        return guard.elsewhere() ? Component.translatable("com.colonies_at_war.gui.guards.state_elsewhere", state) : state;
    }

    private void fill(final CaravanGuardsModuleView.Guard guard, final Pane row) {
        final Text name = row.findPaneOfTypeByID("name", Text.class);
        if (name != null) {
            name.setText(Component.literal(guard.name()).withStyle(guard.here() ? ChatFormatting.DARK_GREEN : ChatFormatting.BLACK));
        }
        final Text what = row.findPaneOfTypeByID("what", Text.class);
        if (what != null) {
            final Component job = guard.jobKey().isEmpty() ? Component.empty() : Component.translatable(guard.jobKey());
            final Component hut = !guard.hutName().isEmpty() ? Component.literal(guard.hutName()) : Component.translatable(guard.hutKey());
            what.setText(Component.translatable("com.colonies_at_war.gui.guards.what", job, hut, guard.hutLevel())
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        final Text state = row.findPaneOfTypeByID("state", Text.class);
        if (state != null) {
            state.setText(state(guard).copy().withStyle(guard.state() == CaravanGuardsModule.WOUNDED ? ChatFormatting.DARK_RED
                    : guard.state() == CaravanGuardsModule.CARAVAN ? ChatFormatting.DARK_BLUE : ChatFormatting.DARK_GRAY));
        }
        final ButtonImage act = row.findPaneOfTypeByID("act", ButtonImage.class);
        if (act != null) {
            final String verb = guard.here() ? CaravanActionMessage.GUARD_UNASSIGN : CaravanActionMessage.GUARD_ASSIGN;
            act.setText(Component.translatable(guard.here() ? "com.colonies_at_war.gui.guards.unassign"
                    : guard.elsewhere() ? "com.colonies_at_war.gui.guards.move" : "com.colonies_at_war.gui.guards.assign"));
            act.setEnabled(sent == 0 && moduleView.level() > 0 && (guard.here() || moduleView.room()));
            act.setHandler(clicked -> {
                PacketDistributor.sendToServer(new CaravanActionMessage(buildingView.getID(), verb, 0, 0L, "", guard.id()));
                sent = 30;
            });
        }
    }
}
