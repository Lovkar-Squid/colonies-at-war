package me.lovkar.nightgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.ai.CarterAwake;
import me.lovkar.war.ai.EntityAIWorkCarter;
import me.lovkar.war.campaign.CaravanBeast;
import me.lovkar.war.campaign.CaravanWagon;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.MantleWagon;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanLookModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.network.CaravanActionMessage;
import me.lovkar.war.supporters.Supporters;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Rig gate for W8 (0.4.1): the walk-out happens at any hour, the wagon appears at the post, loaded goods stay in the post, and
 * the Mantle wagon's horses wear the colony's colour.
 *
 * <p>Oakford (colour blue) has a Caravan Post with the Mantle look and a carter; Millbrook, 400 blocks east, is its ally. The
 * daylight cycle is stopped and the gate sets the hour itself.</p>
 * <ol>
 * <li>At midnight, before any caravan, the carter goes to bed (so the rig can put him to sleep at all).</li>
 * <li>Night: a level 5 caravan sent while he sleeps. He stays awake from the send until it is on the road (never in bed or
 * idle for more than a moment, never asleep); its wagon appears within 8 blocks of the post's loading spot or road; he walks
 * it out and marks it ready (not sent on paper); the two horses wear leather armour dyed blue. Brought home, he goes back to
 * bed.</li>
 * <li>Day: the carter shut in a glass box 36 blocks from the post, then a level 4 caravan sent. He cannot reach the loading
 * spot; the procession forms at the post's road, the wagon within 8 blocks of it, and the caravan still walks out.</li>
 * <li>Day, then night falling mid walk-out (level 3): he keeps walking away from the colony, never turns back toward his
 * bed, and the caravan walks out.</li>
 * <li>Loaded goods stay in the post: 40 loaves for a 32-loaf line. Forty times over, the couriers' own rule leaves the 32 and
 * takes only the 8 spare; then the carter is made hungry and given two minutes: the 32 are still in the post.</li>
 * <li>The clock's last resort: a level 4 caravan ten minutes past its order (its send time set back), the carter's own AI
 * stilled 30 blocks from the post. It does not leave on paper: the clock brings him to the road, the horses and the wagon
 * appear there, the procession stands a few seconds, and the caravan is on the road with its wagon.</li>
 * </ol>
 */
@Mod("nightgate")
public final class NightGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("nightgate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int RUN = 140;
    private static final int TIMEOUT = 10500;
    /** How long a caravan may take to walk out before the gate gives up on it. */
    private static final int LEAVING_WAIT = 3300;
    /** Ticks after the send in which the carter may still be getting up. */
    private static final int GRACE = 40;
    /** The longest run of ticks in bed, idling or eating the gate lets pass while the caravan leaves (the hold acts next tick). */
    private static final int BLINK = 10;
    private static final long MIDNIGHT = 18000L;
    private static final long MORNING = 1000L;
    private static final long DUSK = 13500L;
    private static final ChatFormatting COLOUR = ChatFormatting.BLUE;
    private static final String SALT = "nightgate-salt";
    private static final int[] OAK = {8, 8};
    private static final int[] MILL = {408, 8};

    private int tick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost post;
    private ICitizenData carter;
    private final List<long[]> forced = new ArrayList<>();
    private final Map<Integer, List<Runnable>> later = new TreeMap<>();
    private final List<BlockPos> box = new ArrayList<>();
    private boolean animalsWere;
    private boolean daylightWas;
    private int fails;
    private int checks;
    private boolean finished;

    private Obs obs;

    /** What one caravan showed, every tick while it was leaving. */
    private static final class Obs {
        final String name;
        final Caravans.Trip trip;
        final int sentAt;
        boolean readySeen;
        boolean hooked;
        int badRun;
        int worstRun;
        boolean asleep;
        final TreeSet<String> badStates = new TreeSet<>();
        Display.ItemDisplay wagon;
        double wagonFromPost = -1;
        double carterAtWagon = -1;
        final TreeSet<String> armour = new TreeSet<>();
        int horses;
        double farthest;
        double atDusk = -1;
        double backAfterDusk;
        int duskAt = -1;
        int leftAt = -1;
        double lastLogged = -100;

        Obs(final String name, final Caravans.Trip trip, final int sentAt) {
            this.name = name;
            this.trip = trip;
            this.sentAt = sentAt;
        }
    }

    public NightGate(final IEventBus bus) {
        // after the wagon's own tick (normal priority, same event): the gate looks at what it just did
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, this::onTick);
        // before the caravan clock: a caravan marked ready is seen before the clock takes it away
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, this::beforeClock);
    }

    private void beforeClock(final ServerTickEvent.Post e) {
        final Obs o = obs;
        if (!finished && o != null && Caravans.LEAVING.equals(o.trip.phase)) {
            o.readySeen |= Caravans.isReady(o.trip.id);
        }
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[nightgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private long now() {
        return server.overworld().getGameTime();
    }

    private void in(final int ticks, final Runnable step) {
        later.computeIfAbsent(tick + Math.max(1, ticks), k -> new ArrayList<>()).add(step);
    }

    /** Looks every 5 ticks until the condition holds or {@code max} ticks have passed, then goes on with {@code then}. */
    private void until(final BooleanSupplier ok, final int max, final Runnable then) {
        final int start = tick;
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (ok.getAsBoolean() || tick - start >= max) {
                then.run();
            } else {
                in(5, poll[0]);
            }
        };
        in(1, poll[0]);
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
                if (post == null) {
                    check("the colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
            } else if (tick == RUN) {
                look();
                toBed();
            } else if (tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "tick " + tick + ", at " + (obs == null ? "-" : obs.name));
                finish();
                return;
            }
            watch();
            final List<Runnable> steps = later.remove(tick);
            if (steps != null) {
                for (final Runnable step : steps) {
                    if (!finished) {
                        step.run();
                    }
                }
            }
        } catch (final Throwable t) {
            LOGGER.error("[nightgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            unbox();
            WarConfig.supporterLooksForTests = null;
            Supporters.listingForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Caravans.roadsForTests = null;
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylightWas, server);
            animals(animalsWere);
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[nightgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[nightgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        animalsWere = server.isSpawningAnimals();
        daylightWas = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.setDayTime(MORNING);
        level.setWeatherParameters(6000, 0, false, false);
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
        oakford.setColonyColor(COLOUR);
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block warehouse = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutwarehouse"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        final IBuilding built = hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 1);
        post = built instanceof BuildingCaravanPost p ? p : null;
        hut(millbrook, mill.offset(-10, 0, 0), warehouse, 1);
        WarConfig.allianceNeedsWarmForTests = false;
        Caravans.roadsForTests = 0.0;
        Terms.offerAlliance(level, oakford, millbrook.getID());
        Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[nightgate] Oakford and Millbrook ally: {}; Oakford's colour {}", Standing.allied(oakford, millbrook.getID()),
                oakford.getTeamColonyColor());
    }

    private void hire() {
        final WorkerBuildingModule module = post.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, post.getPosition().offset(-2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        carter = data;
        check("a carter is hired into the post", ok && Caravans.freeCarters(level, oakford, post).size() == 1, ok);
    }

    /** The post wears the Mantle look: the owner is a Colossus and chooses it. */
    private void look() {
        post.setBuildingLevel(5);
        WarConfig.supporterLooksForTests = true;
        Supporters.listingForTests = new Supporters.Listing(SALT, Map.of(Supporters.hash(SALT, owner.getUUID()), 2));
        CaravanActionMessage.resetRateForTests();
        final CaravanActionMessage.Answer answer = CaravanActionMessage.act(owner, post.getPosition(), CaravanActionMessage.WAGON_STYLE, 0, "",
                MantleWagon.STYLE);
        check("the post wears the Mantle look", answer.ok() && CaravanLookModule.styleOf(post) == MantleWagon.STYLE, answer.text().getString());
    }

    // ------------------------------------------------------------------ 1. to bed

    private void toBed() {
        level.setDayTime(MIDNIGHT);
        until(() -> state() == CitizenAIState.SLEEP, 1600, () -> {
            check("1. at midnight, before any caravan, the carter goes to bed", state() == CitizenAIState.SLEEP, "state " + state());
            in(40, this::night);
        });
    }

    // ------------------------------------------------------------------ 2. a caravan sent at night

    private void night() {
        LOGGER.info("[nightgate] sending at night; the carter is {}, asleep {}", state(), carter.isAsleep());
        if (!send("2. night", 5)) {
            return;
        }
        until(this::gone, LEAVING_WAIT, () -> {
            final Obs o = obs;
            judgeWalkOut(o);
            check("2. the horses of the Mantle wagon wear leather armour dyed in Oakford's colour (" + hex(colour()) + "), two at level 5",
                    o.horses == 2 && o.armour.equals(new TreeSet<>(List.of(hex(colour())))), o.horses + " horse(s), armour " + o.armour);
            home(o);
            until(() -> state() == CitizenAIState.SLEEP && !Caravans.freeCarters(level, oakford, post).isEmpty(), 1600, () -> {
                check("2. home again at night, the carter goes back to bed", state() == CitizenAIState.SLEEP,
                        "state " + state() + ", hooked " + CarterAwake.hooked(entity()));
                level.setDayTime(MORNING);
                until(() -> state() == CitizenAIState.WORKING || state() == CitizenAIState.WORK, 1200, () -> in(20, this::boxed));
            });
        });
    }

    // ------------------------------------------------------------------ 3. a carter who cannot reach the post

    private void boxed() {
        final AbstractEntityCitizen hand = entity();
        if (hand == null) {
            check("3. the carter is in the world to be shut in", false, "no entity");
            finish();
            return;
        }
        final BlockPos at = surface(post.getPosition().getX(), post.getPosition().getZ() + 36);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    final boolean inside = dx == 0 && dz == 0 && (dy == 0 || dy == 1);
                    if (!inside) {
                        final BlockPos p = at.offset(dx, dy, dz);
                        level.setBlock(p, Blocks.GLASS.defaultBlockState(), 3);
                        box.add(p);
                    }
                }
            }
        }
        hand.getNavigation().stop();
        hand.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        LOGGER.info("[nightgate] the carter is shut in glass at {}, {} blocks from the post", at, (int) Math.sqrt(at.distSqr(post.getPosition())));
        if (!send("3. boxed", 4)) {
            return;
        }
        until(this::gone, LEAVING_WAIT, () -> {
            final Obs o = obs;
            judgeWalkOut(o);
            unbox();
            home(o);
            until(() -> !Caravans.freeCarters(level, oakford, post).isEmpty() && entity() != null, 1200, () -> in(40, this::dusk));
        });
    }

    // ------------------------------------------------------------------ 4. night falls during the walk-out

    private void dusk() {
        level.setDayTime(MORNING);
        if (!send("4. dusk", 3)) {
            return;
        }
        until(this::gone, LEAVING_WAIT, () -> {
            final Obs o = obs;
            judgeWalkOut(o);
            check("4. night fell while he walked the caravan out (" + round(o.atDusk) + " blocks from the post)", o.duskAt > 0,
                    "dusk at tick " + o.duskAt);
            check("4. after nightfall he walked on away from the colony, never back toward his bed (at least 10 blocks farther, back"
                            + " at most 3)",
                    o.duskAt > 0 && o.farthest >= o.atDusk + 10 && o.backAfterDusk <= 3.0,
                    "at dusk " + round(o.atDusk) + ", farthest " + round(o.farthest) + ", came back " + round(o.backAfterDusk));
            home(o);
            until(() -> !Caravans.freeCarters(level, oakford, post).isEmpty() && entity() != null, 1200, () -> {
                level.setDayTime(MORNING);
                in(100, this::goods);
            });
        });
    }

    // ------------------------------------------------------------------ 5. loaded goods stay in the post

    private void goods() {
        obs = null;
        final CaravanBayModule bay = CaravanBayModule.of(post);
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 40));
        bay.add(millbrook.getID(), new ItemStack(Items.BREAD), 32, Caravans.SEND, 0L);
        int worst = 0;
        int least = Integer.MAX_VALUE;
        for (int visit = 0; visit < 40; visit++) {
            final int taken = courierWouldTake();
            worst = Math.max(worst, taken);
            least = Math.min(least, taken);
        }
        check("5. forty courier visits to a post with 40 loaves for a 32-loaf line: each leaves the 32 and may take the 8 spare",
                worst == 8 && least == 8, "a courier would take " + least + ".." + worst);
        final int before = bread();
        carter.setSaturation(0);
        LOGGER.info("[nightgate] the carter is hungry; {} loaves in the post, line loaded {}", before, loadedBread());
        // the colony's tick, as MineColonies runs it every second in a world with a player near (nobody is near in the rig)
        for (int at = 20; at < 2400; at += 20) {
            in(at, () -> bay.onColonyTick(oakford));
        }
        in(2401, () -> {
            final AbstractEntityCitizen hand = entity();
            final int pockets = hand == null ? -1 : InventoryUtils.getItemCountInItemHandler(hand.getInventoryCitizen(), s -> s.is(Items.BREAD));
            check("5. two minutes later, with the carter hungry, the 32 loaded loaves are all still in the post",
                    loadedBread() == 32 && bread() >= 32,
                    bread() + " loaves in the post, line loaded " + loadedBread() + "; the carter carries " + pockets
                            + ", saturation " + round(carter.getSaturation()));
            in(20, this::lastResort);
        });
    }

    // ------------------------------------------------------------------ 6. the clock's last resort

    private void lastResort() {
        level.setDayTime(MORNING);
        final AbstractEntityCitizen hand = entity();
        if (hand == null) {
            check("6. the carter is in the world for the last resort", false, "no entity");
            finish();
            return;
        }
        // his own AI stilled and he far from the post: only the clock can bring this caravan out
        hand.getNavigation().stop();
        hand.setNoAi(true);
        final BlockPos at = surface(post.getPosition().getX(), post.getPosition().getZ() + 30);
        hand.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        if (!send("6. last resort", 4)) {
            hand.setNoAi(false);
            return;
        }
        obs.trip.sent = now() - Caravans.LEAVE_LIMIT;
        LOGGER.info("[nightgate] 6. the carter stands {} blocks from the post, his AI stilled; the caravan is ten minutes late",
                (int) Math.sqrt(hand.blockPosition().distSqr(post.getPosition())));
        until(this::gone, Caravans.FORM_SHOW + 300, () -> {
            final Obs o = obs;
            hand.setNoAi(false);
            check("6. last resort: the wagon appears within " + EntityAIWorkCarter.FORM + " blocks of the post's loading spot or road",
                    o.wagon != null && o.wagonFromPost >= 0 && o.wagonFromPost <= EntityAIWorkCarter.FORM,
                    o.wagon == null ? "no wagon" : round(o.wagonFromPost) + " blocks, " + round(o.carterAtWagon) + " from the carter");
            check("6. last resort: the two horses of a level 4 post are there", o.horses == 2, o.horses + " horse(s)");
            check("6. last resort: the procession stands at the road a few seconds, then goes on the road with its wagon, not on paper",
                    Caravans.OUT.equals(o.trip.phase) && o.leftAt - o.sentAt >= Caravans.FORM_SHOW - 20 && o.wagon != null
                            && o.wagon.isRemoved() && CaravanWagon.displayFor(level, o.trip.id) == null,
                    "phase " + o.trip.phase + " after " + (o.leftAt < 0 ? "-" : String.valueOf(o.leftAt - o.sentAt)) + " ticks, ready "
                            + o.readySeen);
            home(o);
            finish();
        });
    }

    /** What a courier's gather would take from the post now: MineColonies' own rule, asked for each stack in it, as a courier does. */
    private int courierWouldTake() {
        final IItemHandler racks = post.getItemHandlerCap();
        final List<ItemStorage> kept = new ArrayList<>();
        int take = 0;
        for (int slot = 0; slot < racks.getSlots(); slot++) {
            final ItemStack stack = racks.getStackInSlot(slot);
            if (stack.is(Items.BREAD)) {
                take += post.buildingRequiresCertainAmountOfItem(stack.copy(), kept, false);
            }
        }
        return take;
    }

    private int bread() {
        return InventoryUtils.getCountFromBuilding(post, s -> s.is(Items.BREAD));
    }

    private int loadedBread() {
        final CaravanBayModule bay = CaravanBayModule.of(post);
        int sum = 0;
        for (final CaravanBayModule.Line line : bay.lines()) {
            if (line.kind.is(Items.BREAD)) {
                sum += bay.loaded(line);
            }
        }
        return sum;
    }

    // ------------------------------------------------------------------ a caravan, watched

    private boolean send(final String name, final int postLevel) {
        post.setBuildingLevel(postLevel);
        InventoryUtils.addItemStackToProvider(post, new ItemStack(Items.BREAD, 16));
        final String line = CaravanBayModule.of(post).add(millbrook.getID(), new ItemStack(Items.BREAD), 16, Caravans.SEND, 0L);
        final Caravans.Sent sent = Caravans.send(level, oakford, post, millbrook.getID(), 0, Caravans.BY_CARAVAN);
        if (sent.trip() == null) {
            check(name + ": the caravan is sent", false, line + " / " + Terms.text(sent.reason()).getString());
            finish();
            return false;
        }
        obs = new Obs(name, sent.trip(), tick);
        LOGGER.info("[nightgate] {}: caravan {} sent from a level {} post at day time {}", name, sent.trip().id, postLevel, level.getDayTime() % 24000);
        return true;
    }

    private boolean gone() {
        return obs == null || !Caravans.LEAVING.equals(obs.trip.phase);
    }

    /** Every tick while a caravan leaves. */
    private void watch() {
        final Obs o = obs;
        if (o == null || o.leftAt >= 0) {
            return;
        }
        if (!Caravans.LEAVING.equals(o.trip.phase)) {
            o.leftAt = tick;
            return;
        }
        o.readySeen |= Caravans.isReady(o.trip.id);
        final AbstractEntityCitizen hand = entity();
        if (hand == null) {
            return;
        }
        o.hooked |= CarterAwake.hooked(hand);
        if (tick - o.sentAt > GRACE) {
            final IState s = state();
            if (CarterAwake.keepsFromWork(s)) {
                o.badRun++;
                o.badStates.add(String.valueOf(s));
                o.worstRun = Math.max(o.worstRun, o.badRun);
            } else {
                o.badRun = 0;
            }
            o.asleep |= carter.isAsleep() || hand.getCitizenSleepHandler().isAsleep();
        }
        final double away = Math.sqrt(hand.blockPosition().distSqr(post.getPosition()));
        o.farthest = Math.max(o.farthest, away);
        if (o.name.startsWith("4") && o.duskAt < 0 && away > 10 && !Caravans.isReady(o.trip.id)) {
            level.setDayTime(DUSK);
            o.duskAt = tick;
            o.atDusk = away;
            LOGGER.info("[nightgate] night falls with the carter {} blocks out", round(away));
        }
        if (o.duskAt >= 0 && !Caravans.isReady(o.trip.id)) {
            o.backAfterDusk = Math.max(o.backAfterDusk, o.farthest - away);
        }
        if (o.duskAt >= 0 && (tick - o.duskAt) % 10 == 0 && Math.abs(away - o.lastLogged) >= 1.0) {
            o.lastLogged = away;
            final Object work = carter.getJob() instanceof me.lovkar.war.colony.JobCarter job && job.getWorkerAI() != null
                    ? job.getWorkerAI().getState() : "-";
            LOGGER.info("[nightgate] after dusk +{}: {} blocks out, citizen AI {}, work AI {}, ready {}", tick - o.duskAt, round(away),
                    state(), work, Caravans.isReady(o.trip.id));
        }
        final Display.ItemDisplay wagon = CaravanWagon.displayFor(level, o.trip.id);
        if (wagon != null && o.wagon == null) {
            o.wagon = wagon;
            o.wagonFromPost = Math.min(wagon.position().distanceTo(Vec3.atBottomCenterOf(post.tag("loading"))),
                    wagon.position().distanceTo(Vec3.atBottomCenterOf(post.tag("road"))));
            o.carterAtWagon = wagon.position().distanceTo(hand.position());
            LOGGER.info("[nightgate] {}: the wagon appears {} blocks from the post, {} from the carter", o.name, round(o.wagonFromPost),
                    round(o.carterAtWagon));
        }
        final List<Animal> beasts = CaravanBeast.animals(level, o.trip.id);
        int horses = 0;
        for (final Animal a : beasts) {
            if (a instanceof Horse horse) {
                horses++;
                final ItemStack armour = horse.getBodyArmorItem();
                final DyedItemColor dye = armour.get(DataComponents.DYED_COLOR);
                o.armour.add(armour.is(Items.LEATHER_HORSE_ARMOR) && dye != null ? hex(dye.rgb()) : "none");
            }
        }
        o.horses = Math.max(o.horses, horses);
    }

    private void judgeWalkOut(final Obs o) {
        final String n = o.name;
        check(n + ": the carter's citizen AI has the hold", o.hooked, "");
        check(n + ": he stays awake from the send until the caravan is on the road (in bed, idle or eating at most " + BLINK
                        + " ticks running, never asleep)",
                o.worstRun <= BLINK && !o.asleep, "worst run " + o.worstRun + " " + o.badStates + ", asleep " + o.asleep);
        check(n + ": the wagon appears within " + EntityAIWorkCarter.FORM + " blocks of the post's loading spot or road",
                o.wagon != null && o.wagonFromPost >= 0 && o.wagonFromPost <= EntityAIWorkCarter.FORM,
                o.wagon == null ? "no wagon" : round(o.wagonFromPost) + " blocks, " + round(o.carterAtWagon) + " from the carter");
        check(n + ": the procession walks out (20 blocks or more) and he marks it ready: not sent on paper",
                o.readySeen && o.farthest >= 20, "ready " + o.readySeen + ", farthest " + round(o.farthest));
        check(n + ": the caravan is on the road with its wagon gone with it", Caravans.OUT.equals(o.trip.phase)
                        && (o.wagon == null || o.wagon.isRemoved()) && CaravanWagon.displayFor(level, o.trip.id) == null && o.wagon != null,
                "phase " + o.trip.phase + " after " + (o.leftAt < 0 ? "-" : String.valueOf(o.leftAt - o.sentAt)) + " ticks");
    }

    /** Brings the trip home at once, as the other gates do. */
    private void home(final Obs o) {
        final Caravans.Trip t = o.trip;
        if (Caravans.LEAVING.equals(t.phase)) {
            Caravans.markReady(t.id);
            Caravans.of(server).tick(server, now());
        }
        final Caravans data = Caravans.of(server);
        t.arrive = now();
        t.home = now() + 200_000L;
        data.tick(server, now());
        t.home = now();
        data.tick(server, now());
    }

    // ------------------------------------------------------------------ helpers

    private AbstractEntityCitizen entity() {
        return carter == null ? null : carter.getEntity().filter(e -> e.isAlive()).orElse(null);
    }

    private IState state() {
        final AbstractEntityCitizen hand = entity();
        return hand == null || CarterAwake.ai(hand) == null ? null : CarterAwake.ai(hand).getState();
    }

    private int colour() {
        final Integer rgb = COLOUR.getColor();
        return rgb == null ? 0xFFFFFF : rgb & 0xFFFFFF;
    }

    private static String hex(final int rgb) {
        return String.format(java.util.Locale.ROOT, "%06x", rgb & 0xFFFFFF);
    }

    private void unbox() {
        for (final BlockPos p : box) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
        box.clear();
    }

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
            LOGGER.info("[nightgate] the animals setting could not be changed: {}", t.toString());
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

    private FakePlayer fake(final String name, final BlockPos at) {
        final FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    private IBuilding hut(final IColony colony, final BlockPos pos, final Block block, final int buildingLevel) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        final BlockEntity te = level.getBlockEntity(pos);
        if (!(te instanceof AbstractTileEntityColonyBuilding hut)) {
            LOGGER.info("[nightgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        return building;
    }
}
