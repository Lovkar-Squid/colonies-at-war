package me.lovkar.war.campaign;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.BuildingCaravanPost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pack llama: the caravan as it looks while it leaves.
 *
 * <p>It is for the eye and nothing else. The goods are in the trip, never in the llama; its chest
 * stays shut and empty (an untamed llama's pack cannot be opened), it cannot be hurt, and it is
 * gone the moment the caravan is on the road. A llama is only ever the current one of a trip still
 * leaving: one found with any other caravan's mark - after a restart, a crash, a chunk saved at
 * the wrong moment - is taken away, by the slow pass when it is loaded and when its chunk loads.</p>
 */
public final class CaravanBeast {
    private CaravanBeast() {
    }

    /** The mark in a llama's persistent data: the id of the trip it walks out with. */
    public static final String TAG = "colonies_at_war:caravan";
    /** Names a pack llama answers to. */
    private static final List<String> NAMES = List.of("Bramble", "Clover", "Juniper", "Thistle", "Hazel");
    /** Past this many blocks from the carter the llama is brought to heel rather than let the lead snap. */
    private static final double HEEL = 7.0;

    /** Transient: the llama each leaving trip has now. */
    private static final Map<Long, UUID> LLAMAS = new ConcurrentHashMap<>();
    /** Transient: the leaving trips that have had their one go at a llama. */
    private static final Set<Long> TRIED = ConcurrentHashMap.newKeySet();

    /** The trip's llama, if it has one and it is loaded. */
    public static Llama of(final ServerLevel level, final long trip) {
        final UUID uuid = LLAMAS.get(trip);
        if (uuid == null || level == null) {
            return null;
        }
        final Entity e = level.getEntity(uuid);
        return e instanceof Llama llama && llama.isAlive() ? llama : null;
    }

    /**
     * The llama for this trip, beside the carter: at the post's {@code stable} if the blueprint has
     * one near him, else where he stands. Spawned once a trip: a second call returns the one there
     * is, and a llama that went (killed, unloaded) is not replaced. None on a server with animals
     * off ({@code spawn-animals=false}), where vanilla would discard it on its first tick.
     */
    public static Llama spawn(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (!WarConfig.caravanBeast() || trip == null || carter == null || !(carter.level() instanceof ServerLevel level)) {
            return null;
        }
        final Llama already = of(level, trip.id);
        if (already != null) {
            return already;
        }
        if (!TRIED.add(trip.id)) {
            return null;
        }
        if (!level.getServer().isSpawningAnimals()) {
            Warfare.LOGGER.debug("[caravan] no pack llama for {}'s caravan: the server has animals off", trip.fromName);
            return null;
        }
        final Llama llama = EntityType.LLAMA.create(level);
        if (llama == null) {
            return null;
        }
        BlockPos at = carter.blockPosition();
        final BuildingCaravanPost post = carter.getCitizenData() != null
                && carter.getCitizenData().getWorkBuilding() instanceof BuildingCaravanPost p ? p : null;
        if (post != null) {
            final BlockPos stable = post.tag("stable");
            if (!stable.equals(post.getPosition()) && stable.distSqr(carter.blockPosition()) < 24 * 24) {
                at = stable;
            }
        }
        final int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        final BlockPos ground = at.getY() < y - 1 ? at : new BlockPos(at.getX(), y, at.getZ());
        llama.moveTo(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5, carter.getYRot(), 0f);
        llama.setVariant(Llama.Variant.byId(level.getRandom().nextInt(4)));
        llama.setAge(0);
        llama.setChest(true);
        llama.setInvulnerable(true);
        llama.setPersistenceRequired();
        llama.setBodyArmorItem(new ItemStack(Items.BROWN_CARPET));
        llama.setCustomName(Component.empty().append(Component.literal(NAMES.get((int) Math.floorMod(trip.id, NAMES.size())))));
        llama.getPersistentData().putLong(TAG, trip.id);
        // known before it joins the level, so the join check lets exactly this one in
        LLAMAS.put(trip.id, llama.getUUID());
        if (!level.addFreshEntity(llama)) {
            LLAMAS.remove(trip.id);
            return null;
        }
        llama.setLeashedTo(carter, true);
        level.playSound(null, ground, SoundEvents.LLAMA_CHEST, SoundSource.NEUTRAL, 1.0f, 1.0f);
        Warfare.LOGGER.info("[caravan] the pack llama {} walks out with {}'s caravan to {}",
                llama.getCustomName() == null ? "" : llama.getCustomName().getString(), trip.fromName, trip.toName);
        return llama;
    }

    /** Keep the llama at the carter's side: brought to heel before the lead would snap, and leashed again if it came loose. */
    public static void heel(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (trip == null || carter == null || !(carter.level() instanceof ServerLevel level)) {
            return;
        }
        final Llama llama = of(level, trip.id);
        if (llama == null) {
            return;
        }
        if (llama.distanceTo(carter) > HEEL) {
            llama.teleportTo(carter.getX() - carter.getLookAngle().x * 2.0, carter.getY(), carter.getZ() - carter.getLookAngle().z * 2.0);
        }
        if (!llama.isLeashed()) {
            llama.setLeashedTo(carter, true);
        }
    }

    /** The caravan is on the road: the llama goes, in a puff of dust. Its lead never drops as an item. */
    public static void discard(final MinecraftServer server, final Caravans.Trip trip) {
        TRIED.remove(trip.id);
        final UUID uuid = LLAMAS.remove(trip.id);
        if (uuid == null || server == null) {
            return;
        }
        for (final ServerLevel level : server.getAllLevels()) {
            final Entity e = level.getEntity(uuid);
            if (e instanceof Llama llama) {
                away(level, llama);
                return;
            }
        }
    }

    private static void away(final ServerLevel level, final Llama llama) {
        if (llama.isLeashed()) {
            llama.dropLeash(true, false);
        }
        level.sendParticles(ParticleTypes.POOF, llama.getX(), llama.getY() + 0.8, llama.getZ(), 14, 0.5, 0.5, 0.5, 0.02);
        llama.discard();
    }

    /** Whether a llama with this mark is the current llama of a trip that is still leaving. */
    private static boolean current(final ServerLevel level, final Llama llama) {
        final long id = llama.getPersistentData().getLong(TAG);
        final Caravans.Trip trip = Caravans.byId(level, id);
        return trip != null && Caravans.LEAVING.equals(trip.phase) && llama.getUUID().equals(LLAMAS.get(id));
    }

    /** Every marked llama loaded in this level that is no trip's current llama is taken away. */
    public static int sweep(final ServerLevel level) {
        TRIED.removeIf(id -> {
            final Caravans.Trip trip = Caravans.byId(level, id);
            return trip == null || !Caravans.LEAVING.equals(trip.phase);
        });
        int gone = 0;
        for (final Llama llama : level.getEntities(EntityType.LLAMA, e -> e.getPersistentData().contains(TAG))) {
            if (!current(level, llama)) {
                away(level, llama);
                gone++;
            }
        }
        if (gone > 0) {
            Warfare.LOGGER.info("[caravan] {} pack llama(s) left behind by a caravan taken away", gone);
        }
        return gone;
    }

    /** A marked llama joining the level that is no trip's current llama never joins it. */
    public static void onJoin(final EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Llama llama) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!llama.getPersistentData().contains(TAG)) {
            return;
        }
        try {
            if (!current(level, llama)) {
                event.setCanceled(true);
                Warfare.LOGGER.info("[caravan] a pack llama from an old caravan was turned away as its chunk loaded");
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] llama check: {}", t.toString());
        }
    }

    static void forget() {
        LLAMAS.clear();
        TRIED.clear();
    }
}
