package me.lovkar.stylegate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.CaravanBeast;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.campaign.Caravans;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.animal.Animal;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Rig gate for the supporter wagon looks (0.4.1, W4): who may give a post's wagons the look A "Country" or C "Painted", and what
 * the wagon then wears. No network: the supporter list is a listing the probe makes itself ({@code Supporters.listingForTests}),
 * of a made-up salt and the hash of the test owner's UUID.
 *
 * <p>First the rules, asked straight of the server: a colony whose owner is not listed is refused A and C (the answer says why) and
 * keeps B, and so is a request for a look that does not exist; B is always allowed; an owner listed as Waker may choose A and
 * then C; the list is read as the service writes it (a booster counts as Waker, an unknown tier or a broken entry is skipped);
 * the choice is saved under its own key, read with a default, and kept by a fresh module; {@code supporterLooks=false} starts no
 * read of the list. Then five real caravans from a level 3 post - sent by the bay and walked out by the carter's own AI, as in the
 * wagon gate - each watched while it leaves: the display must carry the custom model data of the look the server decides (B for
 * a non-supporter, A, C, B again for a lapsed supporter whose choice is kept, B with the switch off), and A and C stand clear
 * behind the animals.</p>
 */
@Mod("stylegate")
public final class StyleGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("stylegate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 120;
    private static final int TIMEOUT = 12000;
    private static final int LEAVING_WAIT = 3300;
    private static final int EARLY = 200;
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};
    private static final String SALT = "stylegate-salt";

    /** One caravan to send: the supporter list it is sent under, the switch, the look the post has chosen, and the look it must wear. */
    private record Scenario(String name, boolean listed, boolean looksOn, int chosen, int wears) {
    }

    private static final int LEVEL = 3;

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("a non-supporter, nothing chosen", false, true, 0, 0),
            new Scenario("a Waker who chose A", true, true, 1, 1),
            new Scenario("a Waker who chose C", true, true, 2, 2),
            new Scenario("a lapsed supporter whose choice C is kept", false, true, 2, 0),
            new Scenario("supporterLooks off, with the owner listed and C chosen", true, false, 2, 0));

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost post;
    private IBuilding store;
    private ICitizenData carter;
    private final List<long[]> forced = new ArrayList<>();
    private final Map<Integer, Runnable> later = new TreeMap<>();
    private boolean animalsWere;
    private int fails;
    private int checks;
    private boolean finished;

    private int index = -1;
    private Scenario sc;
    private Caravans.Trip trip;
    private final Set<Integer> models = new TreeSet<>();
    private final Set<UUID> displays = new java.util.HashSet<>();
    private int samples;
    private int paired;
    private double minGap = Double.MAX_VALUE;
    private double maxGap;
    private int sentAt;
    private boolean waitingHome;

    public StyleGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[stylegate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
            LOGGER.error("[stylegate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.supporterLooksForTests = null;
            Supporters.listingForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Caravans.roadsForTests = null;
            animals(animalsWere);
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[stylegate] {} checks, {} failed", checks, fails);
            LOGGER.info("[stylegate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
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
        LOGGER.info("[stylegate] Oakford and Millbrook ally: {}", Standing.allied(oakford, millbrook.getID()));
    }

    private void hire() {
        final WorkerBuildingModule module = post.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, post.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        carter = data;
        check("a carter is hired into the post", ok && Caravans.freeCarters(level, oakford, post).size() == 1, ok);
    }

    // ------------------------------------------------------------------ the rules

    /** The supporter list the probe makes: the owner listed as this rank, under a made-up salt. */
    private static Supporters.Listing listing(final UUID who, final int rank) {
        return new Supporters.Listing(SALT, Map.of(Supporters.hash(SALT, who), rank));
    }

    private CaravanActionMessage.Answer ask(final int style) {
        return CaravanActionMessage.act(owner, post.getPosition(), CaravanActionMessage.WAGON_STYLE, 0, "", style);
    }

    private void rules() {
        post.setBuildingLevel(LEVEL);
        final UUID ownerId = owner.getUUID();
        final CaravanLookModule module = CaravanLookModule.of(post);
        check("the colony's owner is the player who made it, and the post has a Wagon tab", module != null && ownerId.equals(CaravanLookModule.ownerOf(oakford)),
                ownerId + " / " + CaravanLookModule.ownerOf(oakford) + " / module " + module);
        if (module == null) {
            return;
        }
        check("a new post wears B Merchant", module.chosen() == 0 && CaravanLookModule.styleOf(post) == 0, module.chosen());

        // the list as the service writes it
        final UUID booster = UUID.nameUUIDFromBytes("a-booster".getBytes());
        final UUID titan = UUID.nameUUIDFromBytes("a-titan".getBytes());
        final UUID nobody = UUID.nameUUIDFromBytes("nobody".getBytes());
        final String body = "{\"salt\":\"" + SALT + "\",\"supporters\":["
                + "{\"h\":\"" + Supporters.hash(SALT, ownerId) + "\",\"tier\":\"waker\"},"
                + "{\"h\":\"" + Supporters.hash(SALT, booster) + "\",\"tier\":\"waker\",\"tag\":\"booster\"},"
                + "{\"h\":\"" + Supporters.hash(SALT, titan) + "\",\"tier\":\"titan\"},"
                + "{\"h\":\"" + Supporters.hash(SALT, nobody) + "\",\"tier\":\"mystery\"},"
                + "{\"h\":\"short\",\"tier\":\"titan\"},{\"tier\":\"titan\"}, 7]}";
        final Supporters.Listing read = Supporters.parse(body);
        check("the list is read as the service writes it: a Waker, a booster is Waker, a Titan; an unknown tier and broken entries are skipped",
                read.byHash().size() == 3 && read.byHash().get(Supporters.hash(SALT, ownerId)) == 1
                        && read.byHash().get(Supporters.hash(SALT, booster)) == 1 && read.byHash().get(Supporters.hash(SALT, titan)) == 3
                        && !read.byHash().containsKey(Supporters.hash(SALT, nobody)), read.byHash().size() + " entries");
        check("the hash is the salted SHA-256 of salt:uuid, lower case hex of 64 digits",
                Supporters.hash(SALT, ownerId).matches("[0-9a-f]{64}") && !Supporters.hash(SALT, ownerId).equals(Supporters.hash("other", ownerId)),
                Supporters.hash(SALT, ownerId).length());

        // a non-supporter
        WarConfig.supporterLooksForTests = true;
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of());
        final CaravanActionMessage.Answer a1 = ask(1);
        final CaravanActionMessage.Answer c1 = ask(2);
        check("a non-supporter's request for A and for C is refused, with a reason", !a1.ok() && !c1.ok() && !a1.text().getString().isEmpty(),
                a1.text().getString());
        check("and the post still wears B, its choice unchanged", module.chosen() == 0 && CaravanLookModule.styleOf(post) == 0, module.chosen());
        final CaravanActionMessage.Answer b0 = ask(0);
        check("B is always allowed", b0.ok() && module.chosen() == 0, b0.text().getString());
        check("a look that does not exist is refused", !ask(7).ok() && !ask(4).ok() && !ask(-1).ok() && module.chosen() == 0, module.chosen());
        check("the tier table: B for everyone, A and C from Waker (rank 1), nothing for a number it has no row for",
                WagonStyles.unlocked(ownerId, 0) && !WagonStyles.unlocked(ownerId, 1) && !WagonStyles.unlocked(ownerId, 2)
                        && !WagonStyles.unlocked(ownerId, 4) && WagonStyles.of(1).rank() == 1 && WagonStyles.of(2).rank() == 1,
                WagonStyles.TABLE);

        // a Waker
        Supporters.listingForTests = listing(ownerId, 1);
        final CaravanActionMessage.Answer a2 = ask(1);
        check("an owner listed as Waker may choose A, and the post then wears it", a2.ok() && module.chosen() == 1 && CaravanLookModule.styleOf(post) == 1,
                a2.text().getString());
        final CaravanActionMessage.Answer c2 = ask(2);
        check("and C", c2.ok() && module.chosen() == 2 && CaravanLookModule.styleOf(post) == 2, c2.text().getString());

        // who may press the button: the packet's own Rights check refuses a player of another colony
        CaravanActionMessage.resetRateForTests();
        final FakePlayer outsider = fake("millbrook_owner", millbrook.getCenter());
        check("the window's verb is refused on the server for the owner of another colony, allowed for this one's",
                !CaravanActionMessage.allowed(outsider, post.getPosition(), CaravanActionMessage.WAGON_STYLE)
                        && CaravanActionMessage.allowed(owner, post.getPosition(), CaravanActionMessage.WAGON_STYLE), "");
        // the command twin does the same, with the same tier check
        final int byName = as(owner, "caravan wagon country");
        final int chosenByName = module.chosen();
        final int byNumber = as(owner, "caravan wagon 2");
        check("/caravan wagon <look> chooses a look by name and by number", byName > 0 && chosenByName == 1 && byNumber > 0 && module.chosen() == 2,
                byName + " " + chosenByName + " " + byNumber + " " + module.chosen());
        check("/caravan wagon lists the post's look", as(owner, "caravan wagon") > 0, "");
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of());
        check("/caravan wagon country is refused for a non-supporter's colony and the choice stays", as(owner, "caravan wagon country") == 0 && module.chosen() == 2,
                module.chosen());
        Supporters.listingForTests = listing(ownerId, 1);
        CaravanActionMessage.resetRateForTests();
        check("the style a wagon wears is the saved choice when the tier opens it, else B",
                WagonStyles.effective(ownerId, 2) == 2 && WagonStyles.effective(nobody, 2) == 0 && WagonStyles.effective(null, 1) == 0,
                WagonStyles.effective(ownerId, 2) + " " + WagonStyles.effective(nobody, 2));

        // save and load
        final CompoundTag saved = new CompoundTag();
        module.serializeNBT(level.registryAccess(), saved);
        final CaravanLookModule fresh = new CaravanLookModule();
        fresh.deserializeNBT(level.registryAccess(), saved);
        final CaravanLookModule blank = new CaravanLookModule();
        blank.deserializeNBT(level.registryAccess(), new CompoundTag());
        check("the choice is saved under its own key and loads again; a post saved before 0.4.1 loads as B",
                saved.contains("caravanWagonStyle") && saved.getInt("caravanWagonStyle") == 2 && fresh.chosen() == 2 && blank.chosen() == 0,
                saved + " -> " + fresh.chosen() + " / " + blank.chosen());

        // a lapse keeps the choice
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of());
        check("when the owner is no longer listed the wagon is B and the choice C is kept", CaravanLookModule.styleOf(post) == 0 && module.chosen() == 2,
                CaravanLookModule.styleOf(post) + " / " + module.chosen());
        Supporters.listingForTests = listing(ownerId, 1);
        check("and it comes back with the tier", CaravanLookModule.styleOf(post) == 2, CaravanLookModule.styleOf(post));

        // the switch
        WarConfig.supporterLooksForTests = false;
        check("with supporterLooks off nothing is unlocked and the wagon is B", CaravanLookModule.styleOf(post) == 0 && !WagonStyles.unlocked(ownerId, 1)
                && WagonStyles.rankOf(ownerId) == 0, CaravanLookModule.styleOf(post));
        check("and a request for A is refused", !ask(1).ok() && module.chosen() == 2, ask(1).text().getString());
        Supporters.listingForTests = null;
        final int before = Supporters.fetchesStarted();
        Supporters.refreshAsync();
        check("and the supporter list is not fetched (no read is allowed, and none is started)",
                !Supporters.mayFetch() && Supporters.fetchesStarted() == before, before + " -> " + Supporters.fetchesStarted());
        WarConfig.supporterLooksForTests = true;
        check("with the switch on and no listing of the probe's own the list may be fetched (nothing is started here)", Supporters.mayFetch(), "");
        WarConfig.supporterLooksForTests = true;
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of());
        // back to the start for the caravans: nothing chosen
        module.deserializeNBT(level.registryAccess(), new CompoundTag());
        post.markDirty();
    }

    // ------------------------------------------------------------------ one caravan after another

    private void next() {
        index++;
        if (index >= SCENARIOS.size()) {
            finish();
            return;
        }
        sc = SCENARIOS.get(index);
        models.clear();
        displays.clear();
        samples = 0;
        paired = 0;
        minGap = Double.MAX_VALUE;
        maxGap = 0;
        waitingHome = false;
        post.setBuildingLevel(LEVEL);
        final CaravanLookModule module = CaravanLookModule.of(post);
        // the post's saved choice, set as the tab would: a supporter list that opens it, then it is chosen
        Supporters.listingForTests = listing(owner.getUUID(), 1);
        WarConfig.supporterLooksForTests = true;
        if (sc.chosen != 0) {
            CaravanLookModule.choose(post, sc.chosen);
        } else {
            module.deserializeNBT(level.registryAccess(), new CompoundTag());
        }
        // the world as the scenario says it is when the wagon is made
        Supporters.listingForTests = sc.listed ? listing(owner.getUUID(), 1) : new Supporters.Listing(SALT, Map.of());
        WarConfig.supporterLooksForTests = sc.looksOn;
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
        LOGGER.info("[stylegate] {}: caravan {} sent, chosen {}, post wears {}", sc.name, trip.id, module.chosen(), CaravanLookModule.styleOf(post));
    }

    private void watch() {
        if (trip == null || waitingHome) {
            return;
        }
        if (Caravans.LEAVING.equals(trip.phase)) {
            sample();
            final int age = tick - sentAt;
            if (age >= EARLY && samples >= 40) {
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

    private void sample() {
        final List<Animal> beasts = CaravanBeast.animals(level, trip.id);
        final Display.ItemDisplay display = CaravanWagon.displayFor(level, trip.id);
        samples++;
        if (display == null) {
            return;
        }
        displays.add(display.getUUID());
        final ItemStack shown = display.getSlot(0).get();
        models.add(shown.is(Warfare.WAGON.get()) ? WagonItem.cmdOf(shown) : -1);
        if (!beasts.isEmpty()) {
            double cx = 0;
            double cz = 0;
            for (final Animal a : beasts) {
                cx += a.getX();
                cz += a.getZ();
            }
            cx /= beasts.size();
            cz /= beasts.size();
            paired++;
            if (paired > 40) {
                final double gap = Math.hypot(display.getX() - cx, display.getZ() - cz);
                minGap = Math.min(minGap, gap);
                maxGap = Math.max(maxGap, gap);
            }
        }
    }

    private void judge() {
        waitingHome = true;
        final int base = WagonItem.cmd(sc.wears, LEVEL, 0);
        check(sc.name + ": one wagon display, carrying the custom model data of style " + sc.wears + " at level " + LEVEL + " (" + base + " or " + (base + 1) + ")",
                displays.size() == 1 && !models.isEmpty() && models.stream().allMatch(m -> m == base || m == base + 1), displays.size() + " display(s), models " + models);
        final CaravanLookModule module = CaravanLookModule.of(post);
        check(sc.name + ": the post's saved choice is still " + sc.chosen, module.chosen() == sc.chosen, module.chosen());
        if (sc.wears != 0) {
            check(sc.name + ": the wagon stands clear behind the animals (1.2 to 3.6 blocks)", paired > 60 && minGap >= 1.2 && maxGap <= 3.6,
                    paired + " samples, gap " + round(minGap) + ".." + round(maxGap));
        }
        final long id = trip.id;
        if (Caravans.LEAVING.equals(trip.phase)) {
            Caravans.markReady(id);
            Caravans.of(server).tick(server, now());
        }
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

    // ------------------------------------------------------------------ helpers

    private static double round(final double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private boolean animals(final boolean on) {
        try {
            final DedicatedServerProperties props = ((DedicatedServer) server).getProperties();
            final Field f = DedicatedServerProperties.class.getDeclaredField("spawnAnimals");
            f.setAccessible(true);
            f.setBoolean(props, on);
            return server.isSpawningAnimals() == on;
        } catch (final Throwable t) {
            LOGGER.info("[stylegate] the animals setting could not be changed: {}", t.toString());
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

    /** Runs a command as this player, as he would type it; the command's result, 0 when it failed or was refused. */
    private int as(final FakePlayer player, final String command) {
        try {
            final int result = server.getCommands().getDispatcher().execute(command, player.createCommandSourceStack());
            LOGGER.info("[stylegate] /{} -> {}", command, result);
            return result;
        } catch (final com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            LOGGER.info("[stylegate] /{} -> refused: {}", command, e.getMessage());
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
            LOGGER.info("[stylegate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[stylegate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }
}
