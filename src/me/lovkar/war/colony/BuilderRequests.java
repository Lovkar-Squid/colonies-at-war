package me.lovkar.war.colony;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import me.lovkar.war.Warfare;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * What a colony's builders are waiting for, and the way an ally's goods are handed to one of them.
 *
 * <p>A builder that is short of something asks the request system for it, and the request waits
 * until a courier brings it from the warehouse or a player fills it by hand. Those waiting requests
 * are what a colony may pass to its allies: every builder's hut ({@link AbstractBuildingStructureBuilder},
 * the Builder's Hut and the Town Hall's own builder alike), every open request whose requestable is
 * a plain MineColonies {@link Stack}. Tools, food and anything chosen from a list are not offered:
 * an ally cannot know which of a list was meant.</p>
 *
 * <p>When the ally's caravan comes, the goods go into the builder's hut and the request is
 * overruled with them - exactly what the "fulfil" button of the request window does - so the
 * builder picks them up from his own hut as if a courier had brought them. If the request is no
 * longer there (filled meanwhile, cancelled, or the hut gone) the goods are simply the colony's,
 * and go to its stores. If it still waits but the hut cannot take them - its ground is not loaded
 * because the owner is away, or it is full - they go to the stores too, where the request system
 * finds them and a courier carries them on.</p>
 */
public final class BuilderRequests {
    private BuilderRequests() {
    }

    /**
     * One waiting request: which builder's hut, whose request it is, what and how many, and the
     * request's own token, which finds it again later.
     */
    public record Open(BlockPos builder, String who, ItemStack item, int count, String token) {
    }

    /** What happened to an ally's goods for a builder. */
    public enum Path {
        /** Into the builder's hut, and the request overruled with them. */
        BUILDER,
        /**
         * The request still waits, but the hut could not take the goods - out of loaded ground (an
         * owner who is away) or full: they go to the stores, and the couriers carry them on.
         */
        WAITING,
        /** The request was gone: nothing went to the builder. */
        GONE
    }

    /** The goods that went to the builder and the rest, which goes to the stores. */
    public record Filled(Path path, int given, List<ItemStack> rest) {
    }

    /** Every builder's waiting stack request, in a fixed order: by hut, then by item, then by token. */
    public static List<Open> open(final IColony colony) {
        final List<Open> out = new ArrayList<>();
        if (colony == null) {
            return out;
        }
        try {
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                if (!(building instanceof AbstractBuildingStructureBuilder)) {
                    continue;
                }
                final String who = who(building);
                for (final IRequest<? extends Stack> request : stackRequests(colony, building)) {
                    final ItemStack item = fullStack(request);
                    if (item == null || item.isEmpty()) {
                        continue;
                    }
                    // the whole stack, components and all (a Domum Ornamentum panel is drawn from its components)
                    out.add(new Open(building.getPosition(), who, item.copy(),
                            Math.max(1, request.getRequest().getCount()), request.getId().getIdentifier().toString()));
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[market] could not read the builders' requests of {}: {}", colony.getName(), t.toString());
        }
        out.sort(Comparator.comparingLong((Open o) -> o.builder().asLong())
                .thenComparing(o -> o.item().getHoverName().getString())
                .thenComparing(Open::token));
        return out;
    }

    /**
     * What a request asks for, with its data components: the request's own stack, or - when that one carries none and
     * the request lists a stack of the same item that does - that one, so that an item drawn from its components
     * (a panel of another mod) shows its icon.
     */
    private static ItemStack fullStack(final IRequest<? extends Stack> request) {
        final ItemStack item = request.getRequest().getStack();
        if (item == null || item.isEmpty() || !item.getComponentsPatch().isEmpty()) {
            return item;
        }
        try {
            for (final ItemStack shown : request.getDisplayStacks()) {
                if (shown != null && !shown.isEmpty() && shown.is(item.getItem()) && !shown.getComponentsPatch().isEmpty()) {
                    return shown;
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[market] could not read a request's display stacks: {}", t.toString());
        }
        return item;
    }

    /** The waiting request of this builder with this token, or null when it is not waiting any more. */
    public static IRequest<? extends Stack> find(final IColony colony, final BlockPos builder, final String token) {
        if (colony == null || builder == null || token == null || token.isEmpty()) {
            return null;
        }
        try {
            final IBuilding building = colony.getServerBuildingManager().getBuilding(builder);
            if (!(building instanceof AbstractBuildingStructureBuilder)) {
                return null;
            }
            for (final IRequest<? extends Stack> request : stackRequests(colony, building)) {
                if (token.equals(request.getId().getIdentifier().toString())) {
                    return request;
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[market] could not look up a builder's request: {}", t.toString());
        }
        return null;
    }

    /** Whether the builder's hut is in loaded ground, so that its waiting requests can be trusted to be read right. */
    public static boolean loaded(final IColony colony, final BlockPos builder) {
        return colony != null && builder != null && colony.getWorld() != null && WorldUtil.isBlockLoaded(colony.getWorld(), builder);
    }

    /**
     * An ally's goods for a builder's request. If the request still waits, as much as fits goes into
     * the builder's hut and the request is overruled with what went in; whatever did not fit, and
     * everything when the request is gone, comes back as the rest for the colony's stores.
     */
    public static Filled fill(final ServerLevel level, final IColony colony, final BlockPos builder, final String token,
                              final List<ItemStack> goods) {
        final List<ItemStack> rest = new ArrayList<>();
        for (final ItemStack stack : goods) {
            if (stack != null && !stack.isEmpty()) {
                rest.add(stack.copy());
            }
        }
        final IRequest<? extends Stack> request = find(colony, builder, token);
        if (request == null) {
            return new Filled(Path.GONE, 0, rest);
        }
        if (!WorldUtil.isBlockLoaded(level, builder)) {
            return new Filled(Path.WAITING, 0, rest);
        }
        final IBuilding hut = colony.getServerBuildingManager().getBuilding(builder);
        final ItemStack kind = request.getRequest().getStack();
        int given = 0;
        final List<ItemStack> left = new ArrayList<>();
        for (final ItemStack stack : rest) {
            if (!ItemStack.isSameItemSameComponents(stack, kind)) {
                left.add(stack);
                continue;
            }
            final int before = stack.getCount();
            ItemStack over = stack;
            try {
                over = InventoryUtils.addItemStackToProviderWithResult(hut, stack);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[market] the builder's hut would not take {}: {}", stack, t.toString());
            }
            given += before - (over == null ? 0 : over.getCount());
            if (over != null && !over.isEmpty()) {
                left.add(over);
            }
        }
        if (given <= 0) {
            return new Filled(Path.WAITING, 0, rest);
        }
        try {
            colony.getRequestManager().overruleRequest(request.getId(), kind.copyWithCount(given));
        } catch (final Throwable t) {
            Warfare.LOGGER.warn("[market] the builder's request could not be overruled: {}", t.toString());
        }
        return new Filled(Path.BUILDER, given, left);
    }

    /** "Bob": the builder whose hut it is, or the hut's own name when nobody works there. */
    public static String who(final IBuilding building) {
        for (final ICitizenData citizen : building.getAllAssignedCitizen()) {
            if (citizen != null) {
                return citizen.getName();
            }
        }
        final String custom = building.getCustomName();
        return custom == null || custom.isEmpty() ? building.getBuildingDisplayName() : custom;
    }

    private static List<IRequest<? extends Stack>> stackRequests(final IColony colony, final IBuilding building) {
        final List<IRequest<? extends Stack>> out = new ArrayList<>();
        final Map<TypeToken<?>, Collection<IToken<?>>> byType = building.getOpenRequestsByRequestableType();
        for (final Collection<IToken<?>> tokens : byType.values()) {
            for (final IToken<?> token : tokens) {
                final IRequest<?> request = colony.getRequestManager().getRequestForToken(token);
                if (request != null && request.getRequest() instanceof Stack) {
                    @SuppressWarnings("unchecked")
                    final IRequest<? extends Stack> stack = (IRequest<? extends Stack>) request;
                    out.add(stack);
                }
            }
        }
        return out;
    }
}
