package me.lovkar.war.client;

import me.lovkar.war.Count;
import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.ButtonImage;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import com.minecolonies.core.client.gui.WindowInfo;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.AlliesModuleView;
import me.lovkar.war.network.CaravanActionMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.UUID;

/**
 * The Caravan Post's Allies tab, in two pages.
 *
 * <p><b>Colonies</b>: every colony around, nearest first, each in four short lines - its name; where
 * you stand (allied, at war, warm...) with the standing and the distance; what is pending between you
 * (notice and when it runs out, an offer either way, a betrayal remembered, or why an alliance cannot
 * be offered); and what is on the road between you, with the open dealings. On the right the one or
 * two things you can do about it: Offer, Accept and Refuse, Withdraw, Leave, Stay.</p>
 *
 * <p><b>Letters</b>: the colony's last ten letters, newest first, the unread ones marked, and "Mark
 * read".</p>
 */
public class AlliesWindow extends AbstractModuleWindow<AlliesModuleView> {

    private static final ResourceLocation LAYOUT = ResourceLocation.fromNamespaceAndPath(Warfare.MODID, "gui/allies.xml");

    /** Ticks to leave the pressed buttons grey before the view's answer is trusted again. */
    private int sent = 0;

    public AlliesWindow(final AlliesModuleView view) {
        super(view, LAYOUT);
        button("info", () -> new WindowInfo(moduleView.getBuildingView()).open());
        button("pagecolonies", () -> page(false));
        button("pageletters", () -> page(true));
        button("markread", () -> {
            send(CaravanActionMessage.LETTERS_READ, 0);
            sent = 30;
        });
        final ScrollingList colonies = findPaneOfTypeByID("colonies", ScrollingList.class);
        if (colonies != null) {
            colonies.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.neighbours().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    if (index < moduleView.neighbours().size()) {
                        fillColony(moduleView.neighbours().get(index), row);
                    }
                }
            });
        }
        final ScrollingList list = findPaneOfTypeByID("letters", ScrollingList.class);
        if (list != null) {
            list.setDataProvider(new ScrollingList.DataProvider() {
                @Override
                public int getElementCount() {
                    return moduleView.letters().size();
                }

                @Override
                public void updateElement(final int index, final Pane row) {
                    final List<AlliesModuleView.Letter> all = moduleView.letters();
                    if (index < all.size()) {
                        fillLetter(all.get(all.size() - 1 - index), row);   // newest first
                    }
                }
            });
        }
        page(false);
        refresh();
    }

    private void button(final String id, final Runnable action) {
        final ButtonImage b = findPaneOfTypeByID(id, ButtonImage.class);
        if (b != null) {
            b.setHandler(clicked -> action.run());
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (sent > 0) {
            sent--;
        }
        refresh();
    }

    private void page(final boolean showLetters) {
        final Pane colonies = findPaneByID("coloniespage");
        if (colonies != null) {
            colonies.setVisible(!showLetters);
        }
        final Pane mail = findPaneByID("letterspage");
        if (mail != null) {
            mail.setVisible(showLetters);
        }
        final ButtonImage a = findPaneOfTypeByID("pagecolonies", ButtonImage.class);
        if (a != null) {
            a.setEnabled(showLetters);
        }
        final ButtonImage b = findPaneOfTypeByID("pageletters", ButtonImage.class);
        if (b != null) {
            b.setEnabled(!showLetters);
        }
    }

    private static UUID me() {
        return Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
    }

    private void refresh() {
        int allies = 0;
        int waiting = 0;
        for (final AlliesModuleView.Neighbour n : moduleView.neighbours()) {
            if (n.allied()) {
                allies++;
            }
            if (n.allianceOffered() && !n.offerMine()) {
                waiting++;
            }
        }
        final int unread = moduleView.unreadCount(me());
        final Text status = findPaneOfTypeByID("status", Text.class);
        if (status != null) {
            // with no colony around the list says so itself; the line would only say it twice
            status.setText(moduleView.neighbours().isEmpty()
                    ? Component.empty()
                    : waiting > 0
                    ? Component.translatable("com.colonies_at_war.gui.allies.status_offers", allies, waiting).withStyle(ChatFormatting.DARK_BLUE)
                    : Component.translatable("com.colonies_at_war.gui.allies.status", allies, moduleView.neighbours().size())
                            .withStyle(ChatFormatting.BLACK));
        }
        final ButtonImage page = findPaneOfTypeByID("pageletters", ButtonImage.class);
        if (page != null) {
            page.setText(unread > 0 ? Component.translatable("com.colonies_at_war.gui.allies.page_letters_new", unread)
                    : Component.translatable("com.colonies_at_war.gui.allies.page_letters"));
        }
        final ButtonImage mark = findPaneOfTypeByID("markread", ButtonImage.class);
        if (mark != null) {
            mark.setEnabled(unread > 0 && sent == 0);
        }
        final Text info = findPaneOfTypeByID("unreadinfo", Text.class);
        if (info != null) {
            info.setText(unread > 0 ? Component.translatable("com.colonies_at_war.gui.allies.unread", unread).withStyle(ChatFormatting.DARK_BLUE)
                    : Component.translatable("com.colonies_at_war.gui.allies.all_read").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    // ------------------------------------------------------------------ the colonies

    private static Component stateWords(final String state) {
        // the War Table's words are longer ("warm - an alliance may be offered"); the row has room for one
        return Component.translatable(switch (state) {
            case "allied" -> "com.colonies_at_war.gui.allies.word.allied";
            case "war" -> "com.colonies_at_war.gui.allies.word.war";
            case "truce" -> "com.colonies_at_war.gui.allies.word.truce";
            case "tense" -> "com.colonies_at_war.gui.allies.word.tense";
            case "warm" -> "com.colonies_at_war.gui.allies.word.warm";
            default -> "com.colonies_at_war.gui.allies.word.peace";
        });
    }

    private static ChatFormatting stateColour(final String state) {
        return switch (state) {
            case "allied" -> ChatFormatting.DARK_GREEN;
            case "war" -> ChatFormatting.DARK_RED;
            case "tense" -> ChatFormatting.GOLD;
            case "warm", "truce" -> ChatFormatting.DARK_BLUE;
            default -> ChatFormatting.DARK_GRAY;
        };
    }

    /** The third line: the one thing pending between you that matters most, or why no alliance can be offered. */
    private static Component pending(final AlliesModuleView.Neighbour n, final int me) {
        if (n.allied() && n.noticeHours() > 0) {
            return n.noticeBy() == me
                    ? Component.translatable("com.colonies_at_war.gui.allies.notice_mine", n.noticeHours()).withStyle(ChatFormatting.DARK_RED)
                    : Component.translatable("com.colonies_at_war.gui.allies.notice_theirs", n.noticeHours()).withStyle(ChatFormatting.DARK_RED);
        }
        if (n.allianceOffered()) {
            return n.offerMine()
                    ? Component.translatable("com.colonies_at_war.gui.allies.offer_mine", n.offerHours()).withStyle(ChatFormatting.DARK_BLUE)
                    : Component.translatable("com.colonies_at_war.gui.allies.offer_theirs", n.offerHours()).withStyle(ChatFormatting.DARK_BLUE);
        }
        if ("peace".equals(n.offerKind())) {
            return (n.offerMine() ? Component.translatable("com.colonies_at_war.gui.allies.peace_mine")
                    : Component.translatable("com.colonies_at_war.gui.allies.peace_theirs")).withStyle(ChatFormatting.DARK_BLUE);
        }
        if (n.betrayedHours() > 0) {
            return Component.translatable("com.colonies_at_war.gui.allies.betrayed_you", n.betrayedHours()).withStyle(ChatFormatting.DARK_RED);
        }
        if (n.untrustedHours() > 0) {
            return Component.translatable("com.colonies_at_war.gui.allies.untrusted", n.untrustedHours()).withStyle(ChatFormatting.DARK_RED);
        }
        if (n.allied()) {
            return Component.translatable("com.colonies_at_war.gui.allies.allied_terms").withStyle(ChatFormatting.DARK_GREEN);
        }
        if (!n.noOffer().isEmpty()) {
            return Terms.text(n.noOffer()).copy().withStyle(ChatFormatting.DARK_GRAY);
        }
        return Component.translatable("com.colonies_at_war.gui.allies.may_offer").withStyle(ChatFormatting.DARK_GRAY);
    }

    /** The last line: caravans on the road between you either way, and the dealings still open. */
    private static Component road(final AlliesModuleView.Neighbour n) {
        final MutableComponent out = Component.empty();
        boolean any = false;
        if (n.outRoad() > 0) {
            out.append(Component.translatable(n.outRoad() == 1 ? "com.colonies_at_war.gui.allies.road_out_one"
                    : "com.colonies_at_war.gui.allies.road_out", n.outRoad(), Count.of(Count.Noun.ITEM, n.outItems()), n.outMinutes()));
            any = true;
        }
        if (n.inRoad() > 0) {
            if (any) {
                out.append("; ");
            }
            out.append(Component.translatable(n.inRoad() == 1 ? "com.colonies_at_war.gui.allies.road_in_one"
                    : "com.colonies_at_war.gui.allies.road_in", n.inRoad(), Count.of(Count.Noun.ITEM, n.inItems()), n.inMinutes()));
            any = true;
        }
        final int loading = n.outLoading() + n.inLoading();
        if (loading > 0) {
            if (any) {
                out.append("; ");
            }
            out.append(Component.translatable("com.colonies_at_war.gui.allies.road_loading", loading));
            any = true;
        }
        if (!any) {
            out.append(Component.translatable("com.colonies_at_war.gui.allies.road_none"));
        }
        if (n.deals() > 0) {
            out.append(Component.translatable("com.colonies_at_war.gui.allies.deals", n.deals()));
        }
        return out.withStyle(any || n.deals() > 0 ? ChatFormatting.BLACK : ChatFormatting.DARK_GRAY);
    }

    private void fillColony(final AlliesModuleView.Neighbour n, final Pane row) {
        final int me = moduleView.me();
        final Text name = row.findPaneOfTypeByID("name", Text.class);
        if (name != null) {
            name.setText(Component.literal(n.name()).withStyle(ChatFormatting.BLACK));
        }
        final Text state = row.findPaneOfTypeByID("state", Text.class);
        if (state != null) {
            state.setText(Component.translatable("com.colonies_at_war.gui.allies.state", stateWords(n.state()), n.standing(), n.blocks())
                    .withStyle(stateColour(n.state())));
        }
        final Text detail = row.findPaneOfTypeByID("detail", Text.class);
        if (detail != null) {
            detail.setText(pending(n, me));
        }
        final Text road = row.findPaneOfTypeByID("road", Text.class);
        if (road != null) {
            road.setText(road(n));
        }
        final ButtonImage first = row.findPaneOfTypeByID("b1", ButtonImage.class);
        final ButtonImage second = row.findPaneOfTypeByID("b2", ButtonImage.class);
        if (first == null || second == null) {
            return;
        }
        if (n.allied()) {
            if (n.noticeBy() == me) {
                show(first, "com.colonies_at_war.gui.allies.stay", CaravanActionMessage.ALLY_STAY, n.id(), true);
            } else if (n.noticeBy() == 0) {
                show(first, "com.colonies_at_war.gui.allies.leave", CaravanActionMessage.ALLY_LEAVE, n.id(), true);
            } else {
                first.setVisible(false);
            }
            second.setVisible(false);
        } else if (n.allianceOffered() && !n.offerMine()) {
            show(first, "com.colonies_at_war.gui.allies.accept", CaravanActionMessage.ALLY_ACCEPT, n.id(), true);
            show(second, "com.colonies_at_war.gui.allies.refuse", CaravanActionMessage.ALLY_REFUSE, n.id(), true);
        } else if (n.allianceOffered()) {
            show(first, "com.colonies_at_war.gui.allies.withdraw", CaravanActionMessage.ALLY_REFUSE, n.id(), true);
            second.setVisible(false);
        } else if ("war".equals(n.state())) {
            // a truce is peace made: an alliance may be offered then, so only open war hides the button
            first.setVisible(false);
            second.setVisible(false);
        } else {
            show(first, "com.colonies_at_war.gui.allies.offer", CaravanActionMessage.ALLY_OFFER, n.id(), n.noOffer().isEmpty());
            second.setVisible(false);
        }
    }

    private void show(final ButtonImage button, final String label, final String verb, final int colony, final boolean may) {
        button.setVisible(true);
        button.setText(Component.translatable(label));
        button.setEnabled(may && sent == 0);
        button.setHandler(clicked -> {
            send(verb, colony);
            sent = 30;
        });
    }

    // ------------------------------------------------------------------ the letters

    private void fillLetter(final AlliesModuleView.Letter letter, final Pane row) {
        final boolean unread = moduleView.unread(me(), letter);
        final Text when = row.findPaneOfTypeByID("when", Text.class);
        if (when != null) {
            final Component ago = letter.minutesAgo() < 1 ? Component.translatable("com.colonies_at_war.gui.allies.just_now")
                    : letter.minutesAgo() < 120 ? Component.translatable("com.colonies_at_war.gui.allies.minutes_ago", letter.minutesAgo())
                    : Component.translatable("com.colonies_at_war.gui.allies.hours_ago", letter.minutesAgo() / 60);
            final MutableComponent line = unread ? Component.translatable("com.colonies_at_war.gui.allies.new").append(" ") : Component.empty();
            line.append(letter.from().isEmpty() ? ago : Component.translatable("com.colonies_at_war.gui.allies.from", ago, letter.from()));
            when.setText(line.withStyle(unread ? ChatFormatting.DARK_BLUE : ChatFormatting.DARK_GRAY));
        }
        final Text text = row.findPaneOfTypeByID("line", Text.class);
        if (text != null) {
            text.setText(letter.text().copy().withStyle(letter.important() ? ChatFormatting.DARK_RED : ChatFormatting.BLACK));
        }
    }

    private void send(final String verb, final int colony) {
        PacketDistributor.sendToServer(new CaravanActionMessage(buildingView.getID(), verb, colony, 0L, "", 0));
    }
}
