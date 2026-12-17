package me.lovkar.allygate;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Rank;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.lovkar.war.WarConfig;
import me.lovkar.war.api.WarBridge;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.Letters;
import me.lovkar.war.colony.Rights;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.wall.WallKind;
import me.lovkar.war.wall.WallPlan;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rig gate for alliances (0.4.0, C1).
 *
 * <p>Four colonies: Oakford and Millbrook 300 blocks apart, Ashgrove 900 from Millbrook and allied
 * to it, Farrow 5000 away and tied to nobody. Oakford has an owner, an officer and a friend, all
 * fake players; an operator stands in Oakford too. The gate reads a 0.3.0-shaped save, offers and
 * accepts alliances, checks who may act, gives and takes back notice and lets the notice clock end
 * an alliance (with the clock moved forward through {@code Standing.nowForTests}), has Oakford
 * betray Millbrook through {@code WarBridge.offend} and then by declaring war with the word betray,
 * and checks the letters, the refusal cooldown and a save read back. For the letters it plays logins
 * and logouts through {@code Letters.atLogin} / {@code Letters.atLogout}: a login shows only what came
 * while the player was away, each once, and a 0.4.4 save (no left marks) gives one summary line. A
 * fifth colony, Birchwood, and a few more fake players check who gets a mark when ranks change while
 * they are online.</p>
 */
@Mod("allygate")
public final class AllyGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("allygate");
    private static final String STANDING = "colonies_at_war_standing";
    private static final String LETTERS = "colonies_at_war_letters";
    private static final int SETUP = 40;
    private static final int FIRST = 80;
    private static final int LEAVE = 100;
    /** Long enough after LEAVE for the 600-tick notice clock to have run at least once. */
    private static final int AFTER_CLOCK = LEAVE + 640;
    private static final int TIMEOUT = 2400;

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private IColony ashgrove;
    private IColony farrow;
    private FakePlayer owner;
    private FakePlayer officer;
    private FakePlayer friend;
    private FakePlayer op;
    private FakePlayer farrowOwner;
    private long noticeEnds;
    private int fails;
    private int checks;
    private boolean finished;

    public AllyGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[allygate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (finished) {
            return;
        }
        tick++;
        server = e.getServer();
        try {
            if (tick == SETUP) {
                setUp();
            } else if (tick == FIRST) {
                if (oakford == null || millbrook == null || ashgrove == null || farrow == null) {
                    check("four colonies to test with", false, "setup failed");
                    finish();
                    return;
                }
                oldSave();
                offerAndAccept();
                rights();
            } else if (tick == LEAVE) {
                leave();
            } else if (tick == AFTER_CLOCK) {
                noticeRanOut();
                betrayal();
                declareOnAnAlly();
                cooldown();
                saveAndReadBack();
                letters();
                lettersManaged();
                wallTwins();
                finish();
            }
            if (!finished && tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, tick);
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[allygate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        Standing.nowForTests = -1L;
        WarConfig.allianceNeedsWarmForTests = null;
        if (op != null) {
            server.getPlayerList().deop(op.getGameProfile());
        }
        LOGGER.info("[allygate] {} checks, {} failed", checks, fails);
        LOGGER.info("[allygate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
        server.halt(false);
    }

    // ------------------------------------------------------------------ the four colonies

    private void setUp() {
        level = server.overworld();
        final BlockPos oak = surface(8, 8);
        final BlockPos mill = surface(308, 8);
        final BlockPos ash = surface(308, 908);
        final BlockPos far = surface(5008, 8);
        for (final BlockPos c : new BlockPos[] {oak, mill, ash, far}) {
            for (int cx = -2; cx <= 2; cx++) {
                for (int cz = -2; cz <= 2; cz++) {
                    level.setChunkForced((c.getX() >> 4) + cx, (c.getZ() >> 4) + cz, true);
                }
            }
        }
        owner = fake("oakford_owner", oak);
        officer = fake("oakford_officer", oak);
        friend = fake("oakford_friend", oak);
        op = fake("rig_op", oak);
        farrowOwner = fake("farrow_owner", far);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("millbrook_owner", mill), "Millbrook", "Medieval Oak");
        ashgrove = IColonyManager.getInstance().createColony(level, ash, fake("ashgrove_owner", ash), "Ashgrove", "Medieval Oak");
        farrow = IColonyManager.getInstance().createColony(level, far, farrowOwner, "Farrow", "Medieval Oak");
        check("four colonies are created", oakford != null && millbrook != null && ashgrove != null && farrow != null,
                id(oakford) + " " + id(millbrook) + " " + id(ashgrove) + " " + id(farrow));
        if (oakford == null) {
            return;
        }
        oakford.getPermissions().addPlayer(officer.getGameProfile(), oakford.getPermissions().getRankOfficer());
        oakford.getPermissions().addPlayer(friend.getGameProfile(), oakford.getPermissions().getRankFriend());
        server.getPlayerList().op(op.getGameProfile());
    }

    private static String id(final IColony c) {
        return c == null ? "none" : c.getName() + "=" + c.getID();
    }

    private BlockPos surface(final int x, final int z) {
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
    }

    private FakePlayer fake(final String name, final BlockPos at) {
        final FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    /** Run a command the way a player typing it would; the command's result, 0 when it failed or did not parse. */
    private int run(final CommandSourceStack source, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, source);
            LOGGER.info("[allygate] /{} -> {}", command, result);
            return result;
        } catch (final CommandSyntaxException e) {
            LOGGER.info("[allygate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    private int as(final FakePlayer player, final String command) {
        return run(player.createCommandSourceStack(), command);
    }

    /** An operator's console, standing at a colony's centre. */
    private int console(final IColony at, final String command) {
        return run(server.createCommandSourceStack().withLevel(level).withPosition(Vec3.atCenterOf(at.getCenter())), command);
    }

    // ------------------------------------------------------------------ 1: a 0.3.0 save

    @SuppressWarnings("unchecked")
    private static <T> T field(final Object o, final String name) throws ReflectiveOperationException {
        final Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    private void oldSave() throws ReflectiveOperationException {
        final CompoundTag tag = new CompoundTag();
        final CompoundTag pairs = new CompoundTag();
        final CompoundTag allied = new CompoundTag();
        allied.putInt("standing", 55);
        allied.putString("state", "ALLIED");
        allied.putLong("until", 0);
        allied.putString("goal", "");
        allied.putInt("lord", 0);
        allied.putInt("vassal", 0);
        allied.putLong("vassalUntil", 0);
        pairs.put("901-902", allied);
        final CompoundTag offered = new CompoundTag();
        offered.putInt("standing", 3);
        offered.putString("state", "WAR");
        offered.putLong("until", 0);
        offered.putString("goal", "plunder");
        offered.putInt("offerFrom", 901);
        offered.putString("offerKind", "peace");
        offered.putString("offerTerms", "tribute");
        offered.putInt("offerGold", 20);
        offered.putLong("offerUntil", 123456L);
        offered.putInt("lord", 0);
        offered.putInt("vassal", 0);
        offered.putLong("vassalUntil", 0);
        pairs.put("901-903", offered);
        tag.put("pairs", pairs);
        tag.putIntArray("campaign", new int[0]);
        final CompoundTag convoys = new CompoundTag();
        convoys.putLongArray("901->902", new long[] {5L, 6L});
        tag.put("convoys", convoys);

        final Standing read = Standing.FACTORY.deserializer().apply(tag, server.registryAccess());
        final Map<String, Standing.Relation> got = field(read, "pairs");
        final Map<String, List<Long>> days = field(read, "convoys");
        final Standing.Relation a = got.get("901-902");
        final Standing.Relation o = got.get("901-903");
        check("1. a 0.3.0 save: the allied pair reads ALLIED, standing 55, no notice, no betrayal, no refusal",
                a != null && a.state == Standing.State.ALLIED && a.standing == 55 && a.noticeUntil == 0 && a.noticeBy == 0
                        && a.betrayer == 0 && a.betrayedUntil == 0 && a.refusedBy == 0 && a.refusedUntil == 0,
                a == null ? "lost" : a.state + " " + a.standing + " notice " + a.noticeBy + "@" + a.noticeUntil);
        check("1. a 0.3.0 save: the offer reads the same", o != null && o.offer != null && o.offer.from() == 901
                        && "peace".equals(o.offer.kind()) && "tribute".equals(o.offer.terms()) && o.offer.gold() == 20
                        && o.offer.until() == 123456L && o.state == Standing.State.WAR,
                o == null || o.offer == null ? "lost" : o.offer.toString());
        check("1. a 0.3.0 save: the convoy days read the same", List.of(5L, 6L).equals(days.get("901->902")), days);
    }

    // ------------------------------------------------------------------ 2: offer and accept

    private void offerAndAccept() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        check("2. Oakford and Millbrook start at standing 0, at peace",
                Standing.between(oakford, mill) == 0 && Standing.state(oakford, mill) == Standing.State.PEACE
                        && Standing.mayAlly(oakford, mill), Standing.between(oakford, mill) + " " + Standing.state(oakford, mill));
        final String offered = Terms.offerAlliance(level, oakford, mill);
        final Standing.Offer offer = Standing.offerBetween(millbrook, oak);
        check("2. Oakford offers Millbrook an alliance at standing 0", offered == null && offer != null && !offer.isPeace()
                        && offer.from() == oak && offer.until() - Standing.now(level) == WarConfig.allyOfferHours() * WarConfig.HOUR,
                offered == null ? offer : Terms.text(offered).getString());
        final String accepted = Terms.accept(level, millbrook, oak);
        check("2. Millbrook accepts: allied, standing at least 40", accepted == null && Standing.allied(oakford, mill)
                        && Standing.between(millbrook, oak) >= 40 && WarBridge.allied(millbrook, oak),
                accepted == null ? Standing.state(oakford, mill) + " " + Standing.between(oakford, mill) : Terms.text(accepted).getString());

        final int ash = ashgrove.getID();
        final String a1 = Terms.offerAlliance(level, millbrook, ash);
        final String a2 = Terms.accept(level, ashgrove, mill);
        check("2. Ashgrove and Millbrook ally the same way", a1 == null && a2 == null && Standing.allied(ashgrove, mill),
                Standing.state(ashgrove, mill));

        // a pair at war: Farrow wronged by Ashgrove until tense, and Farrow declares
        Standing.offend(ashgrove, farrow.getID(), 50, "allygate");
        final boolean declared = Standing.declare(farrow, ash, "plunder");
        final String atWar = Terms.cannotOfferAlliance(farrow, ash);
        check("2. a pair at war is refused, with the reason", declared && !Standing.mayAlly(farrow, ash) && atWar != null
                        && atWar.startsWith("com.colonies_at_war.ally.no.war"),
                declared + " " + (atWar == null ? "allowed" : Terms.text(atWar).getString()));

        WarConfig.allianceNeedsWarmForTests = true;
        final String warm = Terms.cannotOfferAlliance(oakford, farrow.getID());
        final boolean may = Standing.mayAlly(oakford, farrow.getID());
        WarConfig.allianceNeedsWarmForTests = null;
        check("2. with allianceNeedsWarm on, peace at standing 0 is refused", !may && warm != null
                        && warm.startsWith("com.colonies_at_war.ally.no.warm") && Standing.mayAlly(oakford, farrow.getID()),
                warm == null ? "allowed" : Terms.text(warm).getString());
    }

    // ------------------------------------------------------------------ 3: who may act

    private void rights() {
        check("3. the owner may act for Oakford", Rights.canAct(owner, oakford), "");
        check("3. an officer may act for Oakford", Rights.canAct(officer, oakford), "");
        check("3. a friend may not act for Oakford", !Rights.canAct(friend, oakford), "may view: " + Rights.canView(friend, oakford));
        check("3. an operator standing in Oakford may act for it, not for Millbrook",
                Rights.isOp(op) && Rights.canAct(op, oakford) && !Rights.canAct(op, millbrook), Rights.isOp(op));
        check("3. 'my colony' is Oakford for the owner, nothing for the friend",
                Rights.myColony(owner) != null && Rights.myColony(owner).getID() == oakford.getID() && Rights.myColony(friend) == null, "");
        final int r = as(friend, "caravan ally offer " + farrow.getID());
        check("3. the friend's /caravan ally offer is refused and nothing changes",
                r == 0 && Standing.offerBetween(oakford, farrow.getID()) == null, r);
        final int list = as(owner, "caravan ally list");
        check("3. the owner's /caravan ally list shows Oakford's one ally", list == 1, list);
    }

    // ------------------------------------------------------------------ 4: leave, stay, and the clock

    private void leave() {
        final int mill = millbrook.getID();
        final String no = Terms.breakAlliance(level, oakford, mill);
        check("4. leave: notice is given and the two are still allied", no == null && Standing.inNotice(oakford, mill)
                        && Standing.allied(oakford, mill) && WarBridge.allied(millbrook, oakford.getID())
                        && Standing.noticeBy(millbrook, oakford.getID()) == oakford.getID()
                        && Standing.noticeUntil(oakford, mill) - Standing.now(level) == WarConfig.allianceNoticeHours() * WarConfig.HOUR,
                no == null ? Standing.noticeUntil(oakford, mill) : Terms.text(no).getString());
        final String twice = Terms.breakAlliance(level, millbrook, oakford.getID());
        final String notMine = Terms.stay(level, millbrook, oakford.getID());
        check("4. notice cannot be given twice, and only the leaver may stay",
                twice != null && notMine != null && Standing.inNotice(oakford, mill), "");
        final int stay = as(officer, "caravan ally stay " + mill);
        check("4. the officer's /caravan ally stay takes the notice back", stay == 1 && !Standing.inNotice(oakford, mill)
                && Standing.allied(oakford, mill), stay);
        final int again = as(owner, "caravan ally leave " + mill);
        noticeEnds = Standing.noticeUntil(oakford, mill);
        check("4. the owner's /caravan ally leave gives notice again", again == 1 && noticeEnds > 0, noticeEnds);
        // the clock past the notice; nobody looks at the pair until the 600-tick clock has run
        Standing.nowForTests = noticeEnds + 1;
    }

    private void noticeRanOut() throws ReflectiveOperationException {
        final Standing data = level.getDataStorage().computeIfAbsent(Standing.FACTORY, STANDING);
        final Map<String, Standing.Relation> pairs = field(data, "pairs");
        final int a = Math.min(oakford.getID(), millbrook.getID());
        final int b = Math.max(oakford.getID(), millbrook.getID());
        final Standing.Relation r = pairs.get(a + "-" + b);
        Standing.nowForTests = -1L;
        check("4. the notice clock ended the alliance by itself: peace, standing 0",
                r != null && r.state == Standing.State.PEACE && r.standing == 0 && r.noticeBy == 0,
                r == null ? "lost" : r.state + " " + r.standing);
        check("4. both have a letter saying the alliance is over",
                has(oakford, "com.colonies_at_war.ally.letter.ended") && has(millbrook, "com.colonies_at_war.ally.letter.ended"), "");
    }

    private boolean has(final IColony colony, final String key) {
        for (final Letters.Letter l : Letters.all(server, colony.getID())) {
            if (l.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 5: betrayal

    private void betrayal() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        final String o = Terms.offerAlliance(level, oakford, mill);
        final String y = Terms.accept(level, millbrook, oak);
        check("5. Oakford and Millbrook ally again", o == null && y == null && Standing.allied(oakford, mill), Standing.state(oakford, mill));
        final int ashBefore = Standing.between(ashgrove, oak);
        final int farBefore = Standing.between(farrow, oak);
        WarBridge.offend(oakford, mill, 10, "rob");
        check("5. after WarBridge.offend while allied they are no longer allied", !Standing.allied(oakford, mill)
                && !WarBridge.allied(oakford, mill), Standing.state(oakford, mill));
        check("5. Millbrook's standing to Oakford is -40 and the pair is TENSE",
                Standing.between(millbrook, oak) == -40 && Standing.state(millbrook, oak) == Standing.State.TENSE,
                Standing.between(millbrook, oak) + " " + Standing.state(millbrook, oak));
        check("5. Ashgrove, Millbrook's ally 900 away, is down 30 toward Oakford and still Millbrook's ally",
                Standing.between(ashgrove, oak) == ashBefore - 30 && Standing.allied(ashgrove, mill),
                ashBefore + " -> " + Standing.between(ashgrove, oak));
        check("5. Farrow, 5000 away and nobody's ally, is unchanged", Standing.between(farrow, oak) == farBefore,
                farBefore + " -> " + Standing.between(farrow, oak));
        final String again = Terms.cannotOfferAlliance(oakford, mill);
        check("5. a fresh Oakford offer to Millbrook is refused: untrusted", Standing.untrusted(oakford, mill)
                        && !Standing.mayAlly(oakford, mill) && again != null && again.startsWith("com.colonies_at_war.ally.no.untrusted"),
                again == null ? "allowed" : Terms.text(again).getString());
        check("5. a Millbrook offer to Oakford is allowed: forgiving is", Standing.mayAlly(millbrook, oak)
                && Terms.cannotOfferAlliance(millbrook, oak) == null && !Standing.untrusted(millbrook, oak), "");
        check("5. the victim, the witness and the betrayer have their letters",
                has(millbrook, "com.colonies_at_war.betrayal.letter.victim")
                        && has(ashgrove, "com.colonies_at_war.betrayal.letter.ally_of_victim")
                        && has(oakford, "com.colonies_at_war.betrayal.letter.betrayer")
                        && !has(farrow, "com.colonies_at_war.betrayal.letter.witness"), "");
    }

    // ------------------------------------------------------------------ 6: war on an ally

    private void declareOnAnAlly() {
        final int oak = oakford.getID();
        final int mill = millbrook.getID();
        final String o = Terms.offerAlliance(level, millbrook, oak);
        final String y = Terms.accept(level, oakford, mill);
        check("6. Millbrook forgives: allied again, the memory gone", o == null && y == null && Standing.allied(oakford, mill)
                && !Standing.untrusted(oakford, mill), Standing.state(oakford, mill));
        final int ashBefore = Standing.between(ashgrove, oak);
        final int plain = console(oakford, "war declare " + mill + " plunder");
        check("6. /war declare on an ally is refused", plain == 0 && Standing.allied(oakford, mill), plain);
        final int betray = console(oakford, "war declare " + mill + " plunder betray");
        check("6. with betray the betrayal is applied and the state is WAR", betray == 1
                        && Standing.state(oakford, mill) == Standing.State.WAR && Standing.untrusted(oakford, mill)
                        && "plunder".equals(Standing.goal(oakford, mill)) && Standing.between(ashgrove, oak) == ashBefore - 30,
                betray + " " + Standing.state(oakford, mill) + ", Ashgrove " + ashBefore + " -> " + Standing.between(ashgrove, oak));
    }

    // ------------------------------------------------------------------ 9: the refusal cooldown

    private void cooldown() {
        final int far = farrow.getID();
        final int offer = as(owner, "caravan ally offer " + far);
        final int refuse = as(farrowOwner, "caravan ally refuse " + oakford.getID());
        check("9. the owner's /caravan ally offer to Farrow is made, and Farrow's owner refuses it",
                offer == 1 && refuse == 1 && Standing.offerBetween(oakford, far) == null, offer + " " + refuse);
        final int again = as(owner, "caravan ally offer " + far);
        final long until = Standing.refusedUntil(oakford, far);
        check("9. the same offer again within 12 hours is refused", again == 0 && Standing.offerBetween(oakford, far) == null
                        && until - Standing.now(level) == WarConfig.allyOfferCooldownHours() * WarConfig.HOUR
                        && Standing.mayAlly(farrow, oakford.getID()),
                again + ", cooldown until " + until);
    }

    // ------------------------------------------------------------------ 8: save and read back

    private void saveAndReadBack() throws ReflectiveOperationException {
        // a notice running: Ashgrove leaves Millbrook
        final String no = Terms.breakAlliance(level, ashgrove, millbrook.getID());
        final Standing data = level.getDataStorage().computeIfAbsent(Standing.FACTORY, STANDING);
        final CompoundTag saved = data.save(new CompoundTag(), server.registryAccess());
        final Standing read = Standing.FACTORY.deserializer().apply(saved, server.registryAccess());
        final Map<String, Standing.Relation> before = field(data, "pairs");
        final Map<String, Standing.Relation> after = field(read, "pairs");
        final StringBuilder diff = new StringBuilder();
        for (final Map.Entry<String, Standing.Relation> e : before.entrySet()) {
            final Standing.Relation x = e.getValue();
            final Standing.Relation z = after.get(e.getKey());
            if (z == null || x.state != z.state || x.standing != z.standing || x.noticeUntil != z.noticeUntil
                    || x.noticeBy != z.noticeBy || x.betrayer != z.betrayer || x.betrayedUntil != z.betrayedUntil
                    || x.refusedBy != z.refusedBy || x.refusedUntil != z.refusedUntil) {
                diff.append(e.getKey()).append(' ');
            }
        }
        final Standing.Relation notice = after.get(key(ashgrove, millbrook));
        final Standing.Relation betrayed = after.get(key(oakford, millbrook));
        final Standing.Relation refused = after.get(key(oakford, farrow));
        check("8. save and read back: notice, betrayer and refusal keep their values", no == null && diff.isEmpty()
                        && notice != null && notice.noticeBy == ashgrove.getID() && notice.noticeUntil > 0
                        && betrayed != null && betrayed.betrayer == oakford.getID() && betrayed.betrayedUntil > 0
                        && refused != null && refused.refusedBy == farrow.getID() && refused.refusedUntil > 0,
                "changed: [" + diff + "]");

        final Letters letters = Letters.of(server);
        final CompoundTag lsaved = letters.save(new CompoundTag(), server.registryAccess());
        final CompoundTag lagain = Letters.FACTORY.deserializer().apply(lsaved, server.registryAccess())
                .save(new CompoundTag(), server.registryAccess());
        check("8. the letters save and read back the same", lsaved.equals(lagain), lsaved.getCompound("boxes").getAllKeys());
    }

    private static String key(final IColony a, final IColony b) {
        return Math.min(a.getID(), b.getID()) + "-" + Math.max(a.getID(), b.getID());
    }

    // ------------------------------------------------------------------ 7: letters

    private void letters() throws ReflectiveOperationException {
        check("7. every party has letters", Letters.count(server, oakford.getID()) > 0 && Letters.count(server, millbrook.getID()) > 0
                && Letters.count(server, ashgrove.getID()) > 0 && Letters.count(server, farrow.getID()) > 0, "");
        for (int i = 0; i < 40; i++) {
            Letters.write(level, farrow.getID(), 0, "com.colonies_at_war.letters.said", false, "letter " + i);
        }
        final List<Letters.Letter> kept = Letters.all(server, farrow.getID());
        check("7. a colony keeps at most lettersKept letters, the newest", kept.size() == WarConfig.lettersKept()
                        && "letter 39".equals(kept.get(kept.size() - 1).args().get(0)),
                kept.size() + " kept");

        // d: Farrow's owner has never logged out, so has no left mark: one summary line, no letters listed
        final List<Letters.Letter> unread = Letters.unread(farrowOwner);
        final List<Component> first = Letters.atLogin(farrowOwner);
        check("7d. no left mark: the login is one summary line with the unread count, no letter lines",
                unread.size() == WarConfig.lettersKept() && first.size() == 1
                        && Integer.valueOf(unread.size()).equals(arg(first.get(0), "com.colonies_at_war.letters.waiting", 0)),
                unread.size() + " unread, " + keys(first));
        check("7e. that login marked nothing read", unread.equals(Letters.unread(farrowOwner)), Letters.unread(farrowOwner).size());
        final List<Component> second = Letters.atLogin(farrowOwner);
        check("7d. the summary is not repeated at the next login", second.isEmpty(), keys(second));
        final List<Letters.Letter> officerUnread = Letters.unread(officer);
        final List<Component> officerLogin = Letters.atLogin(officer);
        check("7d. the officer, with no left mark either, gets one summary line for Oakford and keeps every letter unread",
                !officerUnread.isEmpty() && officerLogin.size() == 1
                        && Integer.valueOf(officerUnread.size()).equals(arg(officerLogin.get(0), "com.colonies_at_war.letters.waiting", 0))
                        && officerUnread.equals(Letters.unread(officer)),
                officerUnread.size() + " unread, " + keys(officerLogin));

        // a: letters written while the player is online (after that login) are not shown at the next login
        for (int i = 0; i < 3; i++) {
            Letters.write(level, farrow.getID(), 0, "com.colonies_at_war.letters.said", false, "online " + i);
        }
        Letters.atLogout(farrowOwner);
        final List<Component> afterOnline = Letters.atLogin(farrowOwner);
        check("7a. letters that came while the player was online are not shown at the next login", afterOnline.isEmpty(),
                keys(afterOnline));

        // b: letters written after a logout are shown at the next login, and not at the one after
        Letters.atLogout(farrowOwner);
        for (int i = 0; i < 20; i++) {
            Letters.write(level, farrow.getID(), 0, "com.colonies_at_war.letters.said", false, "away " + i);
        }
        final List<Letters.Letter> beforeAway = Letters.unread(farrowOwner);
        final List<Component> away = Letters.atLogin(farrowOwner);
        boolean inOrder = away.size() == 10;
        for (int i = 0; inOrder && i < 8; i++) {
            inOrder = ("away " + i).equals(said(away.get(1 + i)));
        }
        check("7b. after a logout the login shows the 20 new letters: a head line, the first 8 and 'and 12 more'",
                inOrder && Integer.valueOf(20).equals(arg(away.get(0), "com.colonies_at_war.letters.login", 0))
                        && Integer.valueOf(12).equals(arg(away.get(9), "com.colonies_at_war.letters.more", 0)),
                keys(away) + " first: " + (away.size() > 1 ? said(away.get(1)) : "-"));
        check("7e. that login marked nothing read either", beforeAway.equals(Letters.unread(farrowOwner)),
                beforeAway.size() + " -> " + Letters.unread(farrowOwner).size());
        final List<Component> again = Letters.atLogin(farrowOwner);
        check("7b. the login after that shows nothing", again.isEmpty(), keys(again));

        // c: a burst of 20 letters in one tick, running ahead of the clock, just before a logout
        for (int i = 0; i < 20; i++) {
            Letters.write(level, farrow.getID(), 0, "com.colonies_at_war.letters.said", false, "burst " + i);
        }
        final List<Letters.Letter> all = Letters.all(server, farrow.getID());
        final long newest = all.get(all.size() - 1).t();
        Letters.atLogout(farrowOwner);
        final List<Component> afterBurst = Letters.atLogin(farrowOwner);
        check("7c. a burst of 20 letters in one tick just before a logout is not shown at the next login",
                afterBurst.isEmpty() && newest > Standing.now(level), keys(afterBurst) + ", newest " + newest + " now " + Standing.now(level));

        lettersSaved(newest);

        check("7. a friend gets no letters: not a manager", Letters.unread(friend).isEmpty() && Letters.atLogin(friend).isEmpty(), "");
        final int read = as(farrowOwner, "caravan letters");
        check("7e. /caravan letters still lists every unread letter and marks them read", read == WarConfig.lettersKept()
                        && Letters.unread(farrowOwner).isEmpty() && Letters.atLogin(farrowOwner).isEmpty(),
                read + " shown, " + Letters.unread(farrowOwner).size() + " left unread");
        check("7. the officer still has Oakford's letters unread", !Letters.unread(officer).isEmpty(), Letters.unread(officer).size());
    }

    /** f: the left marks are saved and read back, and a 0.4.4 save, which has none, loads and gives the summary line. */
    private void lettersSaved(final long newest) {
        final String me = farrowOwner.getUUID().toString();
        final CompoundTag saved = Letters.of(server).save(new CompoundTag(), server.registryAccess());
        final CompoundTag left = saved.getCompound("boxes").getCompound(String.valueOf(farrow.getID())).getCompound("left");
        check("8f. the letters save Farrow's owner's left mark: the newest letter", left.contains(me) && left.getLong(me) == newest,
                left);
        final CompoundTag readBack = Letters.FACTORY.deserializer().apply(saved, server.registryAccess())
                .save(new CompoundTag(), server.registryAccess());
        check("8f. a save with left marks reads back the same", saved.equals(readBack), saved.getCompound("boxes").getAllKeys());

        final CompoundTag old = saved.copy();
        final CompoundTag boxes = old.getCompound("boxes");
        for (final String box : boxes.getAllKeys()) {
            boxes.getCompound(box).remove("left");
        }
        final Letters loaded = Letters.FACTORY.deserializer().apply(old, server.registryAccess());
        final CompoundTag oldBack = loaded.save(new CompoundTag(), server.registryAccess());
        final CompoundTag farBack = oldBack.getCompound("boxes").getCompound(String.valueOf(farrow.getID()));
        check("8f. a 0.4.4 save (no left marks) loads with its letters and read marks and no left marks",
                farBack.getList("letters", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == WarConfig.lettersKept() && farBack.getCompound("left").isEmpty()
                        && farBack.getCompound("read").equals(saved.getCompound("boxes").getCompound(String.valueOf(farrow.getID()))
                        .getCompound("read")),
                farBack.getList("letters", net.minecraft.nbt.Tag.TAG_COMPOUND).size() + " letters, left " + farBack.getCompound("left"));
        // the server now runs on the 0.4.4 save, as after an update and a restart
        level.getDataStorage().set(LETTERS, loaded);
        final List<Letters.Letter> unread = Letters.unread(farrowOwner);
        final List<Component> login = Letters.atLogin(farrowOwner);
        final List<Component> next = Letters.atLogin(farrowOwner);
        check("8f. after a 0.4.4 save the login is one summary line, no letter lines, and nothing the time after",
                Letters.of(server) == loaded && login.size() == 1 && !unread.isEmpty()
                        && Integer.valueOf(unread.size()).equals(arg(login.get(0), "com.colonies_at_war.letters.waiting", 0))
                        && next.isEmpty() && unread.equals(Letters.unread(farrowOwner)),
                unread.size() + " unread, " + keys(login) + " then " + keys(next));
    }

    // ------------------------------------------------------------------ 7g-7j: ranks change while online

    private static final String WAITING = "com.colonies_at_war.letters.waiting";
    private static final String WAITING_ONE = "com.colonies_at_war.letters.waiting.one";
    private static final String SAID = "com.colonies_at_war.letters.said";

    /** How many of these chat lines are summary lines ("N unread letters"). */
    private static long summaries(final List<Component> lines) {
        return lines.stream().filter(c -> c.getContents() instanceof TranslatableContents t
                && (WAITING.equals(t.getKey()) || WAITING_ONE.equals(t.getKey()))).count();
    }

    private static boolean noLetterLines(final List<Component> lines) {
        return lines.stream().noneMatch(c -> c.getContents() instanceof TranslatableContents t
                && (t.getKey().startsWith("com.colonies_at_war.letters.login") || t.getKey().equals("com.colonies_at_war.letters.line")
                || t.getKey().equals("com.colonies_at_war.letters.more")));
    }

    private boolean hasLeftMark(final IColony colony, final FakePlayer player) {
        return Letters.of(server).save(new CompoundTag(), server.registryAccess()).getCompound("boxes")
                .getCompound(String.valueOf(colony.getID())).getCompound("left").contains(player.getUUID().toString());
    }

    private void lettersManaged() {
        // g: made a manager while online (after the login), then logout and login: one summary line, then nothing
        final BlockPos pos = oakford.getCenter();
        final FakePlayer g = fake("rank_g", pos);
        check("7g. Millbrook has letters to wait for", Letters.count(server, millbrook.getID()) > 0, Letters.count(server, millbrook.getID()));
        final List<Component> gFirst = Letters.atLogin(g);
        millbrook.getPermissions().addPlayer(g.getGameProfile(), millbrook.getPermissions().getRankOfficer());
        check("7g. a player made a manager while online has no letters at that login, and no left mark in the box",
                gFirst.isEmpty() && !hasLeftMark(millbrook, g), keys(gFirst));
        final List<Letters.Letter> gUnread = Letters.unread(g);
        Letters.atLogout(g);
        check("7g. the logout does not create a left mark in a colony they had none in", !hasLeftMark(millbrook, g), "");
        final List<Component> gLogin = Letters.atLogin(g);
        final List<Component> gNext = Letters.atLogin(g);
        check("7g. the next login is exactly one summary line for it, with the unread count and no letter lines",
                !gUnread.isEmpty() && gLogin.size() == 1 && summaries(gLogin) == 1 && noLetterLines(gLogin)
                        && Integer.valueOf(gUnread.size()).equals(arg(gLogin.get(0), WAITING, 0)) && gUnread.equals(Letters.unread(g)),
                gUnread.size() + " unread, " + keys(gLogin));
        check("7g. and nothing for it at the login after", gNext.isEmpty(), keys(gNext));

        // h: demoted while online, logout, promoted again, login: the summary line, not a list
        final FakePlayer h = fake("rank_h", pos);
        ashgrove.getPermissions().addPlayer(h.getGameProfile(), ashgrove.getPermissions().getRankOfficer());
        final List<Component> hFirst = Letters.atLogin(h);
        check("7h. an officer's first login is one summary line and leaves a left mark in Ashgrove's box",
                summaries(hFirst) == 1 && hFirst.size() == 1 && hasLeftMark(ashgrove, h), keys(hFirst));
        ashgrove.getPermissions().setPlayerRank(h.getUUID(), ashgrove.getPermissions().getRankNeutral(), level);
        for (int i = 0; i < 3; i++) {
            Letters.write(level, ashgrove.getID(), 0, SAID, false, "while demoted " + i);
        }
        Letters.atLogout(h);
        check("7h. the logout drops the left mark of a colony they no longer manage", !hasLeftMark(ashgrove, h), "");
        ashgrove.getPermissions().setPlayerRank(h.getUUID(), ashgrove.getPermissions().getRankOfficer(), level);
        final List<Letters.Letter> hUnread = Letters.unread(h);
        final List<Component> hLogin = Letters.atLogin(h);
        check("7h. promoted again, the login is the summary line, not a list of the letters newer than the old mark",
                hUnread.size() > 3 && hLogin.size() == 1 && summaries(hLogin) == 1 && noLetterLines(hLogin)
                        && Integer.valueOf(hUnread.size()).equals(arg(hLogin.get(0), WAITING, 0)),
                hUnread.size() + " unread, " + keys(hLogin));
        // the same when it is the login that finds the stale mark (demoted, no logout in between)
        ashgrove.getPermissions().setPlayerRank(h.getUUID(), ashgrove.getPermissions().getRankNeutral(), level);
        Letters.atLogin(h);
        check("7h. a login also drops the left mark of a colony they no longer manage", !hasLeftMark(ashgrove, h), "");
        ashgrove.getPermissions().setPlayerRank(h.getUUID(), ashgrove.getPermissions().getRankOfficer(), level);

        // i: the two summary lines carry their English text as the fallback for a 0.4.4 client
        final FakePlayer one = fake("rank_one", pos);
        ashgrove.getPermissions().addPlayer(one.getGameProfile(), ashgrove.getPermissions().getRankOfficer());
        Letters.markRead(server, ashgrove.getID(), one.getUUID());
        Letters.write(level, ashgrove.getID(), 0, SAID, false, "the only unread one");
        final List<Component> oneLogin = Letters.atLogin(one);
        final FakePlayer manyP = fake("rank_many", pos);
        final List<Component> manyLogin = Letters.atLogin(manyP);      // not a manager anywhere: nothing
        ashgrove.getPermissions().addPlayer(manyP.getGameProfile(), ashgrove.getPermissions().getRankOfficer());
        final List<Component> many = Letters.atLogin(manyP);
        final com.google.gson.JsonObject lang = lang();
        boolean manyOk = false;
        String manyText = "-";
        if (many.size() == 1 && many.get(0).getContents() instanceof TranslatableContents t) {
            final int n = Letters.unread(manyP).size();
            final String fallback = lang.get(WAITING).getAsString();
            manyText = many.get(0).getString();
            manyOk = WAITING.equals(t.getKey()) && fallback.equals(t.getFallback()) && fallback.contains("%s")
                    && manyText.equals(String.format(fallback, n)) && manyText.contains(String.valueOf(n)) && n > 1;
        }
        boolean oneOk = false;
        String oneText = "-";
        if (oneLogin.size() == 1 && oneLogin.get(0).getContents() instanceof TranslatableContents t) {
            final String fallback = lang.get(WAITING_ONE).getAsString();
            oneText = oneLogin.get(0).getString();
            oneOk = WAITING_ONE.equals(t.getKey()) && fallback.equals(t.getFallback()) && oneText.equals(fallback);
        }
        check("7i. the 'waiting' summary line has the en_us.json text as its fallback and reads with the number",
                manyLogin.isEmpty() && manyOk, manyText + " / " + keys(many));
        check("7i. the 'waiting.one' summary line has the en_us.json text as its fallback", oneOk, oneText + " / " + keys(oneLogin));

        // j: an empty-box colony managed at login: a letter written after the logout is listed, not summarised
        final BlockPos birchAt = surface(608, 8);
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                level.setChunkForced((birchAt.getX() >> 4) + cx, (birchAt.getZ() >> 4) + cz, true);
            }
        }
        final FakePlayer birchOwner = fake("birch_owner", birchAt);
        final IColony birch = IColonyManager.getInstance().createColony(level, birchAt, birchOwner, "Birchwood", "Medieval Oak");
        check("7j. a fifth colony with no letters is created", birch != null && Letters.count(server, birch.getID()) == 0, id(birch));
        if (birch == null) {
            return;
        }
        final List<Component> jFirst = Letters.atLogin(birchOwner);
        check("7j. the login to an empty box shows nothing and leaves a left mark", jFirst.isEmpty() && hasLeftMark(birch, birchOwner), keys(jFirst));
        Letters.atLogout(birchOwner);
        Letters.write(level, birch.getID(), 0, SAID, false, "after the logout");
        final List<Component> jLogin = Letters.atLogin(birchOwner);
        check("7j. a letter written after the logout is listed at the next login, not summarised",
                jLogin.size() == 2 && summaries(jLogin) == 0 && "after the logout".equals(said(jLogin.get(1)))
                        && Integer.valueOf(1).equals(arg(jLogin.get(0), "com.colonies_at_war.letters.login.one", 0)),
                keys(jLogin));
        check("7j. and not again at the login after", Letters.atLogin(birchOwner).isEmpty(), "");
    }

    /** en_us.json as the jar ships it. */
    private static com.google.gson.JsonObject lang() {
        try (java.io.Reader in = new InputStreamReader(Letters.class.getResourceAsStream("/assets/colonies_at_war/lang/en_us.json"),
                StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        } catch (final Exception e) {
            throw new IllegalStateException("en_us.json is not in the jar", e);
        }
    }

    /** The lang keys of some chat lines, for the log. */
    private static List<String> keys(final List<Component> lines) {
        return lines.stream().map(c -> c.getContents() instanceof TranslatableContents t ? t.getKey() : c.getString()).toList();
    }

    /** Argument {@code i} of a line with this lang key, or null. */
    private static Object arg(final Component line, final String key, final int i) {
        return line.getContents() instanceof TranslatableContents t && key.equals(t.getKey()) && t.getArgs().length > i
                ? t.getArgs()[i] : null;
    }

    /** What a "[colony] letter" line of a {@code letters.said} letter says, or null. */
    private static String said(final Component line) {
        final Object letter = arg(line, "com.colonies_at_war.letters.line", 1);
        return letter instanceof Component c ? String.valueOf(arg(c, "com.colonies_at_war.letters.said", 0)) : null;
    }

    // ------------------------------------------------------------------ 10: the wall panel's twins

    /**
     * Every window verb has a command twin (tools/twins.json); the wall panel's three per-piece and
     * repair buttons are typed here. Gaps are planned so nothing is ordered from a blueprint.
     */
    private void wallTwins() {
        final WallPlan plan = WallPlan.of(level);
        final int id = oakford.getID();
        final BlockPos c = oakford.getCenter();
        final BlockPos a = c.offset(20, 0, 0);
        final BlockPos b = c.offset(-20, 0, 0);
        plan.add(id, new WallPlan.Piece(a, WallKind.GAP, Direction.NORTH, 1));
        plan.add(id, new WallPlan.Piece(b, WallKind.GAP, Direction.NORTH, 1));
        final String at = a.getX() + " " + a.getY() + " " + a.getZ();
        final int raised = console(oakford, "war raise 3 at " + at);
        final WallPlan.Piece pa = plan.at(id, a);
        final WallPlan.Piece pb = plan.at(id, b);
        check("10. /war raise <level> at <piece> raises that piece only", raised == 1 && pa != null && pa.wanted() == 3
                        && pb != null && pb.wanted() == 1,
                raised + ", wanted " + (pa == null ? "-" : pa.wanted()) + " / " + (pb == null ? "-" : pb.wanted()));
        final int repair = console(oakford, "war repair");
        check("10. /war repair runs for the colony stood in", repair == 1, repair);
        final int forgot = console(oakford, "war forget at " + at);
        final int again = console(oakford, "war forget at " + at);
        check("10. /war forget at <piece> drops that piece only, and a second time finds nothing", forgot == 1 && again == 0
                        && plan.at(id, a) == null && plan.at(id, b) != null,
                forgot + " " + again);
        plan.forget(id, b);
    }
}
