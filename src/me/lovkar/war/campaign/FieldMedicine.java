package me.lovkar.war.campaign;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.colony.WarResearch;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Field Medicine research: a wounded guard of a Caravan Post heals twice as fast while he rests at home.
 *
 * <p>MineColonies heals a citizen by itself, at a rate that depends on his saturation and its own research. Rather than
 * guess that rate this adds to it: each slow pass of the caravan clock (every 600 ticks) looks at every guard assigned to
 * a post who is below full health, at home (not on a trip, not away with a warband), and compares his health with what it
 * was at the previous pass. What he gained by himself, he gains once more ({@code Field Medicine} strength times that, 1.0
 * with the research), never above his full health. A guard who gained nothing (he was hurt again, he is not saturated)
 * gets nothing; one who is away, or not hurt, or whose colony has no such research, is forgotten, so a new wound starts a
 * new count. The first pass after a wound only takes the reading. Nothing is saved: a reading older than
 * {@link #KEPT} ticks is not trusted.</p>
 */
public final class FieldMedicine {
    private FieldMedicine() {
    }

    /** A reading is trusted for this long: a few passes, not a restart of the server. */
    public static final long KEPT = 2000L;

    private record Reading(float health, long at) {
    }

    private static final Map<UUID, Reading> SEEN = new HashMap<>();

    /** Whether this guard rests: assigned, hurt, and neither on a trip nor away. */
    private static boolean resting(final ServerLevel level, final IColony colony, final ICitizenData guard, final AbstractEntityCitizen entity) {
        return entity != null && entity.isAlive() && entity.getHealth() < entity.getMaxHealth()
                && !Standing.onCampaign(guard) && !Caravans.holds(level, colony.getID(), guard.getId());
    }

    /**
     * One pass over the colonies of this level.
     *
     * @return how many guards were healed more
     */
    public static int pass(final ServerLevel level) {
        int healed = 0;
        final long now = level.getGameTime();
        // readings of guards who left the posts (or of another world) are dropped, so the map never grows
        SEEN.values().removeIf(r -> r.at() > now || now - r.at() > KEPT);
        for (final IColony colony : IColonyManager.getInstance().getColonies(level)) {
            final double extra = Math.max(0.0, Math.min(4.0, WarResearch.strength(colony, WarResearch.FIELD_MEDICINE)));
            for (final BuildingCaravanPost post : CaravanGuardsModule.posts(colony)) {
                final CaravanGuardsModule module = CaravanGuardsModule.of(post);
                if (module == null) {
                    continue;
                }
                final List<ICitizenData> guards = module.guards();
                for (final ICitizenData guard : guards) {
                    final AbstractEntityCitizen entity = guard.getEntity().orElse(null);
                    if (entity == null) {
                        continue;
                    }
                    final UUID key = entity.getUUID();
                    if (extra <= 0.0 || !resting(level, colony, guard, entity)) {
                        SEEN.remove(key);
                        continue;
                    }
                    final float health = entity.getHealth();
                    final Reading before = SEEN.get(key);
                    float after = health;
                    if (before != null && now - before.at() <= KEPT && health > before.health()) {
                        after = Math.min(entity.getMaxHealth(), health + (float) ((health - before.health()) * extra));
                        if (after > health) {
                            entity.setHealth(after);
                            healed++;
                        }
                    }
                    if (after >= entity.getMaxHealth()) {
                        SEEN.remove(key);
                    } else {
                        SEEN.put(key, new Reading(after, now));
                    }
                }
            }
        }
        return healed;
    }

    /** Forget every reading: for the rig. */
    public static void forget() {
        SEEN.clear();
    }
}
