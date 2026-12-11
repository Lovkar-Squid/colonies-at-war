package me.lovkar.war.campaign;

/**
 * The short form of a trip id, for every line a player reads and every command that takes one. Caravan and bird ids
 * are {@link Caravans#FIRST_ID} plus a world-wide sequence, which as a plain number is 13 digits long; the War
 * Room's convoy ids are small numbers. The rule (the same in Colonist Thieves, see docs/CAMPAIGNS.md):
 * <ul>
 *   <li>an id at or above FIRST_ID is shown as "c" and (id - FIRST_ID + 1): 1099511627785 is "c10";</li>
 *   <li>an id below FIRST_ID is a convoy and is shown as its plain number.</li>
 * </ul>
 * A command accepts "c10", "C10", "#c10" and the old long number.
 */
public final class TripIds {
    private TripIds() {
    }

    /** The id as a player reads it: "c10" for a caravan or bird, the plain number for a convoy. */
    public static String show(final long id) {
        return id >= Caravans.FIRST_ID ? "c" + (id - Caravans.FIRST_ID + 1) : Long.toString(id);
    }

    /**
     * The id for what a player typed: "c10", "C10", "#c10", a plain number or the old long number. Returns
     * {@code -1} when it is none of these.
     */
    public static long parse(final String text) {
        if (text == null) {
            return -1;
        }
        String s = text.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        final boolean caravan = !s.isEmpty() && (s.charAt(0) == 'c' || s.charAt(0) == 'C');
        if (caravan) {
            s = s.substring(1);
        }
        if (s.isEmpty() || s.length() > 18) {
            return -1;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return -1;
            }
        }
        final long n = Long.parseLong(s);
        if (caravan) {
            return n < 1 ? -1 : Caravans.FIRST_ID + n - 1;
        }
        return n < 1 ? -1 : n;
    }
}
