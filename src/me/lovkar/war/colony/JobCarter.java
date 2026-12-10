package me.lovkar.war.colony;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.core.colony.jobs.AbstractJob;
import me.lovkar.war.ai.EntityAIWorkCarter;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * The Carter: the Caravan Post's worker, who packs a caravan, walks it out to the road with the
 * pack llama and goes with it.
 *
 * <p>Like the Explorer he keeps nothing of his own. The trip he is on lives in the caravan clock;
 * while he is away there is no entity for his AI to run in. What the job holds is the line the
 * post's window shows for him - a lang key and one argument, never saved, set by his AI.</p>
 */
public class JobCarter extends AbstractJob<EntityAIWorkCarter, JobCarter> {

    /** Transient: what he is doing, as a lang key, for the bay tab. */
    private String statusKey = "com.colonies_at_war.caravan.status.waiting";
    /** Transient: the one argument of {@link #statusKey}, a colony's name or nothing. */
    private String statusArg = "";

    public JobCarter(final ICitizenData citizen) {
        super(citizen);
    }

    @Override
    public EntityAIWorkCarter generateAI() {
        return new EntityAIWorkCarter(this);
    }

    /** The Courier's clothes: a man whose work is the road between two places. */
    @Override
    public @NotNull ResourceLocation getModel() {
        return com.minecolonies.api.client.render.modeltype.ModModelTypes.COURIER_ID;
    }

    /** A carter waiting for a load is not idle in a way worth nagging about. */
    @Override
    public int getIdleSeverity(final boolean isDemand) {
        return isDemand ? super.getIdleSeverity(true) : 4;
    }

    public String getStatusKey() {
        return statusKey;
    }

    public String getStatusArg() {
        return statusArg;
    }

    public void setStatus(final String key, final String arg) {
        this.statusKey = key == null || key.isEmpty() ? "com.colonies_at_war.caravan.status.waiting" : key;
        this.statusArg = arg == null ? "" : arg;
    }
}
