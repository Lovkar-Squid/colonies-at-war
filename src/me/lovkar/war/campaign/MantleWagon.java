package me.lovkar.war.campaign;

import com.mojang.math.Transformation;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.item.WagonItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Mantle wagon (style 3, a supporter look): Mantle's cloak on wheels, and the one wagon that moves. Server-driven, like
 * the wagon itself ({@link CaravanWagon}): no client code but the particle provider.
 *
 * <p>The wagon display wears the body alone (wheel pose 2 of {@link WagonItem}) and every moving part - the glow of its seams
 * and screens, the two eyes, the tentacles (and the reaching one's tip), the wheels, at level 5 the eyes that show on a screen -
 * is an item display of its own, showing {@code colonies_at_war:wagon_part}, riding on the wagon's display as a passenger, so
 * it goes wherever the wagon goes. Each part's model is drawn round its pivot ({@code tools/make_wagons.py}), so its
 * transformation is the pivot's place ({@link MantleLayout}) and a turn or a scale about it; the server sends a new one every
 * few ticks with an {@code interpolation_duration}, and the client glides between them. The glow, the eyes, the screen eyes and
 * the reaching tentacle's tip (with its mint cap) are drawn at full brightness through the display's brightness override.</p>
 *
 * <p>What moves: the tentacles sway slowly, out of step; every 17 to 24 seconds the right front tentacle (levels 4 and 5)
 * reaches out and up, longer, holds there a moment looking round, and draws back (with a quiet click); the eyes breathe and
 * blink, one after the other, every 6 to 10 seconds; at level 5 the eyes show for a second on a screen now and then; the wheels
 * turn with the distance rolled and stand when the wagon stands.</p>
 *
 * <p>Particles ({@code caravanWagonEffects=all}): the mod's own three types, sent with {@code sendParticles} to the players
 * within {@value #SEE} blocks: mint motes round the hood (every level), code glyphs rising from the screens, spread along
 * them (levels 4 and 5), a signal ring going up from the hood every 6 to 8 seconds (level 5), and now and then a vanilla
 * electric spark at a screen (levels 3 to 5); at most {@value #PER_SECOND} a second per wagon in all. A player whose game is
 * not NeoForge (who cannot have the types) is sent mint dust instead. {@code calm} keeps the moving parts and sends no particle
 * or sound; {@code off} makes no parts at all and the wagon wears its still model (poses 0 and 1, wheels swapped as any wagon's).</p>
 *
 * <p>The parts are marked ({@link #TAG}: the trip's id) and taken away with the wagon, by the slow pass when nothing of this
 * run owns them, and at the door when their chunk loads, exactly like the wagon's display.</p>
 */
public final class MantleWagon {
    private MantleWagon() {
    }

    /** The mark in a part display's persistent data and tags: the id of the trip it belongs to (not the wagon's own mark). */
    public static final String TAG = "colonies_at_war:wagon_part";
    /** The Mantle wagon's style number ({@link me.lovkar.war.supporters.WagonStyles}). */
    public static final int STYLE = 3;
    /** The wheel pose of the body alone ({@link WagonItem}). */
    public static final int BODY = 2;
    /**
     * Set by the client's particle provider when it is loaded: a dedicated server must never have it (the rig checks). A
     * constant here so that nothing on the server needs to touch the client class to read it.
     */
    public static final String CLIENT_MARK = "colonies_at_war.mantleParticlesClient";

    /** The particle kinds. */
    public static final int MOTE = 0;
    public static final int GLYPH = 1;
    public static final int SIGNAL = 2;
    public static final int SPARK = 3;

    // ------------------------------------------------------------------ the motion (ticks and degrees)

    /** The tentacles' sway: one slow round in 3 seconds, a new pose every few ticks; its size at levels 2-3 and 4-5. */
    private static final int SWAY_PERIOD = 60;
    private static final int SWAY_KEY = 6;
    private static final float SWAY_SMALL = 4f;
    private static final float SWAY_BIG = 5f;
    /** The reach: first after 6 to 10 seconds, then every 17 to 24; out, held, back; a pose every few ticks while it lasts. */
    private static final int REACH_FIRST = 120;
    private static final int REACH_FIRST_SPAN = 80;
    private static final int REACH_EVERY = 340;
    private static final int REACH_EVERY_SPAN = 140;
    private static final int REACH_OUT = 24;
    private static final int REACH_HOLD = 44;
    private static final int REACH_BACK = 48;
    private static final int REACH_KEY = 3;
    /** Out (about z), forward (about x), the tip's curl up, how much longer the tentacle grows, the look round while it holds. */
    private static final float REACH_SIDE = 80f;
    private static final float REACH_FORWARD = -30f;
    private static final float REACH_TIP = 45f;
    private static final float REACH_LONGER = 0.3f;
    private static final float LOOK = 7f;
    private static final int LOOK_PERIOD = 40;
    /** The blinks: first after 2 to 5 seconds, then every 6 to 10; how far the eyes shut. The breathing of the eyes. */
    private static final int BLINK_FIRST = 40;
    private static final int BLINK_FIRST_SPAN = 60;
    private static final int BLINK_EVERY = 120;
    private static final int BLINK_EVERY_SPAN = 80;
    private static final float SHUT = 0.12f;
    private static final int PULSE_KEY = 15;
    private static final float PULSE = 0.05f;
    /** The eyes on a screen (level 5): first after 10 to 15 seconds, then every 18 to 24, for about a second. */
    private static final int SCREEN_FIRST = 200;
    private static final int SCREEN_FIRST_SPAN = 100;
    private static final int SCREEN_EVERY = 360;
    private static final int SCREEN_EVERY_SPAN = 120;
    private static final int SCREEN_FOR = 22;
    /** The wheels: a pose every few ticks while it rolls, never more than this turn between two (the client takes the short way). */
    private static final int WHEEL_KEY = 3;
    private static final double WHEEL_STEP = Math.toRadians(150.0);
    /** The scale of a part that is not shown. */
    private static final float HIDDEN = 0.001f;

    // ------------------------------------------------------------------ the particles

    /** The most particles a wagon sends in a second, all kinds together. */
    static final int PER_SECOND = 6;
    /** Players this near see them (the most {@code sendParticles} sends without its long-distance flag is 32 anyway). */
    static final double SEE = 32.0;
    /**
     * Every kind on its own clock, a little uneven, so the stream is steady and seldom meets the cap: a mote every 6 to 10
     * ticks (levels 2-3, about 2.5 a second) or 7 to 11 (4-5, about 2.2), a glyph every 8 to 12 (4-5, about 2), the signal
     * every 6 to 8 seconds (5), a spark every 7 to 11 seconds (3-5).
     */
    private static final int MOTE_SMALL = 6;
    private static final int MOTE_BIG = 7;
    private static final int GLYPH_EVERY = 8;
    private static final int UNEVEN = 5;
    private static final int SIGNAL_EVERY = 120;
    private static final int SIGNAL_SPAN = 41;
    private static final int SPARK_EVERY = 140;
    private static final int SPARK_SPAN = 81;
    /** The mint of the house style (#3FD1A8), for players who cannot have the mod's own particles. */
    private static final DustParticleOptions MINT = new DustParticleOptions(new Vector3f(0x3F / 255f, 0xD1 / 255f, 0xA8 / 255f), 0.8f);

    private record Piece(UUID id, int kind, Vector3f pivot, int parent) {
    }

    private static final class Rig {
        final UUID wagon;
        final ResourceKey<Level> dim;
        final long trip;
        final int level;
        final RandomSource rnd;
        final List<Piece> pieces = new ArrayList<>();
        int age;
        /** Hidden with the wagon (it is in a puff of dust, W10): every part shows nothing and no particle or sound is sent. */
        boolean hidden;
        int blinkAt;
        int reachNext;
        int reachAt = -1;
        int screenNext;
        int screenUntil = -1;
        boolean screenRight = true;
        double rolled;
        double rolledSent;
        /** The ticks of the last {@value #PER_SECOND} particles, oldest at {@code head}: a sliding second. */
        final int[] recent = new int[PER_SECOND];
        int head;
        int signalNext;
        int moteNext;
        int glyphNext;
        int sparkNext;
        int glyphs;

        Rig(final UUID wagon, final ResourceKey<Level> dim, final long trip, final int level) {
            this.wagon = wagon;
            this.dim = dim;
            this.trip = trip;
            this.level = level;
            this.rnd = RandomSource.create(trip * 7919L + level);
            this.blinkAt = BLINK_FIRST + rnd.nextInt(BLINK_FIRST_SPAN);
            this.reachNext = REACH_FIRST + rnd.nextInt(REACH_FIRST_SPAN);
            this.screenNext = SCREEN_FIRST + rnd.nextInt(SCREEN_FIRST_SPAN);
            this.signalNext = 30 + rnd.nextInt(SIGNAL_SPAN);
            this.sparkNext = 60 + rnd.nextInt(SPARK_SPAN);
            this.moteNext = 2 + rnd.nextInt(UNEVEN);
            this.glyphNext = 4 + rnd.nextInt(UNEVEN);
            java.util.Arrays.fill(recent, -1000);
        }

        Piece piece(final int kind) {
            for (final Piece p : pieces) {
                if (p.kind == kind) {
                    return p;
                }
            }
            return null;
        }
    }

    /** Transient: the rigged wagons of this run, by the wagon display's id. */
    private static final Map<UUID, Rig> RIGS = new ConcurrentHashMap<>();
    /** Transient: every part display of this run, and the wagon it rides on. */
    private static final Map<UUID, UUID> PIECES = new ConcurrentHashMap<>();
    /** For the rig: particles and sounds sent since the last reset, and the most particles one wagon sent in one second. */
    private static final AtomicInteger SENT = new AtomicInteger();
    private static final AtomicInteger SOUNDS = new AtomicInteger();
    private static final AtomicInteger BUSIEST = new AtomicInteger();

    /** {@code caravanWagonEffects} is not {@code off}: a Mantle wagon gets its moving parts. */
    public static boolean moves() {
        return !"off".equals(WarConfig.caravanWagonEffects());
    }

    /** {@code caravanWagonEffects} is {@code all}: particles and the sound too. */
    private static boolean lively() {
        return "all".equals(WarConfig.caravanWagonEffects());
    }

    /** The part item's custom model data: see {@code tools/make_wagons.py}. */
    public static int partCmd(final int level, final int part) {
        return STYLE * 1000 + level * 100 + part;
    }

    private static boolean bright(final int kind) {
        // the reaching tentacle's tip too: its mint cap must glow at night, so the reach reads against the dark
        return kind == MantleLayout.GLOW || kind == MantleLayout.EYE_L || kind == MantleLayout.EYE_R
                || kind == MantleLayout.EYES_SCREEN_L || kind == MantleLayout.EYES_SCREEN_R || kind == MantleLayout.TENT_A_TIP;
    }

    private static boolean tentacle(final int kind) {
        return kind == MantleLayout.TENT_A || kind == MantleLayout.TENT_B || kind == MantleLayout.TENT_C || kind == MantleLayout.TENT_D;
    }

    private static boolean wheel(final int kind) {
        return kind == MantleLayout.WHEEL_BIG || kind == MantleLayout.WHEEL_SMALL;
    }

    /** A point of the drawing (units, front at +z), in blocks from the wagon display before its yaw. */
    private static Vector3f local(final double x, final double y, final double z) {
        return new Vector3f((float) ((x - 8.0) / 16.0), (float) ((y - 8.0) / 16.0), (float) ((z - 8.0) / 16.0));
    }

    // ------------------------------------------------------------------ dressing a wagon

    /**
     * Puts the moving parts on a Mantle wagon that has just joined the level. False (and nothing made) when the parts are off or
     * could not be made: the wagon then wears its still model.
     */
    static boolean dress(final ServerLevel level, final Display.ItemDisplay wagon, final long trip, final int post, final boolean hidden) {
        if (!moves() || post < 2 || post >= MantleLayout.PARTS.length) {
            return false;
        }
        final Rig rig = new Rig(wagon.getUUID(), level.dimension(), trip, post);
        // a wagon made hidden (its box in a block, W10) gets its parts hidden too, from the first tick they are seen
        rig.hidden = hidden;
        RIGS.put(wagon.getUUID(), rig);
        try {
            for (final double[] row : MantleLayout.PARTS[post]) {
                final int kind = (int) row[0];
                final Piece piece = new Piece(UUID.randomUUID(), kind, local(row[1], row[2], row[3]), (int) row[4]);
                final Display.ItemDisplay d = EntityType.ITEM_DISPLAY.create(level);
                if (d == null) {
                    throw new IllegalStateException("no item display");
                }
                final CompoundTag data = new CompoundTag();
                data.putInt(Display.TAG_POS_ROT_INTERPOLATION_DURATION, 3);
                data.putString("item_display", "fixed");
                data.putFloat(Display.TAG_VIEW_RANGE, 3.0f);
                if (bright(kind)) {
                    final CompoundTag full = new CompoundTag();
                    full.putInt("block", 15);
                    full.putInt("sky", 15);
                    data.put(Display.TAG_BRIGHTNESS, full);
                }
                final Tag rest = encode(rest(piece));
                if (rest != null) {
                    data.put(Display.TAG_TRANSFORMATION, rest);
                }
                d.load(data);
                d.getSlot(0).set(hidden ? ItemStack.EMPTY : partStack(post, kind));
                d.moveTo(wagon.getX(), wagon.getY(), wagon.getZ(), wagon.getYRot(), 0f);
                d.setInvulnerable(true);
                d.addTag(TAG);
                d.getPersistentData().putLong(TAG, trip);
                // known before it joins, so the join check lets exactly this one in
                PIECES.put(d.getUUID(), wagon.getUUID());
                rig.pieces.add(new Piece(d.getUUID(), kind, piece.pivot, piece.parent));
                if (!level.addFreshEntity(d)) {
                    PIECES.remove(d.getUUID());
                    throw new IllegalStateException("the level refused a part");
                }
                if (!d.startRiding(wagon, true)) {
                    throw new IllegalStateException("a part would not ride on the wagon");
                }
            }
            return true;
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] the Mantle wagon keeps still: {}", t.toString());
            undress(level, wagon.getUUID());
            return false;
        }
    }

    /** The token of a part: the part item with the custom model data that picks its model. */
    private static ItemStack partStack(final int post, final int kind) {
        final ItemStack stack = new ItemStack(Warfare.WAGON_PART.get());
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(partCmd(post, kind)));
        return stack;
    }

    /**
     * The wagon is hidden in a puff of dust, or comes back (W10): every part shows nothing, or shows its own model again. The parts stay
     * where they are, riding on the wagon and moving with it, so they come back in the right place; none is made, lost or doubled, and
     * while hidden no particle is sent.
     */
    static void hide(final ServerLevel level, final UUID wagon, final boolean hidden) {
        final Rig rig = RIGS.get(wagon);
        if (rig == null) {
            return;
        }
        rig.hidden = hidden;
        for (final Piece p : rig.pieces) {
            if (level.getEntity(p.id) instanceof Display.ItemDisplay d && !d.isRemoved()) {
                d.getSlot(0).set(hidden ? ItemStack.EMPTY : partStack(rig.level, p.kind));
            }
        }
    }

    /** The wagon goes: its parts go with it. */
    static void undress(final ServerLevel level, final UUID wagon) {
        final Rig rig = RIGS.remove(wagon);
        if (rig == null) {
            return;
        }
        for (final Piece p : rig.pieces) {
            PIECES.remove(p.id);
            final Entity e = level == null ? null : level.getEntity(p.id);
            if (e != null) {
                e.stopRiding();
                e.discard();
            }
        }
    }

    // ------------------------------------------------------------------ the clock

    /** Every tick of a rigged wagon, after it has been moved: the parts face its way, move, and the particles rise. */
    static void step(final ServerLevel level, final Display.ItemDisplay wagon, final float yaw, final double speed) {
        final Rig r = RIGS.get(wagon.getUUID());
        if (r == null) {
            return;
        }
        r.age++;
        final List<Display.ItemDisplay> found = new ArrayList<>(r.pieces.size());
        for (final Piece p : r.pieces) {
            final Entity e = level.getEntity(p.id);
            if (e instanceof Display.ItemDisplay d && !d.isRemoved()) {
                if (d.getVehicle() != wagon) {
                    d.startRiding(wagon, true);
                }
                if (Math.abs(Mth.wrapDegrees(d.getYRot() - yaw)) > 0.05f) {
                    d.setYRot(yaw);
                }
                // where the wagon is now (it was moved after the parts rode this tick)
                wagon.positionRider(d);
                found.add(d);
            } else {
                found.add(null);
            }
        }
        r.rolled += Math.min(speed, 1.0);
        animate(r, found);
        // hidden in a puff of dust (W10): it rides on unseen, and sends no particle and no sound
        if (lively() && !r.hidden) {
            particles(level, r, wagon, yaw);
        }
        if (r.reachAt == r.age && lively() && !r.hidden) {
            level.playSound(null, wagon.getX(), wagon.getY(), wagon.getZ(), SoundEvents.SCULK_CLICKING, SoundSource.NEUTRAL, 0.3f, 0.75f);
            SOUNDS.incrementAndGet();
        }
    }

    private static void animate(final Rig r, final List<Display.ItemDisplay> found) {
        final int t = r.age;
        // the reach: starts on its clock, lasts out + hold + back
        final boolean reaches = r.piece(MantleLayout.TENT_A_TIP) != null;
        if (reaches && r.reachAt < 0 && t >= r.reachNext) {
            r.reachAt = t;
        }
        final int length = REACH_OUT + REACH_HOLD + REACH_BACK;
        final boolean reaching = r.reachAt >= 0 && t - r.reachAt <= length;
        if (r.reachAt >= 0 && t - r.reachAt > length) {
            r.reachAt = -1;
            r.reachNext = t + REACH_EVERY + r.rnd.nextInt(REACH_EVERY_SPAN);
        }
        // the eyes on a screen
        int screenShow = 0;
        if (r.screenUntil < 0 && t >= r.screenNext && r.piece(MantleLayout.EYES_SCREEN_R) != null) {
            r.screenUntil = t + SCREEN_FOR;
            screenShow = r.screenRight ? MantleLayout.EYES_SCREEN_R : MantleLayout.EYES_SCREEN_L;
        }
        int screenHide = 0;
        if (r.screenUntil >= 0 && t >= r.screenUntil) {
            screenHide = r.screenRight ? MantleLayout.EYES_SCREEN_R : MantleLayout.EYES_SCREEN_L;
            r.screenRight = !r.screenRight;
            r.screenUntil = -1;
            r.screenNext = t + SCREEN_EVERY + r.rnd.nextInt(SCREEN_EVERY_SPAN);
        }
        // the blink: left shuts, right two ticks later, each open again three ticks after it shut
        final int b = t - r.blinkAt;
        if (b > 7) {
            r.blinkAt = t + BLINK_EVERY + r.rnd.nextInt(BLINK_EVERY_SPAN);
        }
        final boolean wheelsDue = t % WHEEL_KEY == 0 && Math.abs(r.rolled - r.rolledSent) > 1e-4;
        double wheelTo = r.rolledSent;
        if (wheelsDue) {
            // the distance rolled so far, reached by the next pose; never more than a safe turn of the small wheel at a time
            wheelTo = r.rolledSent + Math.min(r.rolled - r.rolledSent, WHEEL_STEP * MantleLayout.WHEEL_SMALL_R / 16.0);
            r.rolledSent = wheelTo;
        }
        for (int i = 0; i < r.pieces.size(); i++) {
            final Piece p = r.pieces.get(i);
            final Display.ItemDisplay d = found.get(i);
            if (d == null) {
                continue;
            }
            final int k = p.kind;
            if (tentacle(k) || k == MantleLayout.TENT_A_TIP) {
                final boolean reacher = k == MantleLayout.TENT_A || k == MantleLayout.TENT_A_TIP;
                if (reacher && reaching) {
                    if ((t - r.reachAt) % REACH_KEY == 0) {
                        pose(d, tentaclePose(r, p, t + REACH_KEY), REACH_KEY);
                    }
                } else if (t % SWAY_KEY == 0) {
                    pose(d, tentaclePose(r, p, t + SWAY_KEY), SWAY_KEY);
                }
            } else if (k == MantleLayout.EYE_L || k == MantleLayout.EYE_R) {
                final int at = k == MantleLayout.EYE_L ? 0 : 2;
                if (b == at) {
                    pose(d, eye(p, t, SHUT), 1);
                } else if (b == at + 3) {
                    pose(d, eye(p, t + 2, 1f), 2);
                } else if (t % PULSE_KEY == 0 && (b < 0 || b > 7)) {
                    pose(d, eye(p, t + PULSE_KEY, 1f), PULSE_KEY);
                }
            } else if (k == MantleLayout.EYES_SCREEN_L || k == MantleLayout.EYES_SCREEN_R) {
                if (k == screenShow) {
                    pose(d, new Transformation(new Vector3f(p.pivot), new Quaternionf(), new Vector3f(1f, 1f, 1f), new Quaternionf()), 2);
                } else if (k == screenHide) {
                    pose(d, rest(p), 2);
                }
            } else if (wheel(k) && wheelsDue) {
                final double radius = (k == MantleLayout.WHEEL_BIG ? MantleLayout.WHEEL_BIG_R : MantleLayout.WHEEL_SMALL_R) / 16.0;
                final Quaternionf spin = new Quaternionf().rotateX((float) (wheelTo / radius));
                pose(d, new Transformation(new Vector3f(p.pivot), spin, new Vector3f(1f, 1f, 1f), new Quaternionf()), WHEEL_KEY);
            }
        }
    }

    /** The resting pose: in place, unturned; the eyes on a screen hidden. */
    private static Transformation rest(final Piece p) {
        final float s = p.kind == MantleLayout.EYES_SCREEN_L || p.kind == MantleLayout.EYES_SCREEN_R ? HIDDEN : 1f;
        return new Transformation(new Vector3f(p.pivot), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf());
    }

    private static float smooth(final float x) {
        final float c = Mth.clamp(x, 0f, 1f);
        return c * c * (3f - 2f * c);
    }

    /** How far out the reach is at tick t: 0 before and after, 1 while it holds. */
    private static float reach(final Rig r, final int t) {
        if (r.reachAt < 0) {
            return 0f;
        }
        final int u = t - r.reachAt;
        if (u <= 0) {
            return 0f;
        }
        if (u < REACH_OUT) {
            return smooth(u / (float) REACH_OUT);
        }
        if (u < REACH_OUT + REACH_HOLD) {
            return 1f;
        }
        return smooth(1f - (u - REACH_OUT - REACH_HOLD) / (float) REACH_BACK);
    }

    /** A tentacle's sway at tick t: {about z, about x}, degrees. */
    private static float[] sway(final Rig r, final int kind, final int t) {
        final float a = r.level <= 3 ? SWAY_SMALL : SWAY_BIG;
        final double phase = switch (kind) {
            case MantleLayout.TENT_C -> 2.1;
            case MantleLayout.TENT_B -> 1.0;
            case MantleLayout.TENT_D -> 3.2;
            default -> 0.0;
        };
        final double w = 2.0 * Math.PI * t / SWAY_PERIOD + phase;
        return new float[] {(float) (a * Math.sin(w)), (float) (0.6 * a * Math.sin(w + 1.3))};
    }

    private static Quaternionf turn(final float aboutZ, final float aboutX) {
        return new Quaternionf().rotateZ((float) Math.toRadians(aboutZ)).rotateX((float) Math.toRadians(aboutX));
    }

    /** A tentacle's pose at tick t; the reaching one and its tip follow the reach. */
    private static Transformation tentaclePose(final Rig r, final Piece p, final int t) {
        if (p.kind != MantleLayout.TENT_A && p.kind != MantleLayout.TENT_A_TIP) {
            final float[] s = sway(r, p.kind, t);
            return new Transformation(new Vector3f(p.pivot), turn(s[0], s[1]), new Vector3f(1f, 1f, 1f), new Quaternionf());
        }
        final float e = r.piece(MantleLayout.TENT_A_TIP) != null ? reach(r, t) : 0f;
        final float[] s = sway(r, MantleLayout.TENT_A, t);
        final int u = r.reachAt < 0 ? 0 : t - r.reachAt;
        final float held = u >= REACH_OUT && u < REACH_OUT + REACH_HOLD ? 1f : 0f;
        final float look = (float) Math.sin(2.0 * Math.PI * u / LOOK_PERIOD) * LOOK * e * held;
        final Quaternionf arm = turn(s[0] * (1f - e) + REACH_SIDE * e, s[1] * (1f - e) + REACH_FORWARD * e + look);
        final float longer = 1f + REACH_LONGER * e;
        final Piece root = p.kind == MantleLayout.TENT_A ? p : r.piece(MantleLayout.TENT_A);
        if (p.kind == MantleLayout.TENT_A || root == null) {
            return new Transformation(new Vector3f(p.pivot), arm, new Vector3f(longer, longer, longer), new Quaternionf());
        }
        // the tip: carried by the arm from the root (its joint moved with the arm's turn and length), then curled about the joint
        final Vector3f joint = new Vector3f(p.pivot).sub(root.pivot).mul(longer);
        arm.transform(joint);
        joint.add(root.pivot);
        final Quaternionf tip = new Quaternionf(arm).mul(turn(REACH_TIP * e + look * 0.85f, 0f));
        return new Transformation(joint, tip, new Vector3f(longer, longer, longer), new Quaternionf());
    }

    /** An eye at tick t: breathing a little, and {@code open} of its height (1 open, {@link #SHUT} shut). */
    private static Transformation eye(final Piece p, final int t, final float open) {
        final float s = 1f + PULSE * 0.5f * (1f + (float) Math.sin(2.0 * Math.PI * t / SWAY_PERIOD));
        return new Transformation(new Vector3f(p.pivot), new Quaternionf(), new Vector3f(s, s * open, s), new Quaternionf());
    }

    private static Tag encode(final Transformation t) {
        return Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, t).result().orElse(null);
    }

    /**
     * A new transformation for a part, reached in {@code ticks} (the client glides there). The display's own setters are not
     * open, so it goes the way {@code /data merge entity} goes: the display's data, changed, read back in.
     */
    private static void pose(final Display.ItemDisplay d, final Transformation t, final int ticks) {
        final Tag encoded = encode(t);
        if (encoded == null) {
            return;
        }
        final CompoundTag data = d.saveWithoutId(new CompoundTag());
        data.put(Display.TAG_TRANSFORMATION, encoded);
        data.putInt(Display.TAG_TRANSFORMATION_INTERPOLATION_DURATION, ticks);
        data.putInt(Display.TAG_TRANSFORMATION_START_INTERPOLATION, 0);
        final UUID id = d.getUUID();
        d.load(data);
        d.setUUID(id);
    }

    // ------------------------------------------------------------------ the particles

    /** What a player is sent for this kind: the mod's own particle, or mint dust for a game without the mod. */
    public static ParticleOptions particleFor(final int kind, final boolean modded) {
        if (kind == SPARK) {
            return ParticleTypes.ELECTRIC_SPARK;
        }
        if (!modded) {
            return MINT;
        }
        return switch (kind) {
            case GLYPH -> Warfare.MANTLE_GLYPH.get();
            case SIGNAL -> Warfare.MANTLE_SIGNAL.get();
            default -> Warfare.MANTLE_MOTE.get();
        };
    }

    /** A point of the drawing in the world, for a wagon at this place and yaw. */
    private static Vec3 world(final Display.ItemDisplay wagon, final float yaw, final double x, final double y, final double z) {
        final Vec3 v = turned(yaw, (x - 8.0) / 16.0, (y - 8.0) / 16.0, (z - 8.0) / 16.0);
        return new Vec3(wagon.getX() + v.x, wagon.getY() + v.y, wagon.getZ() + v.z);
    }

    /** A direction of the drawing (blocks), turned by the wagon's yaw. */
    private static Vec3 turned(final float yaw, final double lx, final double ly, final double lz) {
        final double r = Math.toRadians(yaw);
        final double c = Math.cos(r);
        final double s = Math.sin(r);
        return new Vec3(lx * c - lz * s, ly, lx * s + lz * c);
    }

    private static void particles(final ServerLevel level, final Rig r, final Display.ItemDisplay wagon, final float yaw) {
        final double[] hood = MantleLayout.HOOD[r.level];
        final double[][] screens = MantleLayout.SCREENS[r.level];
        final RandomSource rnd = r.rnd;
        // a mote drifting up round the hood
        if (r.age >= r.moteNext) {
            r.moteNext = r.age + (r.level >= 4 ? MOTE_BIG : MOTE_SMALL) + rnd.nextInt(UNEVEN);
            final double phi = Math.toRadians((rnd.nextDouble() * 2.0 - 1.0) * 100.0);
            final double rad = hood[3] + 1.5 + rnd.nextDouble() * 2.0;
            final double z = hood[0] + 1.0 + rnd.nextDouble() * (hood[1] - hood[0] - 2.0);
            final Vec3 at = world(wagon, yaw, 8.0 + rad * Math.sin(phi), hood[2] + rad * Math.cos(phi), z);
            emit(level, r, MOTE, at, turned(yaw, Math.sin(phi) * 0.004, 0.012 + rnd.nextDouble() * 0.008, 0.0));
        }
        // a glyph rising from a side screen: the sides by turns, spread along the whole screen by the golden ratio
        if (r.level >= 4 && r.age >= r.glyphNext) {
            r.glyphNext = r.age + GLYPH_EVERY + rnd.nextInt(UNEVEN);
            final List<double[]> sides = new ArrayList<>();
            for (final double[] sc : screens) {
                if (sc[6] != 0.0) {
                    sides.add(sc);
                }
            }
            if (!sides.isEmpty()) {
                final double[] sc = sides.get(r.glyphs % sides.size());
                final double along = (r.glyphs / sides.size() * 0.6180339887 + 0.13 * (r.glyphs % sides.size())) % 1.0;
                r.glyphs++;
                final double z = sc[2] + sc[5] * (2.0 * along - 1.0);
                final double y = sc[1] + sc[4] * (rnd.nextDouble() * 2.0 - 1.0);
                final Vec3 at = world(wagon, yaw, sc[0] + sc[6] * 2.0, y, z);
                emit(level, r, GLYPH, at, turned(yaw, sc[6] * 0.004, 0.014 + rnd.nextDouble() * 0.006, 0.0));
            }
        }
        // the signal ring going up from the top of the hood
        if (r.level >= 5 && r.age >= r.signalNext) {
            r.signalNext = r.age + SIGNAL_EVERY + rnd.nextInt(SIGNAL_SPAN);
            emit(level, r, SIGNAL, world(wagon, yaw, 8.0, hood[4] + 2.0, (hood[0] + hood[1]) / 2.0), new Vec3(0.0, 0.008, 0.0));
        }
        // now and then a spark at a screen
        if (screens.length > 0 && r.age >= r.sparkNext) {
            r.sparkNext = r.age + SPARK_EVERY + rnd.nextInt(SPARK_SPAN);
            final double[] sc = screens[rnd.nextInt(screens.length)];
            final Vec3 at = world(wagon, yaw, sc[0] + sc[6] * 1.0 + sc[3] * (rnd.nextDouble() * 2.0 - 1.0),
                    sc[1] + sc[4] * (rnd.nextDouble() * 2.0 - 1.0), sc[2] + sc[7] * 1.0 + sc[5] * (rnd.nextDouble() * 2.0 - 1.0));
            emit(level, r, SPARK, at, turned(yaw, sc[6] * 0.03, 0.01, sc[7] * 0.03));
        }
    }

    /** One particle, to the players near, if the wagon has not sent {@value #PER_SECOND} within the last second. */
    private static void emit(final ServerLevel level, final Rig r, final int kind, final Vec3 at, final Vec3 v) {
        if (r.age - r.recent[r.head] < 20) {
            return;
        }
        r.recent[r.head] = r.age;
        r.head = (r.head + 1) % PER_SECOND;
        int within = 0;
        for (final int at0 : r.recent) {
            if (r.age - at0 < 20) {
                within++;
            }
        }
        BUSIEST.accumulateAndGet(within, Math::max);
        SENT.incrementAndGet();
        for (final ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at) <= SEE * SEE) {
                final boolean modded = p.connection == null || p.connection.getConnectionType().isNeoForge();
                level.sendParticles(p, particleFor(kind, modded), false, at.x, at.y, at.z, 0, v.x, v.y, v.z, 1.0);
            }
        }
    }

    // ------------------------------------------------------------------ strays

    /** Every marked part in this level that is no part of this run's wagons is taken away; so are the rigs of wagons that went. */
    static int sweep(final ServerLevel level) {
        for (final Rig rig : new ArrayList<>(RIGS.values())) {
            if (rig.dim.equals(level.dimension()) && !(level.getEntity(rig.wagon) instanceof Display.ItemDisplay)) {
                undress(level, rig.wagon);
            }
        }
        int gone = 0;
        for (final Display.ItemDisplay display : level.getEntities(EntityType.ITEM_DISPLAY, e -> e.getPersistentData().contains(TAG))) {
            if (!PIECES.containsKey(display.getUUID())) {
                display.stopRiding();
                display.discard();
                gone++;
            }
        }
        if (gone > 0) {
            Warfare.LOGGER.info("[caravan] {} part(s) of a Mantle wagon left behind by a caravan taken away", gone);
        }
        return gone;
    }

    /** A marked part joining the level that is no part of this run's wagons never joins it. */
    public static void onJoin(final EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Display.ItemDisplay display) || !(event.getLevel() instanceof ServerLevel)) {
            return;
        }
        if (display.getPersistentData().contains(TAG) && !PIECES.containsKey(display.getUUID())) {
            event.setCanceled(true);
            Warfare.LOGGER.info("[caravan] a part of a Mantle wagon from an old caravan was turned away as its chunk loaded");
        }
    }

    static void forget() {
        RIGS.clear();
        PIECES.clear();
    }

    // ------------------------------------------------------------------ for the rig

    /** How many Mantle wagons have their parts on now. */
    public static int active() {
        return RIGS.size();
    }

    /** How many parts a Mantle wagon of this post level has. */
    public static int partsAt(final int level) {
        return level >= 2 && level < MantleLayout.PARTS.length ? MantleLayout.PARTS[level].length : 0;
    }

    /** Whether this entity wears the mark of a Mantle wagon's part. */
    public static boolean marked(final Entity e) {
        return e instanceof Display.ItemDisplay && e.getPersistentData().contains(TAG);
    }

    /** The part a part display shows (its number, see {@link MantleLayout}), or -1. */
    public static int partOf(final Display.ItemDisplay d) {
        final ItemStack shown = d.getSlot(0).get();
        return shown.is(Warfare.WAGON_PART.get()) ? WagonItem.cmdOf(shown) % 100 : -1;
    }

    /** Part numbers for the rig: the eyes, a swaying tentacle, the reaching one and its tip, a wheel, the glow, the screen eyes. */
    public static final int EYE = MantleLayout.EYE_L;
    public static final int EYE_RIGHT = MantleLayout.EYE_R;
    public static final int SWAYING = MantleLayout.TENT_C;
    public static final int REACHING = MantleLayout.TENT_A;
    public static final int TIP = MantleLayout.TENT_A_TIP;
    public static final int WHEEL = MantleLayout.WHEEL_BIG;
    public static final int GLOWING = MantleLayout.GLOW;
    public static final int SCREEN_EYES_LEFT = MantleLayout.EYES_SCREEN_L;
    public static final int SCREEN_EYES_RIGHT = MantleLayout.EYES_SCREEN_R;

    /** Whether this part is drawn at full brightness. */
    public static boolean brightPart(final int part) {
        return bright(part);
    }

    /** A display's transformation as it stands (what the client is told). */
    public static Transformation transformationOf(final Display.ItemDisplay d) {
        final Tag t = d.saveWithoutId(new CompoundTag()).get(Display.TAG_TRANSFORMATION);
        return t == null ? null : Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE, t).result().orElse(null);
    }

    /** A display's brightness override: its packed light, or -1 for none. */
    public static int brightnessOf(final Display.ItemDisplay d) {
        final CompoundTag data = d.saveWithoutId(new CompoundTag());
        return data.contains(Display.TAG_BRIGHTNESS) ? data.getCompound(Display.TAG_BRIGHTNESS).getInt("block") : -1;
    }

    public static int particlesSent() {
        return SENT.get();
    }

    public static int soundsPlayed() {
        return SOUNDS.get();
    }

    /** The most particles one wagon sent within one second since the last reset. */
    public static int busiestSecond() {
        return BUSIEST.get();
    }

    public static void resetCountsForTests() {
        SENT.set(0);
        SOUNDS.set(0);
        BUSIEST.set(0);
    }
}
