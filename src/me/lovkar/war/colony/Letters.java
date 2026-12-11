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
 * is a lang key and its arguments, so it reads in the reader's language when it is read. When a
 * manager logs in, the unread letters of every colony they manage are shown, eight at most;
 * {@code /caravan letters} lists them all and marks them read. Read marks are per player.</p>
 *
 * <p>A colony keeps at most {@code lettersKept} letters, oldest out first, and none older than
 * 14 x 24 hours of server time.</p>
 */
public class Letters extends SavedData {
    private static final String NAME = "colonies_at_war_letters";
    /** How long a letter is kept: 14 x 24 hours of server time. */
    public static final long KEEP = 14L * 24L * WarConfig.HOUR;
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
     * What a player is shown when they log in: the unread letters of every colony they manage, at
     * most {@link #AT_LOGIN}, then "and N more - /caravan letters". Nothing is marked read: the
     * letters wait in the box until {@code /caravan letters}.
     */
    public static List<Component> atLogin(final ServerPlayer player) {
        final List<Component> out = new ArrayList<>();
        final List<Letter> unread = unread(player);
        if (unread.isEmpty()) {
            return out;
        }
        out.add(Component.translatable(unread.size() == 1 ? "com.colonies_at_war.letters.login.one" : "com.colonies_at_war.letters.login",
                unread.size()));
        for (int i = 0; i < unread.size() && i < AT_LOGIN; i++) {
            out.add(line(player.getServer(), unread.get(i)));
        }
        if (unread.size() > AT_LOGIN) {
            out.add(Component.translatable("com.colonies_at_war.letters.more", unread.size() - AT_LOGIN));
        }
        return out;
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
            final CompoundTag read = one.getCompound("read");
            for (final String uuid : read.getAllKeys()) {
                try {
                    box.read.put(UUID.fromString(uuid), read.getLong(uuid));
                } catch (final IllegalArgumentException ignored) {
                    // not a player id: skip it
                }
            }
            out.boxes.put(colony, box);
        }
        return out;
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
            final CompoundTag read = new CompoundTag();
            for (final Map.Entry<UUID, Long> r : e.getValue().read.entrySet()) {
                read.putLong(r.getKey().toString(), r.getValue());
            }
            one.put("read", read);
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
