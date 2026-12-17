package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Letters for owners who were away.
 *
 * <p>Every diplomatic event - an offer, an answer, a notice, a betrayal - writes a letter to each
 * colony it concerns, besides the message MineColonies shows the managers who are online. A letter
 * is a lang key and its arguments, so it reads in the reader's language when it is read.
 * {@code /caravan letters} lists a player's unread letters and marks them read, as does the Mark read
 * button of the Allies window's Letters page; read marks are per player.</p>
 *
 * <p>Logging in shows a manager only the letters that came while they were away, each once: per box
 * and per player a "left" mark holds the time of the newest letter in the box when the player last
 * logged out (or last logged in), and a login lists the unread letters after it. A player with no
 * mark in a box (a 0.4.4 save, or a colony they were made manager of while online) gets one summary
 * line with the number of unread letters there instead. A login gives every managed colony a mark, a
 * logout only moves marks that exist, and marks in colonies the player no longer manages are dropped.
 * The left mark is not the read mark: a login marks nothing read. See {@link #atLogin} and
 * {@link #atLogout}.</p>
 *
 * <p>A colony keeps at most {@code lettersKept} letters, oldest out first, and none older than
 * 14 x 24 hours of server time.</p>
 */
public class Letters extends SavedData {
    private static final String NAME = "colonies_at_war_letters";
    /** How long a letter is kept: 14 x 24 hours of server time. */
    public static final long KEEP = 14L * 24L * WarConfig.HOUR;
    /**
     * The two summary lines are new in 0.4.5, so a 0.4.4 client, which has no such key, would show the raw key:
     * they carry their English text along as the fallback. It equals the en_us.json value of the key.
     */
    static final String WAITING_KEY = "com.colonies_at_war.letters.waiting";
    static final String WAITING_FALLBACK = "%s unread letters - /caravan letters";
    static final String WAITING_ONE_KEY = "com.colonies_at_war.letters.waiting.one";
    static final String WAITING_ONE_FALLBACK = "An unread letter - /caravan letters";
    /** How many letters a login shows before "and N more". */
    public static final int AT_LOGIN = 8;

    /** One letter: when, from which colony (0: none), what it says, and whether it is important. */
    public record Letter(int colony, long t, int from, String key, List<String> args, boolean important) {
        public Component text() {
            return Letters.text(key, args);
        }
    }

    /**
     * A letter as it reads, from its key and its stored arguments: the one reading for chat, {@code /caravan letters}
     * and the Allies window's Letters page, which gets the same key and arguments over the wire.
     */
    public static Component text(final String key, final List<String> args) {
        final Object[] words = new Object[args.size()];
        for (int i = 0; i < words.length; i++) {
            words[i] = word(args.get(i));
        }
        return Component.translatable(key, words);
    }

    /**
     * A letter's argument as it reads: a lang key the writer stored (a bird's kind, say) is translated when the
     * letter is read, any other text stays as it was written - which is also how a letter saved with the plain
     * word "pigeon" in an earlier build still reads.
     */
    public static Object word(final String arg) {
        final int cut = arg.indexOf(SEP);
        final String key = cut < 0 ? arg : arg.substring(0, cut);
        if (!key.startsWith("com.colonies_at_war.") || key.indexOf(' ') >= 0) {
            return arg;
        }
        // a key may bring words of its own, as a Terms.reason does: "Millbrook and Farrow" is the key market.and
        // with the two names, and reads right in any language
        return cut < 0 ? Component.translatable(key) : Component.translatable(key, (Object[]) arg.substring(cut + 1).split(SEP, -1));
    }

    /** What a key and its words are joined by in one argument: the same as {@code Terms.reason}. */
    private static final String SEP = "\u001f";

    private static final class Box {
        private final List<Letter> letters = new ArrayList<>();
        /** Per player: the time of the newest letter they have read. */
        private final Map<UUID, Long> read = new HashMap<>();
        /**
         * Per player: the time of the newest letter in this box when they last logged out or in; a login lists only
         * the letters after it. A login makes sure every manager of the colony has one; a login or a logout drops
         * the entries of a player who no longer manages the colony, so a stale mark cannot list old letters if they
         * are made a manager again.
         */
        private final Map<UUID, Long> left = new HashMap<>();
    }

    private final Map<Integer, Box> boxes = new TreeMap<>();

    public static final SavedData.Factory<Letters> FACTORY = new SavedData.Factory<>(Letters::new, Letters::read);

    public static Letters of(final MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    private static long now(final MinecraftServer server) {
        return Standing.now(server.overworld());
    }

    /** Drop what is too old or too many. Returns whether anything went. */
    private static boolean prune(final Box box, final long now) {
        final int before = box.letters.size();
        box.letters.removeIf(l -> now - l.t() > KEEP);
        while (box.letters.size() > WarConfig.lettersKept()) {
            box.letters.remove(0);
        }
        return box.letters.size() != before;
    }

    // ------------------------------------------------------------------ writing

    /**
     * A letter to a colony. The arguments are kept as text; {@code from} is the other colony, or 0.
     * Letters in one box are kept in order, so two written in the same tick are a tick apart.
     */
    public static void write(final ServerLevel level, final int colony, final int from, final String key,
                             final boolean important, final Object... args) {
        if (level == null || colony == 0) {
            return;
        }
        final MinecraftServer server = level.getServer();
        final Letters data = of(server);
        final Box box = data.boxes.computeIfAbsent(colony, k -> new Box());
        long t = now(server);
        if (!box.letters.isEmpty()) {
            t = Math.max(t, box.letters.get(box.letters.size() - 1).t() + 1);
        }
        final List<String> text = new ArrayList<>();
        for (final Object arg : args) {
            text.add(arg instanceof Component c ? c.getString() : String.valueOf(arg));
        }
        box.letters.add(new Letter(colony, t, from, key, List.copyOf(text), important));
        prune(box, now(server));
        data.setDirty();
    }

    // ------------------------------------------------------------------ reading

    /** Every letter this colony still keeps, oldest first. */
    public static List<Letter> all(final MinecraftServer server, final int colony) {
        final Letters data = of(server);
        final Box box = data.boxes.get(colony);
        if (box == null) {
            return List.of();
        }
        if (prune(box, now(server))) {
            data.setDirty();
        }
        return List.copyOf(box.letters);
    }

    /** The letters of this colony that this player has not read, oldest first. */
    public static List<Letter> unread(final MinecraftServer server, final int colony, final UUID player) {
        final Letters data = of(server);
        final Box box = data.boxes.get(colony);
        if (box == null) {
            return List.of();
        }
        if (prune(box, now(server))) {
            data.setDirty();
        }
        final long mark = box.read.getOrDefault(player, Long.MIN_VALUE);
        final List<Letter> out = new ArrayList<>();
        for (final Letter l : box.letters) {
            if (l.t() > mark) {
                out.add(l);
            }
        }
        return out;
    }

    /** The unread letters of every colony where this player is a manager, oldest first. */
    public static List<Letter> unread(final ServerPlayer player) {
        final List<Letter> out = new ArrayList<>();
        if (player == null || player.getServer() == null) {
            return out;
        }
        for (final IColony colony : Rights.managed(player)) {
            out.addAll(unread(player.getServer(), colony.getID(), player.getUUID()));
        }
        out.sort(Comparator.comparingLong(Letter::t));
        return out;
    }

    /** Everything in this colony's box is read, for this player. */
    public static void markRead(final MinecraftServer server, final int colony, final UUID player) {
        final Letters data = of(server);
        final Box box = data.boxes.get(colony);
        if (box == null || box.letters.isEmpty()) {
            return;
        }
        box.read.put(player, box.letters.get(box.letters.size() - 1).t());
        data.setDirty();
    }

    /** "[Oakford] Millbrook offers you an alliance..." - one line of a letter, with its colony. */
    public static Component line(final MinecraftServer server, final Letter letter) {
        final IColony colony = Standing.colony(server.overworld(), letter.colony());
        return Component.translatable("com.colonies_at_war.letters.line",
                colony == null ? String.valueOf(letter.colony()) : colony.getName(), letter.text());
    }

    /**
     * What a player is shown when they log in, the letters that came while they were away, each at most once.
     *
     * <p>First their left marks in the boxes of colonies they do not manage now are dropped (they were demoted while
     * online, say), so a later promotion starts from a summary line, not a list. Then for every colony they manage: if
     * they have a left mark in its box (see {@link #atLogout}), the letters after that mark which they have not read
     * are listed; all of them, across colonies, oldest first, under a head line, at most {@link #AT_LOGIN}, then "and
     * N more - /caravan letters". A box where they have no left mark (a save from 0.4.4, a colony they were made
     * manager of while online, one they newly manage) lists nothing; its unread letters only count toward one summary
     * line, "N unread letters - /caravan letters", which comes last and is not part of "and N more". Finally every
     * managed colony ends the login with a left mark: in a box with letters it moves to the newest letter, so the
     * next login, even one with no logout in between (a crash), does not show them again; a colony with an empty or
     * no box gets a box and a mark just below the clock, below any letter written later.</p>
     *
     * <p>Nothing is marked read: {@code /caravan letters} and the Allies window keep every unread letter.</p>
     */
    public static List<Component> atLogin(final ServerPlayer player) {
        final List<Component> out = new ArrayList<>();
        if (player == null || player.getServer() == null) {
            return out;
        }
        final MinecraftServer server = player.getServer();
        final Letters data = of(server);
        final long now = now(server);
        final UUID me = player.getUUID();
        final List<Letter> away = new ArrayList<>();
        int waiting = 0;
        final List<IColony> managed = Rights.managed(player);
        data.dropStale(me, managed);
        for (final IColony colony : managed) {
            final Box box = data.boxes.computeIfAbsent(colony.getID(), k -> new Box());
            if (prune(box, now)) {
                data.setDirty();
            }
            if (box.letters.isEmpty()) {
                // nothing to list: just make sure they have a mark, below any letter written later
                data.leave(box, me, now - 1);
                continue;
            }
            final long read = box.read.getOrDefault(me, Long.MIN_VALUE);
            final Long left = box.left.get(me);
            for (final Letter l : box.letters) {
                if (l.t() <= read) {
                    continue;
                }
                if (left == null) {
                    waiting++;
                } else if (l.t() > left) {
                    away.add(l);
                }
            }
            data.leave(box, me, box.letters.get(box.letters.size() - 1).t());
        }
        away.sort(Comparator.comparingLong(Letter::t));
        if (!away.isEmpty()) {
            out.add(Component.translatable(away.size() == 1 ? "com.colonies_at_war.letters.login.one" : "com.colonies_at_war.letters.login",
                    away.size()));
            for (int i = 0; i < away.size() && i < AT_LOGIN; i++) {
                out.add(line(server, away.get(i)));
            }
            if (away.size() > AT_LOGIN) {
                out.add(Component.translatable("com.colonies_at_war.letters.more", away.size() - AT_LOGIN));
            }
        }
        if (waiting > 0) {
            out.add(waiting == 1 ? Component.translatableWithFallback(WAITING_ONE_KEY, WAITING_ONE_FALLBACK)
                    : Component.translatableWithFallback(WAITING_KEY, WAITING_FALLBACK, waiting));
        }
        return out;
    }

    /**
     * A player leaves: in the box of every colony they manage where they already have a left mark (the login made
     * sure of it), the mark becomes the time of the newest letter there, so the next login shows only what is
     * written after it. That is exact even for many letters written in one tick, which run ahead of the clock. A
     * colony with no letters gets a mark just below the clock, below any letter written later. A colony they have no
     * mark in (they were made manager of it while online) gets none, so the next login shows its unread letters as
     * one summary line; and their marks in boxes of colonies they no longer manage are dropped.
     */
    public static void atLogout(final ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        final MinecraftServer server = player.getServer();
        final Letters data = of(server);
        final long now = now(server);
        final UUID me = player.getUUID();
        final List<IColony> managed = Rights.managed(player);
        data.dropStale(me, managed);
        for (final IColony colony : managed) {
            final Box box = data.boxes.get(colony.getID());
            if (box == null || !box.left.containsKey(me)) {
                continue;
            }
            data.leave(box, me, box.letters.isEmpty() ? now - 1 : box.letters.get(box.letters.size() - 1).t());
        }
    }

    /**
     * Drop this player's left marks in the boxes of colonies they do not manage (any more). If the list of managed
     * colonies came back short, the worst that happens is a summary line instead of a list at the next login.
     */
    private void dropStale(final UUID player, final List<IColony> managed) {
        final java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (final IColony colony : managed) {
            ids.add(colony.getID());
        }
        for (final Map.Entry<Integer, Box> e : boxes.entrySet()) {
            if (!ids.contains(e.getKey()) && e.getValue().left.remove(player) != null) {
                setDirty();
            }
        }
    }

    /** Move a player's left mark in a box forward to {@code mark}; never back. */
    private void leave(final Box box, final UUID player, final long mark) {
        final Long was = box.left.get(player);
        if (was == null || mark > was) {
            box.left.put(player, mark);
            setDirty();
        }
    }

    /** {@code PlayerLoggedInEvent}: the letters that came while they were away. */
    public static void onLogin(final PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        try {
            for (final Component line : atLogin(player)) {
                player.sendSystemMessage(line);
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not hand {} their letters: {}", player.getGameProfile().getName(), t.toString());
        }
    }

    /** {@code PlayerLoggedOutEvent}: remember where their letters stood, for the next login. */
    public static void onLogout(final PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() == null) {
            return;
        }
        try {
            atLogout(player);
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not mark where {} left their letters: {}", player.getGameProfile().getName(), t.toString());
        }
    }

    // ------------------------------------------------------------------ saving

    private static Letters read(final CompoundTag tag, final HolderLookup.Provider provider) {
        final Letters out = new Letters();
        final CompoundTag boxes = tag.getCompound("boxes");
        for (final String key : boxes.getAllKeys()) {
            final int colony;
            try {
                colony = Integer.parseInt(key);
            } catch (final NumberFormatException e) {
                continue;
            }
            final CompoundTag one = boxes.getCompound(key);
            final Box box = new Box();
            for (final Tag t : one.getList("letters", Tag.TAG_COMPOUND)) {
                final CompoundTag l = (CompoundTag) t;
                final List<String> args = new ArrayList<>();
                for (final Tag a : l.getList("args", Tag.TAG_STRING)) {
                    args.add(a.getAsString());
                }
                box.letters.add(new Letter(colony, l.getLong("t"), l.getInt("from"), l.getString("key"), List.copyOf(args),
                        l.getBoolean("important")));
            }
            box.letters.sort(Comparator.comparingLong(Letter::t));
            marks(one.getCompound("read"), box.read);
            marks(one.getCompound("left"), box.left);       // a 0.4.4 box has no "left": no marks
            out.boxes.put(colony, box);
        }
        return out;
    }

    private static void marks(final CompoundTag tag, final Map<UUID, Long> into) {
        for (final String uuid : tag.getAllKeys()) {
            try {
                into.put(UUID.fromString(uuid), tag.getLong(uuid));
            } catch (final IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
    }

    private static CompoundTag marks(final Map<UUID, Long> from) {
        final CompoundTag tag = new CompoundTag();
        for (final Map.Entry<UUID, Long> r : from.entrySet()) {
            tag.putLong(r.getKey().toString(), r.getValue());
        }
        return tag;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider provider) {
        final CompoundTag boxes = new CompoundTag();
        for (final Map.Entry<Integer, Box> e : this.boxes.entrySet()) {
            final CompoundTag one = new CompoundTag();
            final ListTag letters = new ListTag();
            for (final Letter l : e.getValue().letters) {
                final CompoundTag lt = new CompoundTag();
                lt.putLong("t", l.t());
                lt.putInt("from", l.from());
                lt.putString("key", l.key());
                final ListTag args = new ListTag();
                for (final String a : l.args()) {
                    args.add(StringTag.valueOf(a));
                }
                lt.put("args", args);
                lt.putBoolean("important", l.important());
                letters.add(lt);
            }
            one.put("letters", letters);
            one.put("read", marks(e.getValue().read));
            one.put("left", marks(e.getValue().left));
            boxes.put(String.valueOf(e.getKey()), one);
        }
        tag.put("boxes", boxes);
        return tag;
    }

    /** How many letters a colony's box holds. */
    public static int count(final MinecraftServer server, final int colony) {
        return all(server, colony).size();
    }
}
