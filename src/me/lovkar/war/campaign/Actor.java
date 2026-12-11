package me.lovkar.war.campaign;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.util.MessageUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/**
 * Who is doing it, for the length of one command or one button press. The player who ran an alliance or caravan
 * command already has the command's answer on screen; the same news pushed to chat as a letter would read twice. So
 * while an actor is set, the chat copy of a letter goes to the colony's other managers only; the letter itself is
 * kept in every colony's box as always.
 */
public final class Actor {
    private static final ThreadLocal<UUID> NOW = new ThreadLocal<>();

    private Actor() {
    }

    /** Run {@code work} with {@code player} as the actor. */
    public static <T> T as(final UUID player, final Supplier<T> work) {
        final UUID before = NOW.get();
        NOW.set(player);
        try {
            return work.get();
        } finally {
            if (before == null) {
                NOW.remove();
            } else {
                NOW.set(before);
            }
        }
    }

    /** The chat copy of a letter: to the colony's managers who are online, but not the actor. */
    static void toManagers(final IColony colony, final Component text, final MessageUtils.MessagePriority priority) {
        final UUID actor = NOW.get();
        if (actor == null) {
            MessageUtils.format(text).withPriority(priority).sendTo(colony).forManagers();
            return;
        }
        final boolean loud = priority != MessageUtils.MessagePriority.NORMAL;
        final List<Player> who = new ArrayList<>(loud ? colony.getImportantMessageEntityPlayers() : colony.getMessagePlayerEntities());
        who.removeIf(p -> actor.equals(p.getUUID()));
        if (!who.isEmpty()) {
            MessageUtils.format(text).withPriority(priority).sendTo(who);
        }
    }
}
