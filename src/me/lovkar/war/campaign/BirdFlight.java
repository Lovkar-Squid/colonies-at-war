package me.lovkar.war.campaign;

import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanLookModule;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.WorldUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A messenger bird, as it looks to anyone standing near the post: a pigeon or an eagle that hops off
 * its perch, beats its wings, climbs away along the bearing of the colony it is bound for in a
 * gentle arc with a little drift to either side, and is gone. At the far end, if the receiving post
 * is loaded, the same flight comes the other way: the wings slow, it flares and settles on the perch.
 * The trip itself ({@link Caravans}) is a number on the clock and does not depend on any of this.
 *
 * <p>The bird is a vanilla {@code item_display} entity carrying the token item
 * ({@code colonies_at_war:pigeon} or {@code :eagle}) with a model of cubes on vanilla textures. It has
 * two poses, wings up and wings down, which are two models chosen by the stack's custom model data;
 * the flight swaps the stack every few ticks, so the wings beat. It is moved every tick with the
 * display's teleport interpolation, which is what makes the arc smooth for the client: no client
 * code is involved. If a display entity cannot be made, a puff of feathers and a wing sound are all
 * there is.</p>
 *
 * <p>The bird wears the caravan look of the post that sent it ({@link CaravanLookModule#styleOf}, the same choice and tier
 * check as its wagons; {@link BirdLooks} has the numbers), also when it lands at the other colony's post and on its way
 * home. Nothing about the look is saved with the trip: it is read from the sending post each time a bird is shown. A Mantle
 * bird is two displays: the ink-black body, and riding on it a second display with the glowing eyes and wax seal at full
 * brightness, turned with the bird every tick and taken away with it. On {@code caravanWagonEffects=all} a Mantle bird
 * leaves a short trail of the Mantle wagon's motes in the first second of its climb.</p>
 *
 * <p>Every bird display (the glow too) carries the mark {@link #TAG}. One that is not a flight this run knows of - after a
 * restart, a crash, a chunk saved in mid-air - is taken away by the slow pass when it is loaded and
 * when its chunk loads, the way the pack llama's strays are.</p>
 */
public final class BirdFlight {
    private BirdFlight() {
    }

    /** The mark in a bird display's persistent data and its tags: the id of the trip it flies for. */
    public static final String TAG = "colonies_at_war:bird";
    /** The custom model data of the Merchant bird's wings-down pose; the plain token is wings up. The looks: {@link BirdLooks}. */
    public static final int WINGS_DOWN = BirdLooks.MERCHANT_DOWN;

    /** Where a flight is: leaving a perch, coming in to one, or sitting on it a moment after. */
    private enum Phase {
        TAKEOFF, LANDING, PERCHED
    }

    private static final class Flight {
        final UUID entity;
        final ResourceKey<Level> dim;
        final long trip;
        final String kind;
        final boolean eagle;
        /** The caravan look it wears ({@link BirdLooks}). */
        final int look;
        /** The Mantle bird's glow display riding on it, or null (no glow: another look, or it could not be made). */
        UUID glow;
        final Vec3 perch;
        /** The direction it flies in, flat and of length one. */
        final double dx;
        final double dz;
        Phase phase;
        int age;
        int duration;
        boolean up;
        int nextBeat;
        int beats;
        Vec3 last;
        float yaw;
        float pitch;

        Flight(final UUID entity, final ResourceKey<Level> dim, final long trip, final String kind, final int look, final Vec3 perch,
               final double dx, final double dz, final Phase phase) {
            this.entity = entity;
            this.dim = dim;
            this.trip = trip;
            this.kind = kind;
            this.eagle = Caravans.KIND_EAGLE.equals(kind);
            this.look = look;
            this.perch = perch;
            this.dx = dx;
            this.dz = dz;
            this.phase = phase;
            this.duration = eagle ? EAGLE_FLIGHT : PIGEON_FLIGHT;
            this.last = perch;
        }
    }

    /** Ticks a bird takes to climb out of sight, or to come in from it. */
    private static final int PIGEON_FLIGHT = 100;
    private static final int EAGLE_FLIGHT = 130;
    /** Blocks it covers over that time, flat, and how high it is by then. */
    private static final double PIGEON_REACH = 46.0;
    private static final double EAGLE_REACH = 64.0;
    private static final double PIGEON_CLIMB = 15.0;
    private static final double EAGLE_CLIMB = 24.0;
    /** The most it drifts to either side of the straight line, in blocks. */
    private static final double PIGEON_DRIFT = 1.7;
    private static final double EAGLE_DRIFT = 2.6;
    /** Ticks the bird sits on the perch after it has landed. */
    private static final int SIT = 44;
    /** From the bird's centre down to its feet, in blocks, so that it stands on the perch rather than in it. */
    private static final double PIGEON_LIFT = 0.16;
    private static final double EAGLE_LIFT = 0.31;
    /** Ticks the final flare of a landing lasts, wings held up. */
    private static final int FLARE = 12;

    /** Ticks into a Mantle bird's climb that its trail of motes lasts, and the ticks between two motes. */
    private static final int TRAIL = 20;
    private static final int TRAIL_EVERY = 3;

    /** Transient: every flight in the air or on a perch this run, by the display's uuid. */
    private static final Map<UUID, Flight> ACTIVE = new ConcurrentHashMap<>();
    /** Transient: every glow display of this run, and the bird it rides on. */
    private static final Map<UUID, UUID> GLOWS = new ConcurrentHashMap<>();
    /** For the rig: trail motes sent since the server started. */
    private static final AtomicInteger TRAILS = new AtomicInteger();

    // ------------------------------------------------------------------ starting a flight

    /** A bird leaves the post it was sent from, heading for the colony it is bound for. */
    public static void takeOff(final ServerLevel level, final Caravans.Trip trip) {
        final BuildingCaravanPost post = postAt(level, trip);
        if (post == null) {
            return;
        }
        final Vec3 perch = perchOf(post, trip.id);
        final double[] way = bearing(BlockPos.of(trip.post), BlockPos.of(trip.dest), false);
        begin(level, trip, perch, way, Phase.TAKEOFF);
    }

    /**
     * A bird comes in to land: at the receiving colony's post when {@code home} is false, at its own
     * post when it is back from its trip. Nothing if that post is not loaded.
     */
    public static void land(final ServerLevel level, final Caravans.Trip trip, final boolean home) {
        final BuildingCaravanPost post;
        final double[] way;
        if (home) {
            post = postAt(level, trip);
            way = bearing(BlockPos.of(trip.post), BlockPos.of(trip.dest), true);
        } else {
            final IColony them = Caravans.colony(level, trip.to);
            post = them == null ? null : BuildingCaravanPost.of(them);
            way = bearing(BlockPos.of(trip.post), BlockPos.of(trip.dest), false);
        }
        if (post == null || post.getBuildingLevel() <= 0 || !WorldUtil.isBlockLoaded(level, post.getPosition())) {
            return;
        }
        begin(level, trip, perchOf(post, trip.id), way, Phase.LANDING);
    }

    private static BuildingCaravanPost postAt(final ServerLevel level, final Caravans.Trip trip) {
        final IColony mine = Caravans.colony(level, trip.from);
        final BuildingCaravanPost post = mine == null ? null : BuildingCaravanPost.of(mine);
        if (post == null || !WorldUtil.isBlockLoaded(level, post.getPosition())) {
            return null;
        }
        return post;
    }

    /**
     * The look this trip's bird wears: the sending post's wagon look ({@link CaravanLookModule#styleOf}, so bird and wagon agree,
     * the owner's tier checked now), Merchant when the post or its colony cannot be found or the birds have no such look.
     */
    public static int lookOf(final ServerLevel level, final Caravans.Trip trip) {
        try {
            final IColony from = Caravans.colony(level, trip.from);
            if (from == null) {
                return BirdLooks.MERCHANT;
            }
            final IBuilding at = from.getServerBuildingManager().getBuilding(BlockPos.of(trip.post));
            final BuildingCaravanPost post = at instanceof BuildingCaravanPost p ? p : BuildingCaravanPost.of(from);
            return BirdLooks.known(CaravanLookModule.styleOf(post));
        } catch (final Throwable t) {
            return BirdLooks.MERCHANT;
        }
    }

    /** The perch this trip's bird uses: one of the blueprint's {@code perch} cells by the trip's id, else the top of the hut. */
    private static Vec3 perchOf(final BuildingCaravanPost post, final long trip) {
        final List<BlockPos> perches = post.tags("perch");
        if (!perches.isEmpty()) {
            final BlockPos at = perches.get((int) Math.floorMod(trip, perches.size()));
            return new Vec3(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        }
        final BlockPos hut = post.getPosition();
        return new Vec3(hut.getX() + 0.5, hut.getY() + 1.0, hut.getZ() + 0.5);
    }

    /** The flat unit direction from {@code from} to {@code to} (or back), north when they are one place. */
    private static double[] bearing(final BlockPos from, final BlockPos to, final boolean back) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        final double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0e-3) {
            return new double[] {0.0, -1.0};
        }
        dx /= len;
        dz /= len;
        return back ? new double[] {-dx, -dz} : new double[] {dx, dz};
    }

    private static void begin(final ServerLevel level, final Caravans.Trip trip, final Vec3 perch, final double[] way,
                              final Phase phase) {
        final boolean eagle = Caravans.KIND_EAGLE.equals(trip.kind);
        final Vec3 start = phase == Phase.TAKEOFF ? onPerch(perch, eagle) : offset(perch, way[0], way[1], eagle, Phase.LANDING, 0, 0, 0);
        final float yaw = yawOf(way[0], way[1]);
        final int look = lookOf(level, trip);
        final Flight flight;
        try {
            final Display.ItemDisplay display = EntityType.ITEM_DISPLAY.create(level);
            if (display == null) {
                throw new IllegalStateException("no item display");
            }
            final CompoundTag data = new CompoundTag();
            data.putInt("teleport_duration", 3);
            data.putString("item_display", "fixed");
            data.putFloat("view_range", 3.0f);
            display.load(data);
            display.getSlot(0).set(stackOf(eagle, look, true, look == BirdLooks.MANTLE));
            display.moveTo(start.x, start.y, start.z, yaw, 0f);
            display.setInvulnerable(true);
            display.addTag(TAG);
            display.getPersistentData().putLong(TAG, trip.id);
            flight = new Flight(display.getUUID(), level.dimension(), trip.id, trip.kind, look, perch, way[0], way[1], phase);
            flight.yaw = yaw;
            flight.last = start;
            flight.nextBeat = phase == Phase.TAKEOFF ? 6 : 0;
            // known before it joins the level, so the join check lets exactly this one in
            ACTIVE.put(display.getUUID(), flight);
            if (!level.addFreshEntity(display)) {
                ACTIVE.remove(display.getUUID());
                throw new IllegalStateException("the level refused the display");
            }
            if (look == BirdLooks.MANTLE) {
                glow(level, display, flight);
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bird] no display for the {}: {} - feathers and a wing sound instead", trip.kind, t.toString());
            level.sendParticles(ParticleTypes.CLOUD, perch.x, perch.y + 0.5, perch.z, 6, 0.2, 0.2, 0.2, 0.02);
            wings(level, perch, eagle, true);
            return;
        }
        wings(level, start, eagle, phase == Phase.TAKEOFF);
    }

    /**
     * Puts the glow on a Mantle bird that has just joined the level: a second display at full brightness with the eyes and the
     * seal, riding on the bird. If it cannot be made the bird wears its whole model, and flies on.
     */
    private static void glow(final ServerLevel level, final Display.ItemDisplay bird, final Flight flight) {
        Display.ItemDisplay glow = null;
        try {
            glow = EntityType.ITEM_DISPLAY.create(level);
            if (glow == null) {
                throw new IllegalStateException("no item display");
            }
            final CompoundTag data = new CompoundTag();
            data.putInt("teleport_duration", 3);
            data.putString("item_display", "fixed");
            data.putFloat("view_range", 3.0f);
            final CompoundTag full = new CompoundTag();
            full.putInt("block", 15);
            full.putInt("sky", 15);
            data.put("brightness", full);
            glow.load(data);
            final ItemStack stack = new ItemStack(flight.eagle ? Warfare.EAGLE.get() : Warfare.PIGEON.get());
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(BirdLooks.MANTLE_GLOW));
            glow.getSlot(0).set(stack);
            glow.moveTo(bird.getX(), bird.getY(), bird.getZ(), bird.getYRot(), bird.getXRot());
            glow.setInvulnerable(true);
            glow.addTag(TAG);
            glow.getPersistentData().putLong(TAG, flight.trip);
            // known before it joins, so the join check lets exactly this one in
            GLOWS.put(glow.getUUID(), bird.getUUID());
            if (!level.addFreshEntity(glow)) {
                throw new IllegalStateException("the level refused the glow");
            }
            if (!glow.startRiding(bird, true)) {
                throw new IllegalStateException("the glow would not ride on the bird");
            }
            flight.glow = glow.getUUID();
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bird] the Mantle {} flies without its glow: {}", flight.kind, t.toString());
            if (glow != null) {
                GLOWS.remove(glow.getUUID());
                glow.discard();
            }
            flight.glow = null;
            bird.getSlot(0).set(stackOf(flight, true));
        }
    }

    /** The token item of this look in one of its two poses; Merchant wings up is the plain item, as in 0.4.0. */
    private static ItemStack stackOf(final boolean eagle, final int look, final boolean down, final boolean apart) {
        final ItemStack stack = new ItemStack(eagle ? Warfare.EAGLE.get() : Warfare.PIGEON.get());
        final int cmd = BirdLooks.cmd(look, down, apart);
        if (cmd != BirdLooks.MERCHANT_UP) {
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(cmd));
        }
        return stack;
    }

    /** The token of this flight in one of its poses: a Mantle bird without its glow wears the whole model. */
    private static ItemStack stackOf(final Flight f, final boolean down) {
        return stackOf(f.eagle, f.look, down, f.glow != null);
    }

    /** The custom model data a stack carries, 0 for none. */
    public static int cmdOf(final ItemStack stack) {
        final CustomModelData data = stack == null ? null : stack.get(DataComponents.CUSTOM_MODEL_DATA);
        return data == null ? 0 : data.value();
    }

    /** Whether this stack shows a wings-down pose, of any look: for the rig. */
    public static boolean wingsDown(final ItemStack stack) {
        return BirdLooks.down(cmdOf(stack));
    }

    // ------------------------------------------------------------------ the path

    private static Vec3 onPerch(final Vec3 perch, final boolean eagle) {
        return perch.add(0.0, eagle ? EAGLE_LIFT : PIGEON_LIFT, 0.0);
    }

    /**
     * Where the bird is, {@code age} ticks into a flight: on the perch at the end of a landing and
     * the start of a take-off, and between them an arc that rises (or falls) along the bearing, with a
     * drift to either side that dies away near the perch and a small bob in step with the wings.
     */
    private static Vec3 offset(final Vec3 perch, final double dx, final double dz, final boolean eagle, final Phase phase,
                               final int age, final int duration, final int beatLength) {
        final int total = eagle ? EAGLE_FLIGHT : PIGEON_FLIGHT;
        final double reach = eagle ? EAGLE_REACH : PIGEON_REACH;
        final double climb = eagle ? EAGLE_CLIMB : PIGEON_CLIMB;
        final double drift = eagle ? EAGLE_DRIFT : PIGEON_DRIFT;
        final double u = phase == Phase.TAKEOFF ? Mth.clamp(age / (double) total, 0.0, 1.0) : 1.0 - Mth.clamp(age / (double) total, 0.0, 1.0);
        double along;
        double height;
        if (phase == Phase.TAKEOFF) {
            along = reach * Math.pow(u, 1.5);
            height = climb * (1.0 - Math.pow(1.0 - u, 2.0));
            // the hop off the perch: up, a little back down, and then the climb takes over
            if (age < 12) {
                height += (eagle ? 1.1 : 0.8) * Math.sin(Math.PI * age / 12.0);
            }
            along = phase == Phase.TAKEOFF ? along : -along;
        } else {
            // coming in: the same road the other way, slower and flatter near the end, from behind
            along = -reach * Math.pow(u, 1.5);
            height = climb * Math.pow(u, 1.25);
        }
        final double envelope = Math.min(1.0, u * 5.0);
        final double side = drift * Math.sin(2.0 * Math.PI * 1.35 * u) * envelope;
        final double bob = (eagle ? 0.10 : 0.14) * Math.sin(2.0 * Math.PI * age / Math.max(2.0, beatLength)) * envelope;
        final double x = perch.x + dx * along + (-dz) * side;
        final double z = perch.z + dz * along + dx * side;
        return new Vec3(x, perch.y + (eagle ? EAGLE_LIFT : PIGEON_LIFT) + height + bob, z);
    }

    /** Yaw that makes an entity face the flat direction (dx, dz): 0 is south, as in the game. */
    private static float yawOf(final double dx, final double dz) {
        return (float) (Mth.atan2(-dx, dz) * (180.0 / Math.PI));
    }

    // ------------------------------------------------------------------ the clock

    public static void onServerTick(final ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        final MinecraftServer server = event.getServer();
        for (final Flight flight : new ArrayList<>(ACTIVE.values())) {
            try {
                step(server, flight);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[bird] a flight could not go on: {}", t.toString());
                end(server, flight, false);
            }
        }
    }

    private static void step(final MinecraftServer server, final Flight f) {
        final ServerLevel level = server.getLevel(f.dim);
        final Entity found = level == null ? null : level.getEntity(f.entity);
        if (!(found instanceof Display.ItemDisplay display) || display.isRemoved()) {
            ACTIVE.remove(f.entity);                       // its chunk went away, or something removed it
            unglow(level, f);
            return;
        }
        f.age++;
        if (f.phase == Phase.PERCHED) {
            if (f.age >= SIT) {
                end(server, f, true);
            } else if (f.age == SIT / 2) {
                display.getSlot(0).set(stackOf(f, false));             // a ruffle of the wings, once
            } else if (f.age == SIT / 2 + 3) {
                display.getSlot(0).set(stackOf(f, true));
            }
            follow(level, display, f);
            return;
        }
        final double u = f.age / (double) f.duration;
        // the beat: quick at the start of a take-off and slowing as the bird gets far; slowing on the way in
        final int beat = beatLength(f, u);
        if (f.age >= f.nextBeat) {
            if (f.phase == Phase.LANDING && f.age >= f.duration - FLARE) {
                f.up = true;                                              // the flare: wings held high
            } else if (f.eagle && f.phase == Phase.TAKEOFF && f.beats % 5 == 4 && !f.up) {
                f.up = true;                                              // an eagle glides now and then
                f.nextBeat = f.age + 14;
                f.beats++;
                display.getSlot(0).set(stackOf(f, false));
                move(level, display, f, beat);
                follow(level, display, f);
                trail(level, display, f);
                return;
            } else {
                f.up = !f.up;
            }
            f.beats++;
            display.getSlot(0).set(stackOf(f, !f.up));
            if (!f.up && f.age < 70 && f.beats % 2 == 0) {
                level.playSound(null, display.getX(), display.getY(), display.getZ(), SoundEvents.PARROT_FLY, SoundSource.NEUTRAL,
                        f.eagle ? 0.35f : 0.22f, f.eagle ? 0.7f : 1.5f);
            }
            f.nextBeat = f.age + beat;
        }
        move(level, display, f, beat);
        follow(level, display, f);
        trail(level, display, f);
        if (f.age >= f.duration) {
            if (f.phase == Phase.TAKEOFF) {
                end(server, f, false);
                return;
            }
            // touched down: wings in, a soft landing sound, and a moment on the perch
            f.phase = Phase.PERCHED;
            f.age = 0;
            display.getSlot(0).set(stackOf(f, true));
            display.setXRot(0f);
            follow(level, display, f);
            level.playSound(null, display.getX(), display.getY(), display.getZ(), f.eagle ? SoundEvents.PHANTOM_FLAP : SoundEvents.BAT_TAKEOFF,
                    SoundSource.NEUTRAL, f.eagle ? 0.4f : 0.3f, f.eagle ? 1.9f : 1.7f);
            level.sendParticles(ParticleTypes.CLOUD, display.getX(), f.perch.y + 0.1, display.getZ(), 2, 0.12, 0.02, 0.12, 0.005);
        }
    }

    private static int beatLength(final Flight f, final double u) {
        if (f.phase == Phase.LANDING) {
            return (f.eagle ? 4 : 3) + (int) Math.round(4.0 * u * u);
        }
        return (f.eagle ? 4 : 3) + (int) Math.round(1.5 * u);
    }

    private static void move(final ServerLevel level, final Display.ItemDisplay display, final Flight f, final int beat) {
        final Vec3 at = offset(f.perch, f.dx, f.dz, f.eagle, f.phase, f.age, f.duration, beat * 2);
        final Vec3 v = at.subtract(f.last);
        final double flat = Math.sqrt(v.x * v.x + v.z * v.z);
        float wantYaw = f.yaw;
        if (flat > 0.02) {
            wantYaw = yawOf(v.x / flat, v.z / flat);
        }
        float wantPitch = 0f;
        if (flat > 0.02 || Math.abs(v.y) > 0.02) {
            wantPitch = (float) Mth.clamp(Math.atan2(-v.y, Math.max(0.15, flat)) * (180.0 / Math.PI) * 0.7, -32.0, 32.0);
        }
        if (f.phase == Phase.LANDING && f.age >= f.duration - FLARE) {
            wantPitch = -22f;                                // the nose comes up for the flare
        }
        f.yaw = Mth.approachDegrees(f.yaw, wantYaw, 22f);
        f.pitch = Mth.approach(f.pitch, wantPitch, 7f);
        display.moveTo(at.x, at.y, at.z, f.yaw, f.pitch);
        f.last = at;
    }

    /**
     * The glow keeps to the bird: on it, at its place, turned as it is turned (yaw and pitch), every tick. If the glow went
     * missing the bird wears its whole model from now on.
     */
    private static void follow(final ServerLevel level, final Display.ItemDisplay bird, final Flight f) {
        if (f.glow == null) {
            return;
        }
        final Entity e = level.getEntity(f.glow);
        if (!(e instanceof Display.ItemDisplay glow) || glow.isRemoved()) {
            GLOWS.remove(f.glow);
            f.glow = null;
            bird.getSlot(0).set(stackOf(f, wingsDown(bird.getSlot(0).get())));
            return;
        }
        if (glow.getVehicle() != bird) {
            glow.startRiding(bird, true);
        }
        glow.setYRot(bird.getYRot());
        glow.setXRot(bird.getXRot());
        bird.positionRider(glow);
    }

    /** The Mantle bird's trail: a mote now and then behind it in the first second of its climb, on {@code caravanWagonEffects=all}. */
    private static void trail(final ServerLevel level, final Display.ItemDisplay bird, final Flight f) {
        if (f.look != BirdLooks.MANTLE || f.phase != Phase.TAKEOFF || f.age > TRAIL || f.age % TRAIL_EVERY != 1
                || !"all".equals(WarConfig.caravanWagonEffects())) {
            return;
        }
        final double back = f.eagle ? 0.45 : 0.3;
        final Vec3 at = new Vec3(bird.getX() - f.dx * back, bird.getY() + 0.05, bird.getZ() - f.dz * back);
        TRAILS.incrementAndGet();
        for (final ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at) <= MantleWagon.SEE * MantleWagon.SEE) {
                final boolean modded = p.connection == null || p.connection.getConnectionType().isNeoForge();
                level.sendParticles(p, MantleWagon.particleFor(MantleWagon.MOTE, modded), false, at.x, at.y, at.z, 0,
                        -f.dx * 0.01, 0.012, -f.dz * 0.01, 1.0);
            }
        }
    }

    /** The flight's glow goes with it. */
    private static void unglow(final ServerLevel level, final Flight f) {
        if (f.glow == null) {
            return;
        }
        GLOWS.remove(f.glow);
        final Entity g = level == null ? null : level.getEntity(f.glow);
        if (g != null) {
            g.stopRiding();
            g.discard();
        }
        f.glow = null;
    }

    private static void end(final MinecraftServer server, final Flight f, final boolean sat) {
        ACTIVE.remove(f.entity);
        final ServerLevel level = server.getLevel(f.dim);
        unglow(level, f);
        final Entity e = level == null ? null : level.getEntity(f.entity);
        if (e != null) {
            if (sat) {
                level.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY(), e.getZ(), 3, 0.15, 0.1, 0.15, 0.01);
            }
            e.discard();
        }
    }

    private static void wings(final ServerLevel level, final Vec3 at, final boolean eagle, final boolean leaving) {
        final SoundEvent first = eagle ? SoundEvents.PHANTOM_FLAP : SoundEvents.BAT_TAKEOFF;
        level.playSound(null, at.x, at.y, at.z, first, SoundSource.NEUTRAL, leaving ? (eagle ? 0.55f : 0.7f) : 0.3f,
                eagle ? 1.7f : 1.35f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.PARROT_FLY, SoundSource.NEUTRAL, leaving ? 0.5f : 0.25f,
                eagle ? 0.7f : 1.5f);
    }

    // ------------------------------------------------------------------ the rest

    /** The bird display of this trip's flight, while it is in the air or on a perch; null otherwise. */
    public static Display.ItemDisplay displayFor(final ServerLevel level, final long trip) {
        for (final Flight f : ACTIVE.values()) {
            if (f.trip == trip && f.dim.equals(level.dimension()) && level.getEntity(f.entity) instanceof Display.ItemDisplay d) {
                return d;
            }
        }
        return null;
    }

    /** The glow display riding on this trip's Mantle bird, or null. */
    public static Display.ItemDisplay glowFor(final ServerLevel level, final long trip) {
        for (final Flight f : ACTIVE.values()) {
            final UUID g = f.glow;
            if (f.trip == trip && g != null && f.dim.equals(level.dimension()) && level.getEntity(g) instanceof Display.ItemDisplay d) {
                return d;
            }
        }
        return null;
    }

    /** How many flights are in the air or on a perch right now. */
    public static int flying() {
        return ACTIVE.size();
    }

    /** How many glow displays this run knows of now. */
    public static int glowing() {
        return GLOWS.size();
    }

    /** For the rig: how many trail motes Mantle birds have sent since the server started. */
    public static int trailsSent() {
        return TRAILS.get();
    }

    /** Whether this display is one this run flies: the bird of a flight, or the glow riding on one. */
    private static boolean ours(final UUID id) {
        if (ACTIVE.containsKey(id)) {
            return true;
        }
        final UUID bird = GLOWS.get(id);
        return bird != null && ACTIVE.containsKey(bird);
    }

    /** Every marked display in this level (a bird or a glow) that is no flight of this run is taken away. */
    public static int sweep(final ServerLevel level) {
        int gone = 0;
        for (final Display.ItemDisplay display : level.getEntities(EntityType.ITEM_DISPLAY, e -> e.getPersistentData().contains(TAG))) {
            if (!ours(display.getUUID())) {
                GLOWS.remove(display.getUUID());
                display.stopRiding();
                display.discard();
                gone++;
            }
        }
        if (gone > 0) {
            Warfare.LOGGER.info("[bird] {} bird display(s) left behind by a flight taken away", gone);
        }
        return gone;
    }

    /** A marked display joining the level that is no flight of this run never joins it. */
    public static void onJoin(final EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Display.ItemDisplay display) || !(event.getLevel() instanceof ServerLevel)) {
            return;
        }
        if (!display.getPersistentData().contains(TAG)) {
            return;
        }
        if (!ours(display.getUUID())) {
            event.setCanceled(true);
            Warfare.LOGGER.info("[bird] a bird from an old flight was turned away as its chunk loaded");
        }
    }

    public static void forget() {
        ACTIVE.clear();
        GLOWS.clear();
    }
}
