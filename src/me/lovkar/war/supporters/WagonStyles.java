package me.lovkar.war.supporters;

import me.lovkar.war.WarConfig;

import java.util.List;
import java.util.UUID;

/**
 * The looks a caravan wagon can have and who may choose them: cosmetic only, the same wagon (animals, speed, cargo and
 * guards) in every style.
 *
 * <p>{@link #TABLE} is the whole rule, one row per style, so one more look is one more line: the id is the style number of
 * the wagon's custom model data ({@code tools/make_wagons.py}, {@link me.lovkar.war.item.WagonItem}), the key names its lang
 * lines ({@code com.colonies_at_war.wagon.style.<key>}), and the rank is the supporter tier it needs: 0 for everyone, 1 for
 * Waker (a Discord booster counts as Waker), 2 for Colossus, 3 for Titan ({@link Supporters#rank(UUID)}).</p>
 *
 * <p>The tier that counts is the colony owner's. The server decides: when a choice is made, and again every time a wagon is
 * made, a style the owner's tier does not unlock is shown as Merchant (and the choice is kept, so it comes back with the
 * tier). With {@code supporterLooks} off nobody's tier unlocks anything.</p>
 */
public final class WagonStyles {
    private WagonStyles() {
    }

    /** One look: its number, the end of its lang keys, and the supporter rank that unlocks it. */
    public record Style(int id, String key, int rank) {
    }

    /**
     * B Merchant for everyone; A Country and C Painted from Waker up; Mantle, the moving wagon of {@link
     * me.lovkar.war.campaign.MantleWagon}, from Colossus up (the owner may change the tiers).
     */
    public static final List<Style> TABLE = List.of(
            new Style(0, "merchant", 0),
            new Style(1, "country", 1),
            new Style(2, "painted", 1),
            new Style(3, "mantle", 2));

    /** The look everyone has. */
    public static final int MERCHANT = 0;

    /** The row of this style, or null when there is none. */
    public static Style of(final int id) {
        for (final Style s : TABLE) {
            if (s.id() == id) {
                return s;
            }
        }
        return null;
    }

    /** The look's name for a line of chat: "Merchant", "Country", "Painted", "Mantle" (the window uses the lang lines of the same key). */
    public static String title(final Style style) {
        return style.key().substring(0, 1).toUpperCase(java.util.Locale.ROOT) + style.key().substring(1);
    }

    /** A tier's name: proper nouns, the same in every language. */
    public static String tierName(final int rank) {
        return switch (rank) {
            case 1 -> "Waker";
            case 2 -> "Colossus";
            case 3 -> "Titan";
            default -> "";
        };
    }

    /** The supporter rank this owner counts for: 0 with {@code supporterLooks} off, for no owner, and for a non-supporter. */
    public static int rankOf(final UUID owner) {
        return WarConfig.supporterLooks() ? Supporters.rank(owner) : 0;
    }

    /** Whether this owner's tier unlocks this style. */
    public static boolean unlocked(final UUID owner, final int style) {
        final Style s = of(style);
        return s != null && (s.rank() == 0 || rankOf(owner) >= s.rank());
    }

    /** The style a wagon of a colony of this owner wears when {@code chosen} is the saved choice: it, or Merchant. */
    public static int effective(final UUID owner, final int chosen) {
        return unlocked(owner, chosen) ? chosen : MERCHANT;
    }
}
