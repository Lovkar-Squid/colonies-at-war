package me.lovkar.war.campaign;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.item.WagonItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The wagon of a caravan from a Caravan Post of level 2 or more, as it looks while the caravan leaves town: one item display
 * (the technique of {@link BirdFlight}, no client code) showing the token {@code colonies_at_war:wagon}, whose custom model data
 * picks the model: see {@link WagonItem}. The models are written by {@code tools/make_wagons.py}.
 *
 * <p>The animals ({@link CaravanBeast}) walk behind the carter on their leads; the wagon is moved every tick to stand behind them,
 * its shafts (or, with a pair, its pole) reaching the harness at the animals' hindquarters, at their ground height. It turns like a
 * trailer on a link of fixed length behind the middle of the animals: it points at them, whichever way they face, turning at most
 * {@link #TURN} degrees a tick. The wheels are two poses of the same model, swapped as the wagon rolls (faster as it goes faster) and left alone
 * when it stands. With {@code spawn-animals=false} there are no animals and the carter draws the wagon himself; with
 * {@code caravanBeast=false} there is no wagon (nor animals), with {@code caravanWagons=false} a llama and no wagon.</p>
 *
 * <p>The wagon keeps to the path its animals took (W10): it records the middle of the animals as a trail of points and stands on
 * that trail, {@code link} blocks behind them measured along it, turned along it, so it takes the corners they took instead of cutting
 * them. Where its box ({@link WagonBox}) would stand in a wall, a beam or a corner it is hidden in a puff of dust, and it comes back,
 * in another, once there is room and ground under it for {@link #BACK_AFTER} ticks; the Mantle wagon's parts go and come with it.</p>
 *
 * <p>The Mantle wagon (style 3) is the one that moves: its body is this display, its eyes, tentacles, wheels and glow are
 * displays of their own riding on it, see {@link MantleWagon}.</p>
 *
 * <p>Like the llama, the wagon is for the eye only and lives only while its caravan is leaving: {@code leave} takes it away
 * in a puff of dust. A wagon display that is not this run's - after a restart, a crash, a chunk saved with the caravan on its way -
 * is taken away by the slow pass when it is loaded and when its chunk loads. Its mark ({@link #TAG}) is its own, not the
 * birds'.</p>
 */
public final class CaravanWagon {
    private CaravanWagon() {
    }

    /** The mark in a wagon display's persistent data and tags: the id of the trip it belongs to. */
    public static final String TAG = "colonies_at_war:wagon";

    /*
     * The model numbers (tools/make_wagons.py writes the same ones; its --check compares them with these lines). A model is drawn
     * 16 units to the block with the front (the shafts) at +z before it is turned to face -z for the item display, which sits
     * at the model's centre (8, 8, 8): a point at z is (z - 8) / 16 blocks in front of the entity.
     */
    /** The end of the shafts (or the pole) of every level. */
    static final double TIP_Z = 32.0;
    /**
     * The foremost part of the wagon itself, by style (B Merchant, A Country, C Painted, Mantle: the style number of the custom
     * model data), then by post level (0 and 1 have no wagon). A's lanterns hang in front of its body, so its numbers are larger.
     */
    static final double[][] FRONT_Z = {
            {0, 0, 19, 22, 24, 25},
            {0, 0, 21.75, 27.25, 28.25, 28.25},
            {0, 0, 16.75, 17, 15.75, 16},
            {0, 0, 19, 17.75, 18, 19.5}
    };

    /**
     * The wagon's box by style, then by post level (0 and 1 have no wagon), the drawing's units as for FRONT_Z: {x from, x to, z from,
     * top y} of every element of the model (see {@link WagonBox}). tools/make_wagons.py writes the same numbers; its --check compares.
     */
    static final double[][][] BOX = {
            {{0.0, 0.0, 0.0, 0.0}, {0.0, 0.0, 0.0, 0.0}, {-2.5, 18.5, -10.0, 32.0}, {-3.5, 19.5, -15.0, 31.5}, {-4.75, 20.75, -15.0, 32.0}, {-4.75, 22.0, -15.25, 32.0}},
            {{0.0, 0.0, 0.0, 0.0}, {0.0, 0.0, 0.0, 0.0}, {-4.0, 20.0, -7.75, 27.5}, {-4.75, 20.75, -11.5, 32.0}, {-10.0, 20.75, -13.0, 32.0}, {-8.5, 20.75, -16.0, 32.0}},
            {{0.0, 0.0, 0.0, 0.0}, {0.0, 0.0, 0.0, 0.0}, {-4.25, 20.25, -10.75, 25.0}, {-7.0, 21.25, -16.0, 29.5}, {-7.75, 21.5, -15.75, 31.75}, {-8.25, 24.25, -16.0, 32.0}},
            {{0.0, 0.0, 0.0, 0.0}, {0.0, 0.0, 0.0, 0.0}, {-2.5, 18.5, -9.0, 26.75}, {-3.5, 19.5, -15.0, 28.75}, {-4.75, 20.75, -15.0, 29.5}, {-4.75, 20.75, -15.0, 32.0}}
    };

    /** The shaft tip, blocks in front of the display. */
    static final double TIP = (TIP_Z - 8.0) / 16.0;
    /** How far behind an animal's middle its rump ends: a horse's body, a donkey's (a donkey is 87 % of a horse). */
    private static final double RUMP_HORSE = 0.875;
    private static final double RUMP_DONKEY = 0.76;
    /** The gap kept between the rump and the front of the wagon, tail room. */
    private static final double GAP = 0.30;
    /** The shaft tip behind a carter who draws the wagon himself: where his hands are. */
    private static final double HANDS = 0.35;
    /** A harnessed animal slower than this (blocks a tick) stands, and turns to face the way its wagon points, this many degrees a tick. */
    private static final double IDLE = 0.02;
    private static final float FACE = 10f;
    /** The most a wagon turns in a tick, degrees. */
    private static final float TURN = 7f;
    /** The distance rolled between two swaps of the wheels, blocks (a wheel of the model turns about 45 degrees in it), and the fewest ticks between swaps. */
    private static final double STEP = 0.4;
    private static final int SWAP_EVERY = 2;
    /** Slower than this (blocks a tick) it stands. */
    private static final double STANDING = 0.012;
    /** The ground goes up and down by at most this a tick under the wheels. */
    private static final double SETTLE = 0.3;
    /** A wagon that has had nothing to follow for this long (ticks) is taken away. */
    private static final int LOST = 100;
    /** The display sits half a block above the ground: the model's centre is 8 units above its wheels' foot. */
    private static final double LIFT = 0.5;
    /** A new point of the trail every time the middle of the animals has moved this far (blocks). */
    private static final double TRAIL_STEP = 0.25;
    /** The middle of the animals moved this far in one tick (blocks): they were put somewhere, so the trail starts again. */
    private static final double TRAIL_JUMP = 2.5;
    /** A wagon's length (blocks): its yaw is taken towards the trail this far ahead of its centre, or towards the animals if that is nearer. */
    private static final double WAGON_LENGTH = 2.5;
    /** The most a wagon on its trail turns in a tick, degrees: more than the old link's, since it follows corners the animals took. */
    private static final float TRAIL_TURN = 20f;
    /** The ticks in a row the wagon's box must be clear, on solid ground, before a hidden wagon comes back. */
    static final int BACK_AFTER = 10;
    /** The block dust of a puff, and its poofs. */
    private static final int DUST = 16;
    private static final int POOFS = 4;

    private static final class Haul {
        final UUID entity;
        final ResourceKey<Level> dim;
        final long trip;
        final int level;
        /** The look it wears (its style number), fixed when it is made: {@link me.lovkar.war.supporters.WagonStyles}. */
        final int style;
        final UUID carter;
        /** The wheels' foot under the model's centre, and its yaw. */
        double x;
        double y;
        double z;
        float yaw;
        int pose;
        double rolled;
        int since;
        int lost;
        double speed;
        /** A Mantle wagon whose moving parts ride on it ({@link MantleWagon}): it wears its body and its wheels turn on their own. */
        boolean rigged;
        /** The wagon's box, fixed with its look and level. */
        final WagonBox.Box box;
        /** The hut block of the post it leaves, which is no obstacle to it (it stands in the yard the wagon is made in); null if unknown. */
        BlockPos hut;
        /** The middle of the animals as it was, oldest first: {x, y, z}, a point every {@link #TRAIL_STEP}; memory only, never saved. */
        final List<double[]> trail = new ArrayList<>();
        /** Whether it stood on its trail at its last step (else on the straight link, while the trail is short). */
        boolean trailed;
        /** Hidden in a puff of dust, its box in the way; the ticks its box has been clear and on solid ground since. */
        boolean hidden;
        int clear;

        Haul(final UUID entity, final ResourceKey<Level> dim, final long trip, final int level, final int style, final UUID carter) {
            this.entity = entity;
            this.dim = dim;
            this.trip = trip;
            this.level = level;
            this.style = style;
            this.carter = carter;
            this.box = WagonBox.of(style, level);
        }
    }

    /** Transient: the wagons of this run, by display. */
    private static final Map<UUID, Haul> ACTIVE = new ConcurrentHashMap<>();
    /** Transient: the leaving trips that have had their one go at a wagon. */
    private static final Set<Long> TRIED = ConcurrentHashMap.newKeySet();
    /** For the rig: the puffs of dust sent (a wagon hiding or coming back) since the last reset. */
    private static final AtomicInteger PUFFS = new AtomicInteger();

    /** What a wagon follows: the middle of its animals (or the carter), where they face (only to start it off), and how far behind that middle the shaft tip is held. */
    private record Anchor(Vec3 at, float yaw, double behind) {
    }

    /** The custom model data of a wagon of this style, post level and wheel pose. */
    public static int cmd(final int style, final int level, final int pose) {
        return WagonItem.cmd(style, level, pose);
    }

    /** The token with the right model. */
    private static ItemStack stackOf(final int style, final int level, final int pose) {
        return WagonItem.stack(Warfare.WAGON.get(), style, level, pose);
    }

    /** Whether a trip's carter should draw a wagon at all: the switches, and a post of level 2 or more. */
    private static boolean wanted(final int postLevel) {
        return WarConfig.caravanBeast() && WarConfig.caravanWagons() && postLevel >= 2;
    }

    /**
     * The wagon for this trip, hitched behind the animals (or the carter's own hands). Made once a trip: a second call returns the
     * one there is, and one that went (unloaded) is not replaced. None when the post is level 1, a switch is off, or the carter
     * is not in a loaded level.
     */
    public static Display.ItemDisplay ensure(final Caravans.Trip trip, final AbstractEntityCitizen carter) {
        if (trip == null || carter == null || !(carter.level() instanceof ServerLevel level)) {
            return null;
        }
        final int post = CaravanBeast.postLevel(carter);
        if (!wanted(post)) {
            return null;
        }
        final Display.ItemDisplay already = displayFor(level, trip.id);
        if (already != null) {
            return already;
        }
        if (!TRIED.add(trip.id)) {
            return null;
        }
        // the look: the post's choice if the colony owner's tier opens it now, else the Merchant wagon (decided here, on the server)
        final int style = CaravanBeast.styleOf(carter);
        // the Mantle wagon wears its body and gets its moving parts, unless caravanWagonEffects=off (then its still model)
        final boolean rigged = style == MantleWagon.STYLE && MantleWagon.moves();
        final Haul haul = new Haul(null, level.dimension(), trip.id, post, style, carter.getUUID());
        final Anchor anchor = anchorOf(level, haul, carter);
        if (anchor == null) {
            TRIED.remove(trip.id);
            return null;
        }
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
            display.getSlot(0).set(stackOf(style, post, rigged ? MantleWagon.BODY : 0));
            final Haul made = new Haul(display.getUUID(), level.dimension(), trip.id, post, style, carter.getUUID());
            made.rigged = rigged;
            made.hut = carter.getCitizenData() != null && carter.getCitizenData().getWorkBuilding() != null
                    ? carter.getCitizenData().getWorkBuilding().getPosition() : null;
            made.yaw = anchor.yaw;
            final Vec3 fwd = ahead(made.yaw);
            made.x = anchor.at.x - fwd.x * (TIP + anchor.behind);
            made.z = anchor.at.z - fwd.z * (TIP + anchor.behind);
            made.y = anchor.at.y;
            // made where its box stands in a block (a wall of the yard): it is made hidden, so it is never drawn there, and comes back
            // as any hidden wagon does
            made.hidden = WagonBox.hits(level, made.box, made.x, made.y, made.z, made.yaw, made.hut);
            if (made.hidden) {
                display.getSlot(0).set(ItemStack.EMPTY);
            }
            display.moveTo(made.x, made.y + LIFT, made.z, made.yaw, 0f);
            display.setInvulnerable(true);
            display.addTag(TAG);
            display.getPersistentData().putLong(TAG, trip.id);
            // known before it joins the level, so the join check lets exactly this one in
            ACTIVE.put(display.getUUID(), made);
            if (!level.addFreshEntity(display)) {
                ACTIVE.remove(display.getUUID());
                throw new IllegalStateException("the level refused the display");
            }
            if (rigged && !MantleWagon.dress(level, display, trip.id, post, made.hidden)) {
                made.rigged = false;
                display.getSlot(0).set(made.hidden ? ItemStack.EMPTY : stackOf(style, post, 0));
            }
            if (made.hidden) {
                puff(level, made, made.x, made.y, made.z, made.yaw);
            }
            Warfare.LOGGER.info("[caravan] a level {} wagon is hitched for {}'s caravan", post, trip.fromName);
            return display;
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] no wagon display for {}'s caravan: {}", trip.fromName, t.toString());
            return null;
        }
    }

    // ------------------------------------------------------------------ geometry

    /** The unit vector ahead of a body facing this yaw (0 is south, as in the game). */
    private static Vec3 ahead(final float yaw) {
        final double r = Math.toRadians(yaw);
        return new Vec3(-Math.sin(r), 0.0, Math.cos(r));
    }

    /** The yaw that faces the flat direction (dx, dz). */
    private static float yawOf(final double dx, final double dz) {
        return (float) (Mth.atan2(-dx, dz) * (180.0 / Math.PI));
    }

    /**
     * How far behind the middle of its animals the shaft tip is held: far enough that the front of the wagon stands {@link #GAP}
     * behind the rump, the rest of the shaft reaching in to the harness. For a carter it is where his hands are.
     */
    static double behind(final int style, final int level, final boolean donkey) {
        final double[] row = FRONT_Z[style >= 0 && style < FRONT_Z.length ? style : 0];
        final double bare = TIP - (row[Math.max(2, Math.min(5, level))] - 8.0) / 16.0;
        return (donkey ? RUMP_DONKEY : RUMP_HORSE) + GAP - bare;
    }

    /** The animals the wagon follows, else the carter; null when neither is loaded. */
    private static Anchor anchorOf(final ServerLevel level, final Haul h, final AbstractEntityCitizen hands) {
        final List<Animal> beasts = CaravanBeast.animals(level, h.trip);
        if (!beasts.isEmpty()) {
            double x = 0;
            double y = 0;
            double z = 0;
            for (final Animal a : beasts) {
                x += a.getX();
                y += a.getY();
                z += a.getZ();
            }
            final int n = beasts.size();
            final boolean donkey = beasts.get(0).getType() == EntityType.DONKEY;
            return new Anchor(new Vec3(x / n, y / n, z / n), beasts.get(0).yBodyRot, behind(h.style, h.level, donkey));
        }
        final Entity carter = hands != null ? hands : level.getEntity(h.carter);
        if (carter != null && carter.isAlive()) {
            return new Anchor(carter.position(), carter instanceof net.minecraft.world.entity.LivingEntity l ? l.yBodyRot : carter.getYRot(), HANDS);
        }
        return null;
    }

    // ------------------------------------------------------------------ the clock

    public static void onServerTick(final ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        final MinecraftServer server = event.getServer();
        for (final Haul haul : new ArrayList<>(ACTIVE.values())) {
            try {
                step(server, haul);
            } catch (final Throwable t) {
                Warfare.LOGGER.debug("[caravan] a wagon could not go on: {}", t.toString());
                end(server, haul, false);
            }
        }
    }

    private static void step(final MinecraftServer server, final Haul h) {
        final ServerLevel level = server.getLevel(h.dim);
        final Entity found = level == null ? null : level.getEntity(h.entity);
        if (!(found instanceof Display.ItemDisplay display) || display.isRemoved()) {
            ACTIVE.remove(h.entity);                       // its chunk went away, or something removed it
            MantleWagon.undress(level, h.entity);
            return;
        }
        final Anchor anchor = anchorOf(level, h, null);
        if (anchor == null) {
            if (++h.lost > LOST) {
                end(server, h, true);
            }
            return;
        }
        h.lost = 0;
        // it stands on the path its animals took, link blocks behind them along it; while that path is shorter than the link (the first
        // moments, or after a hitching up) it is a trailer on a link of fixed length behind the middle of the animals, which points at
        // them whichever way they face
        final double link = TIP + anchor.behind;
        final double ox = h.x;
        final double oy = h.y;
        final double oz = h.z;
        final float oyaw = h.yaw;
        final double dx = anchor.at.x - h.x;
        final double dz = anchor.at.z - h.z;
        final double dist = Math.sqrt(dx * dx + dz * dz);
        double ground = anchor.at.y;
        if (dist > link + 4.5) {
            // the animals were brought to heel across the yard: the wagon is hitched up where they are, on a new trail
            h.yaw = anchor.yaw;
            final Vec3 fwd = ahead(h.yaw);
            h.x = anchor.at.x - fwd.x * link;
            h.z = anchor.at.z - fwd.z * link;
            h.y = anchor.at.y;
            h.rolled = 0;
            h.speed = 0;
            h.trail.clear();
            h.trailed = false;
            record(h, anchor.at);
        } else {
            record(h, anchor.at);
            final double[] on = place(h, anchor.at, link);
            if (on != null) {
                h.trailed = true;
                if (!Double.isNaN(on[3])) {
                    h.yaw = Mth.approachDegrees(h.yaw, (float) on[3], TRAIL_TURN);
                }
                h.x = on[0];
                h.z = on[2];
                ground = on[1];
                h.y = Mth.approach((float) h.y, (float) ground, (float) SETTLE);
            } else {
                h.trailed = false;
                if (dist > 0.05) {
                    h.yaw = Mth.approachDegrees(h.yaw, yawOf(dx / dist, dz / dist), TURN);
                }
                final Vec3 fwd = ahead(h.yaw);
                h.x = anchor.at.x - fwd.x * link;
                h.z = anchor.at.z - fwd.z * link;
                h.y = Mth.approach((float) h.y, (float) anchor.at.y, (float) SETTLE);
            }
            final double mx = h.x - ox;
            final double mz = h.z - oz;
            h.speed = Math.sqrt(mx * mx + mz * mz);
        }
        // room: where it is about to be drawn, a block in its way hides it (before it is drawn there), and it comes back when its box is clear
        // and the ground under it solid for a while
        final boolean blocked = WagonBox.hits(level, h.box, h.x, ground, h.z, h.yaw, h.hut);
        if (!h.hidden) {
            if (blocked) {
                puff(level, h, ox, oy, oz, oyaw);
                h.hidden = true;
                h.clear = 0;
                display.getSlot(0).set(ItemStack.EMPTY);
                if (h.rigged) {
                    MantleWagon.hide(level, h.entity, true);
                }
            }
        } else if (blocked || !WagonBox.grounded(level, h.box, h.x, ground, h.z, h.yaw)) {
            h.clear = 0;
        } else if (++h.clear >= BACK_AFTER) {
            h.hidden = false;
            h.clear = 0;
            display.getSlot(0).set(stackOf(h.style, h.level, h.rigged ? MantleWagon.BODY : h.pose));
            if (h.rigged) {
                MantleWagon.hide(level, h.entity, false);
            }
            puff(level, h, h.x, h.y, h.z, h.yaw);
        }
        // the wheels: swapped as it rolls, faster as it goes faster, still when it stands (and not while it is hidden)
        h.since++;
        if (h.speed > STANDING) {
            h.rolled += h.speed;
        } else {
            h.rolled = 0;
        }
        if (!h.rigged && !h.hidden && h.rolled >= STEP && h.since >= SWAP_EVERY) {
            h.pose ^= 1;
            h.since = 0;
            h.rolled = Math.min(h.rolled - STEP, STEP);
            display.getSlot(0).set(stackOf(h.style, h.level, h.pose));
        }
        display.moveTo(h.x, h.y + LIFT, h.z, h.yaw, 0f);
        if (h.rigged) {
            MantleWagon.step(level, display, h.yaw, h.speed > STANDING ? h.speed : 0.0);
        }
        // harnessed animals that stand turn to face the way the wagon points, so a team never stands crosswise to its wagon
        for (final Animal beast : CaravanBeast.animals(level, h.trip)) {
            final Vec3 v = beast.getDeltaMovement();
            if (v.x * v.x + v.z * v.z < IDLE * IDLE) {
                final float to = Mth.approachDegrees(beast.yBodyRot, h.yaw, FACE);
                beast.setYRot(to);
                beast.yBodyRot = to;
                beast.setYHeadRot(to);
            }
        }
    }

    // ------------------------------------------------------------------ the trail

    /** Adds the middle of the animals to the trail when it has moved a step from the last point; a jump starts the trail again. */
    private static void record(final Haul h, final Vec3 at) {
        if (!h.trail.isEmpty()) {
            final double[] last = h.trail.get(h.trail.size() - 1);
            final double moved = Math.hypot(at.x - last[0], at.z - last[2]);
            if (moved > TRAIL_JUMP) {
                h.trail.clear();
                h.trailed = false;
            } else if (moved < TRAIL_STEP) {
                return;
            }
        }
        h.trail.add(new double[] {at.x, at.y, at.z});
    }

    /**
     * The place on the trail {@code link} blocks behind the animals, measured along it, as {x, y, z, yaw towards the trail one wagon
     * length ahead of it (NaN when that is too near to tell)}; null while the trail is shorter than that. The part of the trail
     * behind the place is dropped, so the trail is never longer than the link.
     */
    private static double[] place(final Haul h, final Vec3 at, final double link) {
        final List<double[]> t = h.trail;
        final double lookAt = Math.max(0.0, link - WAGON_LENGTH);
        double[] look = lookAt <= 0.0 ? new double[] {at.x, at.y, at.z} : null;
        double px = at.x;
        double py = at.y;
        double pz = at.z;
        double walked = 0.0;
        for (int i = t.size() - 1; i >= 0; i--) {
            final double[] q = t.get(i);
            final double len = Math.hypot(q[0] - px, q[2] - pz);
            if (len > 1.0e-6) {
                if (look == null && walked + len >= lookAt) {
                    final double f = (lookAt - walked) / len;
                    look = new double[] {px + (q[0] - px) * f, py + (q[1] - py) * f, pz + (q[2] - pz) * f};
                }
                if (walked + len >= link) {
                    final double f = (link - walked) / len;
                    final double cx = px + (q[0] - px) * f;
                    final double cy = py + (q[1] - py) * f;
                    final double cz = pz + (q[2] - pz) * f;
                    if (i > 0) {
                        t.subList(0, i).clear();
                    }
                    final double[] to = look != null ? look : new double[] {at.x, at.y, at.z};
                    final double lx = to[0] - cx;
                    final double lz = to[2] - cz;
                    return new double[] {cx, cy, cz, lx * lx + lz * lz < 0.0025 ? Double.NaN : yawOf(lx, lz)};
                }
                walked += len;
                px = q[0];
                py = q[1];
                pz = q[2];
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the dust

    /**
     * A puff of dust over the wagon's box where it stood (or stands): block dust of the block under its wheels (dirt where there is
     * none), spread over the box, and a few poofs. No sound.
     */
    private static void puff(final ServerLevel level, final Haul h, final double x, final double foot, final double z, final float yaw) {
        PUFFS.incrementAndGet();
        final WagonBox.Box b = h.box;
        BlockState under = level.hasChunkAt(BlockPos.containing(x, foot - 0.1, z)) ? level.getBlockState(BlockPos.containing(x, foot - 0.1, z)) : Blocks.DIRT.defaultBlockState();
        if (under.isAir() || under.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE) {
            under = Blocks.DIRT.defaultBlockState();
        }
        final BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, under);
        final Vec3 fwd = ahead(yaw);
        final double r = Math.toRadians(yaw);
        final double lx = Math.cos(r);
        final double lz = Math.sin(r);
        final var rnd = level.getRandom();
        for (int i = 0; i < DUST; i++) {
            final double u = -b.right() + rnd.nextDouble() * (b.left() + b.right());
            final double v = -b.back() + rnd.nextDouble() * (b.front() + b.back());
            level.sendParticles(dust, x + lx * u + fwd.x * v, foot + 0.1 + rnd.nextDouble() * 0.8, z + lz * u + fwd.z * v, 1, 0.05, 0.05, 0.05, 0.05);
        }
        level.sendParticles(ParticleTypes.POOF, x + fwd.x * (b.front() - b.back()) / 2.0, foot + 0.6, z + fwd.z * (b.front() - b.back()) / 2.0,
                POOFS, (b.left() + b.right()) / 4.0, 0.3, (b.front() + b.back()) / 4.0, 0.01);
    }

    /** The caravan is on the road: the wagon goes, in a puff of dust. */
    public static void discard(final MinecraftServer server, final Caravans.Trip trip) {
        TRIED.remove(trip.id);
        if (server == null) {
            return;
        }
        for (final Haul h : new ArrayList<>(ACTIVE.values())) {
            if (h.trip == trip.id) {
                end(server, h, true);
            }
        }
    }

    private static void end(final MinecraftServer server, final Haul h, final boolean puff) {
        ACTIVE.remove(h.entity);
        final ServerLevel level = server.getLevel(h.dim);
        // a Mantle wagon's parts go first, so none is left standing where it rode
        MantleWagon.undress(level, h.entity);
        final Entity e = level == null ? null : level.getEntity(h.entity);
        if (e != null) {
            if (puff) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY(), e.getZ(), 26, 1.0, 0.5, 1.0, 0.02);
            }
            e.discard();
        }
    }

    // ------------------------------------------------------------------ the rest

    /** The wagon display of this trip, while it is there; null otherwise. */
    public static Display.ItemDisplay displayFor(final ServerLevel level, final long trip) {
        for (final Haul h : ACTIVE.values()) {
            if (h.trip == trip && h.dim.equals(level.dimension()) && level.getEntity(h.entity) instanceof Display.ItemDisplay d) {
                return d;
            }
        }
        return null;
    }

    /** For the rig: the puffs of dust sent (hiding and coming back) since the last reset. */
    public static int puffs() {
        return PUFFS.get();
    }

    public static void resetPuffsForTests() {
        PUFFS.set(0);
    }

    /**
     * For the rig: how a trip's wagon stands, blocks and degrees: whether it is shown (not hidden in dust), whether it stands on its
     * trail, where the wheels' foot is under the display's centre, and its box (left, right, front, back from the centre, height).
     */
    public record View(boolean shown, boolean trailed, double x, double foot, double z, float yaw, int style, int level, double left, double right,
                       double front, double back, double height) {
    }

    /** The view of this trip's wagon, or null when it has none. */
    public static View viewOf(final ServerLevel level, final long trip) {
        for (final Haul h : ACTIVE.values()) {
            if (h.trip == trip && h.dim.equals(level.dimension()) && level.getEntity(h.entity) instanceof Display.ItemDisplay d) {
                final WagonBox.Box b = h.box;
                return new View(!h.hidden, h.trailed, d.getX(), d.getY() - LIFT, d.getZ(), d.getYRot(), h.style, h.level, b.left(), b.right(), b.front(),
                        b.back(), b.height() + WagonBox.HEAD);
            }
        }
        return null;
    }

    /** How many wagons are on the road out of a post right now: for the rig. */
    public static int active() {
        return ACTIVE.size();
    }

    /** Whether this entity wears the mark of a wagon display: for the rig. */
    public static boolean marked(final Entity e) {
        return e instanceof Display.ItemDisplay && e.getPersistentData().contains(TAG);
    }

    /** Every marked display in this level that is no wagon of this run is taken away. */
    public static int sweep(final ServerLevel level) {
        TRIED.removeIf(id -> {
            final Caravans.Trip trip = Caravans.byId(level, id);
            return trip == null || !Caravans.LEAVING.equals(trip.phase);
        });
        int gone = 0;
        for (final Display.ItemDisplay display : level.getEntities(EntityType.ITEM_DISPLAY, e -> e.getPersistentData().contains(TAG))) {
            if (!ACTIVE.containsKey(display.getUUID())) {
                display.discard();
                gone++;
            }
        }
        if (gone > 0) {
            Warfare.LOGGER.info("[caravan] {} wagon display(s) left behind by a caravan taken away", gone);
        }
        // and the Mantle wagons' parts, marked with their own mark, the same way
        MantleWagon.sweep(level);
        return gone;
    }

    /** A marked display joining the level that is no wagon of this run never joins it. */
    public static void onJoin(final EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Display.ItemDisplay display) || !(event.getLevel() instanceof ServerLevel)) {
            return;
        }
        if (!display.getPersistentData().contains(TAG)) {
            return;
        }
        if (!ACTIVE.containsKey(display.getUUID())) {
            event.setCanceled(true);
            Warfare.LOGGER.info("[caravan] a wagon from an old caravan was turned away as its chunk loaded");
        }
    }

    static void forget() {
        ACTIVE.clear();
        TRIED.clear();
        MantleWagon.forget();
    }
}
