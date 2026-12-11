package me.lovkar.war.ai;

import com.minecolonies.api.entity.ai.statemachine.AIEventTarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIBlockingEventType;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickRateStateMachine;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Caravans;
import net.minecraft.server.level.ServerLevel;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * A carter stays awake while his caravan is leaving (0.4.1, W8; the owner's word: "Voznik ostane buden").
 *
 * <p>His work AI only runs while MineColonies' citizen AI has him at work. At night it puts him to bed, in rain or his leisure hour
 * it lets him idle, a hungry man goes to eat: each of those stopped the walk-out where it stood, and the clock sent the caravan on
 * paper. From the order to send until the caravan is on the road, a blocking event on his citizen AI turns any of those back to
 * work (waking him first if he lay down), so the walk-out happens at any hour and night falling halfway never turns the
 * procession round toward his bed. Fleeing from a monster is left alone (a raid that sends citizens home is not: he walks on). Once the trip is no longer leaving (and he is not away
 * on it), he is let go once, to {@code IDLE}, and MineColonies decides again: at night that is his bed. A carter who comes home
 * comes back as a new entity whose citizen AI never had the hold.</p>
 */
public final class CarterAwake {

    /** The citizen AIs that have the hold, so it is added once to each. */
    private static final Set<ITickRateStateMachine<IState>> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());
    /** The carters the hold turned back to work, for the one release when their trip has left. */
    private static final Map<AbstractEntityCitizen, Boolean> HELD = Collections.synchronizedMap(new WeakHashMap<>());

    private CarterAwake() {
    }

    /** Gives this carter's citizen AI the hold, once; it does nothing while he has no caravan leaving. */
    public static void hold(final AbstractEntityCitizen carter) {
        if (carter == null || !(carter.level() instanceof ServerLevel)) {
            return;
        }
        final ITickRateStateMachine<IState> ai = ai(carter);
        if (ai == null || !HOOKED.add(ai)) {
            return;
        }
        ai.addTransition(new AIEventTarget<IState>(AIBlockingEventType.AI_BLOCKING, () -> due(carter), () -> next(carter), 1));
    }

    /** Whether this carter's citizen AI has the hold (for the rig). */
    public static boolean hooked(final AbstractEntityCitizen carter) {
        final ITickRateStateMachine<IState> ai = ai(carter);
        return ai != null && HOOKED.contains(ai);
    }

    /** The citizen AI of this carter (MineColonies' own citizen entity), or null. */
    public static ITickRateStateMachine<IState> ai(final AbstractEntityCitizen carter) {
        return carter instanceof EntityCitizen citizen ? citizen.getCitizenAI() : null;
    }

    /**
     * Whether the citizen AI state keeps a carter from his work: anything but work itself, fleeing from a monster, or inactive.
     * The minimal AIs run their own states on the same machine (going home to bed, looking for food, a wander), so this asks
     * what he is not doing rather than listing what he is.
     */
    public static boolean keepsFromWork(final IState state) {
        if (state == null || state == CitizenAIState.WORK || state == CitizenAIState.WORKING || state == CitizenAIState.FLEE
                || state == CitizenAIState.INACTIVE) {
            return false;
        }
        return !(state instanceof Enum<?> e && "FleeStates".equals(e.getDeclaringClass().getSimpleName()));
    }

    /** His caravan is still leaving: the walk-out is not over. */
    public static boolean leaving(final AbstractEntityCitizen carter) {
        if (carter == null || carter.getCitizenData() == null || !(carter.level() instanceof ServerLevel level)) {
            return false;
        }
        final Caravans.Trip t = Caravans.tripFor(level, carter.getCitizenData().getColony().getID(), carter.getCitizenData().getId());
        return t != null && Caravans.LEAVING.equals(t.phase);
    }

    private static boolean due(final AbstractEntityCitizen carter) {
        try {
            if (!carter.isAlive()) {
                return false;
            }
            final IState state = ai(carter).getState();
            if (leaving(carter)) {
                return keepsFromWork(state);
            }
            return HELD.containsKey(carter) && (state == CitizenAIState.WORK || state == CitizenAIState.WORKING);
        } catch (final Throwable t) {
            return false;
        }
    }

    private static IState next(final AbstractEntityCitizen carter) {
        if (leaving(carter)) {
            if (HELD.put(carter, Boolean.TRUE) == null) {
                Warfare.LOGGER.info("[caravan] carter {} stays awake: his caravan is leaving", carter.getCitizenData().getName());
            }
            if (carter.getCitizenSleepHandler() != null && carter.getCitizenSleepHandler().isAsleep()) {
                carter.getCitizenSleepHandler().onWakeUp();
            }
            return CitizenAIState.WORK;
        }
        // the caravan has gone (or was called off) and he is still here: once to idle, and MineColonies decides again
        HELD.remove(carter);
        return CitizenAIState.IDLE;
    }
}
