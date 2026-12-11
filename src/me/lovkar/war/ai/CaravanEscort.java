package me.lovkar.war.ai;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.entity.ai.combat.CombatAIStates;
import com.minecolonies.api.entity.ai.combat.threat.IThreatTableEntity;
import com.minecolonies.api.entity.ai.statemachine.AIEventTarget;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIBlockingEventType;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.jobs.AbstractJobGuard;
import com.minecolonies.core.entity.ai.workers.guard.AbstractEntityAIGuard;
import com.minecolonies.core.entity.other.SittingEntity;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Caravans;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * A caravan's escort on the walk out: its guards - the post's assigned guards, or the War Room's
 * lent ones - fall in behind the carter while he packs, wait with him at the road and walk out
 * beside him and the pack llama, so the caravan leaves town as one company.
 *
 * <p>A guard runs MineColonies' own guard AI, which would keep him on his patrol. For as long as
 * his caravan is {@code leaving}, that AI gets one thing more: an AI-blocking event at the head of
 * its list that holds him in {@link EscortState#ESCORTING}, where all he does is keep to the
 * carter's side. A fight comes first: a guard who is fighting, fleeing, was just struck or has an
 * enemy close by is left to his own AI and falls in again after. Once the caravan is on the road
 * the event stops holding him, and the state hands him back to his own AI at {@code START_WORKING}
 * (if his entity is still in the world at all - the clock takes the escort out of it).</p>
 *
 * <p>The event is added once to each guard's AI, lazily, by the carter as he packs and walks out
 * ({@link #muster}). A guard's AI lives as long as his entity, so one made anew (a reload, a
 * homecoming) gets it again the next time he is an escort.</p>
 */
public final class CaravanEscort {
    private CaravanEscort() {
    }

    /** The one state the escort adds to a guard's AI. */
    public enum EscortState implements IAIState {
        ESCORTING;

        @Override
        public boolean isOkayToEat() {
            return false;
        }
    }

    /** How near the carter every guard must be before the caravan walks on, and before it is ready. */
    public static final int CLOSE = 10;
    /** A guard further than this from the carter steps out quicker to catch up. */
    private static final int CATCH_UP = 12;
    private static final double QUICK = 1.3;
    /** An enemy this close is the escort's business before the walk is. */
    private static final int THREAT = 16;

    /** The guard AIs that already have the escort event: each gets it once. */
    private static final Set<AbstractEntityAIGuard<?, ?>> HOOKED = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * Every escort guard of this leaving trip whose entity is in the world is set to follow the
     * carter: his AI gets the escort event if it has not got it yet. Called by the carter's AI on
     * every step while he packs and walks out.
     */
    public static void muster(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (trip == null || carter == null || trip.guards.length == 0 || carter.getCitizenData() == null) {
            return;
        }
        final IColony colony = carter.getCitizenData().getColony();
        for (final int id : trip.guards) {
            final ICitizenData guard = colony.getCitizenManager().getCivilian(id);
            if (guard != null && guard.getEntity().isPresent()) {
                hook(guard);
            }
        }
    }

    private static void hook(final ICitizenData guard) {
        try {
            final AbstractJobGuard<?> job = guard.getJob(AbstractJobGuard.class);
            if (job == null || !(job.getWorkerAI() instanceof AbstractEntityAIGuard<?, ?> ai) || !HOOKED.add(ai)) {
                return;
            }
            final Walk walk = new Walk(guard, ai);
            // at the head of the AI-blocking events, so a pending request or a nap cannot pull him back to his post
            ai.registerGroupTarget(List.<IAIState>of(),
                    new AIEventTarget<IAIState>(AIBlockingEventType.AI_BLOCKING, walk::leads, walk::step, 1));
            ai.registerTarget(new AITarget<IAIState>(EscortState.ESCORTING, () -> AIWorkerState.START_WORKING, 1));
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] {} could not be told to escort: {}", guard.getName(), t.toString());
        }
    }

    /**
     * Whether every escort guard who stands in the same world as the carter is within
     * {@link #CLOSE} blocks of him. A guard with no entity loaded leaves with the caravan all the
     * same, so he is not waited for.
     */
    public static boolean closedUp(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (trip == null || carter == null || carter.getCitizenData() == null) {
            return true;
        }
        final IColony colony = carter.getCitizenData().getColony();
        for (final int id : trip.guards) {
            final ICitizenData guard = colony.getCitizenManager().getCivilian(id);
            final AbstractEntityCitizen e = guard == null ? null : guard.getEntity().orElse(null);
            if (e != null && e.isAlive() && e.level() == carter.level() && e.distanceTo(carter) > CLOSE) {
                return false;
            }
        }
        return true;
    }

    /** For the rig: whether this guard's AI is walking with a caravan right now. */
    public static boolean escorting(final ICitizenData guard) {
        final AbstractJobGuard<?> job = guard == null ? null : guard.getJob(AbstractJobGuard.class);
        return job != null && job.getWorkerAI() instanceof AbstractEntityAIGuard<?, ?> ai && ai.getState() == EscortState.ESCORTING;
    }

    /** Forgotten when the server stops. */
    public static void forget() {
        HOOKED.clear();
    }

    /** One guard's walk beside the carter. */
    private static final class Walk {
        private final ICitizenData data;
        private final AbstractEntityAIGuard<?, ?> ai;
        /** The carter, as {@link #leads} found him for the step that follows it. */
        private AbstractEntityCitizen lead;
        /** His place in the escort: the first guards keep closest. */
        private int slot;
        /** Where he is walking to: the carter's spot, moved on only when the carter has gone a few blocks. */
        private BlockPos heading;
        private boolean moving;

        Walk(final ICitizenData data, final AbstractEntityAIGuard<?, ?> ai) {
            this.data = data;
            this.ai = ai;
        }

        /** Whether he walks with a caravan now: his trip is leaving, its carter is in his world, and no fight is on. */
        boolean leads() {
            lead = null;
            try {
                final AbstractEntityCitizen me = data.getEntity().orElse(null);
                if (me == null || !me.isAlive() || !(me.level() instanceof ServerLevel level)
                        || !(data.getWorkBuilding() instanceof AbstractBuildingGuards)) {
                    return false;
                }
                final Caravans.Trip trip = Caravans.escorting(level, data.getColony().getID(), data.getId());
                if (trip == null || !calm(me)) {
                    return false;
                }
                final ICitizenData carter = data.getColony().getCitizenManager().getCivilian(trip.carter);
                final AbstractEntityCitizen c = carter == null ? null : carter.getEntity().orElse(null);
                if (c == null || !c.isAlive() || c.level() != me.level()) {
                    return false;
                }
                slot = 0;
                for (int i = 0; i < trip.guards.length; i++) {
                    if (trip.guards[i] == data.getId()) {
                        slot = i;
                    }
                }
                lead = c;
                return true;
            } catch (final Throwable t) {
                return false;
            }
        }

        /** Not fighting, not running for his life, not just struck, and no enemy close. */
        private boolean calm(final AbstractEntityCitizen me) {
            final IAIState state = ai.getState();
            if (state == CombatAIStates.ATTACKING || state == AIWorkerState.GUARD_FLEE || me.getLastHurtByMob() != null) {
                return false;
            }
            if (me instanceof IThreatTableEntity threats) {
                final LivingEntity enemy = threats.getThreatTable().getTargetMob();
                return enemy == null || !enemy.isAlive() || enemy.distanceTo(me) > THREAT;
            }
            return true;
        }

        /**
         * A step at the carter's side: up from a bench if he was dozing, then after the carter until
         * he is within his place (three blocks for the first two, a row further for each pair after),
         * quicker when he has fallen behind. He stands, facing the carter, until the carter has
         * gone two blocks more.
         */
        IAIState step() {
            final AbstractEntityCitizen me = data.getEntity().orElse(null);
            final AbstractEntityCitizen carter = lead;
            if (me == null || carter == null) {
                return EscortState.ESCORTING;
            }
            try {
                if (me.getVehicle() instanceof SittingEntity) {
                    me.stopRiding();
                }
                final int reach = 3 + Math.min(slot / 2, 3);
                final double d = me.distanceTo(carter);
                if (d <= reach || !moving && d <= reach + 2) {
                    if (moving) {
                        me.getNavigation().stop();
                        moving = false;
                    }
                    heading = null;
                    me.getLookControl().setLookAt(carter, 30f, 30f);
                    return EscortState.ESCORTING;
                }
                final BlockPos at = carter.blockPosition();
                if (heading == null || heading.distSqr(at) > 9) {
                    heading = at;
                }
                moving = true;
                EntityNavigationUtils.walkToPos(me, heading, reach, false, d > CATCH_UP ? QUICK : 1.0);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] {} lost the carter for a step: {}", data.getName(), t.toString());
            }
            return EscortState.ESCORTING;
        }
    }
}
