package me.lovkar.war;

import me.lovkar.war.campaign.TripIds;
import me.lovkar.war.Count;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import me.lovkar.war.campaign.Actor;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuilderRequests;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.MarketModule;
import me.lovkar.war.colony.Rights;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import me.lovkar.war.supporters.WagonStyles;
import me.lovkar.war.colony.CaravanLookModule;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import com.minecolonies.api.colony.buildings.IBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /caravan} - what a colony's owner and officers do with their neighbours, without being
 * operators.
 *
 * <p>Open to every player (permission 0); every subcommand checks the player's MineColonies rank
 * instead ({@link Rights}). To act - offer, accept, refuse, leave, stay - they must be the owner or
 * an officer of "their colony": the one they stand in, or else the only one in this dimension they
 * manage. An operator may act for the colony they stand in. Every War Table button has its twin
 * here or under {@code /war}, so everything the window does can be done, and tested, by typing.</p>
 *
 * <p>The Caravan Post's bay is here too: {@code status}, {@code load}, {@code unload},
 * {@code clear}, {@code send} and {@code trips}; and its Guards tab: {@code guards}, {@code guards assign}
 * and {@code guards unassign}. The four that change something go through
 * {@link CaravanActionMessage#act}, the very code the bay's buttons reach.</p>
 *
 * <p>And the Market tab's: {@code trade offer|accept|cancel}, {@code ask}, {@code asks} (with
 * {@code accept|cancel}) and {@code help list|post|accept|cancel} - again through
 * {@link CaravanActionMessage#actFor}, so a typed order and a pressed button are the same order.</p>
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
                .then(Commands.literal("letters").executes(ctx -> letters(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("trips").executes(ctx -> trips(ctx.getSource())))
                .then(Commands.literal("loft").executes(ctx -> loft(ctx.getSource())))
                .then(Commands.literal("guards").executes(ctx -> guards(ctx.getSource()))
                        .then(Commands.literal("assign")
                                .then(Commands.argument("citizen", IntegerArgumentType.integer(1))
                                        .executes(ctx -> guard(ctx, CaravanActionMessage.GUARD_ASSIGN, false))
                                        .then(Commands.argument("post", BlockPosArgument.blockPos())
                                                .executes(ctx -> guard(ctx, CaravanActionMessage.GUARD_ASSIGN, true)))))
                        .then(Commands.literal("unassign")
                                .then(Commands.argument("citizen", IntegerArgumentType.integer(1))
                                        .executes(ctx -> guard(ctx, CaravanActionMessage.GUARD_UNASSIGN, false))
                                        .then(Commands.argument("post", BlockPosArgument.blockPos())
                                                .executes(ctx -> guard(ctx, CaravanActionMessage.GUARD_UNASSIGN, true))))))
                .then(Commands.literal("wagon").executes(ctx -> wagons(ctx.getSource()))
                        .then(Commands.argument("look", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(WagonStyles.TABLE.stream().map(WagonStyles.Style::key), builder))
                                .executes(ctx -> wagon(ctx))))
                .then(Commands.literal("load")
                        .then(Commands.argument("colony", IntegerArgumentType.integer())
                                .then(Commands.argument("item", ItemArgument.item(event.getBuildContext()))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 4096))
                                                .executes(ctx -> bay(ctx, CaravanActionMessage.LOAD))))))
                .then(Commands.literal("unload")
                        .then(Commands.argument("colony", IntegerArgumentType.integer())
                                .then(Commands.argument("item", ItemArgument.item(event.getBuildContext()))
                                        .executes(ctx -> bay(ctx, CaravanActionMessage.UNLOAD))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 4096))
                                                .executes(ctx -> bay(ctx, CaravanActionMessage.UNLOAD))))))
                .then(Commands.literal("clear")
                        .then(Commands.argument("colony", IntegerArgumentType.integer())
                                .executes(ctx -> bay(ctx, CaravanActionMessage.CLEAR))))
                .then(Commands.literal("send")
                        .then(sendTail(Commands.argument("colony", IntegerArgumentType.integer())
                                .executes(ctx -> send(ctx, -1, Caravans.BY_CARAVAN))
                                .then(sendTail(Commands.argument("guards", IntegerArgumentType.integer(0, 64))
                                        .executes(ctx -> send(ctx, IntegerArgumentType.getInteger(ctx, "guards"), Caravans.BY_CARAVAN)))))))
                .then(Commands.literal("trade")
                        .then(Commands.literal("offer")
                                .then(Commands.argument("colony", IntegerArgumentType.integer())
                                        .then(Commands.argument("give", ItemArgument.item(event.getBuildContext()))
                                                .then(Commands.argument("giveCount", IntegerArgumentType.integer(1, Market.MOST_ITEMS))
                                                        .then(Commands.argument("want", ItemArgument.item(event.getBuildContext()))
                                                                .then(Commands.argument("wantCount", IntegerArgumentType.integer(1, Market.MOST_ITEMS))
                                                                        .executes(CaravanCommands::tradeOffer)))))))
                        .then(Commands.literal("accept")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.TRADE_ACCEPT))))
                        .then(Commands.literal("cancel")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.TRADE_CANCEL)))))
                .then(Commands.literal("ask")
                        .then(Commands.argument("colony", IntegerArgumentType.integer())
                                .then(Commands.argument("item", ItemArgument.item(event.getBuildContext()))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, Market.MOST_ITEMS))
                                                .executes(CaravanCommands::ask)))))
                .then(Commands.literal("asks").executes(ctx -> asks(ctx.getSource()))
                        .then(Commands.literal("accept")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.ASK_ACCEPT))))
                        .then(Commands.literal("cancel")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.ASK_CANCEL)))))
                .then(Commands.literal("help")
                        .then(Commands.literal("list").executes(ctx -> helpList(ctx.getSource())))
                        .then(Commands.literal("post")
                                .then(Commands.argument("n", IntegerArgumentType.integer(1))
                                        .executes(CaravanCommands::helpPost)))
                        .then(Commands.literal("accept")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.HELP_ACCEPT))))
                        .then(Commands.literal("cancel")
                                .then(Commands.argument("id", LongArgumentType.longArg(1))
                                        .executes(ctx -> market(ctx, CaravanActionMessage.HELP_CANCEL))))));
    }

    /** {@code caravan} or {@code bird} after the colony or the guards: how it goes. */
    private static RequiredArgumentBuilder<CommandSourceStack, Integer> sendTail(
            final RequiredArgumentBuilder<CommandSourceStack, Integer> node) {
        final boolean afterGuards = "guards".equals(node.getName());
        return node
                .then(Commands.literal("caravan").executes(ctx -> send(ctx,
                        afterGuards ? IntegerArgumentType.getInteger(ctx, "guards") : -1, Caravans.BY_CARAVAN)))
                .then(Commands.literal("bird").executes(ctx -> send(ctx,
                        afterGuards ? IntegerArgumentType.getInteger(ctx, "guards") : -1, Caravans.BY_BIRD)));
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
        // the very code the post's Allies tab reaches
        return answer(src, Actor.as(player.getUUID(), () -> CaravanActionMessage.ally(mine, verb, theirs)));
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
            final BuildingCaravanPost post = BuildingCaravanPost.of(colony);
            if (post != null) {
                post.markDirty();                   // the Allies tab's unread marks
            }
        }
        return shown;
    }

    // ------------------------------------------------------------------ the Caravan Post

    /** The player's colony and its Caravan Post, if they may act for it; null with the reason sent. */
    private static BuildingCaravanPost postToAct(final CommandSourceStack src, final ServerPlayer player) {
        final IColony mine = Rights.myColony(player);
        if (mine == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return null;
        }
        if (!Rights.canAct(player, mine)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_right", mine.getName()));
            return null;
        }
        final BuildingCaravanPost post = BuildingCaravanPost.of(mine);
        if (post == null) {
            src.sendFailure(Terms.text(Terms.reason("com.colonies_at_war.caravan.no.post")));
        }
        return post;
    }

    /** {@code /caravan load|unload <colony> <item> [count]} and {@code /caravan clear <colony>}. */
    private static int bay(final CommandContext<CommandSourceStack> ctx, final String verb) {
        final CommandSourceStack src = ctx.getSource();
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final BuildingCaravanPost post = postToAct(src, player);
        if (post == null) {
            return 0;
        }
        final int colony = IntegerArgumentType.getInteger(ctx, "colony");
        String item = "";
        int count = 0;
        if (!CaravanActionMessage.CLEAR.equals(verb)) {
            item = BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(ctx, "item").getItem()).toString();
            try {
                count = IntegerArgumentType.getInteger(ctx, "count");
            } catch (final IllegalArgumentException none) {
                count = 0;              // unload without a count: the whole line
            }
        }
        return answer(src, CaravanActionMessage.act(player, post.getPosition(), verb, colony, item, count));
    }

    /** {@code /caravan send <colony> [guards] [caravan|bird]}: no guards given = as many as the post takes. */
    private static int send(final CommandContext<CommandSourceStack> ctx, final int guards, final String how) {
        final CommandSourceStack src = ctx.getSource();
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final BuildingCaravanPost post = postToAct(src, player);
        if (post == null) {
            return 0;
        }
        final int colony = IntegerArgumentType.getInteger(ctx, "colony");
        final int escort = guards < 0 ? -1 : guards;
        return answer(src, CaravanActionMessage.act(player, post.getPosition(), CaravanActionMessage.SEND, colony, how, escort));
    }

    /**
     * {@code /caravan guards assign|unassign <citizen> [post]}: the Guards tab's button. Without a post, the colony's
     * Caravan Post (the highest, if it built more than one); with one, the post at that block, which must be a post
     * of a colony the player may act for.
     */
    private static int guard(final CommandContext<CommandSourceStack> ctx, final String verb, final boolean at) {
        final CommandSourceStack src = ctx.getSource();
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final int citizen = IntegerArgumentType.getInteger(ctx, "citizen");
        if (!at) {
            final BuildingCaravanPost post = postToAct(src, player);
            if (post == null) {
                return 0;
            }
            return answer(src, CaravanActionMessage.actFor(player, post.getColony(), post, verb, 0, 0L, "", citizen));
        }
        final BlockPos pos = BlockPosArgument.getBlockPos(ctx, "post");
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(player.serverLevel(), pos);
        final IBuilding building = colony == null ? null : colony.getServerBuildingManager().getBuilding(pos);
        if (!(building instanceof BuildingCaravanPost post)) {
            src.sendFailure(Terms.text(Terms.reason("com.colonies_at_war.caravan.no.post")));
            return 0;
        }
        if (!Rights.canAct(player, colony)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_right", colony.getName()));
            return 0;
        }
        return answer(src, CaravanActionMessage.actFor(player, colony, post, verb, 0, 0L, "", citizen));
    }

    /**
     * {@code /caravan guards}: the Guards tab in words - every post of the colony with its slots and who is assigned,
     * then every guard of the colony with his id (for {@code assign}), his hut and what he is doing.
     */
    private static int guards(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final List<BuildingCaravanPost> posts = CaravanGuardsModule.posts(mine);
        if (posts.isEmpty()) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.post.none", mine.getName()));
            return 0;
        }
        final List<ICitizenData> all = CaravanGuardsModule.colonyGuards(mine);
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.guards.list.head", mine.getName(), all.size()), false);
        for (final BuildingCaravanPost post : posts) {
            final CaravanGuardsModule module = CaravanGuardsModule.of(post);
            final int count = module == null ? 0 : module.count();
            final int slots = BuildingCaravanPost.slots(post.getBuildingLevel());
            final Component line = Component.translatable("com.colonies_at_war.guards.list.post", post.getPosition().toShortString(),
                    post.getBuildingLevel(), count, slots);
            src.sendSuccess(() -> line, false);
            if (count == 0) {
                final int lent = Math.min(slots, Campaigns.escortFit(mine, post));
                src.sendSuccess(() -> Component.translatable("com.colonies_at_war.guards.list.none", lent, slots), false);
            } else if (count > slots) {
                src.sendSuccess(() -> Component.translatable("com.colonies_at_war.gui.guards.over", count, slots), false);
            }
        }
        for (final ICitizenData guard : all) {
            final IBuilding hut = guard.getWorkBuilding();
            final Component job = guard.getJob() == null ? Component.empty()
                    : Component.translatable(guard.getJob().getJobRegistryEntry().getTranslationKey());
            final Component hutName = hut.getCustomName() != null && !hut.getCustomName().isEmpty() ? Component.literal(hut.getCustomName())
                    : Component.translatable(hut.getBuildingDisplayName());
            final Component what = Component.translatable("com.colonies_at_war.gui.guards.what", job, hutName, hut.getBuildingLevel());
            final Component state = Component.translatable(switch (CaravanGuardsModule.state(level, mine, guard)) {
                case CaravanGuardsModule.CARAVAN -> "com.colonies_at_war.gui.guards.state.caravan";
                case CaravanGuardsModule.WOUNDED -> "com.colonies_at_war.gui.guards.state.wounded";
                case CaravanGuardsModule.AWAY -> "com.colonies_at_war.gui.guards.state.away";
                default -> "com.colonies_at_war.gui.guards.state.home";
            });
            final BuildingCaravanPost at = CaravanGuardsModule.postOf(mine, guard.getId());
            final Component line = at == null
                    ? Component.translatable("com.colonies_at_war.guards.list.guard", guard.getName(), guard.getId(), what, state)
                    : Component.translatable("com.colonies_at_war.guards.list.assigned", guard.getName(), guard.getId(), what, state,
                            at.getPosition().toShortString());
            src.sendSuccess(() -> line, false);
        }
        return all.size();
    }

    /** The style a player typed: a look's name (merchant, country, painted) or its number; -1 when it is neither. */
    private static int lookNamed(final String word) {
        for (final WagonStyles.Style row : WagonStyles.TABLE) {
            if (row.key().equalsIgnoreCase(word) || Integer.toString(row.id()).equals(word)) {
                return row.id();
            }
        }
        return -1;
    }

    /**
     * {@code /caravan wagon <look>}: the Wagon tab's button. The colony's Caravan Post (the highest, if it built more than
     * one) gets wagons of this look; the server checks the colony owner's supporter tier, as for the button.
     */
    private static int wagon(final CommandContext<CommandSourceStack> ctx) {
        final CommandSourceStack src = ctx.getSource();
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final int style = lookNamed(StringArgumentType.getString(ctx, "look"));
        if (style < 0) {
            src.sendFailure(Terms.text(Terms.reason("com.colonies_at_war.wagon.no.style", StringArgumentType.getString(ctx, "look"))));
            return 0;
        }
        final BuildingCaravanPost post = postToAct(src, player);
        if (post == null) {
            return 0;
        }
        return answer(src, CaravanActionMessage.actFor(player, post.getColony(), post, CaravanActionMessage.WAGON_STYLE, 0, 0L, "", style));
    }

    /** {@code /caravan wagon}: the Wagon tab in words - each post's look, and which looks the owner's tier opens. */
    private static int wagons(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final List<BuildingCaravanPost> posts = CaravanGuardsModule.posts(mine);
        if (posts.isEmpty()) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.post.none", mine.getName()));
            return 0;
        }
        final java.util.UUID owner = CaravanLookModule.ownerOf(mine);
        for (final BuildingCaravanPost post : posts) {
            final int shown = CaravanLookModule.styleOf(post);
            final CaravanLookModule module = CaravanLookModule.of(post);
            final WagonStyles.Style now = WagonStyles.of(shown);
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.wagon.list.post", post.getPosition().toShortString(),
                    post.getBuildingLevel(), Component.translatable("com.colonies_at_war.wagon.style." + (now == null ? "merchant" : now.key()))), false);
            for (final WagonStyles.Style row : WagonStyles.TABLE) {
                final boolean open = WagonStyles.unlocked(owner, row.id());
                final Component state = row.id() == shown && open ? Component.translatable("com.colonies_at_war.wagon.list.in_use")
                        : open ? Component.translatable("com.colonies_at_war.wagon.list.open")
                        : Component.translatable("com.colonies_at_war.wagon.list.locked", WagonStyles.tierName(row.rank()));
                src.sendSuccess(() -> Component.translatable("com.colonies_at_war.wagon.list.look",
                        Component.translatable("com.colonies_at_war.wagon.style." + row.key()), row.key(), state), false);
            }
            if (module != null && module.chosen() != shown) {
                src.sendSuccess(() -> Component.translatable("com.colonies_at_war.wagon.list.lapsed"), false);
            }
        }
        return posts.size();
    }

    private static int answer(final CommandSourceStack src, final CaravanActionMessage.Answer answer) {
        if (answer.ok()) {
            src.sendSuccess(answer::text, false);
            return 1;
        }
        src.sendFailure(answer.text());
        return 0;
    }

    // ------------------------------------------------------------------ the Market

    /** The player's colony, if they may act for it; null with the reason sent. Its post may be missing: an ask needs none. */
    private static IColony colonyToAct(final CommandSourceStack src, final ServerPlayer player) {
        final IColony mine = Rights.myColony(player);
        if (mine == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return null;
        }
        if (!Rights.canAct(player, mine)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_right", mine.getName()));
            return null;
        }
        return mine;
    }

    private static int marketVerb(final CommandSourceStack src, final String verb, final int colony, final long ref,
                                  final String text, final int number) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToAct(src, player);
        if (mine == null) {
            return 0;
        }
        return answer(src, CaravanActionMessage.actFor(player, mine, BuildingCaravanPost.of(mine), verb, colony, ref, text, number));
    }

    /** {@code /caravan trade accept|cancel <id>}, {@code /caravan asks accept|cancel <id>}, {@code /caravan help accept|cancel <id>}. */
    private static int market(final CommandContext<CommandSourceStack> ctx, final String verb) {
        return marketVerb(ctx.getSource(), verb, 0, LongArgumentType.getLong(ctx, "id"), "", 0);
    }

    /** {@code /caravan trade offer <colony> <give item> <count> <want item> <count>}. */
    private static int tradeOffer(final CommandContext<CommandSourceStack> ctx) {
        final String give = BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(ctx, "give").getItem()).toString();
        final String want = BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(ctx, "want").getItem()).toString();
        return marketVerb(ctx.getSource(), CaravanActionMessage.TRADE_OFFER, IntegerArgumentType.getInteger(ctx, "colony"),
                IntegerArgumentType.getInteger(ctx, "wantCount"), give + " " + want, IntegerArgumentType.getInteger(ctx, "giveCount"));
    }

    /** {@code /caravan ask <colony> <item> <count>}. */
    private static int ask(final CommandContext<CommandSourceStack> ctx) {
        final String item = BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(ctx, "item").getItem()).toString();
        return marketVerb(ctx.getSource(), CaravanActionMessage.ASK, IntegerArgumentType.getInteger(ctx, "colony"), 0L, item,
                IntegerArgumentType.getInteger(ctx, "count"));
    }

    /** {@code /caravan help post <n>}: the n-th line of {@code /caravan help list}. */
    private static int helpPost(final CommandContext<CommandSourceStack> ctx) {
        return marketVerb(ctx.getSource(), CaravanActionMessage.HELP_POST, 0, 0L, "", IntegerArgumentType.getInteger(ctx, "n"));
    }

    /** {@code /caravan help list}: what the colony's builders are waiting for - the Market tab's Builders page in words. */
    private static int helpList(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final List<BuilderRequests.Open> open = BuilderRequests.open(mine);
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.market.list.builders", mine.getName(), open.size()), false);
        if (open.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.market.list.no_builders"), false);
        }
        final List<Market.Ask> asks = Market.asksOf(level, mine);
        for (int i = 0; i < open.size(); i++) {
            final BuilderRequests.Open one = open.get(i);
            Market.Ask posted = null;
            for (final Market.Ask a : asks) {
                if (a.help() && a.active() && a.from == mine.getID() && a.token.equals(one.token())) {
                    posted = a;
                }
            }
            final int n = i + 1;
            final Component line = posted == null
                    ? Component.translatable("com.colonies_at_war.market.list.builder", n, Market.goods(one.item(), one.count()), one.who())
                    : Component.translatable("com.colonies_at_war.market.list.builder_asked", n, Market.goods(one.item(), one.count()),
                            one.who(), posted.id, MarketModule.askState(posted, mine.getID(), Terms.hoursLeft(level, posted.until)));
            src.sendSuccess(() -> line, false);
        }
        return open.size();
    }

    /** {@code /caravan asks}: every trade, ask and call for help the colony is in - the Market tab's Deals page in words. */
    private static int asks(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final int me = mine.getID();
        final List<Component> lines = new ArrayList<>();
        for (final Market.Trade t : Market.tradesOf(src.getServer(), me)) {
            final boolean a = t.a == me;
            lines.add(Component.translatable(a ? "com.colonies_at_war.market.list.trade_out" : "com.colonies_at_war.market.list.trade_in",
                    t.id, t.other(me), Market.goods(a ? t.giveKind : t.wantKind, a ? t.give : t.want),
                    Market.goods(a ? t.wantKind : t.giveKind, a ? t.want : t.give),
                    MarketModule.tradeState(t, me, Terms.hoursLeft(level, t.until))));
        }
        for (final Market.Ask a : Market.asksOf(level, mine)) {
            final String key;
            final String other;
            if (a.help()) {
                key = a.from == me ? "com.colonies_at_war.market.list.help_out" : "com.colonies_at_war.market.list.help_in";
                other = a.from == me ? a.who : a.fromName;
            } else {
                key = a.from == me ? "com.colonies_at_war.market.list.ask_out" : "com.colonies_at_war.market.list.ask_in";
                other = a.from == me ? name(level, a.to) : a.fromName;
            }
            lines.add(Component.translatable(key, a.id, other, Market.goods(a.item, a.count),
                    MarketModule.askState(a, me, Terms.hoursLeft(level, a.until)), a.who));
        }
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.market.list.head", mine.getName(), lines.size()), false);
        if (lines.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.market.list.none"), false);
        }
        for (final Component line : lines) {
            src.sendSuccess(() -> line, false);
        }
        return lines.size();
    }

    /** The colony the player may look at, or null with the reason sent. */
    private static IColony colonyToView(final CommandSourceStack src, final ServerPlayer player) {
        final IColony mine = Rights.viewColony(player);
        if (mine == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.stand_in_colony"));
            return null;
        }
        if (!Rights.canView(player, mine)) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.no_view", mine.getName()));
            return null;
        }
        return mine;
    }

    /** {@code /caravan status}: the post, its carters, and what is loading for whom - the Bay tab in words. */
    private static int status(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final BuildingCaravanPost post = BuildingCaravanPost.of(mine);
        final CaravanBayModule bay = CaravanBayModule.of(post);
        if (post == null || bay == null) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.post.none", mine.getName()));
            return 0;
        }
        final List<ICitizenData> carters = Caravans.carters(post);
        final int free = Caravans.freeCarters(level, mine, post).size();
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.caravan.post.head", mine.getName(), post.getBuildingLevel(),
                Count.of(Count.Noun.STACK, BuildingCaravanPost.stacks(post)),
                Count.of(Count.Noun.GUARD, BuildingCaravanPost.slots(post.getBuildingLevel())), free,
                Count.of(Count.Noun.CARTER, carters.size())), false);
        final Map<Integer, Integer> wanted = new LinkedHashMap<>();
        final List<CaravanBayModule.Line> market = new ArrayList<>();
        for (final CaravanBayModule.Line line : bay.lines()) {
            if (CaravanBayModule.gift(line)) {
                wanted.merge(line.to, CaravanBayModule.stacksOf(line.kind, line.count), Integer::sum);
            } else {
                market.add(line);
            }
        }
        for (final CaravanBayModule.Line line : market) {
            final Component one = Component.translatable(switch (line.purpose) {
                case Market.TRADE -> "com.colonies_at_war.caravan.post.trade";
                case Market.HELP -> "com.colonies_at_war.caravan.post.help";
                default -> "com.colonies_at_war.caravan.post.ask";
            }, line.ref, name(level, line.to), Math.min(bay.loaded(line), line.count), Market.goods(line.kind, line.count));
            src.sendSuccess(() -> one, false);
        }
        if (wanted.isEmpty() && market.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.caravan.post.empty"), false);
        }
        for (final Map.Entry<Integer, Integer> e : wanted.entrySet()) {
            final int to = e.getKey();
            final String why = Caravans.cannotReach(level, mine, to);
            final Component line = Component.translatable("com.colonies_at_war.caravan.post.dest", name(level, to), to,
                    bay.loadedItems(to), Count.of(Count.Noun.ITEM, bay.wantedItems(to)), Math.max(1, Math.round(tripTicksTo(post, level, to) / 1200f)));
            src.sendSuccess(() -> why == null ? line : line.copy().append(" - ").append(Terms.text(why)), false);
        }
        final int porch = Plunder.count(Caravans.porch(level, mine.getID()));
        if (porch > 0) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.caravan.post.porch", Count.of(Count.Noun.ITEM, porch)), false);
        }
        return 1;
    }

    private static int tripTicksTo(final BuildingCaravanPost post, final ServerLevel level, final int to) {
        final IColony them = Standing.colony(level, to);
        return them == null ? 0 : Caravans.tripTicks(post, them);
    }

    /** {@code /caravan trips}: every caravan out from the colony or on its way to it - the Bay tab's list in words. */
    private static int trips(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final long now = src.getServer().overworld().getGameTime();
        final List<Caravans.Trip> trips = Caravans.involving(level, mine.getID());
        // one line when there is nothing: the count and "none" would say the same twice
        if (trips.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.caravan.trips.none", mine.getName()), false);
        } else {
            src.sendSuccess(() -> Component.translatable("com.colonies_at_war.caravan.trips.head", mine.getName(), trips.size()), false);
        }
        for (final Caravans.Trip t : trips) {
            final boolean mineOut = t.from == mine.getID();
            final long left = Math.max(0, Caravans.OUT.equals(t.phase) ? t.arrive - now : t.home - now);
            final int minutes = (int) Math.max(1, (left + 1199) / 1200);
            final Component line;
            if (t.isBird()) {
                final Component bird = Component.translatable(Caravans.kindKey(t.kind));
                line = Component.translatable(mineOut
                        ? (Caravans.OUT.equals(t.phase) ? "com.colonies_at_war.bird.trips.out" : "com.colonies_at_war.bird.trips.back")
                        : (Caravans.OUT.equals(t.phase) ? "com.colonies_at_war.bird.trips.incoming" : "com.colonies_at_war.bird.trips.arrived"),
                        bird, mineOut ? t.toName : t.fromName, TripIds.show(t.id), Caravans.span((int) left),
                        Count.of(Count.Noun.ITEM, Plunder.count(t.goods)));
            } else if (Caravans.LEAVING.equals(t.phase)) {
                line = Component.translatable(mineOut ? "com.colonies_at_war.caravan.trips.leaving" : "com.colonies_at_war.caravan.trips.incoming_leaving",
                        mineOut ? t.toName : t.fromName, TripIds.show(t.id));
            } else if (Caravans.OUT.equals(t.phase)) {
                line = Component.translatable(mineOut ? "com.colonies_at_war.caravan.trips.out" : "com.colonies_at_war.caravan.trips.incoming",
                        mineOut ? t.toName : t.fromName, TripIds.show(t.id), minutes, CaravanBayModule.escortWords(t.guards.length),
                        Count.of(Count.Noun.ITEM, Plunder.count(t.goods)));
            } else {
                line = Component.translatable(mineOut ? "com.colonies_at_war.caravan.trips.back" : "com.colonies_at_war.caravan.trips.arrived",
                        mineOut ? t.toName : t.fromName, TripIds.show(t.id), minutes);
            }
            final Component shown = t.robbed > 0
                    ? line.copy().append(Component.translatable("com.colonies_at_war.caravan.trips.robbed", t.robbed, Count.of(Count.Noun.ITEM, t.setOutWith)))
                    : line;
            src.sendSuccess(() -> shown, false);
        }
        return trips.size();
    }

    /** {@code /caravan loft}: the birds the post keeps, which are home, and what each one carries and takes. */
    private static int loft(final CommandSourceStack src) {
        final ServerPlayer player = player(src);
        if (player == null) {
            return 0;
        }
        final IColony mine = colonyToView(src, player);
        if (mine == null) {
            return 0;
        }
        final ServerLevel level = (ServerLevel) mine.getWorld();
        final BuildingCaravanPost post = BuildingCaravanPost.of(mine);
        if (post == null || post.getBuildingLevel() <= 0) {
            src.sendFailure(Component.translatable("com.colonies_at_war.caravan.post.none", mine.getName()));
            return 0;
        }
        if (!WarConfig.birds()) {
            src.sendFailure(Terms.text(Terms.reason("com.colonies_at_war.bird.no.off")));
            return 0;
        }
        final int pigeons = Caravans.kept(post, Caravans.KIND_PIGEON);
        final int eagles = Caravans.kept(post, Caravans.KIND_EAGLE);
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.bird.loft.head", mine.getName(), post.getBuildingLevel(),
                Caravans.birdsAtHome(level, post, Caravans.KIND_PIGEON), pigeons, Caravans.birdsAtHome(level, post, Caravans.KIND_EAGLE),
                eagles), false);
        src.sendSuccess(() -> Component.translatable("com.colonies_at_war.bird.loft.pigeon", Count.of(Count.Noun.ITEM, WarConfig.pigeonItems())), false);
        src.sendSuccess(() -> Component.translatable(eagles > 0 ? "com.colonies_at_war.bird.loft.eagle" : "com.colonies_at_war.bird.loft.no_eagle",
                WarConfig.eagleStacks(), WarConfig.eagleLevel()), false);
        for (final Caravans.Trip t : Caravans.involving(level, mine.getID())) {
            if (t.isBird() && t.from == mine.getID()) {
                final long left = Math.max(0, Caravans.OUT.equals(t.phase) ? t.arrive - src.getServer().overworld().getGameTime()
                        : t.home - src.getServer().overworld().getGameTime());
                final Component line = Component.translatable(Caravans.OUT.equals(t.phase) ? "com.colonies_at_war.bird.trips.out"
                        : "com.colonies_at_war.bird.trips.back", Component.translatable(Caravans.kindKey(t.kind)), t.toName, TripIds.show(t.id),
                        Caravans.span((int) left), Count.of(Count.Noun.ITEM, Plunder.count(t.goods)));
                src.sendSuccess(() -> line, false);
            }
        }
        return pigeons + eagles;
    }

    private static String name(final ServerLevel level, final int id) {
        final IColony c = Standing.colony(level, id);
        return c == null ? "colony " + id : c.getName();
    }
}
