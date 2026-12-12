package me.lovkar.war.campaign;

import me.lovkar.war.supporters.WagonStyles;

/**
 * The messenger birds' looks and the custom model data that shows them: the one place these numbers live
 * ({@code tools/make_birds.py} reads them from this file and writes the item model overrides in ascending order).
 *
 * <p>A pigeon or an eagle sent by a Caravan Post wears that post's caravan look ({@link WagonStyles}), the one its wagons
 * wear. Merchant is the bird of 0.4.0 and keeps its numbers: the plain token (no custom model data, which reads as 0) is wings
 * up and {@link #MERCHANT_DOWN} is wings down, so a bird saved in flight by 0.4.0 still shows. Each other look has its own pair.
 * The Mantle bird is two displays: an ink-black body ({@link #MANTLE_UP}, {@link #MANTLE_DOWN}) and, riding on it, the glow
 * ({@link #MANTLE_GLOW}: the eyes and the wax seal, drawn at full brightness). When the glow display cannot be made the bird
 * wears the whole model instead ({@link #MANTLE_WHOLE_UP}, {@link #MANTLE_WHOLE_DOWN}), eyes and seal unlit.</p>
 */
public final class BirdLooks {
    private BirdLooks() {
    }

    public static final int MERCHANT_UP = 0;
    public static final int MERCHANT_DOWN = 1;
    public static final int COUNTRY_UP = 10;
    public static final int COUNTRY_DOWN = 11;
    public static final int PAINTED_UP = 20;
    public static final int PAINTED_DOWN = 21;
    public static final int MANTLE_UP = 30;
    public static final int MANTLE_DOWN = 31;
    public static final int MANTLE_GLOW = 32;
    public static final int MANTLE_WHOLE_UP = 33;
    public static final int MANTLE_WHOLE_DOWN = 34;

    /** The wagon styles that have a bird of their own; any other number (a later wagon look) flies as Merchant. */
    public static final int MERCHANT = WagonStyles.MERCHANT;
    public static final int COUNTRY = 1;
    public static final int PAINTED = 2;
    public static final int MANTLE = MantleWagon.STYLE;

    /** The look a bird of this wagon style wears: the same style, or Merchant when the birds have none for it. */
    public static int known(final int style) {
        return style == COUNTRY || style == PAINTED || style == MANTLE ? style : MERCHANT;
    }

    /**
     * The custom model data of a bird of this look in this pose. For Mantle it is the body that wears a glow display
     * ({@code apart}), else the whole bird.
     */
    public static int cmd(final int look, final boolean down, final boolean apart) {
        return switch (known(look)) {
            case COUNTRY -> down ? COUNTRY_DOWN : COUNTRY_UP;
            case PAINTED -> down ? PAINTED_DOWN : PAINTED_UP;
            case MANTLE -> apart ? (down ? MANTLE_DOWN : MANTLE_UP) : (down ? MANTLE_WHOLE_DOWN : MANTLE_WHOLE_UP);
            default -> down ? MERCHANT_DOWN : MERCHANT_UP;
        };
    }

    /** Whether this custom model data is a wings-down pose (of any look). */
    public static boolean down(final int cmd) {
        return cmd == MERCHANT_DOWN || cmd == COUNTRY_DOWN || cmd == PAINTED_DOWN || cmd == MANTLE_DOWN || cmd == MANTLE_WHOLE_DOWN;
    }

    /** The look this custom model data shows (the glow counts as Mantle); Merchant for 0, 1 and any unknown number. */
    public static int lookOf(final int cmd) {
        if (cmd >= COUNTRY_UP && cmd <= COUNTRY_DOWN) {
            return COUNTRY;
        }
        if (cmd >= PAINTED_UP && cmd <= PAINTED_DOWN) {
            return PAINTED;
        }
        if (cmd >= MANTLE_UP && cmd <= MANTLE_WHOLE_DOWN) {
            return MANTLE;
        }
        return MERCHANT;
    }
}
