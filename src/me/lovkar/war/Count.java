package me.lovkar.war;

import net.minecraft.network.chat.Component;

/**
 * A number with its noun, singular or plural by the number: "1 item", "64 items". Every text that shows a count of
 * something takes the phrase from here as one argument, so a language can word both forms and no line says "1 items".
 */
public final class Count {
    private static final char SEP = '\u001f';

    /** The things counted; each has a lang line for one and one for the rest. */
    public enum Noun {
        ITEM("com.colonies_at_war.count.item.one", "com.colonies_at_war.count.item"),
        STACK("com.colonies_at_war.count.stack.one", "com.colonies_at_war.count.stack"),
        GUARD("com.colonies_at_war.count.guard.one", "com.colonies_at_war.count.guard"),
        PIECE("com.colonies_at_war.count.piece.one", "com.colonies_at_war.count.piece"),
        CARTER("com.colonies_at_war.count.carter.one", "com.colonies_at_war.count.carter");

        private final String one;
        private final String many;

        Noun(final String one, final String many) {
            this.one = one;
            this.many = many;
        }

        String key(final long n) {
            return n == 1 ? one : many;
        }
    }

    private Count() {
    }

    /** The phrase for a window, a command or a chat line. */
    public static Component of(final Noun noun, final long n) {
        return Component.translatable(noun.key(n), n);
    }

    /**
     * The phrase as a letter argument: the lang key and the number, which {@code Letters.word} translates when
     * the letter is read (the same shape as {@code Terms.reason}).
     */
    public static String arg(final Noun noun, final long n) {
        return noun.key(n) + SEP + n;
    }
}
