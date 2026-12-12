package me.lovkar.war.campaign;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanLookModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.animal.horse.Variant;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The animals of a caravan, as it looks while it leaves: a pack llama from a post of level 1, and from level 2 the animals
 * that pull its wagon ({@link CaravanWagon}): a donkey at level 2, a horse at 3, a pair of horses at 4 and 5 (the pair of one
 * coat; at level 5 in red-dyed leather armour, to match the post's awnings). The horses of the Mantle wagon wear leather armour
 * dyed in the colony's team colour at every level; a donkey wears none.
 *
 * <p>They are for the eye and nothing else. The goods are in the trip, never in an animal; a llama's chest stays shut and
 * empty, nothing can be put on or taken off any of them, they cannot be hurt or ridden or unleashed, and they are gone
 * the moment the caravan is on the road. An animal is only ever one of the current animals of a trip still leaving: one found
 * with any other caravan's mark - after a restart, a crash, a chunk saved at the wrong moment - is taken away, by the slow pass
 * when it is loaded and when its chunk loads.</p>
 */
public final class CaravanBeast {
    private CaravanBeast() {
    }

    /** The mark in an animal's persistent data: the id of the trip it walks out with. */
    public static final String TAG = "colonies_at_war:caravan";
    /** Names a pack llama answers to. */
    private static final List<String> NAMES = List.of("Bramble", "Clover", "Juniper", "Thistle", "Hazel");
    private static final List<String> DONKEY_NAMES = List.of("Pepper", "Nutmeg", "Clementine", "Biscuit");
    private static final List<String> HORSE_NAMES = List.of("Chestnut", "Barley", "Dapple", "Ember", "Willow", "Rowan");
    /** Coats that go with a dark oak wagon, one for a whole team. */
    private static final List<Variant> COATS = List.of(Variant.CHESTNUT, Variant.BROWN, Variant.DARK_BROWN, Variant.BLACK, Variant.GRAY);
    /** The red of vanilla's red dye, for the level 5 team's armour. */
    /** The armour of the Mantle wagon's horses when the colony has no colour of its own (white, MineColonies' default team colour). */
    private static final int PLAIN = 0xFFFFFF;
    /** Past this many blocks from the carter an animal is brought to heel rather than let the lead snap. */
    private static final double HEEL = 7.0;
    /** Where an animal stands behind the carter, and how far apart a pair stands. */
    private static final double BACK = 2.4;
    private static final double ABREAST = 1.5;
    /** Closer than this (blocks) to its place behind the carter, an animal is let stand; farther, it is walked there. */
    private static final double NEAR = 2.0;

    /** What pulls a caravan out of a post of this level: the animal and how many. */
    public enum Team {
        LLAMA(1), DONKEY(1), HORSE(1), PAIR(2);

        public final int count;

        Team(final int count) {
            this.count = count;
        }

        /** Whether this team pulls a wagon. */
        public boolean wagon() {
            return this != LLAMA;
        }
    }

    /** The team of a post of this level (1..5): llama at level 1 or with {@code caravanWagons} off, else donkey, horse, a pair, a pair. */
    public static Team teamFor(final int level) {
        if (!WarConfig.caravanWagons() || level < 2) {
            return Team.LLAMA;
        }
        return level == 2 ? Team.DONKEY : level == 3 ? Team.HORSE : Team.PAIR;
    }

    /** Transient: the animals each leaving trip has now. */
    private static final Map<Long, List<UUID>> BEASTS = new ConcurrentHashMap<>();
    /** Transient: the leaving trips that have had their one go at their animals. */
    private static final Set<Long> TRIED = ConcurrentHashMap.newKeySet();

    /** The level of the post this carter works for, 1 if he has none. */
    public static int postLevel(final AbstractEntityCitizen carter) {
        if (carter != null && carter.getCitizenData() != null
                && carter.getCitizenData().getWorkBuilding() instanceof BuildingCaravanPost post) {
            return Math.max(1, Math.min(BuildingCaravanPost.MAX_LEVEL, post.getBuildingLevel()));
        }
        return 1;
    }

    /**
     * The look this carter's wagon wears: the post's choice ({@link CaravanLookModule}) when the colony owner's supporter tier
     * opens it, else Merchant (0). Decided on the server, each time a wagon is made.
     */
    public static int styleOf(final AbstractEntityCitizen carter) {
        if (carter != null && carter.getCitizenData() != null
                && carter.getCitizenData().getWorkBuilding() instanceof BuildingCaravanPost post) {
            return CaravanLookModule.styleOf(post);
        }
        return 0;
    }

    /** The trip's animals that are loaded and alive, in the order they were made. */
    public static List<Animal> animals(final ServerLevel level, final long trip) {
        final List<Animal> out = new ArrayList<>();
        final List<UUID> ids = BEASTS.get(trip);
        if (ids == null || level == null) {
            return out;
        }
        for (final UUID uuid : ids) {
            final Entity e = level.getEntity(uuid);
            if (e instanceof Animal animal && animal.isAlive()) {
                out.add(animal);
            }
        }
        return out;
    }

    /** The trip's first animal, if it has one and it is loaded. */
    public static Animal of(final ServerLevel level, final long trip) {
        final List<Animal> all = animals(level, trip);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * The animals for this trip, beside the carter: at the post's {@code stable} if the blueprint has one near him, else where
     * he stands. Made once a trip: a second call returns the ones there are, and animals that went (killed, unloaded) are not
     * replaced. None on a server with animals off ({@code spawn-animals=false}), where vanilla would discard them on their first tick.
     */
    public static List<Animal> spawn(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (!WarConfig.caravanBeast() || trip == null || carter == null || !(carter.level() instanceof ServerLevel level)) {
            return List.of();
        }
        if (BEASTS.containsKey(trip.id)) {
            return animals(level, trip.id);
        }
        if (!TRIED.add(trip.id)) {
            return List.of();
        }
        if (!level.getServer().isSpawningAnimals()) {
            Warfare.LOGGER.debug("[caravan] no animals for {}'s caravan: the server has animals off", trip.fromName);
            return List.of();
        }
        final int post = postLevel(carter);
        final Team team = teamFor(post);
        BlockPos at = carter.blockPosition();
        final BuildingCaravanPost building = carter.getCitizenData() != null
                && carter.getCitizenData().getWorkBuilding() instanceof BuildingCaravanPost p ? p : null;
        if (building != null) {
            final BlockPos stable = building.tag("stable");
            if (!stable.equals(building.getPosition()) && stable.distSqr(carter.blockPosition()) < 24 * 24) {
                at = stable;
            }
        }
        final int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        final BlockPos ground = at.getY() < y - 1 ? at : new BlockPos(at.getX(), y, at.getZ());
        final Vec3 across = across(carter.getYRot());
        final Variant coat = COATS.get((int) Math.floorMod(trip.id, COATS.size()));
        final List<UUID> ids = new ArrayList<>();
        // known before they join the level, so the join check lets exactly these in
        BEASTS.put(trip.id, ids);
        final List<Animal> made = new ArrayList<>();
        for (int i = 0; i < team.count; i++) {
            final double side = (i - (team.count - 1) / 2.0) * ABREAST;
            final Animal animal = make(level, trip, team, post, coat, i, armourOf(carter, post));
            if (animal == null) {
                continue;
            }
            animal.moveTo(ground.getX() + 0.5 + across.x * side, ground.getY(), ground.getZ() + 0.5 + across.z * side, carter.getYRot(), 0f);
            animal.setAge(0);
            animal.setInvulnerable(true);
            animal.setPersistenceRequired();
            animal.getPersistentData().putLong(TAG, trip.id);
            ids.add(animal.getUUID());
            if (!level.addFreshEntity(animal)) {
                ids.remove(animal.getUUID());
                continue;
            }
            animal.setLeashedTo(carter, true);
            made.add(animal);
        }
        if (made.isEmpty()) {
            BEASTS.remove(trip.id);
            return List.of();
        }
        level.playSound(null, ground, team == Team.LLAMA ? SoundEvents.LLAMA_CHEST : SoundEvents.HORSE_SADDLE, SoundSource.NEUTRAL, 1.0f, 1.0f);
        Warfare.LOGGER.info("[caravan] {} animal(s) ({}) walk out with {}'s caravan to {}", made.size(), team.name().toLowerCase(java.util.Locale.ROOT),
                trip.fromName, trip.toName);
        return made;
    }

    /**
     * The dye of the horses' leather armour, or -1 for none: the colony's team colour under the Mantle wagon (its look, decided
     * now on the server, every level), the same colour for the level 5 team of every other look, nothing below level 5.
     */
    public static int armourOf(final AbstractEntityCitizen carter, final int post) {
        if (styleOf(carter) == MantleWagon.STYLE) {
            return colonyColour(carter);
        }
        return post >= 5 ? colonyColour(carter) : -1;
    }

    /** The colony's team colour as RGB (its {@code ChatFormatting} colour), white when it has none. */
    public static int colonyColour(final AbstractEntityCitizen carter) {
        final net.minecraft.ChatFormatting colour = carter == null || carter.getCitizenData() == null ? null
                : carter.getCitizenData().getColony().getTeamColonyColor();
        final Integer rgb = colour == null ? null : colour.getColor();
        return rgb == null ? PLAIN : rgb & 0xFFFFFF;
    }

    /** One animal of the team, not yet placed. */
    private static Animal make(final ServerLevel level, final Caravans.Trip trip, final Team team, final int post, final Variant coat,
                               final int index, final int armour) {
        switch (team) {
            case LLAMA -> {
                final Llama llama = EntityType.LLAMA.create(level);
                if (llama == null) {
                    return null;
                }
                llama.setVariant(Llama.Variant.byId(level.getRandom().nextInt(4)));
                llama.setChest(true);
                llama.setBodyArmorItem(new ItemStack(Items.BROWN_CARPET));
                llama.setCustomName(Component.literal(NAMES.get((int) Math.floorMod(trip.id, NAMES.size()))));
                return llama;
            }
            case DONKEY -> {
                final var donkey = EntityType.DONKEY.create(level);
                if (donkey == null) {
                    return null;
                }
                donkey.setCustomName(Component.literal(DONKEY_NAMES.get((int) Math.floorMod(trip.id, DONKEY_NAMES.size()))));
                return donkey;
            }
            default -> {
                final Horse horse = EntityType.HORSE.create(level);
                if (horse == null) {
                    return null;
                }
                horse.setVariant(coat);
                if (armour >= 0) {
                    final ItemStack leather = new ItemStack(Items.LEATHER_HORSE_ARMOR);
                    leather.set(DataComponents.DYED_COLOR, new DyedItemColor(armour, false));
                    horse.setBodyArmorItem(leather);
                    horse.setDropChance(EquipmentSlot.BODY, 0f);
                }
                horse.setCustomName(Component.literal(HORSE_NAMES.get((int) Math.floorMod(trip.id + index * 3L, HORSE_NAMES.size()))));
                return horse;
            }
        }
    }

    /** The unit vector across a body facing this yaw. */
    private static Vec3 across(final float yaw) {
        final double r = Math.toRadians(yaw);
        return new Vec3(Math.cos(r), 0.0, Math.sin(r));
    }

    /** The unit vector ahead of a body facing this yaw (0 is south, as in the game). */
    private static Vec3 ahead(final float yaw) {
        final double r = Math.toRadians(yaw);
        return new Vec3(-Math.sin(r), 0.0, Math.cos(r));
    }

    /**
     * Keep the animals at the carter's heel: walked to their places behind him when they lag, brought to heel before a lead would
     * snap, let stand when they are there, and leashed again if one came loose. Their places are on the side of him they are
     * on (the line from him to the middle of them, so a carter who turns on the spot is not walked round), a pair side by side.
     */
    public static void heel(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (trip == null || carter == null || !(carter.level() instanceof ServerLevel level)) {
            return;
        }
        final List<Animal> all = animals(level, trip.id);
        if (all.isEmpty()) {
            return;
        }
        double mx = 0;
        double mz = 0;
        for (final Animal animal : all) {
            mx += animal.getX();
            mz += animal.getZ();
        }
        final double bx = mx / all.size() - carter.getX();
        final double bz = mz / all.size() - carter.getZ();
        final double len = Math.sqrt(bx * bx + bz * bz);
        final Vec3 behind = len < 0.5 ? ahead(carter.getYRot()).scale(-1.0) : new Vec3(bx / len, 0.0, bz / len);
        final Vec3 across = new Vec3(-behind.z, 0.0, behind.x);
        for (int i = 0; i < all.size(); i++) {
            final Animal animal = all.get(i);
            final double side = (i - (all.size() - 1) / 2.0) * ABREAST;
            final double x = carter.getX() + behind.x * BACK + across.x * side;
            final double z = carter.getZ() + behind.z * BACK + across.z * side;
            final Vec3 spot = animal.distanceTo(carter) > HEEL ? heelSpot(level, animal, carter, side) : null;
            if (spot != null) {
                animal.getNavigation().stop();
                animal.teleportTo(spot.x, spot.y, spot.z);
            } else if (animal.distanceToSqr(x, carter.getY(), z) > NEAR * NEAR) {
                animal.getNavigation().moveTo(x, carter.getY(), z, 1.3);
            } else {
                animal.getNavigation().stop();
            }
            if (!animal.isLeashed()) {
                animal.setLeashedTo(carter, true);
            }
        }
    }

    /** The rings (blocks) round a spot an animal is tried on, and the turns (degrees from straight behind the carter): behind him first, then beside him. */
    private static final double[] RINGS = {1.0, 2.0, 3.0, 4.0};
    private static final double[] SWINGS = {0, 45, -45, 90, -90, 135, -135, 180};
    /** How far (blocks) above or below the carter's feet a spot may be: on a roof, or in a pit, is never the answer. */
    private static final double LEVEL_BAND = 1.5;

    /**
     * Where an animal that lags past {@link #HEEL} is put (W10): the spot behind the carter it has always been put on, if its own
     * bounding box is free of blocks there and there is ground under it; else the nearest free one round that spot within a few blocks,
     * behind the carter first, then beside him, then round the carter himself; null when there is none (it walks, and is tried again).
     * A spot is never more than {@link #LEVEL_BAND} above or below the carter's feet, so never on a roof, and the carter can see it, so
     * never behind a wall.
     */
    static Vec3 heelSpot(final ServerLevel level, final Animal animal, final AbstractEntityCitizen carter, final double side) {
        final Vec3 back = ahead(carter.getYRot()).scale(-1.0);
        final Vec3 across = across(carter.getYRot());
        final double bx = carter.getX() + back.x * BACK + across.x * side;
        final double bz = carter.getZ() + back.z * BACK + across.z * side;
        Vec3 spot = standAt(level, animal, carter, bx, bz);
        if (spot != null) {
            return spot;
        }
        spot = around(level, animal, carter, bx, bz, back, 0.0);
        return spot != null ? spot : around(level, animal, carter, carter.getX(), carter.getZ(), back, 0.5);
    }

    /** The first free spot on the rings round (x, z), the turns measured from {@code back}; the rings start {@code extra} blocks further out. */
    private static Vec3 around(final ServerLevel level, final Animal animal, final AbstractEntityCitizen carter, final double x, final double z,
                               final Vec3 back, final double extra) {
        for (final double ring : RINGS) {
            for (final double swing : SWINGS) {
                final double r = Math.toRadians(swing);
                final double dx = back.x * Math.cos(r) - back.z * Math.sin(r);
                final double dz = back.x * Math.sin(r) + back.z * Math.cos(r);
                final Vec3 spot = standAt(level, animal, carter, x + dx * (ring + extra), z + dz * (ring + extra));
                if (spot != null) {
                    return spot;
                }
            }
        }
        return null;
    }

    /**
     * Where an animal could stand at this column: at the carter's own height first, then a block up, then one and two down (never
     * more than {@link #LEVEL_BAND} from his feet), where its bounding box is free of blocks and fluid, the ground under it is solid
     * and the carter can see it (no block between his eyes and the spot, so never on the far side of a wall); null if there is none.
     */
    private static Vec3 standAt(final ServerLevel level, final Animal animal, final AbstractEntityCitizen carter, final double x, final double z) {
        final double carterY = carter.getY();
        if (!level.hasChunkAt(BlockPos.containing(x, carterY, z))) {
            return null;
        }
        for (final int dy : new int[] {0, 1, -1, -2}) {
            final double row = Math.floor(carterY + 0.001) + dy;
            if (Math.abs(row - carterY) > LEVEL_BAND) {
                continue;
            }
            final double top = footing(level, x, row, z);
            if (Double.isNaN(top)) {
                continue;
            }
            final AABB box = animal.getDimensions(animal.getPose()).makeBoundingBox(x, top, z);
            if (level.getBlockCollisions(animal, box).iterator().hasNext() || !level.getFluidState(BlockPos.containing(x, top + 0.1, z)).isEmpty()) {
                continue;
            }
            final Vec3 seen = new Vec3(x, top + 0.9, z);
            if (level.clip(new ClipContext(carter.getEyePosition(), seen, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, carter)).getType()
                    == HitResult.Type.MISS) {
                return new Vec3(x, top, z);
            }
        }
        return null;
    }

    /** The height feet stand at on the column (x, z) in the block row {@code row}: on the top of a sturdy block or of a slab under it, else NaN. */
    private static double footing(final ServerLevel level, final double x, final double row, final double z) {
        final BlockPos under = BlockPos.containing(x, row - 0.5, z);
        final BlockState state = level.getBlockState(under);
        if (state.isFaceSturdy(level, under, Direction.UP)) {
            return under.getY() + 1.0;
        }
        final VoxelShape shape = state.getCollisionShape(level, under);
        final double top = shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
        // a half block (or a carpet) in the row under: it is stood on at its top
        return top > 0.0 && top <= 0.5 + 1.0e-6 ? under.getY() + top : Double.NaN;
    }

    /** The caravan is on the road: the animals go, in a puff of dust. Their leads never drop as items. */
    public static void discard(final MinecraftServer server, final Caravans.Trip trip) {
        TRIED.remove(trip.id);
        final List<UUID> ids = BEASTS.remove(trip.id);
        if (ids == null || server == null) {
            return;
        }
        for (final UUID uuid : ids) {
            for (final ServerLevel level : server.getAllLevels()) {
                final Entity e = level.getEntity(uuid);
                if (e instanceof Animal animal) {
                    away(level, animal);
                    break;
                }
            }
        }
    }

    private static void away(final ServerLevel level, final Animal animal) {
        if (animal.isLeashed()) {
            animal.dropLeash(true, false);
        }
        level.sendParticles(ParticleTypes.POOF, animal.getX(), animal.getY() + 0.8, animal.getZ(), 14, 0.5, 0.5, 0.5, 0.02);
        animal.discard();
    }

    /** Whether this animal is one of the current animals of a trip that is still leaving. */
    private static boolean current(final ServerLevel level, final Animal animal) {
        final long id = animal.getPersistentData().getLong(TAG);
        final Caravans.Trip trip = Caravans.byId(level, id);
        if (trip == null || !Caravans.LEAVING.equals(trip.phase)) {
            return false;
        }
        final List<UUID> ids = BEASTS.get(id);
        return ids != null && ids.contains(animal.getUUID());
    }

    /** Every marked animal loaded in this level that is no trip's current animal is taken away. */
    public static int sweep(final ServerLevel level) {
        TRIED.removeIf(id -> {
            final Caravans.Trip trip = Caravans.byId(level, id);
            return trip == null || !Caravans.LEAVING.equals(trip.phase);
        });
        int gone = 0;
        for (final Animal animal : level.getEntities(EntityTypeTest.forClass(Animal.class), e -> e.getPersistentData().contains(TAG))) {
            if (!current(level, animal)) {
                away(level, animal);
                gone++;
            }
        }
        if (gone > 0) {
            Warfare.LOGGER.info("[caravan] {} caravan animal(s) left behind by a caravan taken away", gone);
        }
        return gone;
    }

    /** A marked animal joining the level that is no trip's current animal never joins it. */
    public static void onJoin(final EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Animal animal) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!animal.getPersistentData().contains(TAG)) {
            return;
        }
        try {
            if (!current(level, animal)) {
                event.setCanceled(true);
                Warfare.LOGGER.info("[caravan] a caravan animal from an old caravan was turned away as its chunk loaded");
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] animal check: {}", t.toString());
        }
    }

    /** Nobody rides, saddles, arms, feeds or unleashes a caravan animal. */
    public static void onInteract(final PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof Animal animal && animal.getPersistentData().contains(TAG)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    /** For the rig: whether this entity wears the mark of a caravan animal. */
    public static boolean marked(final Entity e) {
        return e instanceof Animal && e.getPersistentData().contains(TAG);
    }

    static void forget() {
        BEASTS.clear();
        TRIED.clear();
    }
}
