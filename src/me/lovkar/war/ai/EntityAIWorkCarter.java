package me.lovkar.war.ai;

import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import me.lovkar.war.WarConfig;
import me.lovkar.war.campaign.CaravanBeast;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.JobCarter;
import me.lovkar.war.colony.Standing;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.NotNull;

/**
 * The Carter at work: at the post between trips, and the two things he does when one is handed
 * to him - he packs it, and he walks it out to the road.
 *
 * <p>Packing is a minute's honest show at the post's {@code loading} tag: an arm swinging over
 * the bales for three seconds, a lid shut at the end. Walking out is the part people see: the pack
 * animals (a llama, or a team and a wagon from level 2) come out of the stable on a lead, the escort falls in behind him ({@link CaravanEscort}),
 * and the carter walks it to the post's {@code road}, waits there for the guards to close up, and
 * leads the whole company on along the bearing to where it is going, as far as
 * {@code caravanWalkOut} or the edge of the loaded world. When the escort is beside him again he
 * tells the clock the caravan is ready, and the clock takes them out of the world. He never takes
 * the road himself: if he is too slow, or nobody is near enough for his end to be loaded at all,
 * the clock sends the caravan on paper after two and a half minutes, and that is the same trip.</p>
 */
public class EntityAIWorkCarter extends AbstractEntityAIBasic<JobCarter, BuildingCaravanPost> {

    /** The carter's own two states, between START_WORKING and the road. */
    public enum CarterState implements IAIState {
        LOADING, DEPARTING;

        @Override
        public boolean isOkayToEat() {
            return false;
        }
    }

    private static final int TICK_DELAY = 40;
    private static final int LOAD_TICKS = 60;
    /** How far from the post he potters about between trips. */
    private static final int YARD = 10;
    /** Ticks he may spend getting to a spot before he gives it up and carries on. */
    private static final int WALK_PATIENCE = 400;
    /** Ticks he waits at the road for the escort to fall in before he walks on without the stragglers. */
    private static final int MUSTER_PATIENCE = 400;
    /** Ticks he waits at the end of the walk for the escort to close up. */
    private static final int CLOSE_PATIENCE = 200;
    private static final String ESCORT_LINE = "com.colonies_at_war.caravan.status.escort";

    private static final String[] IDLE = {
            "com.colonies_at_war.caravan.status.axles",
            "com.colonies_at_war.caravan.status.harness",
            "com.colonies_at_war.caravan.status.pins"};

    private long tripId = -1;
    private int loading = 0;
    private int walking = 0;
    private int stage = 0;
    private BlockPos out = null;

    public EntityAIWorkCarter(final @NotNull JobCarter job) {
        super(job);
        super.registerTargets(
                new AITarget<IAIState>(AIWorkerState.IDLE, this::idle, 20),
                new AITarget<IAIState>(AIWorkerState.START_WORKING, this::startWorking, 20),
                new AITarget<IAIState>(CarterState.LOADING, this::load, 5),
                new AITarget<IAIState>(CarterState.DEPARTING, this::depart, 5),
                new AITarget<IAIState>(AIWorkerState.WANDER, this::wander, TICK_DELAY));
    }

    @Override
    public Class<BuildingCaravanPost> getExpectedBuildingClass() {
        return BuildingCaravanPost.class;
    }

    @Override
    protected int getActionsDoneUntilDumping() {
        return 1;
    }

    /** His trip, if it is still loading or walking out. */
    private Caravans.Trip leaving() {
        if (!(world instanceof ServerLevel level) || worker.getCitizenData() == null) {
            return null;
        }
        final Caravans.Trip t = Caravans.tripFor(level, worker.getCitizenData().getColony().getID(), worker.getCitizenData().getId());
        return t != null && Caravans.LEAVING.equals(t.phase) ? t : null;
    }

    private boolean away() {
        return Standing.onCampaign(worker.getCitizenData())
                || worker.getCitizenData().getColony().getTravellingManager().isTravelling(worker.getCitizenData());
    }

    private IAIState idle() {
        final Caravans.Trip t = leaving();
        if (t != null) {
            return resume(t);
        }
        if (away()) {
            // a reload can stand him in the yard mid-trip; the clock takes him out again, and until then he keeps still
            return AIWorkerState.IDLE;
        }
        return AIWorkerState.START_WORKING;
    }

    /**
     * Back to his trip from wherever the AI had him: a caravan walked out already waits at the end
     * of the road, the animals at heel, for the clock to take it; one packed goes on walking out;
     * anything else is packed first.
     */
    private IAIState resume(final Caravans.Trip t) {
        if (Caravans.isReady(t.id)) {
            CaravanBeast.heel(t, worker);
            return AIWorkerState.IDLE;
        }
        return t.id == tripId && loading >= LOAD_TICKS ? CarterState.DEPARTING : CarterState.LOADING;
    }

    private IAIState startWorking() {
        final Caravans.Trip t = leaving();
        if (t != null) {
            return resume(t);
        }
        if (away()) {
            return AIWorkerState.IDLE;
        }
        if (!walkToBuilding()) {
            return getState();
        }
        idleLine();
        return AIWorkerState.WANDER;
    }

    private void idleLine() {
        job.setStatus(IDLE[worker.getRandom().nextInt(IDLE.length)], "");
    }

    private IAIState wander() {
        final Caravans.Trip t = leaving();
        if (t != null) {
            return resume(t);
        }
        if (worker.getRandom().nextInt(4) == 0) {
            EntityNavigationUtils.walkToRandomPosAround(worker, building.getPosition(), YARD, 0.6);
        }
        if (worker.getRandom().nextInt(10) == 0) {
            idleLine();
        }
        if (worker.getRandom().nextInt(12) == 0) {
            return AIWorkerState.START_WORKING;
        }
        return getState();
    }

    private void begin(final Caravans.Trip t) {
        if (t.id != tripId) {
            tripId = t.id;
            loading = 0;
            walking = 0;
            stage = 0;
            out = null;
        }
    }

    /** Packing at the loading tag: three seconds of work, then the lid. */
    private IAIState load() {
        final Caravans.Trip t = leaving();
        if (t == null) {
            return AIWorkerState.START_WORKING;
        }
        begin(t);
        job.setStatus("com.colonies_at_war.caravan.status.loading", t.toName);
        // the escort comes over from the War Room while he packs
        CaravanEscort.muster(t, worker);
        final BlockPos spot = building.tag("loading");
        if (walking < WALK_PATIENCE && !EntityNavigationUtils.walkToPos(worker, spot, 2, true)) {
            walking += 5;
            return getState();
        }
        worker.getNavigation().stop();
        if (loading % 10 == 0) {
            worker.swing(InteractionHand.MAIN_HAND);
        }
        loading += 5;
        if (loading < LOAD_TICKS) {
            return getState();
        }
        world.playSound(null, worker.blockPosition(), SoundEvents.CHEST_CLOSE, SoundSource.NEUTRAL, 0.8f, 1.0f);
        walking = 0;
        return CarterState.DEPARTING;
    }

    /**
     * Out to the road with the animals on their leads and the wagon behind them, a wait there for the escort to fall in, on along
     * the bearing with the guards behind him, and a last wait for them to close up: then the
     * caravan is ready.
     */
    private IAIState depart() {
        final Caravans.Trip t = leaving();
        if (t == null) {
            return AIWorkerState.START_WORKING;
        }
        begin(t);
        job.setStatus("com.colonies_at_war.caravan.status.walking", t.toName);
        CaravanBeast.spawn(t, worker);
        CaravanWagon.ensure(t, worker);
        CaravanBeast.heel(t, worker);
        CaravanEscort.muster(t, worker);
        walking += 5;
        if (stage == 0) {
            final BlockPos road = building.tag("road");
            if (walking < WALK_PATIENCE && !EntityNavigationUtils.walkToPos(worker, road, 2, true)) {
                return getState();
            }
            out = walkOutFrom(road, BlockPos.of(t.dest));
            stage = 1;
            walking = 0;
            return getState();
        }
        if (stage == 1) {
            // at the road: the guards fall in before the caravan walks on
            if (waitForEscort(t, MUSTER_PATIENCE)) {
                return getState();
            }
            stage = 2;
            walking = 0;
            return getState();
        }
        if (stage == 2) {
            if (out != null && walking < WALK_PATIENCE * 2 && !EntityNavigationUtils.walkToPos(worker, out, 3, false)) {
                return getState();
            }
            worker.getNavigation().stop();
            stage = 3;
            walking = 0;
            return getState();
        }
        if (waitForEscort(t, CLOSE_PATIENCE)) {
            return getState();
        }
        Caravans.markReady(t.id);
        return AIWorkerState.IDLE;
    }

    /** Whether he stands and waits for the escort: some guard is still more than a few blocks off, and his patience holds. */
    private boolean waitForEscort(final Caravans.Trip t, final int patience) {
        if (walking >= patience || CaravanEscort.closedUp(t, worker)) {
            return false;
        }
        worker.getNavigation().stop();
        job.setStatus(ESCORT_LINE, t.toName);
        return true;
    }

    /**
     * A point {@code caravanWalkOut} blocks from the road towards the destination, drawn back eight
     * blocks at a time until it stands in loaded ground; null when the road itself is as far as it goes.
     */
    private BlockPos walkOutFrom(final BlockPos road, final BlockPos dest) {
        final int far = WarConfig.caravanWalkOut();
        final double dx = dest.getX() - road.getX();
        final double dz = dest.getZ() - road.getZ();
        final double len = Math.sqrt(dx * dx + dz * dz);
        if (far <= 0 || len < 1.0) {
            return null;
        }
        for (int d = Math.min(far, (int) len); d > 0; d -= 8) {
            final int x = road.getX() + (int) Math.round(dx / len * d);
            final int z = road.getZ() + (int) Math.round(dz / len * d);
            final BlockPos probe = new BlockPos(x, road.getY(), z);
            if (WorldUtil.isBlockLoaded(world, probe)) {
                return new BlockPos(x, world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            }
        }
        return null;
    }

    /** For the rig: the citizen this AI walks. */
    public AbstractEntityCitizen worker() {
        return worker;
    }
}
