package me.lovkar.mantlegate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import com.mojang.math.Transformation;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.MantleWagon;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanLookModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.item.WagonItem;
import me.lovkar.war.network.CaravanActionMessage;
import me.lovkar.war.supporters.Supporters;
import me.lovkar.war.supporters.WagonStyles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Rig gate for the Mantle wagon (0.4.1, W6), the supporter look that moves. No network: the supporter list is a listing the probe
 * makes itself, of a made-up salt and the hash of the test owner's UUID; no player is near, so the particles are counted where the
 * server would send them.
 *
 * <p>First the rules, asked straight of the server: a Waker is refused the Mantle look (with a reason), a Colossus and a Titan may
 * choose it, by the window's verb and by {@code /caravan wagon mantle}; the particle types are registered; a game without the mod
 * is sent mint dust; a wrong {@code caravanWagonEffects} reads as {@code all}; the dedicated server never loaded the client's
 * particle provider. Then real caravans, each watched every tick while it leaves:</p>
 * <ul>
 * <li>level 5, {@code all}: the wagon display wears the body (custom model data 352); fourteen part displays ride on it, each
 * showing its own part, facing its way, the glow and the eyes at full brightness; the eyes blink, the left one first; a tentacle
 * sways (its transformation changes); the reaching tentacle reaches out, longer, and holds a while; the eyes show on a screen; the
 * wheels turn while it rolls; particles are sent, never more than six in a second; the reach clicks;</li>
 * <li>level 5, {@code calm}: the parts and their motion, no particle and no sound;</li>
 * <li>level 5, {@code off}: the still model (350 or 351), no part at all;</li>
 * <li>level 2, {@code all}, a Titan: six parts (no glow, no reach), the body 322;</li>
 * <li>a lapsed supporter whose choice is kept: B Merchant, no part.</li>
 * </ul>
 * <p>After each, once the caravan is on the road, no part and no rig is left. Last the strays: a part marked for no wagon of this
 * run is taken away by the slow pass, and one that arrives marked is refused at the door.</p>
 */
@Mod("mantlegate")
public final class MantleGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("mantlegate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 120;
    private static final int TIMEOUT = 16000;
    private static final int LEAVING_WAIT = 3300;
    private static final int EARLY = 240;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};
    private static final String SALT = "mantlegate-salt";

    /** One caravan: the owner's rank, the effects setting, the post's level, the look it must wear, whether to send it off early. */
    private record Scenario(String name, int rank, String effects, int level, int wears, boolean early) {
    }

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("level 5, effects all", 2, "all", 5, 3, false),
            new Scenario("level 5, effects calm", 2, "calm", 5, 3, true),
            new Scenario("level 5, effects off", 2, "off", 5, 3, true),
            new Scenario("level 2, effects all, a Titan", 3, "all", 2, 3, true),
            new Scenario("a lapsed supporter whose choice Mantle is kept", 0, "all", 5, 0, true));

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost post;
    private IBuilding store;
    private final List<long[]> forced = new ArrayList<>();
    private final Map<Integer, Runnable> later = new TreeMap<>();
    private boolean animalsWere;
    private int fails;
    private int checks;
    private boolean finished;

    private int index = -1;
    private Scenario sc;
    private Caravans.Trip trip;
    private int sentAt;
    private boolean waitingHome;
    private Obs obs;

    /** What one caravan showed while it left. */
    private static final class Obs {
        final Set<UUID> displays = new HashSet<>();
        final Set<Integer> models = new TreeSet<>();
        final Set<Integer> partCmds = new TreeSet<>();
        final Set<UUID> parts = new HashSet<>();
        int samples;
        int maxParts;
        int notRiding;
        int farFromWagon;
        int wrongYaw;
        int wrongBright;
        float minEye = 1f;
        int leftShutAt = -1;
        int rightShutAt = -1;
        boolean leftWasShut;
        boolean rightWasShut;
        final Set<String> sways = new HashSet<>();
        float maxReach = 1f;
        float maxReachTurn;
        int heldTicks;
        float maxScreenEyes;
        int wheelChanges;
        String lastWheel;
        double travelled;
        double lastX = Double.NaN;
        double lastZ;
        int markedSeen;
    }

    public MantleGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[mantlegate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private long now() {
        return server.overworld().getGameTime();
    }

    private void in(final int ticks, final Runnable step) {
        later.put(tick + ticks, step);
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
            } else if (tick == HIRE) {
                if (post == null || store == null) {
                    check("the colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
            } else if (tick == RUN) {
                rules();
                next();
            } else if (tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "tick " + tick + ", scenario " + (sc == null ? "-" : sc.name));
                finish();
                return;
            }
            watch();
            final Runnable step = later.remove(tick);
            if (step != null) {
                step.run();
            }
        } catch (final Throwable t) {
            LOGGER.error("[mantlegate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.supporterLooksForTests = null;
            WarConfig.caravanWagonEffectsForTests = null;
            Supporters.listingForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Caravans.roadsForTests = null;
            animals(animalsWere);
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[mantlegate] {} checks, {} failed", checks, fails);
            LOGGER.info("[mantlegate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        animalsWere = server.isSpawningAnimals();
        final boolean on = animals(true);
        force(OAK);
        force(MILL);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        owner = fake("oakford_owner", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("millbrook_owner", mill), "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null || !on) {
            check("two colonies are created and animals can be turned on", false, oakford + " " + millbrook + " animals " + on);
            return;
        }
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block warehouse = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutwarehouse"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        final IBuilding built = hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1);
        post = built instanceof BuildingCaravanPost p ? p : null;
        store = hut(millbrook, mill.offset(-10, 0, 0), warehouse, 1);
        WarConfig.allianceNeedsWarmForTests = false;
        Caravans.roadsForTests = 0.0;
        Terms.offerAlliance(level, oakford, millbrook.getID());
        Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[mantlegate] Oakford and Millbrook ally: {}", Standing.allied(oakford, millbrook.getID()));
    }

    private void hire() {
        final WorkerBuildingModule module = post.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, post.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        check("a carter is hired into the post", ok && Caravans.freeCarters(level, oakford, post).size() == 1, ok);
    }

    // ------------------------------------------------------------------ the rules

    private static Supporters.Listing listing(final UUID who, final int rank) {
        return rank <= 0 ? new Supporters.Listing(SALT, Map.of()) : new Supporters.Listing(SALT, Map.of(Supporters.hash(SALT, who), rank));
    }

    private CaravanActionMessage.Answer ask(final int style) {
        CaravanActionMessage.resetRateForTests();
        return CaravanActionMessage.act(owner, post.getPosition(), CaravanActionMessage.WAGON_STYLE, 0, "", style);
    }

    private void rules() {
        post.setBuildingLevel(5);
        final UUID ownerId = owner.getUUID();
        final CaravanLookModule module = CaravanLookModule.of(post);
        if (module == null) {
            check("the post has a Wagon tab", false, "no module");
            return;
        }
        WarConfig.supporterLooksForTests = true;
        final WagonStyles.Style mantle = WagonStyles.of(MantleWagon.STYLE);
        check("the look table has a fourth row, Mantle, from Colossus (rank 2)",
                WagonStyles.TABLE.size() == 4 && mantle != null && mantle.id() == 3 && "mantle".equals(mantle.key()) && mantle.rank() == 2, WagonStyles.TABLE);

        Supporters.listingForTests = listing(ownerId, 1);
        final CaravanActionMessage.Answer waker = ask(3);
        check("a Waker's request for the Mantle look is refused, with a reason, and the choice stays",
                !waker.ok() && !waker.text().getString().isEmpty() && module.chosen() == 0 && !WagonStyles.unlocked(ownerId, 3), waker.text().getString());
        CaravanActionMessage.resetRateForTests();
        check("/caravan wagon mantle is refused for a Waker's colony too", as(owner, "caravan wagon mantle") == 0 && module.chosen() == 0, module.chosen());

        Supporters.listingForTests = listing(ownerId, 2);
        final CaravanActionMessage.Answer colossus = ask(3);
        check("a Colossus may choose the Mantle look, and the post then wears it",
                colossus.ok() && module.chosen() == 3 && CaravanLookModule.styleOf(post) == 3, colossus.text().getString());
        ask(0);
        CaravanActionMessage.resetRateForTests();
        check("and so by /caravan wagon mantle", as(owner, "caravan wagon mantle") > 0 && module.chosen() == 3, module.chosen());

        Supporters.listingForTests = listing(ownerId, 3);
        ask(0);
        final CaravanActionMessage.Answer titan = ask(3);
        check("a Titan may choose it too", titan.ok() && module.chosen() == 3, titan.text().getString());
        Supporters.listingForTests = listing(ownerId, 1);
        check("a Colossus who lapses to Waker keeps the choice and the wagon is B", CaravanLookModule.styleOf(post) == 0 && module.chosen() == 3,
                CaravanLookModule.styleOf(post));

        // the particles
        final boolean registered = BuiltInRegistries.PARTICLE_TYPE.containsKey(id("mantle_mote"))
                && BuiltInRegistries.PARTICLE_TYPE.containsKey(id("mantle_glyph")) && BuiltInRegistries.PARTICLE_TYPE.containsKey(id("mantle_signal"));
        check("the three particle types are registered", registered, "");
        check("a game with the mod is sent the mod's own particles, a vanilla spark is vanilla",
                MantleWagon.particleFor(MantleWagon.MOTE, true) == Warfare.MANTLE_MOTE.get()
                        && MantleWagon.particleFor(MantleWagon.GLYPH, true) == Warfare.MANTLE_GLYPH.get()
                        && MantleWagon.particleFor(MantleWagon.SIGNAL, true) == Warfare.MANTLE_SIGNAL.get()
                        && MantleWagon.particleFor(MantleWagon.SPARK, true) == ParticleTypes.ELECTRIC_SPARK, "");
        check("a game without the mod is sent mint dust instead",
                MantleWagon.particleFor(MantleWagon.MOTE, false) instanceof DustParticleOptions
                        && MantleWagon.particleFor(MantleWagon.GLYPH, false) instanceof DustParticleOptions
                        && MantleWagon.particleFor(MantleWagon.SIGNAL, false) instanceof DustParticleOptions, "");
        WarConfig.caravanWagonEffectsForTests = "loud";
        final String wrong = WarConfig.caravanWagonEffects();
        WarConfig.caravanWagonEffectsForTests = null;
        check("a wrong caravanWagonEffects reads as all, and the default is all", "all".equals(wrong) && "all".equals(WarConfig.caravanWagonEffects()),
                wrong + " / " + WarConfig.caravanWagonEffects());
        check("the dedicated server never loaded the client's particle provider", System.getProperty(MantleWagon.CLIENT_MARK) == null,
                System.getProperty(MantleWagon.CLIENT_MARK));
        check("the parts' mark is its own", !MantleWagon.TAG.equals(CaravanWagon.TAG), MantleWagon.TAG);
    }

    private static ResourceLocation id(final String path) {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, path);
    }

    // ------------------------------------------------------------------ one caravan after another

    private void next() {
        index++;
        if (index >= SCENARIOS.size()) {
            strays();
            finish();
            return;
        }
        sc = SCENARIOS.get(index);
        obs = new Obs();
        waitingHome = false;
        post.setBuildingLevel(sc.level);
        WarConfig.supporterLooksForTests = true;
        // the choice is made as the tab would make it, by a Colossus; then the world is as the scenario says
        Supporters.listingForTests = listing(owner.getUUID(), 2);
        CaravanLookModule.choose(post, 3);
        Supporters.listingForTests = listing(owner.getUUID(), sc.rank);
        WarConfig.caravanWagonEffectsForTests = sc.effects;
        MantleWagon.resetCountsForTests();
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 16));
        final String line = CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        trip = sent.trip();
        sentAt = tick;
        if (trip == null) {
            check(sc.name + ": the caravan is sent", false, line + " / " + Terms.text(sent.reason()).getString());
            finish();
            return;
        }
        LOGGER.info("[mantlegate] {}: caravan {} sent, post wears {}", sc.name, trip.id, CaravanLookModule.styleOf(post));
    }

    private void watch() {
        if (trip == null || waitingHome) {
            return;
        }
        if (Caravans.LEAVING.equals(trip.phase)) {
            sample();
            final int age = tick - sentAt;
            if (sc.early && age >= EARLY && obs.samples >= 40) {
                Caravans.markReady(trip.id);
                Caravans.of(server).tick(server, now());
            } else if (age > LEAVING_WAIT) {
                check(sc.name + ": the caravan left in time", false, "still leaving after " + age + " ticks");
                judge();
            }
            return;
        }
        judge();
    }

    private static String key(final Quaternionf q) {
        return Math.round(q.x * 1000) + "," + Math.round(q.y * 1000) + "," + Math.round(q.z * 1000) + "," + Math.round(q.w * 1000);
    }

    private void sample() {
        final Display.ItemDisplay wagon = CaravanWagon.displayFor(level, trip.id);
        obs.samples++;
        if (wagon == null) {
            return;
        }
        obs.displays.add(wagon.getUUID());
        final ItemStack shown = wagon.getSlot(0).get();
        obs.models.add(shown.is(Warfare.WAGON.get()) ? WagonItem.cmdOf(shown) : -1);
        if (!Double.isNaN(obs.lastX)) {
            obs.travelled += Math.hypot(wagon.getX() - obs.lastX, wagon.getZ() - obs.lastZ);
        }
        obs.lastX = wagon.getX();
        obs.lastZ = wagon.getZ();
        final List<? extends Display.ItemDisplay> marked = level.getEntities(EntityType.ITEM_DISPLAY, MantleWagon::marked);
        obs.markedSeen = Math.max(obs.markedSeen, marked.size());
        int riding = 0;
        boolean leftShut = false;
        boolean rightShut = false;
        for (final Entity rider : wagon.getPassengers()) {
            if (!(rider instanceof Display.ItemDisplay part) || !MantleWagon.marked(part)) {
                continue;
            }
            riding++;
            obs.parts.add(part.getUUID());
            final int which = MantleWagon.partOf(part);
            obs.partCmds.add(WagonItem.cmdOf(part.getSlot(0).get()));
            if (part.distanceTo(wagon) > 0.6) {
                obs.farFromWagon++;
            }
            if (Math.abs(Mth.wrapDegrees(part.getYRot() - wagon.getYRot())) > 1.0f) {
                obs.wrongYaw++;
            }
            final int light = MantleWagon.brightnessOf(part);
            if (MantleWagon.brightPart(which) ? light != 15 : light != -1) {
                obs.wrongBright++;
            }
            final Transformation t = MantleWagon.transformationOf(part);
            if (t == null) {
                continue;
            }
            if (which == MantleWagon.EYE || which == MantleWagon.EYE_RIGHT) {
                final float sy = t.getScale().y / Math.max(1e-3f, t.getScale().x);
                obs.minEye = Math.min(obs.minEye, sy);
                if (which == MantleWagon.EYE) {
                    leftShut = sy < 0.5f;
                } else {
                    rightShut = sy < 0.5f;
                }
            } else if (which == MantleWagon.SWAYING) {
                obs.sways.add(key(t.getLeftRotation()));
            } else if (which == MantleWagon.REACHING) {
                final float s = t.getScale().x;
                obs.maxReach = Math.max(obs.maxReach, s);
                final float turn = (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(t.getLeftRotation().w))));
                obs.maxReachTurn = Math.max(obs.maxReachTurn, turn);
                if (s >= 1.29f) {
                    obs.heldTicks++;
                }
            } else if (which == MantleWagon.SCREEN_EYES_LEFT || which == MantleWagon.SCREEN_EYES_RIGHT) {
                obs.maxScreenEyes = Math.max(obs.maxScreenEyes, t.getScale().x);
            } else if (which == MantleWagon.WHEEL) {
                final String k = key(t.getLeftRotation());
                if (obs.lastWheel != null && !obs.lastWheel.equals(k)) {
                    obs.wheelChanges++;
                }
                obs.lastWheel = k;
            }
        }
        // the first blink of each eye, by tick: the left shuts first
        if (leftShut && !obs.leftWasShut && obs.leftShutAt < 0) {
            obs.leftShutAt = tick;
        }
        if (rightShut && !obs.rightWasShut && obs.rightShutAt < 0) {
            obs.rightShutAt = tick;
        }
        obs.leftWasShut = leftShut;
        obs.rightWasShut = rightShut;
        obs.maxParts = Math.max(obs.maxParts, riding);
        if (riding != marked.size()) {
            obs.notRiding++;
        }
    }

    private void judge() {
        waitingHome = true;
        final Obs o = obs;
        final String n = sc.name;
        final boolean mantle = sc.wears == MantleWagon.STYLE;
        final boolean moves = mantle && !"off".equals(sc.effects);
        LOGGER.info("[mantlegate] {}: {} samples, models {}, parts {}, part cmds {}, eye {}, sways {}, reach {} / {} deg / held {}, screen eyes {},"
                        + " wheel changes {}, travelled {}, particles {}, busiest {}, sounds {}", n, o.samples, o.models, o.maxParts, o.partCmds,
                o.minEye, o.sways.size(), o.maxReach, o.maxReachTurn, o.heldTicks, o.maxScreenEyes, o.wheelChanges, Math.round(o.travelled),
                MantleWagon.particlesSent(), MantleWagon.busiestSecond(), MantleWagon.soundsPlayed());
        if (moves) {
            final int body = WagonItem.cmd(3, sc.level, MantleWagon.BODY);
            final int parts = MantleWagon.partsAt(sc.level);
            check(n + ": one wagon display, wearing the Mantle body (custom model data " + body + ")",
                    o.displays.size() == 1 && o.models.size() == 1 && o.models.contains(body), o.displays.size() + " display(s), models " + o.models);
            // every part of this level; the eyes, two tentacles and the wheels at every level, the glow from 3, the tip from 4,
            // the screen eyes at 5 (the wheels come in pairs, so fewer kinds than parts)
            final Set<Integer> want = new TreeSet<>(List.of(MantleWagon.EYE, MantleWagon.EYE_RIGHT, MantleWagon.SWAYING, MantleWagon.REACHING, MantleWagon.WHEEL));
            if (sc.level >= 3) {
                want.add(MantleWagon.GLOWING);
            }
            if (sc.level >= 4) {
                want.add(MantleWagon.TIP);
            }
            if (sc.level >= 5) {
                want.add(MantleWagon.SCREEN_EYES_LEFT);
                want.add(MantleWagon.SCREEN_EYES_RIGHT);
            }
            final Set<Integer> got = new TreeSet<>();
            boolean ofLevel = true;
            for (final int c : o.partCmds) {
                ofLevel &= c / 100 == 30 + sc.level;
                got.add(c % 100);
            }
            check(n + ": " + parts + " part displays ride on it, each showing a part of this level",
                    o.maxParts == parts && o.parts.size() == parts && ofLevel && got.containsAll(want) && o.notRiding == 0 && o.markedSeen == parts,
                    o.maxParts + " riding, " + o.parts.size() + " seen, cmds " + o.partCmds + ", not riding in " + o.notRiding + " samples");
            check(n + ": the parts are where the wagon is and face its way", o.farFromWagon == 0 && o.wrongYaw == 0,
                    o.farFromWagon + " far, " + o.wrongYaw + " turned wrong");
            check(n + ": the glow, the eyes, the screen eyes and the reaching tip are at full brightness, the rest lit by the world",
                    o.wrongBright == 0 && MantleWagon.brightPart(MantleWagon.TIP) && !MantleWagon.brightPart(MantleWagon.REACHING), o.wrongBright);
            check(n + ": the eyes blink, the left one first", o.minEye < 0.5f && o.leftShutAt > 0 && o.rightShutAt > o.leftShutAt,
                    "eye height down to " + o.minEye + ", left at " + o.leftShutAt + ", right at " + o.rightShutAt);
            check(n + ": a tentacle sways (its turn changes over time)", o.sways.size() >= 3, o.sways.size() + " poses");
            check(n + ": the wheels turn while it rolls", o.travelled > 8 && o.wheelChanges >= 3, Math.round(o.travelled) + " blocks, " + o.wheelChanges + " turns");
            if (sc.level >= 4 && !sc.early) {
                check(n + ": the reaching tentacle reaches out (turned more than 60 degrees), longer (1.3), and holds a while (30 ticks or more)",
                        o.maxReachTurn > 60f && o.maxReach >= 1.29f && o.heldTicks >= 30,
                        "turn " + Math.round(o.maxReachTurn) + ", length " + o.maxReach + ", held " + o.heldTicks);
            }
            if (sc.level < 4) {
                check(n + ": no tentacle reaches at this level", o.maxReach <= 1.01f, o.maxReach);
            }
            if (sc.level == 5 && !sc.early) {
                check(n + ": the eyes show on a screen", o.maxScreenEyes > 0.9f, o.maxScreenEyes);
            }
            if ("all".equals(sc.effects)) {
                check(n + ": particles rise, never more than " + 6 + " in a second", MantleWagon.particlesSent() > 0 && MantleWagon.busiestSecond() <= 6,
                        MantleWagon.particlesSent() + " sent, busiest second " + MantleWagon.busiestSecond());
                if (sc.level >= 4 && !sc.early) {
                    check(n + ": the reach clicks", MantleWagon.soundsPlayed() > 0, MantleWagon.soundsPlayed());
                }
            } else {
                check(n + ": calm sends no particle and no sound", MantleWagon.particlesSent() == 0 && MantleWagon.soundsPlayed() == 0,
                        MantleWagon.particlesSent() + " particles, " + MantleWagon.soundsPlayed() + " sounds");
            }
        } else {
            final int base = WagonItem.cmd(sc.wears, sc.level, 0);
            check(n + ": one wagon display with the still model (" + base + " or " + (base + 1) + ")",
                    o.displays.size() == 1 && !o.models.isEmpty() && o.models.stream().allMatch(m -> m == base || m == base + 1),
                    o.displays.size() + " display(s), models " + o.models);
            check(n + ": no part at all, and nothing sent", o.markedSeen == 0 && o.maxParts == 0 && MantleWagon.active() == 0
                    && MantleWagon.particlesSent() == 0, o.markedSeen + " marked, " + MantleWagon.particlesSent() + " particles");
        }
        // on the road: all gone
        final long id = trip.id;
        if (Caravans.LEAVING.equals(trip.phase)) {
            Caravans.markReady(id);
            Caravans.of(server).tick(server, now());
        }
        final int left = level.getEntities(EntityType.ITEM_DISPLAY, MantleWagon::marked).size();
        boolean anyPart = false;
        for (final UUID u : o.parts) {
            anyPart |= level.getEntity(u) != null;
        }
        check(n + ": on the road the wagon and every part are gone", !Caravans.LEAVING.equals(trip.phase) && CaravanWagon.displayFor(level, id) == null
                && left == 0 && !anyPart && MantleWagon.active() == 0, "phase " + trip.phase + ", parts left " + left + ", rigs " + MantleWagon.active());
        final Caravans data = Caravans.of(server);
        trip.arrive = now();
        trip.home = now() + 200_000L;
        data.tick(server, now());
        trip.home = now();
        data.tick(server, now());
        in(5, this::homeAgain);
    }

    private void homeAgain() {
        if (Caravans.freeCarters(level, oakford, post).isEmpty() && tick < TIMEOUT - 400) {
            in(20, this::homeAgain);
            return;
        }
        trip = null;
        next();
    }

    // ------------------------------------------------------------------ strays

    private void strays() {
        WarConfig.caravanWagonEffectsForTests = null;
        final BlockPos at = post.getPosition().offset(4, 1, -4);
        final long nobody = Caravans.FIRST_ID + 9_999_999L;
        final Display.ItemDisplay late = EntityType.ITEM_DISPLAY.create(level);
        late.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final boolean joined = level.addFreshEntity(late);
        late.getPersistentData().putLong(MantleWagon.TAG, nobody);
        Caravans.of(server).slowPass(server);
        check("a part marked for no wagon of this run is taken away by the slow pass", joined && late.isRemoved(), "removed " + late.isRemoved());
        final Display.ItemDisplay early = EntityType.ITEM_DISPLAY.create(level);
        early.moveTo(at.getX() + 2.5, at.getY(), at.getZ() + 0.5);
        early.getPersistentData().putLong(MantleWagon.TAG, nobody);
        final boolean added = level.addFreshEntity(early);
        check("a part that arrives already marked is refused at the door", !added && level.getEntity(early.getUUID()) == null, "added " + added);
        final int left = level.getEntities(EntityType.ITEM_DISPLAY, e -> MantleWagon.marked(e) || CaravanWagon.marked(e)).size();
        check("nothing marked is left in the world", left == 0 && MantleWagon.active() == 0 && CaravanWagon.active() == 0, left);
    }

    // ------------------------------------------------------------------ helpers

    private boolean animals(final boolean on) {
        try {
            final DedicatedServerProperties props = ((DedicatedServer) server).getProperties();
            final Field f = DedicatedServerProperties.class.getDeclaredField("spawnAnimals");
            f.setAccessible(true);
            f.setBoolean(props, on);
            return server.isSpawningAnimals() == on;
        } catch (final Throwable t) {
            LOGGER.info("[mantlegate] the animals setting could not be changed: {}", t.toString());
            return false;
        }
    }

    private void force(final int[] centre) {
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                final int x = (centre[0] >> 4) + cx;
                final int z = (centre[1] >> 4) + cz;
                level.setChunkForced(x, z, true);
                forced.add(new long[] {x, z});
            }
        }
    }

    private BlockPos surface(final int x, final int z) {
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
    }

    private int as(final FakePlayer player, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
            LOGGER.info("[mantlegate] /{} -> {}", command, result);
            return result;
        } catch (final com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            LOGGER.info("[mantlegate] /{} -> refused: {}", command, e.getMessage());
            return 0;
        }
    }

    private FakePlayer fake(final String name, final BlockPos at) {
        final FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    private IBuilding hut(final IColony colony, final BlockPos pos, final Block block, final int buildingLevel) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        final BlockEntity te = level.getBlockEntity(pos);
        if (!(te instanceof AbstractTileEntityColonyBuilding hut)) {
            LOGGER.info("[mantlegate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[mantlegate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }
}
