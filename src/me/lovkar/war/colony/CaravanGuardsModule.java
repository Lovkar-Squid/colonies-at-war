package me.lovkar.war.colony;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.IPersistentModule;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Terms;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The Caravan Post's Guards tab: the colony's guards the player has assigned to this post, one guard to a slot.
 *
 * <p>MineColonies' mine takes whole guard huts; a post takes single guards, as many as its level has slots
 * ({@link BuildingCaravanPost#slots}: 1, 2, 4, 5 and 8). A guard of any guard hut of the colony may be assigned -
 * a guard tower's, a barracks tower's, the War Room's, a wall tower's - and he belongs to one post at most:
 * assigning him to another moves him. Between trips he does his own job; when a caravan of this post sets out,
 * the assigned guards who are fit go with it as its escort ({@link Campaigns#escortFor(IColony, BuildingCaravanPost, int)}).
 * A post with nobody assigned borrows from the War Room, as every post did in 0.4.0.</p>
 *
 * <p>Saved as the citizens' ids under its own key, {@value #TAG}; a world from before 0.4.1 has none and so
 * nobody assigned. A guard who is no longer a guard, has left the colony or has died is dropped when the list is
 * next read, and by the caravan clock's slow pass ({@link #prune}). A post levelled down below its count keeps
 * them all, but takes no new one until there is room.</p>
 */
public class CaravanGuardsModule extends AbstractBuildingModule implements IPersistentModule {

    /** The save key: the assigned guards' citizen ids. New in 0.4.1. */
    static final String TAG = "caravanGuards";
    /** The most guard rows the tab is sent: a colony with more guards than this shows the assigned and the first others. */
    public static final int MOST_ROWS = 160;

    /** What a guard is doing, as the tab shows it. */
    public static final int HOME = 0;
    public static final int CARAVAN = 1;
    public static final int WOUNDED = 2;
    public static final int AWAY = 3;

    /** A guard below this share of his health shows as wounded and resting. */
    private static final float WOUNDED_BELOW = 0.5f;

    private final List<Integer> ids = new ArrayList<>();

    // ------------------------------------------------------------------ who may be assigned

    /** Whether this citizen is a guard (a guard's job) working in a guard hut of this colony. */
    public static boolean assignable(final IColony colony, final ICitizenData citizen) {
        try {
            if (colony == null || citizen == null || !Standing.isGuard(citizen) || citizen.getColony() == null
                    || citizen.getColony().getID() != colony.getID()) {
                return false;
            }
            final IBuilding hut = citizen.getWorkBuilding();
            return hut instanceof AbstractBuildingGuards && hut.getColony() != null && hut.getColony().getID() == colony.getID();
        } catch (final Throwable t) {
            return false;
        }
    }

    /** Every guard of the colony that could be assigned to a post, whichever guard hut he works in. */
    public static List<ICitizenData> colonyGuards(final IColony colony) {
        final List<ICitizenData> out = new ArrayList<>();
        if (colony == null) {
            return out;
        }
        try {
            for (final ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
                if (assignable(colony, citizen)) {
                    out.add(citizen);
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] the guards of {} could not be read: {}", colony.getName(), t.toString());
        }
        return out;
    }

    /** The post's Guards module, or null. */
    public static CaravanGuardsModule of(final IBuilding post) {
        if (post == null) {
            return null;
        }
        try {
            return post.getFirstModuleOccurance(CaravanGuardsModule.class);
        } catch (final Throwable t) {
            return null;
        }
    }

    /** Every Caravan Post of the colony, built or not. */
    public static List<BuildingCaravanPost> posts(final IColony colony) {
        final List<BuildingCaravanPost> out = new ArrayList<>();
        if (colony == null) {
            return out;
        }
        try {
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                if (building instanceof BuildingCaravanPost post) {
                    out.add(post);
                }
            }
        } catch (final Throwable ignored) {
            // no buildings to read: no posts
        }
        return out;
    }

    /** The post this guard is assigned to, or null. Only the saved list is looked at: nothing is dropped here. */
    public static BuildingCaravanPost postOf(final IColony colony, final int citizen) {
        for (final BuildingCaravanPost post : posts(colony)) {
            final CaravanGuardsModule module = of(post);
            if (module != null && module.ids.contains(citizen)) {
                return post;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ this post's list

    /**
     * The guards assigned here, in the order they were assigned. Anyone who is no longer an assignable guard of
     * this colony - his job changed, he left, he died - is dropped as this is read.
     */
    public List<ICitizenData> guards() {
        final IColony colony = building == null ? null : building.getColony();
        final List<ICitizenData> out = new ArrayList<>();
        if (colony == null) {
            return out;
        }
        boolean dropped = false;
        for (final Integer id : new ArrayList<>(ids)) {
            final ICitizenData citizen = colony.getCitizenManager().getCivilian(id);
            if (assignable(colony, citizen)) {
                out.add(citizen);
            } else {
                ids.remove(id);
                dropped = true;
                Warfare.LOGGER.info("[caravan] guard {} of {} is no longer a guard there - off the post's list", id, colony.getName());
            }
        }
        if (dropped) {
            changed();
        }
        return out;
    }

    /** How many guards are assigned here, after the dead and the departed are dropped. */
    public int count() {
        return guards().size();
    }

    /** Whether this citizen is on this post's list (as saved, nothing dropped). */
    public boolean has(final int citizen) {
        return ids.contains(citizen);
    }

    /** The ids as saved, for the rig. */
    public List<Integer> ids() {
        return new ArrayList<>(ids);
    }

    private void changed() {
        markDirty();
        if (building != null) {
            building.markDirty();
        }
    }

    // ------------------------------------------------------------------ the two verbs

    /** What came of an assignment: the reason it was refused (null when done), the guard, and the post he came from. */
    public record Done(String reason, ICitizenData guard, BuildingCaravanPost from) {
    }

    /**
     * Assign citizen {@code id} to this post. Refused when he is not a guard of the post's colony, is already
     * here, or the post's slots are all taken ({@link BuildingCaravanPost#slots}). A guard of another post is
     * moved here. The caller has checked who may.
     */
    public static Done assign(final BuildingCaravanPost post, final int id) {
        final CaravanGuardsModule module = of(post);
        final IColony colony = post == null ? null : post.getColony();
        if (module == null || colony == null || post.getBuildingLevel() <= 0) {
            return new Done(Terms.reason("com.colonies_at_war.caravan.no.post"), null, null);
        }
        final ICitizenData guard = colony.getCitizenManager().getCivilian(id);
        if (!assignable(colony, guard)) {
            return new Done(Terms.reason("com.colonies_at_war.guards.no.not_guard", id, colony.getName()), null, null);
        }
        if (module.has(id)) {
            return new Done(Terms.reason("com.colonies_at_war.guards.no.already", guard.getName()), guard, null);
        }
        final int slots = BuildingCaravanPost.slots(post.getBuildingLevel());
        if (module.count() >= slots) {
            return new Done(Terms.reason("com.colonies_at_war.guards.no.full", slots, post.getBuildingLevel()), guard, null);
        }
        BuildingCaravanPost from = null;
        for (final BuildingCaravanPost other : posts(colony)) {
            final CaravanGuardsModule there = of(other);
            if (other != post && there != null && there.has(id)) {
                there.ids.remove((Integer) id);
                there.changed();
                from = other;
            }
        }
        module.ids.add(id);
        module.changed();
        Warfare.LOGGER.info("[caravan] {} of {} assigned to the Caravan Post at {}{}", guard.getName(), colony.getName(),
                post.getPosition().toShortString(), from == null ? "" : " (moved from " + from.getPosition().toShortString() + ")");
        return new Done(null, guard, from);
    }

    /** Take citizen {@code id} off this post's list. Refused when he is not on it. */
    public static Done unassign(final BuildingCaravanPost post, final int id) {
        final CaravanGuardsModule module = of(post);
        final IColony colony = post == null ? null : post.getColony();
        if (module == null || colony == null) {
            return new Done(Terms.reason("com.colonies_at_war.caravan.no.post"), null, null);
        }
        final ICitizenData guard = colony.getCitizenManager().getCivilian(id);
        if (!module.has(id)) {
            return new Done(Terms.reason("com.colonies_at_war.guards.no.not_here",
                    guard == null ? String.valueOf(id) : guard.getName()), guard, null);
        }
        module.ids.remove((Integer) id);
        module.changed();
        Warfare.LOGGER.info("[caravan] {} of {} no longer assigned to the Caravan Post at {}", guard == null ? id : guard.getName(),
                colony.getName(), post.getPosition().toShortString());
        return new Done(null, guard, null);
    }

    /** The slow pass: every post of every colony here drops the guards who are gone. How many were dropped. */
    public static int prune(final ServerLevel level) {
        int dropped = 0;
        for (final IColony colony : com.minecolonies.api.colony.IColonyManager.getInstance().getColonies(level)) {
            for (final BuildingCaravanPost post : posts(colony)) {
                final CaravanGuardsModule module = of(post);
                if (module != null) {
                    final int before = module.ids.size();
                    module.guards();
                    dropped += before - module.ids.size();
                }
            }
        }
        return dropped;
    }

    // ------------------------------------------------------------------ what the tab shows

    /**
     * Whether this guard is wounded: his entity is in the world and below half of his health. The wound of an ambush
     * ({@code Ambush.WOUNDED_HEALTH}, 40 %) shows as this until he has healed past half by himself; a wounded guard
     * does not ride with the next caravan, he rests.
     */
    public static boolean wounded(final ICitizenData guard) {
        try {
            final AbstractEntityCitizen entity = guard == null ? null : guard.getEntity().orElse(null);
            return entity != null && entity.isAlive() && entity.getHealth() < entity.getMaxHealth() * WOUNDED_BELOW;
        } catch (final Throwable t) {
            return false;
        }
    }

    /** What this guard is doing now: on a caravan, wounded, at home and fit to ride, or away (a warband, unloaded ground). */
    public static int state(final ServerLevel level, final IColony colony, final ICitizenData guard) {
        try {
            if (Caravans.holds(level, colony.getID(), guard.getId())) {
                return CARAVAN;
            }
            if (wounded(guard)) {
                return WOUNDED;
            }
            return Campaigns.fitToLeave(guard) ? HOME : AWAY;
        } catch (final Throwable t) {
            return AWAY;
        }
    }

    // ------------------------------------------------------------------ saved

    @Override
    public void serializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        tag.putIntArray(TAG, ids.stream().mapToInt(Integer::intValue).toArray());
    }

    @Override
    public void deserializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        ids.clear();
        // a post from before 0.4.1 has no list: nobody is assigned, and the War Room lends its guards as it did
        if (tag.contains(TAG)) {
            for (final int id : tag.getIntArray(TAG)) {
                if (id > 0 && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
    }

    // ------------------------------------------------------------------ what the window is told

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony colony = building == null ? null : building.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !(building instanceof BuildingCaravanPost post)) {
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final List<ICitizenData> here = guards();
        final List<ICitizenData> all = colonyGuards(colony);
        // the assigned first, in the order they were assigned; then the rest by name
        final List<ICitizenData> rest = new ArrayList<>();
        for (final ICitizenData guard : all) {
            if (!has(guard.getId())) {
                rest.add(guard);
            }
        }
        rest.sort(Comparator.comparing(ICitizenData::getName, String.CASE_INSENSITIVE_ORDER));
        final List<ICitizenData> rows = new ArrayList<>(here);
        rows.addAll(rest);
        if (rows.size() > MOST_ROWS) {
            rows.subList(MOST_ROWS, rows.size()).clear();
        }
        final int slots = BuildingCaravanPost.slots(post.getBuildingLevel());
        buf.writeVarInt(post.getBuildingLevel());
        buf.writeVarInt(slots);
        buf.writeVarInt(here.size());
        // with nobody assigned, how many the War Room would lend to a caravan now
        buf.writeVarInt(here.isEmpty() ? Math.min(slots, Campaigns.escortFit(colony, post)) : 0);
        buf.writeVarInt(rows.size());
        for (final ICitizenData guard : rows) {
            final IBuilding hut = guard.getWorkBuilding();
            final BuildingCaravanPost other = has(guard.getId()) ? null : postOf(colony, guard.getId());
            buf.writeVarInt(guard.getId());
            buf.writeUtf(guard.getName());
            buf.writeUtf(jobKey(guard));
            buf.writeUtf(hut == null || hut.getCustomName() == null ? "" : hut.getCustomName());
            buf.writeUtf(hut == null || hut.getBuildingDisplayName() == null ? "" : hut.getBuildingDisplayName());
            buf.writeVarInt(hut == null ? 0 : hut.getBuildingLevel());
            buf.writeVarInt(state(level, colony, guard));
            buf.writeBoolean(has(guard.getId()));
            buf.writeBoolean(other != null);
        }
    }

    /** The translation key of the guard's job ("Knight", "Ranger"...), or "" when it cannot be read. */
    private static String jobKey(final ICitizenData guard) {
        try {
            return guard.getJob() == null ? "" : guard.getJob().getJobRegistryEntry().getTranslationKey();
        } catch (final Throwable t) {
            return "";
        }
    }
}
