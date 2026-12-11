package me.lovkar.war.campaign;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.IWareHouse;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.MessageUtils;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Standing;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Peace, and alliance: both a negotiation, never a button one side presses alone.
 *
 * <p>One side offers - a white peace, gold from them, gold to them, their vassalage, or an
 * alliance - and the other accepts or refuses, by hand, within a few days. Accepting a peace does
 * everything the terms say at once: the gold changes warehouses, every man held on either side
 * goes home (a prisoner exchange), the truce clock starts, and the war weariness on both sides is
 * gone, because that was the point of making it.</p>
 *
 * <p>An alliance is offered and accepted the same way, lasts until one side gives notice, and
 * ends by itself when the notice runs out ({@link #breakAlliance}, {@link #stay}). Every one of
 * these writes a letter to each colony it concerns ({@link Letters}), besides the message the
 * managers who are online see. The reasons the alliance calls give back are lang keys with their
 * arguments ({@link #reason}); {@link #text} turns any reason - key or plain English - into a
 * line to show.</p>
 */
public final class Terms {
    private Terms() {
    }

    public static final String WHITE = "white";
    public static final String TRIBUTE = "tribute";
    public static final String PAY = "pay";
    public static final String VASSAL = "vassal";

    /** Standing mended by a peace: enough that the next war takes a few more wrongs. */
    private static final int MENDED_BY_PEACE = 20;

    private static IColony colony(final ServerLevel level, final int id) {
        return IColonyManager.getInstance().getColonyByDimension(id, level.dimension());
    }

    private static final char SEP = '\u001f';
    private static final String KEY = "com.colonies_at_war.";

    /** A reason to give back as a lang key and its arguments; {@link #text} reads it. */
    public static String reason(final String key, final Object... args) {
        final StringBuilder out = new StringBuilder(key);
        for (final Object arg : args) {
            out.append(SEP).append(arg);
        }
        return out.toString();
    }

    /** A reason, as a line to show: a lang key with its arguments, or plain English as it was written. */
    public static Component text(final String reason) {
        if (reason == null) {
            return Component.empty();
        }
        if (!reason.startsWith(KEY)) {
            return Component.literal(reason);
        }
        final String[] parts = reason.split(String.valueOf(SEP), -1);
        final Object[] args = new Object[parts.length - 1];
        System.arraycopy(parts, 1, args, 0, args.length);
        return Component.translatable(parts[0], args);
    }

    /** Hours left until {@code until}, rounded up, at least 1. */
    public static long hoursLeft(final ServerLevel level, final long until) {
        return Math.max(1, (until - Standing.now(level) + WarConfig.HOUR - 1) / WarConfig.HOUR);
    }

    private static String nameOf(final ServerLevel level, final int id) {
        final IColony c = Standing.colony(level, id);
        return c == null ? "colony " + id : c.getName();
    }

    // ------------------------------------------------------------------ peace

    /** Why peace cannot be offered on these terms, or null. */
    public static String cannotOfferPeace(final IColony mine, final int theirs, final String terms, final int gold) {
        if (mine == null) {
            return "stand in a colony";
        }
        if (!Standing.atWar(mine, theirs)) {
            return "not at war with colony " + theirs;
        }
        final String t = terms == null ? WHITE : terms.toLowerCase(Locale.ROOT);
        if (!WHITE.equals(t) && !TRIBUTE.equals(t) && !PAY.equals(t) && !VASSAL.equals(t)) {
            return "terms are white, tribute <gold>, pay <gold> or vassal";
        }
        if ((TRIBUTE.equals(t) || PAY.equals(t)) && gold <= 0) {
            return "say how much gold";
        }
        if (VASSAL.equals(t) && WarConfig.depth() < 2) {
            return "vassalage is a conquest-depth term (warLevel)";
        }
        return null;
    }

    /** {@code /war offer}: peace on terms, put on the table for the other side to answer. */
    public static String offerPeace(final ServerLevel level, final IColony mine, final int theirs, final String terms, final int gold) {
        final String no = cannotOfferPeace(mine, theirs, terms, gold);
        if (no != null) {
            return no;
        }
        final String t = terms == null ? WHITE : terms.toLowerCase(Locale.ROOT);
        final IColony them = colony(level, theirs);
        Standing.offer(mine, theirs, Standing.Offer.PEACE, t, gold);
        final Standing.Offer offer = Standing.offerBetween(mine, theirs);
        final String what = offer.describe(true);
        Campaigns.log(level).add(level, mine.getID(), theirs, mine.getName() + " offered " + (them == null ? "colony " + theirs : them.getName())
                + " peace: " + what);
        final String told = mine.getName() + " offers peace: " + offer.describe(false) + ". Accept it (/war accept " + mine.getID()
                + ", or the war table) or refuse it (/war refuse " + mine.getID() + ") within " + WarConfig.offerDays()
                + (WarConfig.offerDays() == 1 ? " day." : " days.");
        tell(them, told, MessageUtils.MessagePriority.IMPORTANT);
        said(level, theirs, mine.getID(), told, true);
        said(level, mine.getID(), theirs, "You offered " + nameOf(level, theirs) + " peace: " + what + ".", false);
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /**
     * Why {@code mine} cannot offer {@code theirs} an alliance, or null. The same rule as
     * {@link Standing#mayAlly}, one reason at a time.
     */
    public static String cannotOfferAlliance(final IColony mine, final int theirs) {
        if (mine == null || !(mine.getWorld() instanceof ServerLevel level)) {
            return reason("com.colonies_at_war.ally.no.colony");
        }
        if (theirs == mine.getID()) {
            return reason("com.colonies_at_war.ally.no.self");
        }
        final IColony them = colony(level, theirs);
        if (them == null) {
            return reason("com.colonies_at_war.ally.no.such", theirs);
        }
        final String name = them.getName();
        if (Standing.allied(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.already", name);
        }
        if (Standing.atWar(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.war", name);
        }
        if (Standing.lordOf(mine) == theirs || Standing.isVassalOf(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.vassal", name);
        }
        final long untrusted = Standing.untrustedUntil(mine, theirs);
        if (untrusted > 0) {
            return reason("com.colonies_at_war.ally.no.untrusted", name, hoursLeft(level, untrusted));
        }
        final long refused = Standing.refusedUntil(mine, theirs);
        if (refused > 0) {
            return reason("com.colonies_at_war.ally.no.cooldown", name, hoursLeft(level, refused));
        }
        if (!Standing.mayAlly(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.warm", Standing.between(mine, theirs), WarConfig.allyThreshold());
        }
        return null;
    }

    /** {@code /caravan ally offer}, {@code /war ally} and the table's Ally: an alliance, put on the table. */
    public static String offerAlliance(final ServerLevel level, final IColony mine, final int theirs) {
        final String no = cannotOfferAlliance(mine, theirs);
        if (no != null) {
            return no;
        }
        final IColony them = colony(level, theirs);
        Standing.offer(mine, theirs, Standing.Offer.ALLIANCE, "", 0);
        Campaigns.log(level).add(level, mine.getID(), theirs, mine.getName() + " offered " + them.getName() + " an alliance");
        final int hours = WarConfig.allyOfferHours();
        // the chat message stays important (an answer is wanted); the letter is kept in the normal ink, not the red of a warning
        Letters.write(level, theirs, mine.getID(), "com.colonies_at_war.ally.letter.offered", false, mine.getName(), hours, mine.getID());
        tell(them, Component.translatable("com.colonies_at_war.ally.letter.offered", mine.getName(), hours, mine.getID()),
                MessageUtils.MessagePriority.IMPORTANT);
        Letters.write(level, mine.getID(), theirs, "com.colonies_at_war.ally.letter.offer_sent", false, them.getName(), hours);
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /** {@code /war accept}: whatever the other side has put on the table. Returns the reason it failed, or null. */
    public static String accept(final ServerLevel level, final IColony mine, final int theirs) {
        if (mine == null) {
            return "stand in a colony";
        }
        final Standing.Offer offer = Standing.offerBetween(mine, theirs);
        if (offer == null) {
            return "nothing is on the table with colony " + theirs;
        }
        if (offer.from() == mine.getID()) {
            return "that is your own offer - they have to answer it";
        }
        final IColony them = colony(level, theirs);
        if (them == null) {
            return "colony " + theirs + " is not in this world";
        }
        if (!offer.isPeace()) {
            if (!Standing.ally(mine, theirs)) {
                return reason("com.colonies_at_war.ally.no.sworn", them.getName());
            }
            Campaigns.log(level).add(level, mine.getID(), theirs, mine.getName() + " and " + them.getName() + " are allied");
            notify(level, mine, mine.getID(), theirs, "com.colonies_at_war.ally.letter.allied", MessageUtils.MessagePriority.NORMAL, them.getName());
            notify(level, them, theirs, mine.getID(), "com.colonies_at_war.ally.letter.allied", MessageUtils.MessagePriority.NORMAL, mine.getName());
            Warfare.LOGGER.info("[war] {} and {} are allied", mine.getName(), them.getName());
            Campaigns.touch(mine);
            Campaigns.touch(them);
            return null;
        }
        if (!Standing.atWar(mine, theirs)) {
            Standing.clearOffer(mine, theirs);
            return "the war is already over";
        }
        // the terms, from the offerer's side: tribute is gold to the offerer, pay is gold from him
        final IColony offerer = them;
        final IColony acceptor = mine;
        if (TRIBUTE.equals(offer.terms()) || PAY.equals(offer.terms())) {
            final IColony payer = TRIBUTE.equals(offer.terms()) ? acceptor : offerer;
            final IColony payee = payer == acceptor ? offerer : acceptor;
            final String short_ = pay(level, payer, payee, offer.gold());
            if (short_ != null) {
                return short_;
            }
        }
        final String what = offer.describe(false);
        Standing.peace(mine, theirs, MENDED_BY_PEACE);
        Campaigns.peaceMade(level, mine.getID(), theirs);
        final int exchanged = Campaigns.exchangeCaptives(level, mine.getID(), theirs);
        if (VASSAL.equals(offer.terms())) {
            Campaigns.subjugate(level, offerer, acceptor, level.getServer().overworld().getGameTime());
        }
        final String line = mine.getName() + " accepted " + them.getName() + "'s peace: " + what
                + (exchanged > 0 ? "; " + exchanged + (exchanged == 1 ? " man exchanged" : " men exchanged") : "")
                + " - a truce for " + WarConfig.truceDays() + " days";
        Campaigns.log(level).add(level, mine.getID(), theirs, line);
        final String toMine = "Peace with " + them.getName() + ": " + what + ". A truce holds for " + WarConfig.truceDays() + " days"
                + (exchanged > 0 ? ", and the men held on both sides are home." : ".");
        final String toThem = mine.getName() + " has accepted your peace: " + offer.describe(true) + ". A truce holds for " + WarConfig.truceDays()
                + " days" + (exchanged > 0 ? ", and the men held on both sides are home." : ".");
        tell(mine, toMine, MessageUtils.MessagePriority.IMPORTANT);
        tell(them, toThem, MessageUtils.MessagePriority.IMPORTANT);
        said(level, mine.getID(), theirs, toMine, true);
        said(level, theirs, mine.getID(), toThem, true);
        Warfare.LOGGER.info("[war] {}", line);
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /** {@code /war refuse}: the offer comes off the table, and the other side is told. */
    public static String refuse(final ServerLevel level, final IColony mine, final int theirs) {
        if (mine == null) {
            return "stand in a colony";
        }
        final Standing.Offer offer = Standing.offerBetween(mine, theirs);
        if (offer == null) {
            return "nothing is on the table with colony " + theirs;
        }
        final IColony them = colony(level, theirs);
        final boolean ours = offer.from() == mine.getID();
        Standing.clearOffer(mine, theirs);
        Campaigns.log(level).add(level, mine.getID(), theirs, ours ? mine.getName() + " withdrew its offer"
                : mine.getName() + " refused " + (them == null ? "colony " + theirs : them.getName()) + "'s offer of " + offer.describe(false));
        if (!offer.isPeace()) {
            if (ours) {
                notify(level, them, theirs, mine.getID(), "com.colonies_at_war.ally.letter.withdrawn", MessageUtils.MessagePriority.IMPORTANT, mine.getName());
                Letters.write(level, mine.getID(), theirs, "com.colonies_at_war.ally.letter.you_withdrew", false, nameOf(level, theirs));
            } else {
                Standing.refused(mine, theirs);
                notify(level, them, theirs, mine.getID(), "com.colonies_at_war.ally.letter.refused", MessageUtils.MessagePriority.IMPORTANT,
                        mine.getName(), WarConfig.allyOfferCooldownHours());
                Letters.write(level, mine.getID(), theirs, "com.colonies_at_war.ally.letter.you_refused", false, nameOf(level, theirs));
            }
        } else {
            final String told = ours ? mine.getName() + " has withdrawn its offer." : mine.getName() + " has refused your offer of " + offer.describe(true) + ".";
            tell(them, told, MessageUtils.MessagePriority.IMPORTANT);
            said(level, theirs, mine.getID(), told, true);
            said(level, mine.getID(), theirs, ours ? "You withdrew your offer to " + nameOf(level, theirs) + "."
                    : "You refused " + nameOf(level, theirs) + "'s offer of " + offer.describe(false) + ".", false);
        }
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /**
     * {@code /caravan ally leave}, {@code /war break} and the table's Leave: notice to leave the
     * alliance. It holds for {@code allianceNoticeHours} more, the two still allies; then it ends by
     * itself, at peace and at nothing ({@link #allianceEnded}). The leaver may take it back
     * ({@link #stay}). Notice 0 ends it at once.
     */
    public static String breakAlliance(final ServerLevel level, final IColony mine, final int theirs) {
        if (mine == null) {
            return reason("com.colonies_at_war.ally.no.colony");
        }
        final String name = nameOf(level, theirs);
        if (!Standing.allied(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.not_allied", name);
        }
        final long running = Standing.noticeUntil(mine, theirs);
        if (running > 0) {
            return reason("com.colonies_at_war.ally.no.in_notice", name, hoursLeft(level, running));
        }
        if (!Standing.giveNotice(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.not_allied", name);
        }
        if (!Standing.allied(mine, theirs)) {
            allianceEnded(level, mine.getID(), theirs);
            return null;
        }
        final IColony them = colony(level, theirs);
        final long hours = hoursLeft(level, Standing.noticeUntil(mine, theirs));
        Campaigns.log(level).add(level, mine.getID(), theirs, mine.getName() + " gave " + name + " notice: the alliance ends in "
                + hours + (hours == 1 ? " hour" : " hours"));
        notify(level, them, theirs, mine.getID(), "com.colonies_at_war.ally.letter.notice", MessageUtils.MessagePriority.DANGER, mine.getName(), hours);
        notify(level, mine, mine.getID(), theirs, "com.colonies_at_war.ally.letter.notice_given", MessageUtils.MessagePriority.IMPORTANT,
                name, hours, theirs);
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /** {@code /caravan ally stay} and the table's Stay: the leaver takes its notice back, and the alliance holds. */
    public static String stay(final ServerLevel level, final IColony mine, final int theirs) {
        if (mine == null) {
            return reason("com.colonies_at_war.ally.no.colony");
        }
        final String name = nameOf(level, theirs);
        if (!Standing.allied(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.not_allied", name);
        }
        if (!Standing.withdrawNotice(mine, theirs)) {
            return reason("com.colonies_at_war.ally.no.not_leaving", name);
        }
        final IColony them = colony(level, theirs);
        Campaigns.log(level).add(level, mine.getID(), theirs, mine.getName() + " took back its notice: the alliance with " + name + " holds");
        notify(level, them, theirs, mine.getID(), "com.colonies_at_war.ally.letter.stays", MessageUtils.MessagePriority.IMPORTANT, mine.getName());
        notify(level, mine, mine.getID(), theirs, "com.colonies_at_war.ally.letter.you_stay", MessageUtils.MessagePriority.IMPORTANT, name);
        Campaigns.touch(mine);
        Campaigns.touch(them);
        return null;
    }

    /** The alliance between the two is over - a notice ran out, or one of 0 hours was given. Both are told. */
    public static void allianceEnded(final ServerLevel level, final int leaver, final int other) {
        final IColony a = Standing.colony(level, leaver);
        final IColony b = Standing.colony(level, other);
        final String an = nameOf(level, leaver);
        final String bn = nameOf(level, other);
        Campaigns.log(level).add(level, leaver, other, "the alliance between " + an + " and " + bn + " is over");
        notify(level, a, leaver, other, "com.colonies_at_war.ally.letter.ended", MessageUtils.MessagePriority.IMPORTANT, bn);
        notify(level, b, other, leaver, "com.colonies_at_war.ally.letter.ended", MessageUtils.MessagePriority.IMPORTANT, an);
        Campaigns.touch(a);
        Campaigns.touch(b);
    }

    /**
     * An ally was betrayed (see {@code Standing.betray}): the victim is told, at once and by letter;
     * every witness gets a letter and, if a manager is online, a message; the betrayer gets a
     * letter saying who saw it; the war log gets one line.
     *
     * @param seen          every witness and the standing it lost toward the betrayer
     * @param victimsAllies the witnesses that are the victim's allies
     */
    public static void betrayed(final ServerLevel level, final IColony betrayer, final int victim, final String why,
                                final Map<Integer, Integer> seen, final List<Integer> victimsAllies) {
        final String them = nameOf(level, victim);
        final String reason = betrayalWhy(why, false);
        notify(level, Standing.colony(level, victim), victim, betrayer.getID(), "com.colonies_at_war.betrayal.letter.victim",
                MessageUtils.MessagePriority.IMPORTANT, betrayer.getName(), betrayalWhy(why, true), WarConfig.betrayalMemoryHours());
        final List<String> names = new ArrayList<>();
        for (final Map.Entry<Integer, Integer> e : seen.entrySet()) {
            final String w = nameOf(level, e.getKey());
            names.add(w);
            notify(level, Standing.colony(level, e.getKey()), e.getKey(), betrayer.getID(),
                    victimsAllies.contains(e.getKey()) ? "com.colonies_at_war.betrayal.letter.ally_of_victim" : "com.colonies_at_war.betrayal.letter.witness",
                    MessageUtils.MessagePriority.NORMAL, betrayer.getName(), them, reason, e.getValue());
        }
        if (names.isEmpty()) {
            notify(level, betrayer, betrayer.getID(), victim, "com.colonies_at_war.betrayal.letter.betrayer_unseen",
                    MessageUtils.MessagePriority.IMPORTANT, them, betrayalWhySelf(why));
        } else {
            notify(level, betrayer, betrayer.getID(), victim, "com.colonies_at_war.betrayal.letter.betrayer",
                    MessageUtils.MessagePriority.IMPORTANT, them, betrayalWhySelf(why), String.join(", ", names));
        }
        Campaigns.log(level).add(level, betrayer.getID(), victim, betrayer.getName() + " betrayed its ally " + them + " (" + betrayalWords(why) + ")"
                + (names.isEmpty() ? " - nobody else saw it" : " - seen by " + String.join(", ", names)));
        Campaigns.touch(betrayer);
        Campaigns.touch(Standing.colony(level, victim));
    }

    /** What a betrayal was, as a word: the reasons CaW and its partner mods pass are listed here; anything else is "other". */
    private static String betrayalKind(final String why) {
        final String w = why == null ? "" : why.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (w) {
            case "convoy", "caravan", "pigeon", "eagle", "bird", "sacked",
                 "convoy-caught", "caravan-caught", "pigeon-caught", "eagle-caught" -> w;
            case "war declared" -> "war";
            default -> "other";
        };
    }

    /**
     * A betrayal's reason as a lang key for a letter: "robbed your caravan" to the victim (<code>victim</code>), "robbed
     * their caravan" to everybody else. An unknown reason gets a general line, never the raw word. A thief who was
     * caught and took nothing ("caravan-caught" and its kin) reads "was caught trying to rob your caravan".
     */
    static String betrayalWhy(final String why, final boolean victim) {
        return reason(KEY + "betrayal.why." + (victim ? "victim." : "other.") + betrayalKind(why));
    }

    /** The same for the betrayer's own letter, which says "you ...": "were caught trying to rob their caravan". */
    static String betrayalWhySelf(final String why) {
        final String kind = betrayalKind(why);
        return reason(KEY + "betrayal.why." + (kind.endsWith("-caught") ? "self." + kind : "other." + kind));
    }

    /** The same in English, for the war log. */
    private static String betrayalWords(final String why) {
        return switch (betrayalKind(why)) {
            case "convoy" -> "a convoy was robbed";
            case "caravan" -> "a caravan was robbed";
            case "pigeon" -> "a pigeon was taken";
            case "eagle" -> "an eagle was taken";
            case "bird" -> "a bird was taken";
            case "convoy-caught" -> "a thief was caught trying to rob a convoy";
            case "caravan-caught" -> "a thief was caught trying to rob a caravan";
            case "pigeon-caught" -> "a thief was caught trying to take a pigeon";
            case "eagle-caught" -> "a thief was caught trying to take an eagle";
            case "sacked" -> "the colony was sacked";
            case "war" -> "war was declared";
            default -> "faith was broken";
        };
    }

    // ------------------------------------------------------------------ gold

    /** Gold out of one warehouse into the other. Returns why it could not be paid, or null. */
    private static String pay(final ServerLevel level, final IColony payer, final IColony payee, final int gold) {
        final List<ItemStack> taken = new ArrayList<>();
        int have = 0;
        try {
            for (final IWareHouse warehouse : payer.getServerBuildingManager().getWareHouses()) {
                for (final IItemHandler handler : InventoryUtils.getItemHandlersFromProvider(warehouse)) {
                    for (int slot = 0; slot < handler.getSlots() && have < gold; slot++) {
                        if (!handler.getStackInSlot(slot).is(Items.GOLD_INGOT)) {
                            continue;
                        }
                        final ItemStack got = handler.extractItem(slot, gold - have, false);
                        if (!got.isEmpty()) {
                            taken.add(got);
                            have += got.getCount();
                        }
                    }
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[war] could not count {}'s gold: {}", payer.getName(), t.toString());
        }
        if (have < gold) {
            final IBuilding room = Campaigns.warRoom(payer);
            for (final ItemStack stack : taken) {
                Plunder.deliver(level, payer, room, List.of(stack));
            }
            return payer.getName() + " cannot pay: the terms are " + gold + " gold and its warehouse holds " + have;
        }
        final List<ItemStack> stacks = new ArrayList<>();
        for (int left = gold; left > 0; left -= 64) {
            stacks.add(new ItemStack(Items.GOLD_INGOT, Math.min(64, left)));
        }
        Plunder.deliver(level, payee, Campaigns.warRoom(payee), stacks);
        return null;
    }

    private static void tell(final IColony colony, final String text, final MessageUtils.MessagePriority priority) {
        tell(colony, Component.literal(text), priority);
    }

    private static void tell(final IColony colony, final Component text, final MessageUtils.MessagePriority priority) {
        if (colony == null) {
            return;
        }
        try {
            Actor.toManagers(colony, text, priority);
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[war] could not message {}: {}", colony.getName(), t.toString());
        }
    }

    /** A letter to the colony and the same words to its managers who are online. */
    private static void notify(final ServerLevel level, final IColony colony, final int id, final int from, final String key,
                               final MessageUtils.MessagePriority priority, final Object... args) {
        Letters.write(level, id, from, key, priority != MessageUtils.MessagePriority.NORMAL, args);
        final Object[] words = new Object[args.length];
        for (int i = 0; i < words.length; i++) {
            words[i] = Letters.word(String.valueOf(args[i]));
        }
        tell(colony, Component.translatable(key, words), priority);
    }

    /** A letter whose words are 0.3.0's English message (a peace offer, an answer), kept as it was said. */
    private static void said(final ServerLevel level, final int id, final int from, final String text, final boolean important) {
        Letters.write(level, id, from, "com.colonies_at_war.letters.said", important, text);
    }
}
