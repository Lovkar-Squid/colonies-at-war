package me.lovkar.war;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Rights;
import me.lovkar.war.colony.Standing;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /caravan} - what a colony's owner and officers do with their neighbours, without being
 * operators.
 *
 * <p>Open to every player (permission 0); every subcommand checks the player's MineColonies rank
 * instead ({@link Rights}). To act - offer, accept, refuse, leave, stay - they must be the owner or
 * an officer of "their colony": the one they stand in, or else the only one in this dimension they
 * manage. An operator may act for the colony they stand in. Every War Table button has its twin
 * here or under {@code /war}, so everything the window does can be done, and tested, by typing.</p>
 */
public final class CaravanCommands {
    private CaravanCommands() {
    }

    public static void register(final RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("caravan")
                .requires(src -> src.hasPermission(0))
                .then(Commands.literal("ally")
                        .then(Commands.literal("offer")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .executes(ctx -> ally(ctx.getSource(), "offer", IntegerArgumentType.getInteger(ctx, "colony")))))
                        .then(Commands.literal("accept")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .executes(ctx -> ally(ctx.getSource(), "accept", IntegerArgumentType.getInteger(ctx, "colony")))))
                        .then(Commands.literal("refuse")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .executes(ctx -> ally(ctx.getSource(), "refuse", IntegerArgumentType.getInteger(ctx, "colony")))))
                        .then(Commands.literal("leave")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .executes(ctx -> ally(ctx.getSource(), "leave", IntegerArgumentType.getInteger(ctx, "colony")))))
                        .then(Commands.literal("stay")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .executes(ctx -> ally(ctx.getSource(), "stay", IntegerArgumentType.getInteger(ctx, "colony")))))
                        .then(Commands.literal("list").executes(ctx -> list(ctx.getSource()))))
                .then(Commands.literal("letters").executes(ctx -> letters(ctx.getSource()))));
    }

    /** The player who typed it, or null (the console, a command block) with the reason sent. */
    private static ServerPlayer player(final CommandSourceStack src) {
        final ServerPlayer player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.player_only"));
        }
        return player;
    }

    /** {@code /caravan ally offer|accept|refuse|leave|stay <colony>}. */
    private static int ally(final CommandSourceStack src, final String verb, final int theirs) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = Rights.myColony(player);
        if (mine == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return 0;
        }
        if (!Rights.canAct(player, mine)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_right", mine.getName()));
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final IColony them = IColonyManager.getInstance().getColonyByDimension(theirs, level.dimension());
        if (them == null || theirs == mine.getID()) {
            src.sendFailure(Terms.text(Terms.reason(theirs == mine.getID() ? "com.colonies_at_war.ally.no.self" : "com.colonies_at_war.ally.no.such", theirs)));
            return 0;
        }
        final String no;
        switch (verb) {
            case "offer" -> no = Terms.offerAlliance(level, mine, theirs);
            case "accept", "refuse" -> {
                final Standing.Offer offer = Standing.offerBetween(mine, theirs);
                if (offer == null || offer.isPeace()) {
                    no = Terms.reason("com.colonies_at_war.ally.no.offer", them.getName());
                } else if ("accept".equals(verb) && offer.from() == mine.getID()) {
                    no = Terms.reason("com.colonies_at_war.ally.no.own", them.getName());
                } else {
                    no = "accept".equals(verb) ? Terms.accept(level, mine, theirs) : Terms.refuse(level, mine, theirs);
                }
            }
            case "leave" -> no = Terms.breakAlliance(level, mine, theirs);
            case "stay" -> no = Terms.stay(level, mine, theirs);
            default -> no = Terms.reason("com.colonies_at_war.ally.no.colony");
        }
        if (no != null) {
            src.sendFailure(Terms.text(no));
            return 0;
        }
        final Component done = switch (verb) {
            case "offer" -> Component.translatable("com.colonies_at_war.ally.done.offer", them.getName(), WarConfig.allyOfferHours());
            case "accept" -> Component.translatable("com.colonies_at_war.ally.done.accept", them.getName());
            case "refuse" -> Component.translatable("com.colonies_at_war.ally.done.refuse", them.getName());
            case "leave" -> Standing.allied(mine, theirs)
                    ? Component.translatable("com.colonies_at_war.ally.done.leave", them.getName(), Terms.hoursLeft(level, Standing.noticeUntil(mine, theirs)))
                    : Component.translatable("com.colonies_at_war.ally.done.left", them.getName());
            default -> Component.translatable("com.colonies_at_war.ally.done.stay", them.getName());
        };
        src.sendSuccess(() -> done, false);
        return 1;
    }

    /** {@code /caravan ally list}: the colony's allies, the notices running, the offers on the table, the betrayals remembered. */
    private static int list(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = Rights.viewColony(player);
        if (mine == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return 0;
        }
        if (!Rights.canView(player, mine)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_view", mine.getName()));
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final List<Component> lines = new ArrayList<>();
        final List<Integer> allies = Standing.alliesOf(mine);
        for (final int id : allies) {
            final String name = name(level, id);
            final long until = Standing.noticeUntil(mine, id);
            if (until <= 0) {
                lines.add(Component.translatable("com.colonies_at_war.ally.list.ally", name, id));
            } else {
                lines.add(Component.translatable(Standing.noticeBy(mine, id) == mine.getID() ? "com.colonies_at_war.ally.list.leaving" : "com.colonies_at_war.ally.list.left_by",
                        name, id, Terms.hoursLeft(level, until)));
            }
        }
        for (final IColony other : IColonyManager.getInstance().getColonies(level)) {
            final int id = other.getID();
            if (id == mine.getID()) {
                continue;
            }
            final Standing.Offer offer = Standing.offerBetween(mine, id);
            if (offer != null && !offer.isPeace()) {
                lines.add(offer.from() == mine.getID()
                        ? Component.translatable("com.colonies_at_war.ally.list.offered", other.getName(), Terms.hoursLeft(level, offer.until()))
                        : Component.translatable("com.colonies_at_war.ally.list.offers", other.getName(), Terms.hoursLeft(level, offer.until()), id));
            }
            final long remembered = Standing.untrustedUntil(other, mine.getID());
            if (remembered > 0) {
                lines.add(Component.translatable("com.colonies_at_war.ally.list.betrayed_by", other.getName(), Terms.hoursLeft(level, remembered)));
            }
            final long ours = Standing.untrustedUntil(mine, id);
            if (ours > 0) {
                lines.add(Component.translatable("com.colonies_at_war.ally.list.untrusted", other.getName(), Terms.hoursLeft(level, ours)));
            }
        }
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.ally.list.head", mine.getName(), allies.size()), false);
        if (lines.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.ally.list.none"), false);
        }
        for (final Component line : lines) {
            src.sendSuccess(() -> line, false);
        }
        return allies.size();
    }

    /**
     * {@code /caravan letters}: the unread letters of every colony the player manages (and of the
     * colony they stand in, if they may see it), which are then read. With nothing unread, the last
     * few letters instead.
     */
    private static int letters(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final List<IColony> colonies = new ArrayList<>(Rights.managed(player));
        final IColony here = Rights.colonyAt(player);
        if (here != null && Rights.canView(player, here) && colonies.stream().noneMatch(c -> c.getID() == here.getID())) {
            colonies.add(here);
        }
        if (colonies.isEmpty()) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return 0;
        }
        int shown = 0;
        for (final IColony colony : colonies) {
            final List<Letters.Letter> unread = Letters.unread(src.getServer(), colony.getID(), player.getUUID());
            final List<Letters.Letter> all = Letters.all(src.getServer(), colony.getID());
            final List<Letters.Letter> show = unread.isEmpty() ? all.subList(Math.max(0, all.size() - 5), all.size()) : unread;
            final int count = unread.size();
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.letters.head", colony.getName(), count), false);
            if (show.isEmpty()) {
                src.sendSuccess(() -> Component.translatable("com.colonies_at_war.letters.none"), false);
            }
            for (final Letters.Letter letter : show) {
                final Component line = Letters.line(src.getServer(), letter);
                src.sendSuccess(() -> line, false);
                shown++;
            }
            Letters.markRead(src.getServer(), colony.getID(), player.getUUID());
        }
        return shown;
    }

    private static String name(final ServerLevel level, final int id) {
        final IColony c = Standing.colony(level, id);
        return c == null ? "colony " + id : c.getName();
    }
}
