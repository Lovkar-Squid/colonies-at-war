package me.lovkar.researchgate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.IResearchEffect;
import com.minecolonies.api.research.IResearchRequirement;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.mojang.authlib.GameProfile;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Ambush;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.FieldMedicine;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.CaravanBayModule;
import me.lovkar.war.colony.CaravanGuardsModule;
import me.lovkar.war.colony.Standing;
import me.lovkar.war.colony.WarResearch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rig gate for 0.4.1 W7: the three caravan researches, Escort Drill, Field Medicine and Lookouts.
 *
 * <p>Oakford stands 1600 blocks east of spawn with a town hall, three level-1 guard towers with a knight each and a
 * level-2 Caravan Post with the first two knights assigned and a carter; Millbrook, its ally, 800 blocks further east.
 * The effects are put on Oakford the way MineColonies puts them there (the research's own effects, applied to the
 * colony's effect manager), so the gate reads what the game reads. The gate:</p>
 * <ol>
 * <li>the three research files and their three effects are in the research tree: parents (Roadcraft, Escort Drill,
 *     Axles), branch, costs in vanilla items, one effect each with the right strength;</li>
 * <li>each needs a Caravan Post of level 3 (not at 2, at 3), Roadcraft's level 1 stays fulfilled at 2;</li>
 * <li>without any of them nothing changes: no share off the chance, no extra for a guard;</li>
 * <li>with Lookouts the chance of an ambush is 0.7 times (5.6 instead of 8 percent), at the roll and on a real trip
 *     leaving the post; without it the same roll ambushes;</li>
 * <li>with Escort Drill a guard counts 1.25 times, and a fight a drilled escort wins an undrilled one loses (goods
 *     taken);</li>
 * <li>with Field Medicine a wounded guard of a post at rest heals twice as fast: what he gained between two slow
 *     passes he gains once more, never above his full health; not a guard who is not assigned to a post, not one who
 *     is away, not one who gained nothing; without the research nothing is added.</li>
 * </ol>
 */
@Mod("researchgate")
public final class ResearchGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("researchgate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int START = 160;
    private static final int PAUSE = 60;
    private static final int TIMEOUT = 5000;
    private static final int[] OAK = {1590, 8};
    private static final int[] MILL = {2400, 8};
    private static final double EPS = 1.0e-9;

    private int tick;
    private int stage;
    private int stageTick;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony oakford;
    private IColony millbrook;
    private FakePlayer owner;
    private BuildingCaravanPost postA;
    private final List<IBuilding> towers = new ArrayList<>();
    private final List<ICitizenData> towerGuards = new ArrayList<>();
    private ICitizenData carterA;
    private final List<long[]> forced = new ArrayList<>();
    private final List<Runnable> steps = new ArrayList<>();
    private int fails;
    private int checks;
    private boolean finished;

    private Caravans.Trip trip;
    private int[] escort = new int[0];
    private int setOut;
    private int bandits;

    public ResearchGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[researchgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private long now() {
        return server.overworld().getGameTime();
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (finished) {
            return;
        }
        tick++;
        server = e.getServer();
        try {
            if (stage == 0 && tick == SETUP) {
                setUp();
                stage = 1;
            } else if (stage == 1 && tick == HIRE) {
                if (oakford == null || millbrook == null || postA == null || towers.size() != 3) {
                    check("the two colonies and their huts to test with", false, "setup failed");
                    finish();
                    return;
                }
                hire();
                stage = 2;
            } else if (stage == 2 && tick == START) {
                if (towerGuards.size() != 3 || carterA == null) {
                    check("a knight in each of three towers, a carter in the post", false, towerGuards.size() + " guards");
                    finish();
                    return;
                }
                CaravanGuardsModule.assign(postA, towerGuards.get(0).getId());
                CaravanGuardsModule.assign(postA, towerGuards.get(1).getId());
                plan();
                stage = 3;
                stageTick = tick;
            } else if (stage == 3 && tick - stageTick >= PAUSE) {
                if (steps.isEmpty()) {
                    finish();
                    return;
                }
                stageTick = tick;
                steps.remove(0).run();
            }
            if (!finished && tick >= TIMEOUT) {
                check("the gate finished before the time ran out", false, "stage " + stage + ", " + steps.size() + " steps left");
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[researchgate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void finish() {
        finished = true;
        try {
            WarConfig.caravanAmbushMinMinutesForTests = null;
            WarConfig.caravanAmbushChanceForTests = null;
            WarConfig.caravanGuardsCanDieForTests = null;
            WarConfig.allianceNeedsWarmForTests = null;
            Ambush.chanceRollForTests = null;
            Ambush.whereForTests = null;
            Ambush.banditsForTests = null;
            Ambush.hurtRollForTests = null;
            FieldMedicine.forget();
            if (oakford != null) {
                oakford.getResearchManager().getResearchEffects().removeAllEffects();
            }
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[researchgate] {} checks, {} failed", checks, fails);
            LOGGER.info("[researchgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colonies

    private void setUp() {
        level = server.overworld();
        force(OAK);
        force(MILL);
        final BlockPos oak = surface(OAK[0], OAK[1]);
        final BlockPos mill = surface(MILL[0], MILL[1]);
        owner = fake("research_owner", oak);
        oakford = IColonyManager.getInstance().createColony(level, oak, owner, "Oakford", "Medieval Oak");
        millbrook = IColonyManager.getInstance().createColony(level, mill, fake("research_millbrook", mill), "Millbrook", "Medieval Oak");
        if (oakford == null || millbrook == null) {
            check("two colonies are created", false, oakford + " " + millbrook);
            return;
        }
        final Block townHall = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuttownhall"));
        final Block tower = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutguardtower"));
        hut(oakford, oak, townHall, 1);
        hut(millbrook, mill, townHall, 1);
        final IBuilding a = hut(oakford, oak.offset(10, 0, 0), Warfare.BLOCK_HUT_CARAVAN_POST.get(), 2);
        postA = a instanceof BuildingCaravanPost p ? p : null;
        for (final BlockPos at : List.of(oak.offset(0, 0, -12), oak.offset(12, 0, -14), oak.offset(-12, 0, -14))) {
            final IBuilding t = hut(oakford, at, tower, 1);
            if (t instanceof BuildingGuardTower) {
                towers.add(t);
            }
        }
        WarConfig.allianceNeedsWarmForTests = false;
        final String offered = Terms.offerAlliance(level, oakford, millbrook.getID());
        final String accepted = Terms.accept(level, millbrook, oakford.getID());
        LOGGER.info("[researchgate] Oakford and Millbrook ally: {} / {} -> {}", offered, accepted, Standing.allied(oakford, millbrook.getID()));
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
            LOGGER.info("[researchgate] no hut block entity at {} ({})", pos, te);
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < buildingLevel) {
            building.setBuildingLevel(buildingLevel);
        }
        LOGGER.info("[researchgate] {} at {} in {}: {}", BuiltInRegistries.BLOCK.getKey(block), pos, colony.getName(),
                building == null ? "not registered" : building.getClass().getSimpleName() + " level " + building.getBuildingLevel());
        return building;
    }

    private ICitizenData hireInto(final IBuilding building, final BlockPos at) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = oakford.getCitizenManager().createAndRegisterCivilianData();
        oakford.getCitizenManager().spawnOrCreateCitizen(data, level, at);
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[researchgate] {} (#{}) hired into {}: {}", data.getName(), data.getId(), building.getClass().getSimpleName(), ok);
        return ok ? data : null;
    }

    private void hire() {
        for (final IBuilding t : towers) {
            final ICitizenData g = hireInto(t, t.getPosition().offset(2, 1, 2));
            if (g != null) {
                towerGuards.add(g);
            }
        }
        carterA = hireInto(postA, postA.getPosition().offset(-2, 1, 2));
    }

    // ------------------------------------------------------------------ helpers

    private ICitizenData citizen(final int id) {
        return oakford.getCitizenManager().getCivilian(id);
    }

    private AbstractEntityCitizen entity(final ICitizenData c) {
        return c == null ? null : c.getEntity().orElse(null);
    }

    private void healAll() {
        for (final ICitizenData g : towerGuards) {
            final AbstractEntityCitizen e = entity(g);
            if (e != null && e.isAlive()) {
                e.setHealth(e.getMaxHealth());
            }
        }
        FieldMedicine.forget();
    }

    private static ResourceLocation id(final String path) {
        return ResourceLocation.fromNamespaceAndPath(Warfare.MODID, path);
    }

    /** Put the research's own effects on Oakford, the way the game does when the University finishes it; none removes them all. */
    private void research(final String... names) {
        oakford.getResearchManager().getResearchEffects().removeAllEffects();
        for (final String name : names) {
            final IGlobalResearch r = IGlobalResearchTree.getInstance().getResearch(id("technology/" + name));
            if (r == null) {
                check("research " + name + " is in the tree to be applied", false, "missing");
                continue;
            }
            for (final IResearchEffect effect : r.getEffects()) {
                oakford.getResearchManager().getResearchEffects().applyEffect(effect);
            }
        }
    }

    private void load(final int bread) {
        InventoryUtils.addItemStackToProvider(postA, new ItemStack(Items.BREAD, bread));
        final String no = CaravanBayModule.of(postA).add(millbrook.getID(), new ItemStack(Items.BREAD), bread, Caravans.SEND, 0L);
        if (no != null) {
            LOGGER.info("[researchgate] could not load {} bread: {}", bread, Terms.text(no).getString());
        }
    }

    private static int count(final List<ItemStack> goods) {
        int n = 0;
        for (final ItemStack stack : goods) {
            n += stack.getCount();
        }
        return n;
    }

    private Caravans.Trip send() {
        load(64);
        final Caravans.Sent sent = Caravans.send(level, oakford, postA, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        trip = sent.trip();
        if (trip == null) {
            LOGGER.info("[researchgate] could not send: {}", Terms.text(sent.reason()).getString());
            return null;
        }
        escort = trip.guards.clone();
        setOut = trip.setOutWith;
        return trip;
    }

    /** The trip is long enough to be ambushed at 8 percent, rolled with this roll; the bandits are these, the point half way. */
    private void hooks(final double chanceRoll, final Integer base) {
        WarConfig.caravanAmbushChanceForTests = 8;
        WarConfig.caravanAmbushMinMinutesForTests = 0.5;
        Ambush.chanceRollForTests = chanceRoll;
        Ambush.whereForTests = 0.5;
        Ambush.banditsForTests = base;
        Ambush.hurtRollForTests = 0.99;
    }

    private void leave(final Caravans.Trip t) {
        Caravans.markReady(t.id);
        Caravans.of(server).tick(server, now());
    }

    private void strike(final Caravans.Trip t) {
        Caravans.of(server).tick(server, t.ambushAt);
    }

    private void home(final Caravans.Trip t) {
        final Caravans data = Caravans.of(server);
        t.arrive = now();
        data.tick(server, now());
        t.home = now();
        data.tick(server, now());
    }

    private double worth(final int[] ids, final boolean drilled) {
        double w = 0;
        for (final int id : ids) {
            w += drilled ? Ambush.strength(citizen(id), oakford) : Ambush.strength(citizen(id));
        }
        return w;
    }

    private static boolean near(final double a, final double b) {
        return Math.abs(a - b) < EPS;
    }

    // ------------------------------------------------------------------ the plan

    private void plan() {
        steps.add(this::files);
        steps.add(this::requirements);
        steps.add(this::nothing);
        steps.add(this::lookoutsBegin);
        steps.add(this::lookoutsVerify);
        steps.add(this::drillBegin);
        steps.add(this::drillVerify);
        steps.add(this::undrilledBegin);
        steps.add(this::undrilledVerify);
        steps.add(this::medicine);
    }

    // ------------------------------------------------------------------ 1: the files

    private static boolean costs(final IGlobalResearch r, final Item first, final int a, final Item second, final int b) {
        final List<SizedIngredient> list = r.getCostList();
        return list.size() == 2 && list.get(0).count() == a && list.get(0).ingredient().test(new ItemStack(first))
                && list.get(1).count() == b && list.get(1).ingredient().test(new ItemStack(second));
    }

    private boolean oneEffect(final IGlobalResearch r, final String effect, final double strength) {
        return r.getEffects().size() == 1 && id(effect).equals(r.getEffects().get(0).getId()) && near(r.getEffects().get(0).getEffect(), strength);
    }

    private void files() {
        final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();
        final IGlobalResearch drill = tree.getResearch(id("technology/escort_drill"));
        final IGlobalResearch medicine = tree.getResearch(id("technology/field_medicine"));
        final IGlobalResearch lookouts = tree.getResearch(id("technology/lookouts"));
        final boolean there = drill != null && medicine != null && lookouts != null;
        check("1. the three researches are in the tree, and so are their three effects", there
                        && tree.hasResearchEffect(id("effects/escort_drill")) && tree.hasResearchEffect(id("effects/field_medicine"))
                        && tree.hasResearchEffect(id("effects/lookouts")),
                drill + " " + medicine + " " + lookouts);
        if (!there) {
            return;
        }
        final ResourceLocation technology = ResourceLocation.fromNamespaceAndPath("minecolonies", "technology");
        check("1. each is in the Technology branch, Escort Drill after Roadcraft, Field Medicine after Escort Drill, Lookouts after Axles",
                technology.equals(drill.getBranch()) && technology.equals(medicine.getBranch()) && technology.equals(lookouts.getBranch())
                        && id("technology/roadcraft").equals(drill.getParent()) && id("technology/escort_drill").equals(medicine.getParent())
                        && id("technology/axles").equals(lookouts.getParent()),
                drill.getParent() + " / " + medicine.getParent() + " / " + lookouts.getParent());
        check("1. the tree lists them as children of their parents, next to the existing four, and Lookouts sorts after Waystations",
                tree.getResearch(id("technology/roadcraft")).getChildren().containsAll(List.of(id("technology/axles"), id("technology/falconry"),
                                id("technology/escort_drill")))
                        && tree.getResearch(id("technology/escort_drill")).getChildren().contains(id("technology/field_medicine"))
                        && tree.getResearch(id("technology/axles")).getChildren().containsAll(List.of(id("technology/waystations"), id("technology/lookouts")))
                        && tree.getResearch(id("technology/waystations")).getSortOrder() < lookouts.getSortOrder(),
                tree.getResearch(id("technology/roadcraft")).getChildren() + " " + tree.getResearch(id("technology/axles")).getChildren());
        check("1. depth: Escort Drill one step under Roadcraft, Field Medicine one under Escort Drill, Lookouts under Axles",
                drill.getDepth() == tree.getResearch(id("technology/roadcraft")).getDepth() + 1
                        && medicine.getDepth() == drill.getDepth() + 1
                        && lookouts.getDepth() == tree.getResearch(id("technology/axles")).getDepth() + 1,
                drill.getDepth() + " / " + medicine.getDepth() + " / " + lookouts.getDepth());
        check("1. costs in vanilla items: 4 shields and 32 arrows; 16 paper and 8 glistering melon slices; 2 spyglasses and 16 torches",
                costs(drill, Items.SHIELD, 4, Items.ARROW, 32) && costs(medicine, Items.PAPER, 16, Items.GLISTERING_MELON_SLICE, 8)
                        && costs(lookouts, Items.SPYGLASS, 2, Items.TORCH, 16),
                drill.getCostList().size() + " " + medicine.getCostList().size() + " " + lookouts.getCostList().size());
        check("1. one effect each, of its own: strengths 0.25, 1.0 and 0.3",
                oneEffect(drill, "effects/escort_drill", 0.25) && oneEffect(medicine, "effects/field_medicine", 1.0)
                        && oneEffect(lookouts, "effects/lookouts", 0.3),
                drill.getEffects().size() + " " + medicine.getEffects().size() + " " + lookouts.getEffects().size());
    }

    // ------------------------------------------------------------------ 2: what they need

    private boolean fulfilled(final IGlobalResearch r) {
        if (r.getResearchRequirements().isEmpty()) {
            return false;
        }
        for (final IResearchRequirement req : r.getResearchRequirements()) {
            if (!req.isFulfilled(oakford)) {
                return false;
            }
        }
        return true;
    }

    private void requirements() {
        final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();
        final IGlobalResearch[] three = {tree.getResearch(id("technology/escort_drill")), tree.getResearch(id("technology/field_medicine")),
                tree.getResearch(id("technology/lookouts"))};
        if (three[0] == null || three[1] == null || three[2] == null) {
            check("2. the researches are there to read the requirements of", false, "missing");
            return;
        }
        final IGlobalResearch roadcraft = tree.getResearch(id("technology/roadcraft"));
        final boolean at2 = fulfilled(three[0]) || fulfilled(three[1]) || fulfilled(three[2]);
        final boolean controlAt2 = fulfilled(roadcraft);
        final int before = postA.getBuildingLevel();
        postA.setBuildingLevel(3);
        final boolean at3 = fulfilled(three[0]) && fulfilled(three[1]) && fulfilled(three[2]);
        postA.setBuildingLevel(before);
        check("2. each needs a Caravan Post of level 3: not fulfilled with the post at level 2, fulfilled at 3 (Roadcraft's level 1 is fulfilled at 2)",
                !at2 && at3 && controlAt2, "level 2: " + at2 + ", level 3: " + at3 + ", roadcraft at 2: " + controlAt2);
    }

    // ------------------------------------------------------------------ 3: without them nothing changes

    private Caravans.Trip synthetic(final BlockPos from, final BlockPos to) {
        final Caravans.Trip t = new Caravans.Trip();
        t.kind = Caravans.KIND_CARAVAN;
        t.travel = 7200;
        t.post = from.asLong();
        t.dest = to.asLong();
        t.departed = 1000;
        t.arrive = 1000 + 7200;
        return t;
    }

    private void nothing() {
        research();
        WarConfig.caravanAmbushMinMinutesForTests = 6.0;
        WarConfig.caravanAmbushChanceForTests = 8;
        final ICitizenData g = towerGuards.get(0);
        final int adapt = g.getCitizenSkillHandler().getLevel(Skill.Adaptability);
        final int arms = Math.max(g.getCitizenSkillHandler().getLevel(Skill.Strength), g.getCitizenSkillHandler().getLevel(Skill.Agility));
        final double expect = 1.0 + ((adapt + arms) / 2) / 10.0;
        check("3. without the researches the readers say 0, a guard counts 1 + combat / 10 as before and the chance is the configured 8",
                Caravans.escortDrill(oakford) == 0.0 && Caravans.lookouts(oakford) == 0.0 && near(Ambush.strength(g, oakford), expect)
                        && near(Ambush.strength(g), expect) && near(Ambush.chance(oakford), 8.0) && near(Ambush.chance(null), 8.0),
                Caravans.escortDrill(oakford) + " " + Caravans.lookouts(oakford) + " " + Ambush.strength(g, oakford) + " / " + expect
                        + ", chance " + Ambush.chance(oakford));
        final BlockPos zero = BlockPos.ZERO;
        final BlockPos east = new BlockPos(800, 64, 0);
        Ambush.chanceRollForTests = 0.06;
        final boolean plain = Ambush.decide(synthetic(zero, east), oakford) && Ambush.decide(synthetic(zero, east));
        check("3. without Lookouts a roll of 0.06 ambushes at 8 percent", plain, "");
        Ambush.chanceRollForTests = null;
        WarConfig.caravanAmbushMinMinutesForTests = null;
        WarConfig.caravanAmbushChanceForTests = null;
    }

    // ------------------------------------------------------------------ 4: Lookouts

    private void lookoutsBegin() {
        // the plain run first: the roll that 8 percent lets through ambushes a real trip when it leaves
        research();
        hooks(0.06, 2);
        final Caravans.Trip t = send();
        if (t == null) {
            check("4. a caravan can be sent from the post", false, "no trip");
            return;
        }
        leave(t);
        check("4. without Lookouts a long trip rolled 0.06 at 8 percent is ambushed when it leaves",
                Caravans.OUT.equals(t.phase) && t.ambushAt > 0L, t.phase + ", ambushAt " + t.ambushAt);
        home(t);
    }

    private void lookoutsVerify() {
        healAll();
        research("lookouts");
        final BlockPos zero = BlockPos.ZERO;
        final BlockPos east = new BlockPos(800, 64, 0);
        WarConfig.caravanAmbushMinMinutesForTests = 6.0;
        WarConfig.caravanAmbushChanceForTests = 8;
        final double chance = Ambush.chance(oakford);
        Ambush.chanceRollForTests = 0.05;
        final boolean low = Ambush.decide(synthetic(zero, east), oakford);
        Ambush.chanceRollForTests = 0.06;
        final boolean high = Ambush.decide(synthetic(zero, east), oakford);
        check("4. with Lookouts the chance is 0.7 times (5.6 instead of 8 percent): a roll of 0.05 still ambushes, 0.06 no longer does",
                near(Caravans.lookouts(oakford), 0.3) && near(chance, 5.6) && low && !high,
                Caravans.lookouts(oakford) + " " + chance + " " + low + " " + high);
        check("4. nothing else changes with Lookouts alone: a guard counts as before",
                Caravans.escortDrill(oakford) == 0.0 && near(Ambush.strength(towerGuards.get(0), oakford), Ambush.strength(towerGuards.get(0))), "");
        // and on a real trip leaving the post: the wiring in leave()
        hooks(0.06, 2);
        final Caravans.Trip t = send();
        if (t == null) {
            check("4. a caravan can be sent from the post with Lookouts", false, "no trip");
            return;
        }
        leave(t);
        check("4. the same roll of 0.06 does not ambush a real trip of a colony with Lookouts when it leaves (read from the sending colony)",
                Caravans.OUT.equals(t.phase) && t.ambushAt == 0L && t.ambush.isEmpty(), t.phase + ", ambushAt " + t.ambushAt);
        home(t);
    }

    // ------------------------------------------------------------------ 5: Escort Drill

    private void drillBegin() {
        healAll();
        Ambush.chanceRollForTests = null;
        for (final ICitizenData g : towerGuards) {
            g.getCitizenSkillHandler().incrementLevel(Skill.Adaptability, 60);
            g.getCitizenSkillHandler().incrementLevel(Skill.Strength, 60);
        }
        research("escort_drill");
        final ICitizenData g = towerGuards.get(0);
        check("5. with Escort Drill a guard counts 1.25 times (the reader says a quarter); asked without the colony he counts as before",
                near(Caravans.escortDrill(oakford), 0.25) && near(Ambush.strength(g, oakford), Ambush.strength(g) * 1.25)
                        && near(Ambush.strength(g, null), Ambush.strength(g)) && Caravans.lookouts(oakford) == 0.0,
                Caravans.escortDrill(oakford) + " " + Ambush.strength(g, oakford) + " vs " + Ambush.strength(g));
        final Caravans.Trip t = send();
        if (t == null || t.guards.length != 2) {
            check("5. a caravan from the post with its two assigned guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        final double plain = worth(escort, false);
        final double drilled = worth(escort, true);
        bandits = (int) Math.floor(drilled - 1.0e-6);
        hooks(0.0, bandits);
        WarConfig.caravanAmbushChanceForTests = 100;
        leave(t);
        strike(t);
        check("5. an escort worth " + String.format("%.2f", plain) + " (" + String.format("%.2f", drilled) + " with Escort Drill) drives off "
                        + bandits + " bandits only with the research: nothing lost",
                plain < bandits && drilled >= bandits && Ambush.DRIVEN_OFF.equals(t.ambush) && count(t.goods) == setOut && t.robbed == 0,
                t.ambush + ", goods " + count(t.goods) + " of " + setOut);
        home(t);
    }

    private void drillVerify() {
        healAll();
    }

    private void undrilledBegin() {
        research();
        final Caravans.Trip t = send();
        if (t == null || t.guards.length != 2) {
            check("5. a second caravan from the post with its two guards", false, t == null ? "no trip" : escort.length + " guards");
            return;
        }
        hooks(0.0, bandits);
        WarConfig.caravanAmbushChanceForTests = 100;
        leave(t);
        strike(t);
        final int left = count(t.goods);
        check("5. the same fight without the research is lost: goods are taken, at most half of what the caravan set out with",
                Ambush.LOST.equals(t.ambush) && left < setOut && left >= setOut / 2, t.ambush + ", goods " + left + " of " + setOut);
        home(t);
    }

    private void undrilledVerify() {
        healAll();
    }

    // ------------------------------------------------------------------ 6: Field Medicine

    private float health(final ICitizenData g) {
        return entity(g).getHealth();
    }

    private void hurt(final ICitizenData g, final float to) {
        entity(g).setHealth(to);
    }

    private void medicine() {
        final ICitizenData g = towerGuards.get(0);
        final ICitizenData other = towerGuards.get(2);
        if (entity(g) == null || entity(other) == null) {
            check("6. the guards are in the world", false, entity(g) + " " + entity(other));
            return;
        }
        final float max = entity(g).getMaxHealth();

        // without the research: nothing is added to what he heals by himself
        research();
        FieldMedicine.forget();
        hurt(g, 4f);
        FieldMedicine.pass(level);
        hurt(g, 6f);
        FieldMedicine.pass(level);
        check("6. without Field Medicine a wounded guard at rest keeps only what he healed by himself (4 -> 6 stays 6)",
                health(g) == 6f, "health " + health(g));

        // with it: twice what he gained between two passes, through the caravan clock's own slow pass
        research("field_medicine");
        FieldMedicine.forget();
        hurt(g, 4f);
        Caravans.of(server).slowPass(server);          // the first pass takes a reading
        final float afterFirst = health(g);
        hurt(g, 6f);                                   // what MineColonies healed in between
        Caravans.of(server).slowPass(server);
        check("6. with Field Medicine the clock's slow pass makes a wounded guard of the post heal twice as fast: he gained 2 by himself and is given 2 more (4 -> 6 -> 8)",
                near(WarResearch.strength(oakford, WarResearch.FIELD_MEDICINE), 1.0) && afterFirst == 4f && health(g) == 8f,
                "first " + afterFirst + ", then " + health(g));

        // never above his full health
        FieldMedicine.forget();
        hurt(g, max - 3f);
        FieldMedicine.pass(level);
        hurt(g, max - 1f);
        FieldMedicine.pass(level);
        check("6. never above his full health: 3 below the top, he gains 2 and is given 2 more, and stops at the top",
                health(g) == max, "health " + health(g) + " of " + max);

        // not a guard who is assigned to no post
        FieldMedicine.forget();
        hurt(other, 4f);
        FieldMedicine.pass(level);
        hurt(other, 6f);
        FieldMedicine.pass(level);
        check("6. a guard who is not assigned to a Caravan Post gets nothing extra", health(other) == 6f, "health " + health(other));

        // not while he is away
        FieldMedicine.forget();
        hurt(g, 4f);
        FieldMedicine.pass(level);
        Standing.setOnCampaign(g, true);
        hurt(g, 6f);
        FieldMedicine.pass(level);
        final float away = health(g);
        Standing.setOnCampaign(g, false);
        check("6. not while he is away on a campaign or a trip", away == 6f, "health " + away);

        // not when he gained nothing (hurt again); a new wound starts a new count
        FieldMedicine.forget();
        hurt(g, 4f);
        FieldMedicine.pass(level);
        hurt(g, 3f);
        FieldMedicine.pass(level);
        final float again = health(g);
        hurt(g, 5f);
        FieldMedicine.pass(level);
        check("6. a guard who gained nothing (he was hurt again) is given nothing; the next gain is doubled from the new low (3 -> 5 -> 7)",
                again == 3f && health(g) == 7f, "again " + again + ", then " + health(g));

        // a guard held by a caravan still leaving is left alone (hurt, but over half: a wounded one would not ride at all)
        FieldMedicine.forget();
        healAll();
        hurt(g, 0.7f * max);
        FieldMedicine.pass(level);
        load(64);
        final Caravans.Sent sent = Caravans.send(level, oakford, postA, millbrook.getID(), -1, Caravans.BY_CARAVAN);
        final float low = health(g);
        hurt(g, low + 4f);
        FieldMedicine.pass(level);
        final boolean held = sent.trip() != null && Caravans.holds(level, oakford.getID(), g.getId());
        check("6. a guard sent with a caravan (the clock holds him) is not healed extra before it leaves",
                held && health(g) == low + 4f, "held " + held + ", health " + health(g) + " from " + low
                        + (sent.trip() == null ? ", " + Terms.text(sent.reason()).getString() : ""));
        if (sent.trip() != null) {
            leave(sent.trip());
            home(sent.trip());
        }
    }
}
