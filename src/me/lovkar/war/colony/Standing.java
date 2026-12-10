package me.lovkar.war.colony;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How two colonies feel about each other, and whether they are at war - or allied, or one the
 * other's vassal.
 *
 * <p>Three rules are built into this class rather than written down somewhere and hoped for.</p>
 *
 * <p><b>Standing falls only when somebody is caught.</b> There is no method here that lowers
 * standing on its own, no tick that drifts it, and no event that reads "they are near us, so they
 * must hate us". The only way down is {@link #offend}, and the only caller is a mod telling this
 * one that something was done and the victim knows who did it.</p>
 *
 * <p><b>War is never declared by the game.</b> {@link #mayDeclare} answers whether the button is
 * unlocked; {@link #declare} is what a colony owner presses. Nothing in this mod calls
 * {@code declare} on its own, ever. Low standing is permission, not a trigger - and a
 * {@link #truce} is a door that has to stay shut for a while after a peace.</p>
 *
 * <p><b>Neither is peace, nor an alliance.</b> Both are an {@link Offer} one side makes and the
 * other accepts, by hand; an offer nobody answers lapses. Since 0.4.0 an alliance needs no
 * standing (the {@code allianceNeedsWarm} config brings the old rule back): two colonies not at
 * war may agree on one. Leaving one takes notice ({@link #giveNotice}), and the alliance ends by
 * itself when the notice runs out.</p>
 *
 * <p><b>Betrayal is the one exception to the first rule's quiet.</b> Wronging an ally - an
 * {@link #offend} on an allied pair, or a war declared on an ally with the {@code betray} word -
 * ends the alliance at once, leaves the pair tense, and every colony that saw it thinks less of
 * the betrayer. Nothing else ever lowers the standing of a colony that was not wronged.</p>
 */
public class Standing extends SavedData {
    private static final String NAME = "colonies_at_war_standing";
    private static final String TAG_PAIRS = "pairs";
    private static final String TAG_STANDING = "standing";
    private static final String TAG_STATE = "state";
    private static final String TAG_UNTIL = "until";
    private static final String TAG_GOAL = "goal";
    private static final String TAG_CAMPAIGN = "campaign";

    /** Standing has to be at or below this before the declare button unlocks (the config may move it). */
    public static final int WAR_THRESHOLD = -40;
    /** A peace holds for this long before anybody may declare again: seven days (the config may change it). */
    public static final long TRUCE_TICKS = 24000L * 7;
    /** How often, in server ticks, the notices are read even if nobody looks at the pair. */
    private static final int NOTICE_CLOCK = 600;
    private static int ticks;

    /**
     * Set only by the rig probe: the alliance clocks read this instead of the overworld's game
     * time while it is 0 or more. Never set outside a probe.
     */
    public static long nowForTests = -1L;

    public enum State {
        /** Nothing between them. */
        PEACE,
        /** Bad blood. War may be declared, by hand, by a person. */
        TENSE,
        /** Openly at war. */
        WAR,
        /** A peace was made and neither may declare again until it runs out. */
        TRUCE,
        /** Good blood. An alliance may be offered, by hand, by a person. */
        WARM,
        /** Sworn allies: convoys between them are fat, and neither may declare on the other. */
        ALLIED
    }

    /** Something one side has put on the table and the other has not answered yet. */
    public record Offer(int from, String kind, String terms, int gold, long until) {
        public static final String PEACE = "peace";
        public static final String ALLIANCE = "alliance";

        public boolean isPeace() {
            return PEACE.equals(kind);
        }

        /** "a white peace", "20 gold from them", "20 gold to them", "their vassalage", "an alliance". */
        public String describe(final boolean fromOurSide) {
            if (!isPeace()) {
                return "an alliance";
            }
            return switch (terms) {
                case "tribute" -> gold + " gold " + (fromOurSide ? "from them" : "from you");
                case "pay" -> gold + " gold " + (fromOurSide ? "to them" : "to you");
                case "vassal" -> fromOurSide ? "their vassalage" : "your vassalage";
                default -> "a white peace";
            };
        }
    }

    /** What stands between two colonies. */
    public static final class Relation {
        public int standing;
        public State state = State.PEACE;
        public long until;
        public String goal = "";
        /** An offer on the table, or null. */
        public Offer offer;
        /** While one is the other's vassal: who the lord is, and until when. */
        public int lord;
        public int vassal;
        public long vassalUntil;
        /** While one side has given notice to leave the alliance: when it ends, and who gave it (0: none). */
        public long noticeUntil;
        public int noticeBy;
        /** The side that betrayed the other while they were allied, remembered until {@code betrayedUntil} (0: none). */
        public int betrayer;
        public long betrayedUntil;
        /** The side that last refused the other's alliance, and when the other may offer again (0: none). */
        public int refusedBy;
        public long refusedUntil;

        Relation() {
        }
    }

    private final Map<String, Relation> pairs = new HashMap<>();
    /** Citizens who have marched out. Kept by colony so a reload does not strand a warband. */
    private final Set<Integer> campaigning = new HashSet<>();
    /** Days on which a convoy left, per "from->to" (colony ids, or a kingdom's centre as "kx,z"). */
    private final Map<String, List<Long>> convoys = new HashMap<>();

    public static final SavedData.Factory<Standing> FACTORY = new SavedData.Factory<>(Standing::new, Standing::read);

    private static Standing of(final ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    private static String key(final int a, final int b) {
        return Math.min(a, b) + "-" + Math.max(a, b);
    }

    private Relation relation(final int a, final int b) {
        return pairs.computeIfAbsent(key(a, b), k -> new Relation());
    }

    private static ServerLevel level(final IColony mine) {
        return mine != null && mine.getWorld() instanceof ServerLevel level ? level : null;
    }

    private static int threshold() {
        return WarConfig.threshold();
    }

    /**
     * The alliance clock: overworld game time, which runs only while the server ticks. Hours of it
     * are {@link WarConfig#HOUR} ticks each.
     */
    public static long now(final ServerLevel level) {
        if (nowForTests >= 0) {
            return nowForTests;
        }
        return level.getServer().overworld().getGameTime();
    }

    /** The colony with this id in this level's dimension, else in any dimension, else null. */
    public static IColony colony(final ServerLevel level, final int id) {
        if (id == 0) {
            return null;
        }
        try {
            final IColony here = IColonyManager.getInstance().getColonyByDimension(id, level.dimension());
            if (here != null) {
                return here;
            }
            for (final IColony any : IColonyManager.getInstance().getAllColonies()) {
                if (any.getID() == id) {
                    return any;
                }
            }
        } catch (final Throwable ignored) {
            // no colony manager to ask: nobody to name
        }
        return null;
    }

    // ------------------------------------------------------------------ reading

    public static int between(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return 0;
        }
        return of(level).relation(mine.getID(), theirs).standing;
    }

    /**
     * The state, with the clocks read: a truce that has run out, an offer that has lapsed, a
     * vassalage that is over - and the three loose states told apart by the standing alone, so
     * that standing which has risen past the ally threshold reads as WARM without anybody having
     * pressed anything.
     */
    public static State state(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return State.PEACE;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        final int by = r.noticeBy;
        final boolean wasAllied = r.state == State.ALLIED;
        if (data.readClocks(r, now(level))) {
            data.setDirty();
            if (wasAllied && r.state != State.ALLIED && by != 0) {
                ended(level, mine.getID(), theirs, by);
            }
        }
        return r.state;
    }

    /**
     * Reads one pair's clocks: a truce run out, an offer lapsed, a vassalage over, a notice run out
     * (the alliance ends), a memory or a cooldown gone - and the three loose states told apart by
     * the standing. Returns whether anything changed.
     */
    private boolean readClocks(final Relation r, final long now) {
        boolean changed = false;
        if (r.state == State.TRUCE && now > r.until) {
            r.state = State.PEACE;
            changed = true;
        }
        if (r.offer != null && now > r.offer.until()) {
            r.offer = null;
            changed = true;
        }
        if (r.lord != 0 && now > r.vassalUntil) {
            r.lord = 0;
            r.vassal = 0;
            changed = true;
        }
        if (r.noticeBy != 0 && r.state == State.ALLIED && now > r.noticeUntil) {
            endAlliance(r);
            changed = true;
        } else if (r.noticeBy != 0 && r.state != State.ALLIED) {
            r.noticeBy = 0;
            r.noticeUntil = 0;
            changed = true;
        }
        if (r.betrayer != 0 && now > r.betrayedUntil) {
            r.betrayer = 0;
            r.betrayedUntil = 0;
            changed = true;
        }
        if (r.refusedBy != 0 && now > r.refusedUntil) {
            r.refusedBy = 0;
            r.refusedUntil = 0;
            changed = true;
        }
        if (r.state == State.PEACE || r.state == State.TENSE || r.state == State.WARM) {
            final State loose = r.standing <= threshold() ? State.TENSE
                    : r.standing >= WarConfig.allyThreshold() ? State.WARM : State.PEACE;
            if (loose != r.state) {
                r.state = loose;
                changed = true;
            }
        }
        return changed;
    }

    /** The alliance is over: peace, at nothing. What 0.3.0's {@code breakAlliance} did, kept in one place. */
    private static void endAlliance(final Relation r) {
        r.state = State.PEACE;
        r.standing = 0;
        r.offer = null;
        r.noticeUntil = 0;
        r.noticeBy = 0;
    }

    /** A notice ran out: both sides are told, and get a letter. */
    private static void ended(final ServerLevel level, final int a, final int b, final int by) {
        final int other = by == a ? b : a;
        Warfare.LOGGER.info("[war] the notice colony {} gave colony {} has run out - the alliance is over", by, other);
        try {
            me.lovkar.war.campaign.Terms.allianceEnded(level, by, other);
        } catch (final Throwable t) {
            Warfare.LOGGER.warn("[war] could not tell colonies {} and {} their alliance ended: {}", a, b, t.toString());
        }
    }

    /**
     * The notice clock: every {@value #NOTICE_CLOCK} ticks every pair's clocks are read, so an
     * alliance whose notice has run out ends even if nobody looks at it.
     */
    public static void onServerTick(final ServerTickEvent.Post event) {
        if (++ticks % NOTICE_CLOCK != 0) {
            return;
        }
        try {
            sweep(event.getServer());
        } catch (final Throwable t) {
            Warfare.LOGGER.warn("[war] notice clock failed: {}", t.toString());
        }
    }

    /** Reads the clocks of every pair now. Public so the rig probe can run the clock at once. */
    public static void sweep(final MinecraftServer server) {
        final ServerLevel level = server.overworld();
        final Standing data = level.getDataStorage().computeIfAbsent(FACTORY, NAME);
        final long now = now(level);
        final List<int[]> over = new ArrayList<>();
        for (final Map.Entry<String, Relation> e : data.pairs.entrySet()) {
            final Relation r = e.getValue();
            final int by = r.noticeBy;
            final boolean wasAllied = r.state == State.ALLIED;
            if (data.readClocks(r, now)) {
                data.setDirty();
                final int[] ids = ids(e.getKey());
                if (wasAllied && r.state != State.ALLIED && by != 0 && ids != null) {
                    over.add(new int[] {ids[0], ids[1], by});
                }
            }
        }
        for (final int[] one : over) {
            ended(level, one[0], one[1], one[2]);
        }
    }

    /** The two colony ids of a pair key, or null. */
    private static int[] ids(final String key) {
        final int dash = key.indexOf('-', 1);
        if (dash < 0) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(key.substring(0, dash)), Integer.parseInt(key.substring(dash + 1))};
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    public static boolean atWar(final IColony mine, final int theirs) {
        return state(mine, theirs) == State.WAR;
    }

    /** Allied - including while one side's notice runs: until it runs out they are still allies. */
    public static boolean allied(final IColony mine, final int theirs) {
        return state(mine, theirs) == State.ALLIED;
    }

    /** Whether one side has given notice to leave this alliance and it has not run out yet. */
    public static boolean inNotice(final IColony mine, final int theirs) {
        return noticeUntil(mine, theirs) > 0;
    }

    /** When the notice on this alliance runs out, or 0 when none runs. */
    public static long noticeUntil(final IColony mine, final int theirs) {
        if (state(mine, theirs) != State.ALLIED) {
            return 0;
        }
        final Relation r = of(level(mine)).relation(mine.getID(), theirs);
        return r.noticeBy != 0 ? r.noticeUntil : 0;
    }

    /** Which side gave the notice that runs on this alliance, or 0. */
    public static int noticeBy(final IColony mine, final int theirs) {
        if (state(mine, theirs) != State.ALLIED) {
            return 0;
        }
        return of(level(mine)).relation(mine.getID(), theirs).noticeBy;
    }

    /** Every colony allied with this one right now, notice or not. */
    public static List<Integer> alliesOf(final IColony mine) {
        final List<Integer> out = new ArrayList<>();
        final ServerLevel level = level(mine);
        if (level == null) {
            return out;
        }
        sweep(level.getServer());
        for (final Map.Entry<String, Relation> e : of(level).pairs.entrySet()) {
            if (e.getValue().state != State.ALLIED) {
                continue;
            }
            final int[] ids = ids(e.getKey());
            if (ids != null && (ids[0] == mine.getID() || ids[1] == mine.getID())) {
                out.add(ids[0] == mine.getID() ? ids[1] : ids[0]);
            }
        }
        return out;
    }

    /**
     * Whether {@code theirs} remembers a betrayal by {@code mine}: until the memory fades, mine may
     * not offer them an alliance. They may still offer one to mine - forgiving is allowed.
     */
    public static boolean untrusted(final IColony mine, final int theirs) {
        return untrustedUntil(mine, theirs) > 0;
    }

    /** Until when {@code theirs} remembers {@code mine}'s betrayal, or 0. */
    public static long untrustedUntil(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return 0;
        }
        state(mine, theirs);                        // reads the clocks
        final Relation r = of(level).relation(mine.getID(), theirs);
        return r.betrayer != 0 && r.betrayer == mine.getID() ? r.betrayedUntil : 0;
    }

    /** Until when {@code mine} may not offer {@code theirs} an alliance again because they refused one, or 0. */
    public static long refusedUntil(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return 0;
        }
        state(mine, theirs);                        // reads the clocks
        final Relation r = of(level).relation(mine.getID(), theirs);
        return r.refusedBy != 0 && r.refusedBy == theirs ? r.refusedUntil : 0;
    }

    /** What the war was declared for - plunder, raze, conquer - or an empty string. */
    public static String goal(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return "";
        }
        final String goal = of(level).relation(mine.getID(), theirs).goal;
        return goal == null ? "" : goal.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Whether the declare button is unlocked. Note what this is not: it is not a decision, and
     * nothing acts on it. A person reads it and chooses. Allies cannot declare on each other, and
     * a vassal cannot declare on its lord (nor the lord on a vassal: the war is over).
     */
    public static boolean mayDeclare(final IColony mine, final int theirs) {
        final State now = state(mine, theirs);
        if (now == State.WAR || now == State.TRUCE || now == State.ALLIED) {
            return false;
        }
        if (lordOf(mine) == theirs || isVassalOf(mine, theirs)) {
            return false;
        }
        return between(mine, theirs) <= threshold();
    }

    /**
     * Whether {@code mine} may offer {@code theirs} an alliance: not at war, neither the other's
     * lord or vassal, not allied already, no betrayal of theirs by mine remembered, and no refusal
     * of theirs still cooling. A truce is no bar - they made peace. With the
     * {@code allianceNeedsWarm} config on, the standing has to be warm as well, as in 0.3.0.
     */
    public static boolean mayAlly(final IColony mine, final int theirs) {
        if (level(mine) == null || theirs == mine.getID() || theirs == 0) {
            return false;
        }
        final State now = state(mine, theirs);
        if (now == State.WAR || now == State.ALLIED) {
            return false;
        }
        if (lordOf(mine) == theirs || isVassalOf(mine, theirs)) {
            return false;
        }
        if (untrusted(mine, theirs) || refusedUntil(mine, theirs) > 0) {
            return false;
        }
        return !WarConfig.allianceNeedsWarm() || now == State.WARM;
    }

    /** The offer on the table between these two, or null. */
    public static Offer offerBetween(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return null;
        }
        state(mine, theirs);                        // reads the clocks
        return of(level).relation(mine.getID(), theirs).offer;
    }

    /** The colony this one is a vassal of, or 0. */
    public static int lordOf(final IColony mine) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return 0;
        }
        final Standing data = of(level);
        final long now = level.getGameTime();
        for (final Relation r : data.pairs.values()) {
            if (r.vassal == mine.getID() && r.lord != 0 && now <= r.vassalUntil) {
                return r.lord;
            }
        }
        return 0;
    }

    /** Whether {@code theirs} is this colony's vassal. */
    public static boolean isVassalOf(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return false;
        }
        final Relation r = of(level).relation(mine.getID(), theirs);
        return r.lord == mine.getID() && r.vassal == theirs && level.getGameTime() <= r.vassalUntil;
    }

    /** When the vassalage of {@code theirs} under {@code mine} ends, or 0. */
    public static long vassalUntil(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return 0;
        }
        final Relation r = of(level).relation(mine.getID(), theirs);
        return r.lord != 0 && level.getGameTime() <= r.vassalUntil ? r.vassalUntil : 0;
    }

    /** Every colony that is this one's vassal right now. */
    public static List<Integer> vassalsOf(final IColony mine) {
        final List<Integer> out = new ArrayList<>();
        final ServerLevel level = level(mine);
        if (level == null) {
            return out;
        }
        final long now = level.getGameTime();
        for (final Relation r : of(level).pairs.values()) {
            if (r.lord == mine.getID() && r.vassal != 0 && now <= r.vassalUntil) {
                out.add(r.vassal);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ changing

    /**
     * They were wronged, and they know by whom: {@code mine} did it to {@code theirs}. The
     * <b>only</b> way standing goes down.
     *
     * <p>It does not declare anything. At worst it moves the pair to {@link State#TENSE}, which
     * means a person may now choose war - not that the game has chosen it for them.</p>
     *
     * <p>On an allied pair - notice or not - it is a <b>betrayal</b> by {@code mine}: the alliance
     * ends at once, the pair is tense at the war threshold, the victim remembers, and every colony
     * that saw it thinks less of the betrayer (see {@link #betray}).</p>
     */
    public static void offend(final IColony mine, final int theirs, final int amount, final String why) {
        final ServerLevel level = level(mine);
        if (level == null || amount <= 0) {
            return;
        }
        if (state(mine, theirs) == State.ALLIED) {
            betray(level, mine, theirs, why);
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.standing = Math.max(-100, r.standing - amount);
        if (r.state == State.PEACE || r.state == State.WARM) {
            r.state = r.standing <= threshold() ? State.TENSE : r.standing >= WarConfig.allyThreshold() ? State.WARM : State.PEACE;
        }
        data.setDirty();
        Warfare.LOGGER.info("[standing] {} lost {} with colony {} ({}) - now {} and {}",
                mine.getName(), amount, theirs, why, r.standing, r.state);
    }

    /** Something was made right - a tribute paid, a prisoner returned, a treaty honoured, a convoy delivered. */
    public static void mend(final IColony mine, final int theirs, final int amount) {
        final ServerLevel level = level(mine);
        if (level == null || amount <= 0) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.standing = Math.min(100, r.standing + amount);
        if (r.state == State.PEACE || r.state == State.TENSE) {
            r.state = r.standing <= threshold() ? State.TENSE : r.standing >= WarConfig.allyThreshold() ? State.WARM : State.PEACE;
        }
        data.setDirty();
    }

    /**
     * War on an ally, declared by a person who said the word {@code betray}: the betrayal first
     * (see {@link #betray}), then the war. Without the word, or on a pair that is not allied, it is
     * {@link #declare(IColony, int, String)} and its rules.
     */
    public static boolean declare(final IColony mine, final int theirs, final String goal, final boolean betraying) {
        final ServerLevel level = level(mine);
        if (level == null || !betraying || state(mine, theirs) != State.ALLIED) {
            return declare(mine, theirs, goal);
        }
        betray(level, mine, theirs, "war declared");
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.state = State.WAR;
        r.goal = goal == null ? "" : goal;
        r.until = 0;
        r.offer = null;
        data.setDirty();
        Warfare.LOGGER.info("[war] {} betrays colony {} and declares war - goal '{}'", mine.getName(), theirs, r.goal);
        return true;
    }

    /**
     * The betrayal of an ally. The alliance ends at once, with no notice; the pair is
     * {@link State#TENSE} at the war threshold, so the victim may declare; the victim remembers
     * the betrayer for {@code betrayalMemoryHours}. Every third colony that saw it - an ally of
     * either side (in any dimension), or any colony whose centre is within
     * {@code betrayalSightBlocks} of either centre, in that colony's dimension - loses {@code betrayalWitnessCost} standing toward the
     * betrayer, the victim's allies twice that. A witness that is the betrayer's own ally stays
     * its ally.
     */
    private static void betray(final ServerLevel level, final IColony mine, final int theirs, final String why) {
        // every notice that has run out ends first, so a lapsed alliance is not counted as one
        sweep(level.getServer());
        final Standing data = of(level);
        final long now = now(level);
        final List<Integer> victimsAllies = new ArrayList<>();
        final List<Integer> betrayersAllies = new ArrayList<>();
        for (final Map.Entry<String, Relation> e : data.pairs.entrySet()) {
            final int[] ids = ids(e.getKey());
            if (ids == null || e.getValue().state != State.ALLIED) {
                continue;
            }
            for (int side = 0; side < 2; side++) {
                final int one = ids[side];
                final int other = ids[1 - side];
                if (one == theirs && other != mine.getID()) {
                    victimsAllies.add(other);
                } else if (one == mine.getID() && other != theirs) {
                    betrayersAllies.add(other);
                }
            }
        }
        final Relation r = data.relation(mine.getID(), theirs);
        r.state = State.TENSE;
        r.standing = threshold();
        r.offer = null;
        r.goal = "";
        r.until = 0;
        r.noticeUntil = 0;
        r.noticeBy = 0;
        r.refusedBy = 0;
        r.refusedUntil = 0;
        r.betrayer = mine.getID();
        r.betrayedUntil = now + WarConfig.betrayalMemoryHours() * WarConfig.HOUR;

        final IColony victim = colony(level, theirs);
        final long sight = WarConfig.betrayalSightBlocks();
        final int cost = WarConfig.betrayalWitnessCost();
        final Map<Integer, Integer> seen = new LinkedHashMap<>();
        // every colony on the server: an ally sees it from any dimension, the rest only from the
        // dimension of the betrayer or the victim, within sight (0: anywhere in that dimension)
        for (final IColony w : IColonyManager.getInstance().getAllColonies()) {
            final int id = w.getID();
            if (id == mine.getID() || id == theirs) {
                continue;
            }
            if (victimsAllies.contains(id)) {
                seen.put(id, cost * 2);
            } else if (betrayersAllies.contains(id) || sees(w, mine, sight) || victim != null && sees(w, victim, sight)) {
                seen.put(id, cost);
            }
        }
        for (final Map.Entry<Integer, Integer> e : seen.entrySet()) {
            data.lower(e.getKey(), mine.getID(), e.getValue());
        }
        data.setDirty();
        Warfare.LOGGER.info("[war] {} betrayed its ally colony {} ({}) - seen by {}", mine.getName(), theirs, why, seen);
        try {
            me.lovkar.war.campaign.Terms.betrayed(level, mine, theirs, why, seen, victimsAllies);
        } catch (final Throwable t) {
            Warfare.LOGGER.warn("[war] could not tell anybody of {}'s betrayal: {}", mine.getName(), t.toString());
        }
    }

    /** Whether {@code w} is in {@code at}'s dimension and within {@code sight} blocks of it (0: anywhere in it). */
    private static boolean sees(final IColony w, final IColony at, final long sight) {
        if (w.getDimension() == null || !w.getDimension().equals(at.getDimension())) {
            return false;
        }
        return sight == 0 || near(w, at, sight);
    }

    /** Centre to centre, flat, within this many blocks. */
    private static boolean near(final IColony a, final IColony b, final long blocks) {
        final long dx = a.getCenter().getX() - b.getCenter().getX();
        final long dz = a.getCenter().getZ() - b.getCenter().getZ();
        return dx * dx + dz * dz <= blocks * blocks;
    }

    /**
     * What a witness thinks of a betrayer: standing down by {@code amount}, and nothing else. It
     * never counts as a betrayal itself, so an ally of the betrayer stays its ally.
     */
    private void lower(final int witness, final int betrayer, final int amount) {
        if (amount <= 0) {
            return;
        }
        final Relation r = relation(witness, betrayer);
        r.standing = Math.max(-100, r.standing - amount);
        if (r.state == State.PEACE || r.state == State.WARM) {
            r.state = r.standing <= threshold() ? State.TENSE : r.standing >= WarConfig.allyThreshold() ? State.WARM : State.PEACE;
        }
    }

    /** War, declared by a person, by hand, with a goal that decides what the victor may take. */
    public static boolean declare(final IColony mine, final int theirs, final String goal) {
        final ServerLevel level = level(mine);
        if (!mayDeclare(mine, theirs) || level == null) {
            return false;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.state = State.WAR;
        r.goal = goal == null ? "" : goal;
        r.until = 0;
        r.offer = null;
        data.setDirty();
        Warfare.LOGGER.info("[war] {} declares war on colony {} - goal '{}'", mine.getName(), theirs, r.goal);
        return true;
    }

    /** A peace, and the truce that follows it: nobody may declare again for some days. */
    public static void peace(final IColony mine, final int theirs, final int mended) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.state = State.TRUCE;
        r.until = level.getGameTime() + WarConfig.truceDays() * 24000L;
        r.goal = "";
        r.offer = null;
        r.standing = Math.min(100, r.standing + Math.max(0, mended));
        data.setDirty();
        Warfare.LOGGER.info("[war] {} and colony {} are at peace - truce for {} days", mine.getName(), theirs, WarConfig.truceDays());
    }

    /** One side puts something on the table. Replaces whatever was there. */
    public static void offer(final IColony mine, final int theirs, final String kind, final String terms, final int gold) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        // an alliance waits for hours of server time, a peace (as in 0.3.0) for game days
        final long until = Offer.ALLIANCE.equals(kind) ? now(level) + WarConfig.allyOfferHours() * WarConfig.HOUR
                : level.getGameTime() + WarConfig.offerDays() * 24000L;
        r.offer = new Offer(mine.getID(), kind, terms == null ? "white" : terms, Math.max(0, gold), until);
        data.setDirty();
        Warfare.LOGGER.info("[war] {} offers colony {} {}: {} {}", mine.getName(), theirs, kind, r.offer.terms(), r.offer.gold());
    }

    /** The offer is taken off the table - refused, accepted, or overtaken by events. */
    public static void clearOffer(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        if (r.offer != null) {
            r.offer = null;
            data.setDirty();
        }
    }

    /**
     * Sworn, by both: the offer was made and accepted. Standing becomes at least the ally
     * threshold; a betrayal forgiven and a refusal are forgotten.
     */
    public static boolean ally(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null) {
            return false;
        }
        final State now = state(mine, theirs);
        if (now == State.WAR || lordOf(mine) == theirs || isVassalOf(mine, theirs)) {
            return false;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.state = State.ALLIED;
        r.offer = null;
        r.goal = "";
        r.until = 0;
        r.standing = Math.max(r.standing, WarConfig.allyThreshold());
        r.noticeUntil = 0;
        r.noticeBy = 0;
        r.betrayer = 0;
        r.betrayedUntil = 0;
        r.refusedBy = 0;
        r.refusedUntil = 0;
        data.setDirty();
        Warfare.LOGGER.info("[war] {} and colony {} are allied", mine.getName(), theirs);
        return true;
    }

    /** {@code mine} refused {@code theirs}'s alliance: theirs may not offer again for a while. */
    public static void refused(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null || WarConfig.allyOfferCooldownHours() <= 0) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        r.refusedBy = mine.getID();
        r.refusedUntil = now(level) + WarConfig.allyOfferCooldownHours() * WarConfig.HOUR;
        data.setDirty();
    }

    /**
     * Notice to leave, given by {@code mine}: the alliance holds for {@code allianceNoticeHours}
     * more and then ends by itself, at peace and at nothing. Notice 0 ends it at once. Returns
     * false when the two are not allied or a notice already runs.
     */
    public static boolean giveNotice(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null || state(mine, theirs) != State.ALLIED) {
            return false;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        if (r.noticeBy != 0) {
            return false;
        }
        if (WarConfig.allianceNoticeHours() <= 0) {
            endAlliance(r);
            Warfare.LOGGER.info("[war] {} has left its alliance with colony {}", mine.getName(), theirs);
        } else {
            r.noticeBy = mine.getID();
            r.noticeUntil = now(level) + WarConfig.allianceNoticeHours() * WarConfig.HOUR;
            Warfare.LOGGER.info("[war] {} gives colony {} notice: the alliance ends at tick {}", mine.getName(), theirs, r.noticeUntil);
        }
        data.setDirty();
        return true;
    }

    /** The leaver stays after all: its notice is taken back. Only the side that gave it may. */
    public static boolean withdrawNotice(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null || state(mine, theirs) != State.ALLIED) {
            return false;
        }
        final Standing data = of(level);
        final Relation r = data.relation(mine.getID(), theirs);
        if (r.noticeBy == 0 || r.noticeBy != mine.getID()) {
            return false;
        }
        r.noticeBy = 0;
        r.noticeUntil = 0;
        data.setDirty();
        Warfare.LOGGER.info("[war] {} takes back its notice to colony {}", mine.getName(), theirs);
        return true;
    }

    /**
     * Walked out of, at once. Kept for callers of 0.3.0; {@code /war break} and the table give
     * notice instead ({@link #giveNotice}). Leaving costs the standing the pact was built on: the
     * pair is back at zero.
     */
    public static boolean breakAlliance(final IColony mine, final int theirs) {
        final ServerLevel level = level(mine);
        if (level == null || state(mine, theirs) != State.ALLIED) {
            return false;
        }
        final Standing data = of(level);
        endAlliance(data.relation(mine.getID(), theirs));
        data.setDirty();
        Warfare.LOGGER.info("[war] {} has broken its alliance with colony {}", mine.getName(), theirs);
        return true;
    }

    /**
     * Conquest: the loser is the winner's vassal until {@code until}, the war is over, and the
     * truce runs until the vassalage is over and then some. The winner's standing with its new
     * vassal is what it is; being conquered is not a friendship.
     */
    public static void subjugate(final IColony lord, final int vassal, final long until) {
        final ServerLevel level = level(lord);
        if (level == null) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(lord.getID(), vassal);
        r.state = State.TRUCE;
        r.goal = "";
        r.offer = null;
        r.lord = lord.getID();
        r.vassal = vassal;
        r.vassalUntil = until;
        r.until = until + WarConfig.truceDays() * 24000L;
        data.setDirty();
        Warfare.LOGGER.info("[war] colony {} is now the vassal of {} until tick {}", vassal, lord.getName(), until);
    }

    /** The vassalage is over early - the lord let it go, or the pair made a peace that says so. */
    public static void freeVassal(final IColony lord, final int vassal) {
        final ServerLevel level = level(lord);
        if (level == null) {
            return;
        }
        final Standing data = of(level);
        final Relation r = data.relation(lord.getID(), vassal);
        if (r.lord != 0) {
            r.lord = 0;
            r.vassal = 0;
            r.vassalUntil = 0;
            data.setDirty();
        }
    }

    // ------------------------------------------------------------------ convoys

    /** How many convoys have left {@code from} for {@code to} in the last seven days. */
    public static int convoysThisWeek(final ServerLevel level, final String from, final String to) {
        final List<Long> days = of(level).convoys.get(from + "->" + to);
        if (days == null) {
            return 0;
        }
        final long today = level.getGameTime() / 24000L;
        int n = 0;
        for (final long day : days) {
            if (today - day < 7) {
                n++;
            }
        }
        return n;
    }

    /** One more convoy left today; days older than a week are forgotten. */
    public static void noteConvoy(final ServerLevel level, final String from, final String to) {
        final Standing data = of(level);
        final long today = level.getGameTime() / 24000L;
        final List<Long> days = data.convoys.computeIfAbsent(from + "->" + to, k -> new ArrayList<>());
        days.removeIf(day -> today - day >= 7);
        days.add(today);
        data.setDirty();
    }

    // ------------------------------------------------------------------ the warband

    /** Mark a guard as marched out. A colony whose army is away is soft, and visibly so. */
    public static void setOnCampaign(final ICitizenData citizen, final boolean away) {
        if (citizen == null || citizen.getColony() == null
                || !(citizen.getColony().getWorld() instanceof ServerLevel level)) {
            return;
        }
        final Standing data = of(level);
        final int id = citizen.getColony().getID() * 100000 + citizen.getId();
        if (away ? data.campaigning.add(id) : data.campaigning.remove(id)) {
            data.setDirty();
        }
    }

    /** Whether this citizen fights for a living: a knight, ranger, druid - not the explorer. */
    public static boolean isGuard(final ICitizenData citizen) {
        try {
            return citizen != null && citizen.getJob(com.minecolonies.core.colony.jobs.AbstractJobGuard.class) != null;
        } catch (final Throwable t) {
            return false;
        }
    }

    public static boolean onCampaign(final ICitizenData citizen) {
        if (citizen == null || citizen.getColony() == null
                || !(citizen.getColony().getWorld() instanceof ServerLevel level)) {
            return false;
        }
        return of(level).campaigning.contains(citizen.getColony().getID() * 100000 + citizen.getId());
    }

    // ------------------------------------------------------------------ saving

    private static Standing read(final CompoundTag tag, final HolderLookup.Provider provider) {
        final Standing out = new Standing();
        final CompoundTag pairs = tag.getCompound(TAG_PAIRS);
        for (final String key : pairs.getAllKeys()) {
            final CompoundTag one = pairs.getCompound(key);
            final Relation r = new Relation();
            r.standing = one.getInt(TAG_STANDING);
            try {
                r.state = State.valueOf(one.getString(TAG_STATE));
            } catch (final IllegalArgumentException e) {
                r.state = State.PEACE;
            }
            r.until = one.getLong(TAG_UNTIL);
            r.goal = one.getString(TAG_GOAL);
            if (one.contains("offerFrom")) {
                r.offer = new Offer(one.getInt("offerFrom"), one.getString("offerKind"), one.getString("offerTerms"),
                        one.getInt("offerGold"), one.getLong("offerUntil"));
            }
            r.lord = one.getInt("lord");
            r.vassal = one.getInt("vassal");
            r.vassalUntil = one.getLong("vassalUntil");
            // 0.4.0: absent in a 0.3.0 save and read as 0, which means none - an allied pair stays allied, no notice running
            r.noticeUntil = one.getLong("noticeUntil");
            r.noticeBy = one.getInt("noticeBy");
            r.betrayer = one.getInt("betrayer");
            r.betrayedUntil = one.getLong("betrayedUntil");
            r.refusedBy = one.getInt("refusedBy");
            r.refusedUntil = one.getLong("refusedUntil");
            out.pairs.put(key, r);
        }
        for (final int id : tag.getIntArray(TAG_CAMPAIGN)) {
            out.campaigning.add(id);
        }
        final CompoundTag convoys = tag.getCompound("convoys");
        for (final String key : convoys.getAllKeys()) {
            final List<Long> days = new ArrayList<>();
            for (final long day : convoys.getLongArray(key)) {
                days.add(day);
            }
            out.convoys.put(key, days);
        }
        return out;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider provider) {
        final CompoundTag pairs = new CompoundTag();
        for (final Map.Entry<String, Relation> e : this.pairs.entrySet()) {
            final Relation r = e.getValue();
            final CompoundTag one = new CompoundTag();
            one.putInt(TAG_STANDING, r.standing);
            one.putString(TAG_STATE, r.state.name());
            one.putLong(TAG_UNTIL, r.until);
            one.putString(TAG_GOAL, r.goal);
            if (r.offer != null) {
                one.putInt("offerFrom", r.offer.from());
                one.putString("offerKind", r.offer.kind());
                one.putString("offerTerms", r.offer.terms());
                one.putInt("offerGold", r.offer.gold());
                one.putLong("offerUntil", r.offer.until());
            }
            one.putInt("lord", r.lord);
            one.putInt("vassal", r.vassal);
            one.putLong("vassalUntil", r.vassalUntil);
            one.putLong("noticeUntil", r.noticeUntil);
            one.putInt("noticeBy", r.noticeBy);
            one.putInt("betrayer", r.betrayer);
            one.putLong("betrayedUntil", r.betrayedUntil);
            one.putInt("refusedBy", r.refusedBy);
            one.putLong("refusedUntil", r.refusedUntil);
            pairs.put(e.getKey(), one);
        }
        tag.put(TAG_PAIRS, pairs);
        final int[] away = new int[campaigning.size()];
        int i = 0;
        for (final Integer id : campaigning) {
            away[i++] = id;
        }
        tag.putIntArray(TAG_CAMPAIGN, away);
        final CompoundTag convoys = new CompoundTag();
        for (final Map.Entry<String, List<Long>> e : this.convoys.entrySet()) {
            final long[] days = new long[e.getValue().size()];
            for (int d = 0; d < days.length; d++) {
                days[d] = e.getValue().get(d);
            }
            convoys.putLongArray(e.getKey(), days);
        }
        tag.put("convoys", convoys);
        return tag;
    }
}
