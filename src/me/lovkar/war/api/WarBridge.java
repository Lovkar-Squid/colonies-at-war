package me.lovkar.war.api;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.wall.WallRegister;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The one class other mods are meant to call.
 *
 * <p>Colonist Thieves reflects on exactly these methods and nothing else, so this file is a
 * contract: <b>a signature here does not change without changing the thief's bridge with it.</b>
 * Adding one is safe - the thief looks each up by name and does without the ones an older war mod
 * has not got - which is how scouting and sabotage arrived without breaking anybody's world.</p>
 * Neither mod depends on the other; each looks for the other at runtime through one small class,
 * the same arrangement that worked for The Waking World reading MineColonies' claims.</p>
 *
 * <p>0.3.0 added the convoy on the road, so a thief can intercept one: {@link #convoysNear} finds
 * the convoys passing within range of a place, {@link #convoyCargo} and {@link #convoyEscort} say
 * what one carries and how many guards ride with it, and {@link #robConvoy} takes part of its
 * goods. Their signatures use only JDK, Minecraft and MineColonies types, so the thief can look
 * them up by name and parameter types without seeing a class of ours. None of them changes
 * standing: the thief calls {@link #offend} himself when his man was caught or seen.</p>
 *
 * <p>0.4.0 makes alliances something players do: offered and accepted by hand, left with notice,
 * and betrayed. {@link #allied} says whether two colonies are allies (a notice running or not),
 * and {@link #offend} on an allied pair is now a betrayal by the colony that acted - which is why
 * the acting colony always comes first. The ten methods of 0.3.0 keep their names, parameter types,
 * return types and row shapes.</p>
 *
 * <p>0.4.0 also puts <b>caravans</b> on the road: a Caravan Post's goods going to a neighbour, with
 * a carter and an escort. A caravan is a convoy to a thief. {@link #convoysNear} lists caravans next
 * to the War Room's convoys, in the same eight-field row, and {@link #convoyCargo},
 * {@link #convoyEscort} and {@link #robConvoy} take either kind of id - caravan ids start at
 * {@code 1L << 40}, far above any convoy's, and that is how they are told apart. Two methods are
 * new: {@link #travellersNear}, the same rows with a ninth field saying what each one is, and
 * {@link #travellerKind}, what one id is while it is on the road. The eleven methods before them
 * keep their names, parameter types, return types and row shapes.</p>
 */
public final class WarBridge {
    private WarBridge() {
    }

    /**
     * True if this colony has a War Room standing.
     *
     * <p>The gate on the two jobs that only exist when both mods are installed. A colony with no
     * War Room has nobody who would know what to do with a scout's report, so the Hideout does not
     * offer the job at all - which is a better answer than offering it and having it do nothing.</p>
     */
    public static boolean hasWarRoom(final IColony colony) {
        if (colony == null) {
            return false;
        }
        try {
            for (final com.minecolonies.api.colony.buildings.IBuilding building
                    : colony.getServerBuildingManager().getBuildings().values()) {
                if (building instanceof me.lovkar.war.colony.BuildingWarRoom && building.getBuildingLevel() > 0) {
                    return true;
                }
            }
        } catch (final Throwable ignored) {
            // a MineColonies whose building manager we cannot read: no War Room as far as we know
        }
        return false;
    }

    /** How walled this colony is, 0..100, or -1 if it has laid none of our wall at all. */
    public static int walls(final IColony colony) {
        return WallRegister.score(colony);
    }

    /** True if this guard has marched out with a warband and is defending nothing at home. */
    public static boolean isOnCampaign(final ICitizenData citizen) {
        return Standing.onCampaign(citizen);
    }

    /** How the other colony feels about this one, -100..100. */
    public static int standing(final IColony mine, final int theirs) {
        return Standing.between(mine, theirs);
    }

    /**
     * Something was done to them and they know who did it.
     *
     * <p>This is the only way standing ever falls, and the thief calls it only when his man was
     * <b>caught or seen</b>. A clean job never reaches this method, which is Lovkar's first rule
     * expressed as a call that does not happen.</p>
     *
     * <p>{@code mine} is always the colony that acted and {@code theirs} the one wronged. Since
     * 0.4.0, if the two are <b>allied</b> - with a notice running or not - and {@code amount} is
     * above 0, this is a betrayal by {@code mine}: the alliance ends at once, the pair is tense at
     * the war threshold so the victim may declare, the victim will not take an alliance offer
     * from {@code mine} for a while, and every colony that saw it (the allies of either side, and
     * every colony within {@code betrayalSightBlocks} of either centre) thinks less of
     * {@code mine}. The amount itself does not matter then; the betrayal does.</p>
     */
    public static void offend(final IColony mine, final int theirs, final int amount, final String why) {
        Standing.offend(mine, theirs, amount, why);
    }

    /**
     * True while the two colonies are allies - including while one of them has given notice to
     * leave: until the notice runs out they are still allies, and wronging one is a betrayal.
     */
    public static boolean allied(final IColony mine, final int theirs) {
        return mine != null && Standing.allied(mine, theirs);
    }

    /** Openly at war. Robbing them costs nothing further, because there is nothing left to spend. */
    public static boolean atWar(final IColony mine, final int theirs) {
        return Standing.atWar(mine, theirs);
    }

    /**
     * The convoys on the road out within {@code range} blocks of {@code at}, in this level.
     *
     * <p>One {@code long[]} a convoy: {@code {id, fromColony, toColony, escortSize, stacksCarried,
     * x, y, z}} - the receiving colony is 0 when the convoy goes to a Waking World kingdom, and
     * x, y, z is where it is now, on the straight road from its War Room to the target, as far
     * along as the time since it left says. The range is measured flat (x and z): a road is
     * watched from a hill as well as from beside it. A convoy that has arrived, or is on its way
     * home, is not on the list. Empty when there are none, or on any error.</p>
     *
     * <p>Since 0.4.0 the list has caravans on it too, in the same row: x, y, z on the straight road
     * from the Caravan Post to the neighbour. Their ids are {@code 1L << 40} and up.</p>
     */
    public static List<long[]> convoysNear(final ServerLevel level, final BlockPos at, final int range) {
        final List<long[]> out = new ArrayList<>();
        for (final long[] row : travellersNear(level, at, range)) {
            if (row[8] == KIND_CONVOY || row[8] == KIND_CARAVAN) {
                out.add(java.util.Arrays.copyOf(row, 8));
            }
        }
        return out;
    }

    /** {@link #travellersNear}'s ninth field: a War Room convoy. */
    private static final long KIND_CONVOY = 0;
    /** A caravan from a Caravan Post. */
    private static final long KIND_CARAVAN = 1;
    /** A pigeon from a Caravan Post's loft. */
    private static final long KIND_PIGEON = 2;
    /** An eagle from a Caravan Post's loft. */
    private static final long KIND_EAGLE = 3;

    /**
     * Everything travelling on the road out within {@code range} blocks of {@code at}, in this
     * level: War Room convoys, caravans and the Caravan Posts' messenger birds.
     *
     * <p>{@link #convoysNear}'s row with a ninth field: {@code {id, fromColony, toColony,
     * escortSize, stacksCarried, x, y, z, kind}}, where kind is 0 for a War Room convoy, 1 a
     * caravan, 2 a pigeon and 3 an eagle. A bird has no escort (always 0) and carries the stacks
     * it was given. {@link #convoysNear} never lists birds. Empty when there are none, or on any error.</p>
     */
    public static List<long[]> travellersNear(final ServerLevel level, final BlockPos at, final int range) {
        final List<long[]> out = new ArrayList<>();
        if (level == null || at == null || range < 0) {
            return out;
        }
        final long now = level.getServer().overworld().getGameTime();
        final long most = (long) range * range;
        try {
            for (final Campaigns.Campaign c : Campaigns.convoysOnTheRoad(level)) {
                final BlockPos here = c.whereNow(now);
                if (near(here, at, most)) {
                    out.add(new long[] {c.id, c.attacker, c.defender, c.guards.length, c.plunder.size(),
                            here.getX(), here.getY(), here.getZ(), KIND_CONVOY});
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bridge] travellersNear (convoys): {}", t.toString());
        }
        try {
            for (final Caravans.Trip c : Caravans.onTheRoad(level)) {
                final BlockPos here = c.whereNow(now);
                if (near(here, at, most)) {
                    out.add(new long[] {c.id, c.from, c.to, c.isBird() ? 0 : c.guards.length, c.goods.size(),
                            here.getX(), here.getY(), here.getZ(), rowKind(c)});
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bridge] travellersNear (caravans): {}", t.toString());
        }
        return out;
    }

    /** The ninth field of a trip's row: 1 a caravan, 2 a pigeon, 3 an eagle. */
    private static long rowKind(final Caravans.Trip c) {
        return Caravans.KIND_PIGEON.equals(c.kind) ? KIND_PIGEON : Caravans.KIND_EAGLE.equals(c.kind) ? KIND_EAGLE : KIND_CARAVAN;
    }

    private static boolean near(final BlockPos here, final BlockPos at, final long most) {
        final long dx = here.getX() - at.getX();
        final long dz = here.getZ() - at.getZ();
        return dx * dx + dz * dz <= most;
    }

    /**
     * What this id is while it is on the road out in this level: {@code "convoy"}, {@code "caravan"},
     * {@code "pigeon"} or {@code "eagle"}; {@code ""} for an id nobody knows, or one that has
     * arrived or is on its way home.
     */
    public static String travellerKind(final ServerLevel level, final long id) {
        if (level == null) {
            return "";
        }
        try {
            final long now = level.getServer().overworld().getGameTime();
            if (id >= Caravans.FIRST_ID) {
                for (final Caravans.Trip c : Caravans.onTheRoad(level)) {
                    if (c.id == id) {
                        return c.isBird() ? c.kind : Caravans.KIND_CARAVAN;
                    }
                }
                return "";
            }
            for (final Campaigns.Campaign c : Campaigns.convoysOnTheRoad(level)) {
                if (c.id == id && c.onTheRoad(now)) {
                    return "convoy";
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bridge] travellerKind: {}", t.toString());
        }
        return "";
    }

    /** The caravan with this id while it is out on the road in this level's dimension, or null. */
    private static Caravans.Trip caravanOut(final ServerLevel level, final long id) {
        for (final Caravans.Trip c : Caravans.onTheRoad(level)) {
            if (c.id == id) {
                return c;
            }
        }
        return null;
    }

    /** A copy of what this convoy carries now; empty when there is no such convoy (or it has arrived). */
    public static List<ItemStack> convoyCargo(final ServerLevel level, final long id) {
        final List<ItemStack> out = new ArrayList<>();
        if (level == null) {
            return out;
        }
        try {
            if (id >= Caravans.FIRST_ID) {
                final Caravans.Trip c = caravanOut(level, id);
                if (c != null) {
                    for (final ItemStack stack : c.goods) {
                        out.add(stack.copy());
                    }
                }
                return out;
            }
            final Campaigns.Campaign c = Campaigns.byId(level, id);
            if (c != null && c.onConvoy()) {
                for (final ItemStack stack : c.plunder) {
                    out.add(stack.copy());
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bridge] convoyCargo: {}", t.toString());
        }
        return out;
    }

    /** How many guards ride with this convoy - the courier, who does not fight, not counted - or -1 when unknown. */
    public static int convoyEscort(final ServerLevel level, final long id) {
        if (level == null) {
            return -1;
        }
        try {
            if (id >= Caravans.FIRST_ID) {
                final Caravans.Trip c = caravanOut(level, id);
                return c != null ? (c.isBird() ? 0 : c.guards.length) : -1;
            }
            final Campaigns.Campaign c = Campaigns.byId(level, id);
            return c != null && c.onConvoy() ? c.guards.length : -1;
        } catch (final Throwable t) {
            return -1;
        }
    }

    /**
     * Thieves take goods off a convoy on the road out: at most {@code maxStacks} stacks, whole or
     * part, and never more than half of what it set out with, counted over every robbery of it.
     *
     * <p>Returns what was taken, for the thief to carry home; empty when the convoy is not on the
     * road, unknown, or already robbed of its half. The convoy delivers only what is left, and its
     * report and the war log say it was robbed on the road. Standing does not change here.</p>
     *
     * <p>A caravan's id robs the caravan, by the same rule; its letters say so at both ends.</p>
     */
    public static List<ItemStack> robConvoy(final ServerLevel level, final long id, final int maxStacks) {
        if (level == null) {
            return new ArrayList<>();
        }
        try {
            return id >= Caravans.FIRST_ID ? Caravans.rob(level, id, maxStacks) : Campaigns.rob(level, id, maxStacks);
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[bridge] robConvoy: {}", t.toString());
            return new ArrayList<>();
        }
    }
}
