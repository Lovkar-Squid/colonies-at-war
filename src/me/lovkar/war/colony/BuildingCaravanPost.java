package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyView;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.views.AbstractBuildingView;
import me.lovkar.war.WarConfig;
import me.lovkar.war.campaign.Caravans;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Tuple;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The Caravan Post: where a colony's goods set out for its neighbours.
 *
 * <p>Its carters load what the bay's manifest asks for, a pack llama or a wagon walks out beside them
 * and the guards assigned in its Guards tab ride along (with none assigned, the War Room lends a few). The trip itself is a number on the caravan
 * clock ({@link Caravans}), the way a warband's march is: the road between two colonies is not
 * drawn, it is timed. The post's level is what the caravan is worth - how many carters, how much
 * a trip carries, how many guards it may have and how fast - and every one of those is a static
 * function here, so the window, the commands and the rig all read the same table.</p>
 *
 * <p>The blueprints mark three places: {@code loading}, where the carter packs; {@code stable},
 * where the llama waits; {@code road}, where the caravan leaves the post. A post built before its
 * blueprint had a tag uses the hut block for it.</p>
 */
public class BuildingCaravanPost extends AbstractBuilding {

    public static final String HUT_NAME = "caravanpost";
    public static final int MAX_LEVEL = 5;

    /** Carters a post may hire, by level. */
    private static final int[] CARTERS = {0, 1, 1, 2, 2, 3};
    /** Stacks a caravan carries, by level, before the config's percentage and the Axles research. */
    private static final int[] STACKS = {0, 4, 6, 9, 12, 16};
    /** Pigeons in the loft, by level. */
    private static final int[] PIGEONS = {0, 1, 1, 2, 2, 3};

    public BuildingCaravanPost(final @NotNull IColony colony, final BlockPos pos) {
        super(colony, pos);
    }

    @Override
    public @NotNull String getSchematicName() {
        return HUT_NAME;
    }

    @Override
    public int getMaxBuildingLevel() {
        return MAX_LEVEL;
    }

    private static int level(final int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    /** The hiring cap of the carters' module: 1, 1, 2, 2, 3 by level, none before the post stands. */
    public static int carters(final IBuilding building) {
        return building == null ? 0 : CARTERS[level(building.getBuildingLevel())];
    }

    /**
     * Stacks one caravan carries: the table (4, 6, 9, 12, 16) times {@code caravanLoadPercent},
     * never below one, plus what Axles adds. Nothing at level 0.
     */
    public static int stacks(final int level, final int axles) {
        final int l = level(level);
        if (l == 0) {
            return 0;
        }
        return Math.max(1, (int) Math.round(STACKS[l] * WarConfig.caravanLoadPercent() / 100.0)) + Math.max(0, axles);
    }

    /** This post's load per trip, with its colony's research. */
    public static int stacks(final IBuilding building) {
        if (building == null) {
            return 0;
        }
        return stacks(building.getBuildingLevel(), Caravans.axles(building.getColony()));
    }

    /**
     * Guard slots of a post of this level: how many guards its Guards tab may assign, and so the most that ride
     * with one of its caravans - the War Room's loan included. {@code caravanGuardSlots}, 1, 2, 4, 5 and 8 by default;
     * none before the post stands.
     */
    public static int slots(final int level) {
        final int l = level(level);
        return l == 0 ? 0 : Math.max(0, WarConfig.caravanGuardSlots()[l - 1]);
    }

    /** Pigeons the loft keeps at this level, before the {@code birds} setting: 1, 1, 2, 2, 3. */
    public static int pigeons(final int level) {
        return PIGEONS[level(level)];
    }

    /**
     * Eagles the loft keeps at this level, before the {@code birds} setting: one from {@code eagleLevel}
     * (4), two at level 5, and one from level 2 with the Falconry research.
     */
    public static int eagles(final int level, final boolean falconry) {
        final int l = level(level);
        final int plain = l >= Math.max(1, WarConfig.eagleLevel()) ? (l >= 5 ? 2 : 1) : 0;
        return falconry && l >= 2 ? Math.max(1, plain) : plain;
    }

    /**
     * What the post keeps from the couriers. MineColonies keeps a stack by the first rule on this list that fits it, and the list
     * is a hash map: for food two rules fit (every building keeps a little food for its workers, the bay keeps its lines' goods),
     * and whenever the food rule happened to come first a courier took all but a few loaves of a loaded bread line away (0.4.1,
     * W8). The bay's rules come first here, in order; the rest follow as MineColonies made them.
     */
    @Override
    public Map<Predicate<ItemStack>, Tuple<Integer, Boolean>> getRequiredItemsAndAmount() {
        final Map<Predicate<ItemStack>, Tuple<Integer, Boolean>> all = super.getRequiredItemsAndAmount();
        final CaravanBayModule bay = CaravanBayModule.of(this);
        if (bay == null) {
            return all;
        }
        final Map<Predicate<ItemStack>, Tuple<Integer, Boolean>> first = new LinkedHashMap<>();
        bay.alterItemsToBeKept((stack, qty, inventory) -> first.put(stack, new Tuple<>(qty, inventory)));
        if (first.isEmpty()) {
            return all;
        }
        first.putAll(all);
        return first;
    }

    /** The first place the blueprint marks with this tag, or the hut block when it marks none. */
    public BlockPos tag(final String name) {
        final List<BlockPos> all = tags(name);
        return all.isEmpty() ? getPosition() : all.get(0);
    }

    /** Every place the blueprint marks with this tag; empty when it marks none or the hut is not loaded. */
    public List<BlockPos> tags(final String name) {
        try {
            final List<BlockPos> found = getLocationsFromTag(name);
            return found == null ? List.of() : new ArrayList<>(found);
        } catch (final Throwable t) {
            return List.of();
        }
    }

    /** The colony's Caravan Post - the highest of them, if it built more than one - or null. */
    public static BuildingCaravanPost of(final IColony colony) {
        if (colony == null) {
            return null;
        }
        BuildingCaravanPost best = null;
        try {
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                if (building instanceof BuildingCaravanPost post
                        && (best == null || post.getBuildingLevel() > best.getBuildingLevel())) {
                    best = post;
                }
            }
        } catch (final Throwable ignored) {
            // no buildings to read: no post
        }
        return best;
    }

    /** The client's side of the post. Everything it shows comes in the bay module's packet. */
    public static class View extends AbstractBuildingView {
        public View(final IColonyView colony, final @NotNull BlockPos location) {
            super(colony, location);
        }
    }
}
