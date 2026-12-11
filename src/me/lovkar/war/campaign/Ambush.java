package me.lovkar.war.campaign;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.citizen.Skill;
import me.lovkar.war.Count;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Bandits on a long road: the guards matter even where no Colonist Thieves are about.
 *
 * <p>Only a caravan whose trip takes at least {@code caravanAmbushMinMinutes} one way can be ambushed, and then with
 * {@code caravanAmbushChance} percent. It is decided once, when the caravan leaves ({@link #decide}): the trip keeps
 * the clock time of the ambush ({@link Caravans.Trip#ambushAt}, saved; none in a world from before 0.4.1), a point
 * between a quarter and three quarters of the way out. The caravan clock calls {@link #strike} when that time comes.
 * Never a bird; the War Room's convoys are not trips of this clock at all.</p>
 *
 * <p>The fight is a number, nothing is spawned. The bandits are {@value #BANDITS_MIN} to {@value #BANDITS_MAX} at
 * random, one more for every full {@value #BLOCKS_PER_EXTRA} blocks of route. The escort is worth the sum over its
 * guards of {@code 1 + combat / 10}, where {@code combat} is the mean of the guard's Adaptability and the better of
 * his Strength and Agility (the skill levels MineColonies keeps for him, so a guard who is away counts like one at
 * home; {@link #strength}). A recruit counts about 1, a veteran of level 40 counts 5. With the Escort Drill research
 * every guard counts a quarter more (times 1.25); with Lookouts the chance of an ambush is 30 percent lower (times
 * 0.7). Both are read from the sending colony's research at the moment they apply.</p>
 *
 * <p>An escort at least as strong as the bandits drives them off: nothing is lost, and each guard has one chance in
 * five to come home wounded. Otherwise (a weaker escort, or none) the bandits take goods by the robbery's own rule
 * ({@link Caravans#take}: never more than half of what the caravan set out with, from the end of the list, over
 * every robbery of the trip together) and every guard comes home wounded; with {@code caravanGuardsCanDie} on, each of
 * them dies instead with one chance in four. Wounds and deaths happen at home ({@link Caravans}'s tolls): the guard
 * is not in the world until then.</p>
 */
public final class Ambush {
    private Ambush() {
    }

    /** The bandits' base strength, inclusive. */
    public static final int BANDITS_MIN = 2;
    public static final int BANDITS_MAX = 5;
    /** One more bandit for every full this many blocks of route. */
    public static final int BLOCKS_PER_EXTRA = 1000;
    /** A guard's chance to come home wounded from a fight his escort won. */
    public static final double HURT_WHEN_WON = 0.20;
    /** A guard's chance to die in a lost fight, when {@code caravanGuardsCanDie} is on. */
    public static final double FALLS_WHEN_LOST = 0.25;
    /** How much of his health a wounded guard comes home with. */
    public static final float WOUNDED_HEALTH = 0.40f;
    /** The ambush comes between this share of the way out and the other. */
    public static final double EARLIEST = 0.25;
    public static final double LATEST = 0.75;

    /** What the trip's ambush came to ({@link Caravans.Trip#ambush}). */
    public static final String NONE = "";
    public static final String DRIVEN_OFF = "driven_off";
    public static final String LOST = "lost";

    /** Set only by the rig probe: the roll that decides whether a long enough trip is ambushed (0..1; under the chance is yes). */
    public static Double chanceRollForTests = null;
    /** Set only by the rig probe: how far along the way out it happens, 0..1. */
    public static Double whereForTests = null;
    /** Set only by the rig probe: the bandits' base strength, before the extra ones for the route. */
    public static Integer banditsForTests = null;
    /** Set only by the rig probe: every guard's roll for a wound or a death (0..1; under the chance is yes). */
    public static Double hurtRollForTests = null;

    /** What the fight came to, for the letter, the log and the probe. */
    public record Result(boolean driven, int bandits, double escort, int taken, List<ICitizenData> hurt, List<ICitizenData> fell) {
    }

    private static double roll() {
        return ThreadLocalRandom.current().nextDouble();
    }

    // ------------------------------------------------------------------ deciding

    /** Blocks of route, one way: the flat distance from the post to where the caravan goes. */
    public static int routeBlocks(final Caravans.Trip t) {
        final BlockPos a = BlockPos.of(t.post);
        final BlockPos b = BlockPos.of(t.dest);
        final double dx = a.getX() - b.getX();
        final double dz = a.getZ() - b.getZ();
        return (int) Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * Whether this trip can be ambushed at all: a caravan (never a bird) whose trip one way takes at least
     * {@code caravanAmbushMinMinutes}, with ambushes not turned off (0).
     */
    public static boolean eligible(final Caravans.Trip t) {
        final double min = WarConfig.caravanAmbushMinMinutes();
        return t != null && !t.isBird() && min > 0.0 && WarConfig.caravanAmbushChance() > 0 && t.travel >= min * 1200.0;
    }

    /**
     * Decided once per trip, when it leaves: sets {@link Caravans.Trip#ambushAt} to the clock time of the ambush, or
     * leaves it 0 for none. Needs {@code t.departed} and {@code t.arrive} to be set.
     *
     * @return whether the trip will be ambushed
     */
    public static boolean decide(final Caravans.Trip t) {
        return decide(t, null);
    }

    /**
     * {@link #decide(Caravans.Trip)} for the colony that sends the trip: the Lookouts research takes a share off the
     * chance that is rolled ({@link Caravans#lookouts}); nothing else about the ambush changes. {@code null} (or a
     * colony without the research) rolls the plain {@code caravanAmbushChance}.
     */
    public static boolean decide(final Caravans.Trip t, final IColony sender) {
        t.ambushAt = 0L;
        t.ambush = NONE;
        if (!eligible(t)) {
            return false;
        }
        final double r = chanceRollForTests != null ? chanceRollForTests : roll();
        if (r * 100.0 >= chance(sender)) {
            return false;
        }
        final double where = whereForTests != null ? whereForTests : EARLIEST + (LATEST - EARLIEST) * roll();
        final long span = Math.max(1L, t.arrive - t.departed);
        t.ambushAt = Math.max(t.departed + 1L, t.departed + Math.round(span * Math.max(0.0, Math.min(1.0, where))));
        return true;
    }

    /**
     * The chance, in percent, that a trip of this colony is ambushed: {@code caravanAmbushChance} times
     * {@code 1 - Lookouts} (0.7 with the research).
     */
    public static double chance(final IColony sender) {
        return WarConfig.caravanAmbushChance() * (1.0 - Caravans.lookouts(sender));
    }

    // ------------------------------------------------------------------ the fight

    /** One guard's worth in the escort: {@code 1 + combat / 10}, with {@code combat} read from his skills (no entity needed). */
    public static double strength(final ICitizenData guard) {
        return strength(guard, null);
    }

    /**
     * One guard's worth for the colony that sends him: {@link #strength(ICitizenData)} times {@code 1 + Escort Drill}
     * (1.25 with the research).
     */
    public static double strength(final ICitizenData guard, final IColony sender) {
        int combat = 0;
        try {
            final int adapt = guard.getCitizenSkillHandler().getLevel(Skill.Adaptability);
            final int arms = Math.max(guard.getCitizenSkillHandler().getLevel(Skill.Strength),
                    guard.getCitizenSkillHandler().getLevel(Skill.Agility));
            combat = (adapt + arms) / 2;
        } catch (final Throwable ignored) {
            // a guard whose skills cannot be read fights as a recruit
        }
        return (1.0 + combat / 10.0) * (1.0 + Caravans.escortDrill(sender));
    }

    /** The bandits: 2 to 5 at random, one more for every full 1,000 blocks of route. */
    public static int bandits(final Caravans.Trip t) {
        final int base = banditsForTests != null ? banditsForTests
                : BANDITS_MIN + ThreadLocalRandom.current().nextInt(BANDITS_MAX - BANDITS_MIN + 1);
        return base + routeBlocks(t) / BLOCKS_PER_EXTRA;
    }

    private static boolean hits(final double chance) {
        return (hurtRollForTests != null ? hurtRollForTests : roll()) < chance;
    }

    /**
     * The ambush of this trip happens now. Once: the trip's {@code ambushAt} is cleared. The goods taken leave the
     * trip, the guards hurt or fallen are noted on it for their homecoming, and the owner gets a letter and the war
     * log a line. Nothing happens to a trip that is not on the road.
     *
     * @return the outcome, or null when there was none to have (no ambush decided, the colony gone)
     */
    static Result strike(final MinecraftServer server, final Caravans.Trip t) {
        if (t == null || t.ambushAt <= 0L) {
            return null;
        }
        t.ambushAt = 0L;
        final ServerLevel level = Caravans.levelOf(server, t.dim);
        final IColony mine = Caravans.colony(level, t.from);
        if (level == null || mine == null) {
            return null;
        }
        final List<ICitizenData> escort = new ArrayList<>();
        double worth = 0.0;
        for (final int id : t.guards) {
            final ICitizenData guard = mine.getCitizenManager().getCivilian(id);
            if (guard != null) {
                escort.add(guard);
                worth += strength(guard, mine);
            }
        }
        final int bandits = bandits(t);
        final boolean driven = worth >= bandits;
        final List<ICitizenData> hurt = new ArrayList<>();
        final List<ICitizenData> fell = new ArrayList<>();
        int taken = 0;
        if (driven) {
            for (final ICitizenData guard : escort) {
                if (hits(HURT_WHEN_WON)) {
                    hurt.add(guard);
                }
            }
        } else {
            for (final ItemStack stack : Caravans.take(level, t, Integer.MAX_VALUE)) {
                taken += stack.getCount();
            }
            final boolean mayDie = WarConfig.caravanGuardsCanDie();
            for (final ICitizenData guard : escort) {
                if (mayDie && hits(FALLS_WHEN_LOST)) {
                    fell.add(guard);
                } else {
                    hurt.add(guard);
                }
            }
        }
        t.ambush = driven ? DRIVEN_OFF : LOST;
        t.hurt = ids(hurt);
        t.fallen = ids(fell);
        final Result result = new Result(driven, bandits, worth, taken, hurt, fell);
        tell(level, mine, t, result, escort.isEmpty());
        Warfare.LOGGER.info("[caravan] {}'s caravan to {} was ambushed: {} bandits against an escort worth {} of {} guard(s): {}, {} item(s) taken, "
                        + "{} wounded, {} fallen", t.fromName, t.toName, bandits, String.format(java.util.Locale.ROOT, "%.1f", worth), escort.size(),
                driven ? "driven off" : "lost", taken, hurt.size(), fell.size());
        return result;
    }

    private static int[] ids(final List<ICitizenData> guards) {
        return guards.stream().mapToInt(ICitizenData::getId).toArray();
    }

    private static String names(final List<ICitizenData> guards) {
        final List<String> out = new ArrayList<>();
        for (final ICitizenData guard : guards) {
            out.add(guard.getName());
        }
        return String.join(", ", out);
    }

    /** The letter to the post's owner and the line in the war log. */
    private static void tell(final ServerLevel level, final IColony mine, final Caravans.Trip t, final Result r, final boolean alone) {
        final String hurt = r.hurt().isEmpty() ? ""
                : Terms.reason("com.colonies_at_war.caravan.ambush.hurt", names(r.hurt()));
        final String fell = r.fell().isEmpty() ? ""
                : Terms.reason("com.colonies_at_war.caravan.ambush.fell", names(r.fell()));
        final String key;
        final Object[] args;
        if (r.driven()) {
            key = "com.colonies_at_war.caravan.letter.ambush_won";
            args = new Object[]{t.toName, hurt, fell};
        } else {
            key = alone ? "com.colonies_at_war.caravan.letter.ambush_alone" : "com.colonies_at_war.caravan.letter.ambush_lost";
            // "32 of 64 items taken": the noun once, on the second number
            args = new Object[]{t.toName, String.valueOf(r.taken()), Count.arg(Count.Noun.ITEM, t.setOutWith), hurt, fell};
        }
        Caravans.notify(level, mine, t.from, t.to, key, true, args);
        // the war log is plain text, like every line of it
        final String what = r.driven() ? "the escort drove them off, nothing lost"
                : "took " + r.taken() + " of " + t.setOutWith + " items" + (alone ? " from a caravan with no escort" : "");
        final String who = (r.hurt().isEmpty() ? "" : "; wounded: " + names(r.hurt()))
                + (r.fell().isEmpty() ? "" : "; fell: " + names(r.fell()));
        Campaigns.log(level).add(level, t.from, t.to, WarLog.AMBUSH, t.fromName + "'s caravan to " + t.toName
                + " was ambushed by bandits on the road: " + what + who);
    }

    // ------------------------------------------------------------------ the toll, at home

    /**
     * The wound a guard comes home with: his health set to {@link #WOUNDED_HEALTH} of the most (never above what he
     * has), when his entity is there.
     *
     * @return whether it could be applied
     */
    public static boolean wound(final ICitizenData guard) {
        try {
            final AbstractEntityCitizen entity = guard.getEntity().orElse(null);
            if (entity == null || !entity.isAlive() || entity.level().isClientSide()) {
                return false;
            }
            entity.setHealth(Math.min(entity.getHealth(), entity.getMaxHealth() * WOUNDED_HEALTH));
            return true;
        } catch (final Throwable t) {
            return false;
        }
    }

    /**
     * A guard who fell dies, by MineColonies' own death handling (the entity dies and the colony does the rest), once
     * his entity is there.
     *
     * @return whether it could be done
     */
    public static boolean fall(final ICitizenData guard) {
        try {
            final AbstractEntityCitizen entity = guard.getEntity().orElse(null);
            if (entity == null || !entity.isAlive() || entity.level().isClientSide()) {
                return false;
            }
            entity.die(entity.level().damageSources().generic());
            return true;
        } catch (final Throwable t) {
            return false;
        }
    }
}
