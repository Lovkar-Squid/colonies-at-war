package me.lovkar.recipegate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.crafting.CustomRecipe;
import com.minecolonies.core.colony.crafting.CustomRecipeManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Rig gate for 0.4.3: which MineColonies crafter learns each Colonies at War recipe.
 *
 * <p>MineColonies decides whether a hut may learn a recipe in
 * {@code AbstractCraftingBuildingModule#addRecipe} -> {@code canRecipeBeAdded} -> {@code isRecipeCompatible}
 * (per crafter, e.g. {@code BuildingStonemason.CraftingModule}), which reads the item tags
 * {@code minecolonies:<crafter>_product} / {@code _product_excluded} / {@code _ingredient} / {@code _ingredient_excluded}
 * through {@code CraftingUtils#isRecipeCompatibleBasedOnTags}. This gate builds each recipe the way the teach window
 * does (a 3x3 grid, the vanilla recipe's result, {@code RecipeStorage} with grid size 3 and no intermediate block, as
 * in {@code AddRemoveRecipeMessage}), registers it with {@code checkOrAddRecipe} and asks every crafting hut of the
 * colony {@code canRecipeBeAdded}; the expected crafter then really learns it with {@code addRecipe}.</p>
 *
 * <p>Then a builder asks for 3 stone parapets and 3 palisade parapets (the two recipes no worker could learn in
 * 0.4.2): the request must go to the stonemason's and the sawmill's crafting resolver, and the worker must craft them
 * out of the ramparts / palisades waiting in his hut.</p>
 *
 * <p>Before any of that (0.4.3, second commit) the huts are fresh and untaught: CaW ships always-known recipes as
 * MineColonies crafter recipes ({@code data/minecolonies/crafterrecipes/<crafter>/colonies_at_war_*.json}, loaded by
 * {@code CrafterRecipeListener} into {@code CustomRecipeManager}, handed to each hut's crafting module by
 * {@code AbstractCraftingBuildingModule#checkForWorkerSpecificRecipes} on an ACTIVE colony's 500-tick building tick,
 * which the gate runs itself because the rig has no player near the colony to make it ACTIVE). The gate waits for the
 * level-1 sawmill and stonemason to know all six wall items through MineColonies' own lookup ({@code getFirstRecipe}),
 * checks that those recipes take none of the hut's recipe slots, and then lets the builder ask for each item in two
 * rounds (palisade + ramparts from raw materials, then the three parapets): every ask must go to the right crafter's
 * resolver and the worker must craft it out of the materials put in his hut, with no recipe taught.</p>
 *
 * <p>Recipes commit (0.4.3, third): the palisade is now {@code L S L / L S L} (any log, stick) -> 6 at a crafting table, and
 * the sawmill knows only the oak palisade (4 oak logs + 2 sticks -> 6) untaught. The gate checks the crafting table
 * ({@code craftingTable}): four logs in a 2x2 give vanilla's wood again, the new grid gives 6 palisades, and nothing of
 * Colonies at War sits in the 2x2 log grid; and an empty sawmill's ask for palisades ({@link Phase#EMPTY}) must ask for oak
 * logs and sticks, no other log kind.</p>
 */
@Mod("recipegate")
public final class RecipeGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("recipegate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    /** Ticks MineColonies gets to hand the fresh huts their always-known recipes (polled every 20). */
    private static final int KNOWN_WAIT = 1200;
    /** Ticks the empty-hut ask may take to show its child requests. */
    private static final int EMPTY_LIMIT = 600;
    /** Ticks one untaught round may take (the stonemason crafts two of its three asks). */
    private static final int ROUND_LIMIT = 3600;
    /** Ticks the taught ask (the 0.4.3 first-commit part) may take after the builder asks. */
    private static final int ASK_LIMIT = 3600;
    /** The whole gate, inside run-rig's 780 s. */
    private static final int MAX_TICKS = 13200;
    private static final int[] CENTRE = {8, 8};

    /** The Colonies at War items CaW's blueprints make the builder ask for, and the crafter that must learn each. */
    private static final String[][] NEEDED = {
            {"colonies_at_war:palisade", "sawmill"},
            {"colonies_at_war:palisade_parapet", "sawmill"},
            {"colonies_at_war:stone_rampart", "stonemason"},
            {"colonies_at_war:stone_parapet", "stonemason"},
            {"colonies_at_war:fortified_rampart", "stonemason"},
            {"colonies_at_war:fortified_parapet", "stonemason"}};
    /** Per NEEDED row: the always-known recipes CaW ships for it (one per log for the palisade) and one craft's yield. */
    private static final int[][] KNOWN_SHAPE = {{1, 6}, {1, 3}, {1, 4}, {1, 3}, {1, 6}, {1, 3}};
    /** CaW's crafter-recipe files start with this, so nothing of MineColonies' is overwritten. */
    private static final String PREFIX = "colonies_at_war_";

    /** One untaught ask: the builder wants {@code count} (one craft) of {@code item}; the crafter's hut first gets {@code hut} ("id*n"). */
    private record Ask(String item, int count, String crafter, String... hut) {
    }

    /** Round 1: from raw materials (the sawmill knows only the oak palisade: 4 oak logs + 2 sticks make 6). */
    private static final Ask[] RAW_ROUND = {
            new Ask("colonies_at_war:palisade", 6, "sawmill", "minecraft:oak_log*4", "minecraft:stick*2"),
            new Ask("colonies_at_war:stone_rampart", 4, "stonemason", "minecraft:stone_bricks*4"),
            new Ask("colonies_at_war:fortified_rampart", 6, "stonemason", "minecraft:deepslate_bricks*8", "minecraft:iron_ingot*1")};
    /** Round 2: the three parapets. */
    private static final Ask[] PARAPET_ROUND = {
            new Ask("colonies_at_war:palisade_parapet", 3, "sawmill", "colonies_at_war:palisade*3"),
            new Ask("colonies_at_war:stone_parapet", 3, "stonemason", "colonies_at_war:stone_rampart*3"),
            new Ask("colonies_at_war:fortified_parapet", 3, "stonemason", "colonies_at_war:fortified_rampart*3")};

    /** Hut blocks: untagged, as MineColonies' own; they stay learnable where 0.4.2 had them (MineColonies' builder hut beside). */
    private static final String[][] HUTS = {
            {"colonies_at_war:blockhutcaravanpost", "sawmill"},
            {"colonies_at_war:blockhutwarroom", "sawmill"},
            {"colonies_at_war:blockhutwalltower", "stonemason"},
            {"minecolonies:blockhutbuilder", "sawmill"}};
    /** Vanilla recipes each crafter takes: the new tags must not take any away. */
    private static final String[][] VANILLA = {
            {"minecraft:oak_planks", "sawmill"},
            {"minecraft:oak_stairs", "sawmill"},
            {"minecraft:stone_bricks", "stonemason"},
            {"minecraft:stone_brick_wall", "stonemason"},
            {"minecraft:iron_nugget", "blacksmith"},
            {"minecraft:shears", "blacksmith"},
            {"minecraft:rail", "mechanic"}};
    /** Logged in the table only: the wall planner is a player's tool no colony asks for. */
    private static final String[] INFO = {"colonies_at_war:wall_planner"};
    /** The four crafters whose rules could reach these items; for the wall items none but the chosen one may say yes. */
    private static final String[] MAIN = {"sawmill", "stonemason", "blacksmith", "mechanic"};
    /** Every MineColonies hut that might have a crafting-table module; the ones that do make the table's columns. */
    private static final String[] CRAFTER_HUTS = {
            "blockhutsawmill", "blockhutstonemason", "blockhutblacksmith", "blockhutmechanic", "blockhutfletcher", "blockhutdyer",
            "blockhutglassblower", "blockhutfarmer", "blockhutbaker", "blockhutcook", "blockhutkitchen", "blockhutplantation",
            "blockhutalchemist", "blockhutnetherworker", "blockhutlumberjack", "blockhutenchanter", "blockhutsmeltery",
            "blockhutstonesmeltery", "blockhutflorist", "blockhutcrusher", "blockhutsifter", "blockhutconcretemixer",
            "blockhutcomposter"};

    private enum Phase { KNOWN, RAW, PARAPETS, EMPTY, TEACH, ASK }

    private int tick;
    private Phase phase;
    private int phaseAt;
    private Ask[] round;
    private IToken<?>[] roundAsks;
    private int[] roundBase;
    private int[] roundDoneAt;
    private MinecraftServer server;
    private ServerLevel level;
    private IColony colony;
    private IBuilding builderHut;
    private ICitizenData builder;
    private ICitizenData mason;
    private ICitizenData sawyer;
    /** crafter (building schematic name) -> its hut */
    private final Map<String, IBuilding> huts = new LinkedHashMap<>();
    /** crafter -> its crafting-table module */
    private final Map<String, AbstractCraftingBuildingModule> crafters = new LinkedHashMap<>();
    /** recipe id -> the token the teach path registered */
    private final Map<String, IToken<?>> tokens = new LinkedHashMap<>();
    private final List<long[]> forced = new ArrayList<>();
    private IToken<?> stoneAsk;
    private IToken<?> palisadeAsk;
    private IToken<?> emptyAsk;
    private int askAt;
    private int stoneDoneAt = -1;
    private int palisadeDoneAt = -1;
    private int fails;
    private int checks;
    private boolean finished;

    public RecipeGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[recipegate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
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
                if (colony == null || builderHut == null || !crafters.containsKey("sawmill") || !crafters.containsKey("stonemason")) {
                    check("the colony and its huts to test with", false, "setup failed: crafters " + crafters.keySet());
                    finish();
                    return;
                }
                craftingTable();
                hire();
                enter(tableOnly() ? Phase.TEACH : Phase.KNOWN);
            } else if (phase != null) {
                step(tick - phaseAt);
            }
            if (!finished && tick >= MAX_TICKS) {
                check("the gate finished before the time ran out", false, "tick " + tick);
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[recipegate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
        }
    }

    private void enter(final Phase next) {
        phase = next;
        phaseAt = tick;
    }

    private void step(final int t) {
        switch (phase) {
            case KNOWN -> {
                if (t % 500 == 20) {
                    buildingTick(t);
                }
                if (t % 20 == 0 && t > 20 && (allKnown() || t >= KNOWN_WAIT)) {
                    LOGGER.info("[recipegate] {} ticks after the hire the fresh huts {} their wall recipes", t, allKnown() ? "know" : "still do not know");
                    checkKnown();
                    startRound("raw materials", RAW_ROUND);
                    enter(Phase.RAW);
                }
            }
            case RAW, PARAPETS -> {
                if (t == 20) {
                    roundAssigned();
                } else if (t > 20 && t % 40 == 0 && roundWatch(t, t + 40 > ROUND_LIMIT)) {
                    endRound();
                    if (phase == Phase.RAW) {
                        startRound("parapets", PARAPET_ROUND);
                        enter(Phase.PARAPETS);
                    } else {
                        enter(Phase.EMPTY);
                    }
                }
            }
            case EMPTY -> {
                if (t == 1) {
                    startEmpty();
                } else if (t > 1 && t % 20 == 0 && emptyWatch(t, t >= EMPTY_LIMIT)) {
                    enter(Phase.TEACH);
                }
            }
            case TEACH -> {
                if (t == 40) {
                    teach();
                    if (tableOnly()) {
                        LOGGER.info("[recipegate] mode 'table': no builder's ask in this run");
                        finish();
                    } else {
                        enter(Phase.ASK);
                    }
                }
            }
            case ASK -> {
                if (t == 50) {
                    ask();
                } else if (t == 70) {
                    assigned();
                } else if (t > 70 && t % 40 == 0) {
                    watch(t, t + 40 > 70 + ASK_LIMIT);
                }
            }
        }
    }

    /** run-rig.ps1 -Mode table: the learn table and its checks only (to read an older jar's table). */
    private static boolean tableOnly() {
        try {
            return java.nio.file.Files.readString(java.nio.file.Path.of("probe-mode.txt")).trim().equals("table");
        } catch (final java.io.IOException | RuntimeException ex) {
            return false;
        }
    }

    private void finish() {
        finished = true;
        try {
            for (final long[] chunk : forced) {
                level.setChunkForced((int) chunk[0], (int) chunk[1], false);
            }
        } finally {
            LOGGER.info("[recipegate] {} checks, {} failed", checks, fails);
            LOGGER.info("[recipegate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
            server.halt(false);
        }
    }

    // ------------------------------------------------------------------ the colony

    private void setUp() {
        level = server.overworld();
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                final int x = (CENTRE[0] >> 4) + cx;
                final int z = (CENTRE[1] >> 4) + cz;
                level.setChunkForced(x, z, true);
                forced.add(new long[] {x, z});
            }
        }
        final BlockPos centre = surface(CENTRE[0], CENTRE[1]);
        final FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("testmark_owner".getBytes()), "testmark_owner"));
        owner.setPos(centre.getX() + 0.5, centre.getY(), centre.getZ() + 0.5);
        colony = IColonyManager.getInstance().createColony(level, centre, owner, "Testmark", "Medieval Oak");
        if (colony == null) {
            check("the colony is created", false, "null");
            return;
        }
        hut(centre, block("minecolonies", "blockhuttownhall"));
        builderHut = hut(centre.offset(0, 0, -10), block("minecolonies", "blockhutbuilder"));
        int i = 0;
        for (final String id : CRAFTER_HUTS) {
            final ResourceLocation key = ResourceLocation.fromNamespaceAndPath("minecolonies", id);
            if (!BuiltInRegistries.BLOCK.containsKey(key)) {
                LOGGER.info("[recipegate] {} is not a block in this MineColonies", key);
                continue;
            }
            final BlockPos at = surface(CENTRE[0] - 15 + 6 * (i % 6), CENTRE[1] + 8 + 6 * (i / 6));
            i++;
            final IBuilding b = hut(at, BuiltInRegistries.BLOCK.get(key));
            if (b == null) {
                continue;
            }
            final List<AbstractCraftingBuildingModule.Crafting> modules = b.getModulesByType(AbstractCraftingBuildingModule.Crafting.class);
            if (modules.isEmpty()) {
                continue;
            }
            huts.put(b.getSchematicName(), b);
            crafters.put(b.getSchematicName(), modules.get(0));
            if (modules.size() > 1) {
                LOGGER.info("[recipegate] {} has {} crafting-table modules; the table uses the first ({})", b.getSchematicName(),
                        modules.size(), modules.get(0).getCustomRecipeKey());
            }
        }
        LOGGER.info("[recipegate] crafters with a crafting-table module: {}", crafters.keySet());
    }

    private BlockPos surface(final int x, final int z) {
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
    }

    private static Block block(final String ns, final String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(ns, id));
    }

    private IBuilding hut(final BlockPos pos, final Block block) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        final BlockEntity te = level.getBlockEntity(pos);
        if (!(te instanceof AbstractTileEntityColonyBuilding hut)) {
            LOGGER.info("[recipegate] no hut block entity at {} ({})", pos, BuiltInRegistries.BLOCK.getKey(block));
            return null;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(pos);
        if (building == null) {
            building = colony.getServerBuildingManager().addNewBuilding(hut, level);
        }
        if (building != null && building.getBuildingLevel() < 1) {
            building.setBuildingLevel(1);
        }
        return building;
    }

    private ICitizenData hireInto(final IBuilding building) {
        final WorkerBuildingModule module = building.getFirstModuleOccurance(WorkerBuildingModule.class);
        final ICitizenData data = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCitizen(data, level, building.getPosition().offset(2, 1, 2));
        final boolean ok = module != null && module.assignCitizen(data);
        LOGGER.info("[recipegate] {} hired into {}: {} -> {}", data.getName(), building.getSchematicName(), ok,
                data.getJob() == null ? "no job" : data.getJob().getClass().getSimpleName());
        return data;
    }

    private void hire() {
        builder = hireInto(builderHut);
        mason = hireInto(huts.get("stonemason"));
        sawyer = hireInto(huts.get("sawmill"));
    }

    // ------------------------------------------------------------------ always known, no teaching (0.4.3)

    private static IRecipeStorage storage(final IToken<?> token) {
        return IColonyManager.getInstance().getRecipeManager().getRecipes().get(token);
    }

    private static String path(final String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private ICitizenData worker(final String crafter) {
        return "sawmill".equals(crafter) ? sawyer : mason;
    }

    private static String workerName(final String crafter) {
        return "sawmill".equals(crafter) ? "sawyer" : "stonemason";
    }

    /** The recipes this crafter holds for the item, by source: a CaW crafter-recipe id, or "taught". */
    private static List<String> sources(final AbstractCraftingBuildingModule module, final Item it) {
        final List<String> out = new ArrayList<>();
        for (final IToken<?> token : module.getRecipes()) {
            final IRecipeStorage s = storage(token);
            if (s != null && s.getPrimaryOutput().is(it)) {
                out.add(s.getRecipeSource() == null ? "taught" : s.getRecipeSource().toString());
            }
        }
        return out;
    }

    private static boolean fromCaw(final IRecipeStorage s) {
        return s != null && s.getRecipeSource() != null && s.getRecipeSource().getPath().contains("/" + PREFIX);
    }

    /** MineColonies' own lookup: the hut's first recipe for the item, from CaW's data, with every variant there. */
    private boolean knows(final int i) {
        final AbstractCraftingBuildingModule module = crafters.get(NEEDED[i][1]);
        final Item it = item(NEEDED[i][0]);
        final IRecipeStorage first = module.getFirstRecipe(new ItemStack(it));
        int fromData = 0;
        for (final String src : sources(module, it)) {
            if (src.contains("/" + PREFIX)) {
                fromData++;
            }
        }
        return fromCaw(first) && first.getPrimaryOutput().getCount() == KNOWN_SHAPE[i][1] && fromData == KNOWN_SHAPE[i][0];
    }

    private boolean allKnown() {
        for (int i = 0; i < NEEDED.length; i++) {
            if (!knows(i)) {
                return false;
            }
        }
        return true;
    }

    private static String describe(final IRecipeStorage s) {
        if (s == null) {
            return "none";
        }
        final List<String> in = new ArrayList<>();
        for (final ItemStorage st : s.getCleanedInput()) {
            in.add(st.getAmount() + " " + BuiltInRegistries.ITEM.getKey(st.getItem()).getPath());
        }
        return in + " -> " + s.getPrimaryOutput().getCount() + " " + BuiltInRegistries.ITEM.getKey(s.getPrimaryOutput().getItem()).getPath()
                + " (" + (s.getRecipeSource() == null ? "taught" : s.getRecipeSource()) + ")";
    }

    private static int call(final String method, final AbstractCraftingBuildingModule module) throws ReflectiveOperationException {
        final Method m = AbstractCraftingBuildingModule.class.getDeclaredMethod(method);
        m.setAccessible(true);
        return (Integer) m.invoke(module);
    }

    /**
     * An ACTIVE colony runs its buildings' colony tick every 500 ticks ({@code Colony#worldTickSlow} ->
     * {@code RegisteredStructureManager#onColonyTick} -> {@code AbstractBuilding#onColonyTick} -> the crafting module's
     * {@code onColonyTick} -> {@code checkForWorkerSpecificRecipes}). A colony is ACTIVE only with a player near it
     * ({@code Colony#updateState}: close subscribers); the rig has none, so its colony stays INACTIVE and that tick never
     * comes. The gate runs the same building tick itself, as the colony would with the owner at home.
     */
    private void buildingTick(final int t) {
        LOGGER.info("[recipegate] {} ticks after the hire: colony state {}, no player near; the gate runs the colony's 500-tick building tick",
                t, colony.getState());
        colony.getServerBuildingManager().onColonyTick(colony);
    }

    private void checkKnown() {
        final Map<String, Integer> loaded = new LinkedHashMap<>();
        for (final String c : new String[] {"sawmill", "stonemason"}) {
            final String key = crafters.get(c).getCustomRecipeKey();
            int n = 0;
            for (final CustomRecipe r : CustomRecipeManager.getInstance().getRecipes(key)) {
                if (r.getRecipeId().getPath().contains("/" + PREFIX)) {
                    n++;
                }
            }
            loaded.put(key, n);
        }
        check("MineColonies loads CaW's crafter recipes: 2 for sawmill_crafting (the oak palisade, the parapet), 4 for stonemason_crafting",
                Integer.valueOf(2).equals(loaded.get("sawmill_crafting")) && Integer.valueOf(4).equals(loaded.get("stonemason_crafting")), loaded);
        final IRecipeStorage palisade = crafters.get("sawmill").getFirstRecipe(new ItemStack(item("colonies_at_war:palisade")));
        final Map<String, Integer> palisadeIn = new LinkedHashMap<>();
        if (palisade != null) {
            for (final ItemStorage st : palisade.getCleanedInput()) {
                palisadeIn.put(BuiltInRegistries.ITEM.getKey(st.getItem()).toString(), st.getAmount());
            }
        }
        check("untaught: the sawmill's only palisade recipe is the oak one: 4 oak logs + 2 sticks -> 6",
                palisade != null && palisade.getPrimaryOutput().getCount() == 6 && palisadeIn.size() == 2
                        && Integer.valueOf(4).equals(palisadeIn.get("minecraft:oak_log")) && Integer.valueOf(2).equals(palisadeIn.get("minecraft:stick"))
                        && sources(crafters.get("sawmill"), item("colonies_at_war:palisade")).size() == 1,
                describe(palisade) + "; palisade recipes held " + sources(crafters.get("sawmill"), item("colonies_at_war:palisade")));
        for (int i = 0; i < NEEDED.length; i++) {
            final AbstractCraftingBuildingModule module = crafters.get(NEEDED[i][1]);
            final Item it = item(NEEDED[i][0]);
            final List<String> src = sources(module, it);
            check("untaught: a fresh level-" + huts.get(NEEDED[i][1]).getBuildingLevel() + " " + NEEDED[i][1] + " with a worker knows " + NEEDED[i][0]
                            + " from the start (getFirstRecipe; " + KNOWN_SHAPE[i][0] + " recipe" + (KNOWN_SHAPE[i][0] > 1 ? "s" : "") + ", makes "
                            + KNOWN_SHAPE[i][1] + ")", knows(i) && !src.contains("taught"),
                    "first " + describe(module.getFirstRecipe(new ItemStack(it))) + "; " + src.size() + " held" + (src.size() > 1 ? "" : " " + src));
        }
        for (final String c : new String[] {"sawmill", "stonemason"}) {
            final AbstractCraftingBuildingModule module = crafters.get(c);
            try {
                final int used = call("getActiveRecipes", module);
                final int max = call("getMaxRecipes", module);
                check("untaught: the " + c + "'s always-known recipes take none of its recipe slots", used == 0 && module.getRecipes().size() > 0,
                        module.getRecipes().size() + " recipes listed, slots used " + used + " of " + max);
            } catch (final ReflectiveOperationException | RuntimeException ex) {
                check("untaught: the " + c + "'s always-known recipes take none of its recipe slots", false, ex.toString());
            }
        }
    }

    private void startRound(final String name, final Ask[] asks) {
        round = asks;
        roundAsks = new IToken<?>[asks.length];
        roundBase = new int[asks.length];
        roundDoneAt = new int[asks.length];
        Arrays.fill(roundDoneAt, -1);
        final List<String> said = new ArrayList<>();
        for (final Ask a : asks) {
            for (final String h : a.hut()) {
                final String[] p = h.split("\\*");
                put(huts.get(a.crafter()), item(p[0]), Integer.parseInt(p[1]));
            }
        }
        for (int i = 0; i < asks.length; i++) {
            final Ask a = asks[i];
            roundBase[i] = made(item(a.item()), huts.get(a.crafter()), worker(a.crafter()));
            roundAsks[i] = builderHut.createRequest(builder, new Stack(new ItemStack(item(a.item())), a.count(), a.count()), false);
            said.add(a.count() + " " + path(a.item()) + " (" + a.crafter() + " holds " + String.join(", ", a.hut()) + ")");
        }
        LOGGER.info("[recipegate] untaught round '{}': {} asks for {}", name, builder.getName(), said);
    }

    private void roundAssigned() {
        for (int i = 0; i < round.length; i++) {
            final Ask a = round[i];
            final IBuilding hut = huts.get(a.crafter());
            check("untaught: the builder's ask for " + a.count() + " " + path(a.item()) + " goes to the " + a.crafter() + "'s crafting resolver",
                    resolvedBy(roundAsks[i], hut), resolver(roundAsks[i]) + ", " + a.crafter() + " at " + hut.getPosition().toShortString());
        }
    }

    private boolean roundWatch(final int t, final boolean last) {
        boolean all = true;
        final int[] now = new int[round.length];
        for (int i = 0; i < round.length; i++) {
            final Ask a = round[i];
            now[i] = made(item(a.item()), huts.get(a.crafter()), worker(a.crafter())) - roundBase[i];
            if (roundDoneAt[i] < 0 && now[i] >= a.count()) {
                roundDoneAt[i] = t;
            }
            all &= roundDoneAt[i] >= 0;
        }
        if (t % 400 == 0 || all || last) {
            for (int i = 0; i < round.length; i++) {
                LOGGER.info("[recipegate] {} ticks: {} {} made, {} {}; ask: {}", t, now[i], path(round[i].item()), workerName(round[i].crafter()),
                        ai(worker(round[i].crafter())), tree(roundAsks[i], 0));
            }
        }
        if (!all && !last) {
            return false;
        }
        for (int i = 0; i < round.length; i++) {
            final Ask a = round[i];
            check("untaught: the " + workerName(a.crafter()) + " crafts the builder's " + a.count() + " " + path(a.item()) + " out of the "
                            + String.join(" + ", a.hut()) + " in his hut", roundDoneAt[i] >= 0,
                    roundDoneAt[i] >= 0 ? "made by " + roundDoneAt[i] + " ticks after the ask" : "only " + now[i] + " after " + t + " ticks");
        }
        return true;
    }

    /** Closes the round: its asks are cancelled and what it made is taken away, so the next ask counts only its own. */
    private void endRound() {
        for (final IToken<?> token : roundAsks) {
            try {
                colony.getRequestManager().updateRequestState(token, RequestState.CANCELLED);
            } catch (final RuntimeException ex) {
                LOGGER.info("[recipegate] cancelling {}: {}", token, ex.toString());
            }
        }
        final List<String> gone = new ArrayList<>();
        for (final Ask a : round) {
            gone.add(purge(item(a.item())) + " " + path(a.item()));
        }
        LOGGER.info("[recipegate] round closed: asks cancelled, taken away {}", gone);
    }

    private int purge(final Item it) {
        final List<IItemHandler> handlers = new ArrayList<>();
        for (final IBuilding b : List.of(huts.get("sawmill"), huts.get("stonemason"), builderHut)) {
            handlers.addAll(b.getHandlers());
        }
        for (final ICitizenData d : List.of(sawyer, mason, builder)) {
            handlers.add(d.getInventory());
        }
        int n = 0;
        for (final IItemHandler h : handlers) {
            for (int s = 0; s < h.getSlots(); s++) {
                final ItemStack st = h.getStackInSlot(s);
                if (!st.isEmpty() && st.is(it)) {
                    n += h.extractItem(s, st.getCount(), false).getCount();
                }
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ the crafting table (0.4.3, recipes)

    private ItemStack table(final int w, final int h, final String... cells) {
        final List<ItemStack> grid = new ArrayList<>();
        for (final String c : cells) {
            grid.add(c.isEmpty() ? ItemStack.EMPTY : new ItemStack(item(c)));
        }
        final CraftingInput input = CraftingInput.of(w, h, grid);
        final Optional<RecipeHolder<CraftingRecipe>> got = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        return got.map(hd -> hd.value().assemble(input, level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private List<String> tableAll(final int w, final int h, final String... cells) {
        final List<ItemStack> grid = new ArrayList<>();
        for (final String c : cells) {
            grid.add(c.isEmpty() ? ItemStack.EMPTY : new ItemStack(item(c)));
        }
        final List<String> ids = new ArrayList<>();
        for (final RecipeHolder<CraftingRecipe> hd : server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, CraftingInput.of(w, h, grid), level)) {
            ids.add(hd.id().toString());
        }
        return ids;
    }

    private static String what(final ItemStack s) {
        return s.isEmpty() ? "nothing" : s.getCount() + " " + BuiltInRegistries.ITEM.getKey(s.getItem());
    }

    /**
     * What a plain crafting table makes from the three grids the palisade recipe touches: four logs in a 2x2 (vanilla's wood),
     * the new palisade grid, and the same grid in planks (vanilla's fence). Run before anything else, on the loaded recipes.
     * The Caravan Post takes a compass where the Warehouse takes a chest (0.4.2 used the chest too, so a table gave the
     * Warehouse; a lead would match MCTradePost's Pet Shop). Both grids must give one recipe each.
     */
    private void craftingTable() {
        final String[] logs = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry"};
        final List<String> wood = new ArrayList<>();
        boolean woodOk = true;
        for (final String k : logs) {
            for (final String prefix : new String[] {"", "stripped_"}) {
                final String log = "minecraft:" + prefix + k + "_log";
                final ItemStack out = table(2, 2, log, log, log, log);
                final List<String> all = tableAll(2, 2, log, log, log, log);
                final boolean ok = out.getCount() == 3 && BuiltInRegistries.ITEM.getKey(out.getItem()).getPath().equals(prefix + k + "_wood")
                        && all.stream().noneMatch(id -> id.startsWith("colonies_at_war:"));
                woodOk &= ok;
                wood.add(prefix + k + ": " + what(out) + (ok ? "" : " FROM " + all));
            }
        }
        check("crafting table: four logs in a 2x2 give vanilla's 3 wood again, for all 16 overworld logs (plain and stripped), and nothing of Colonies at War is in that grid",
                woodOk, wood);
        final List<String> grids = new ArrayList<>();
        boolean palisadeOk = true;
        for (final String log : new String[] {"minecraft:oak_log", "minecraft:spruce_log", "minecraft:stripped_cherry_log", "minecraft:crimson_stem"}) {
            final ItemStack out = table(3, 2, log, "minecraft:stick", log, log, "minecraft:stick", log);
            final List<String> all = tableAll(3, 2, log, "minecraft:stick", log, log, "minecraft:stick", log);
            final boolean ok = new ItemStack(item(log)).is(ItemTags.LOGS) && out.getCount() == 6 && out.is(item("colonies_at_war:palisade")) && all.size() == 1;
            palisadeOk &= ok;
            grids.add(path(log) + ": " + what(out) + " from " + all);
        }
        check("crafting table: log, stick, log twice (3x2) make 6 palisades from any log kind (oak, spruce, a stripped log, a nether stem), from that recipe alone", palisadeOk, grids);
        final ItemStack fence = table(3, 2, "minecraft:oak_planks", "minecraft:stick", "minecraft:oak_planks", "minecraft:oak_planks", "minecraft:stick", "minecraft:oak_planks");
        check("crafting table: the same grid in planks still makes vanilla's fences", fence.is(item("minecraft:oak_fence")) && fence.getCount() == 3, what(fence));
        final String[] caravan = {"minecraft:oak_planks", "structurize:sceptergold", "minecraft:oak_planks", "minecraft:oak_planks", "minecraft:compass",
                "minecraft:oak_planks", "minecraft:oak_planks", "minecraft:oak_planks", "minecraft:oak_planks"};
        final List<String> caravanAll = tableAll(3, 3, caravan);
        final ItemStack post = table(3, 3, caravan);
        check("crafting table: planks, golden scepter and a compass make the Caravan Post, from that recipe alone",
                post.is(item("colonies_at_war:blockhutcaravanpost")) && post.getCount() == 1 && caravanAll.size() == 1, what(post) + " from " + caravanAll);
        final String[] warehouse = caravan.clone();
        warehouse[4] = "minecraft:chest";
        final List<String> warehouseAll = tableAll(3, 3, warehouse);
        final ItemStack store = table(3, 3, warehouse);
        check("crafting table: the same grid with a chest makes MineColonies' Warehouse alone, as before Colonies at War",
                store.is(item("minecolonies:blockhutwarehouse")) && warehouseAll.size() == 1, what(store) + " from " + warehouseAll);
    }

    // ------------------------------------------------------------------ an empty sawmill (0.4.3, recipes)

    /** The builder asks for 6 palisades while the sawmill holds nothing: the sawyer must ask for the oak recipe's ingredients. */
    private void startEmpty() {
        final int logs = purge(item("minecraft:oak_log")) + purge(item("minecraft:spruce_log")) + purge(item("minecraft:stick"));
        final int left = InventoryUtils.getItemCountInProvider(huts.get("sawmill"), item("minecraft:oak_log"))
                + InventoryUtils.getItemCountInProvider(huts.get("sawmill"), item("minecraft:stick"))
                + InventoryUtils.getItemCountInItemHandler(sawyer.getInventory(), item("minecraft:oak_log"))
                + InventoryUtils.getItemCountInItemHandler(sawyer.getInventory(), item("minecraft:stick"));
        emptyAsk = builderHut.createRequest(builder, new Stack(new ItemStack(item("colonies_at_war:palisade")), 6, 6), false);
        LOGGER.info("[recipegate] empty-hut round: {} logs and sticks taken away, {} left in the sawmill; {} asks for 6 palisades", logs, left, builder.getName());
    }

    /** Every item the request's children want, as "id*count"; Delivery children and the like are skipped. */
    private void wants(final IToken<?> token, final List<String> out, final int depth) {
        if (depth > 6) {
            return;
        }
        final IRequest<?> r;
        try {
            r = colony.getRequestManager().getRequestForToken(token);
        } catch (final RuntimeException ex) {
            return;
        }
        if (r == null) {
            return;
        }
        if (depth > 0 && r.getRequest() instanceof IDeliverable d) {
            final List<String> kinds = new ArrayList<>();
            for (final Item it : new Item[] {item("minecraft:oak_log"), item("minecraft:stick")}) {
                if (d.matches(new ItemStack(it))) {
                    kinds.add(BuiltInRegistries.ITEM.getKey(it).toString());
                }
            }
            for (final Item it : BuiltInRegistries.ITEM) {
                final ItemStack st = new ItemStack(it);
                if (st.is(ItemTags.LOGS) && !it.equals(item("minecraft:oak_log")) && d.matches(st)) {
                    kinds.add(BuiltInRegistries.ITEM.getKey(it).toString());
                }
            }
            out.add(r.getRequest().getClass().getSimpleName() + "(" + d.getCount() + " of " + kinds + ")");
        }
        for (final IToken<?> child : r.getChildren()) {
            wants(child, out, depth + 1);
        }
    }

    private boolean emptyWatch(final int t, final boolean last) {
        final List<String> wanted = new ArrayList<>();
        wants(emptyAsk, wanted, 0);
        final String all = String.join("; ", wanted);
        final boolean oak = all.contains("minecraft:oak_log");
        final boolean stick = all.contains("minecraft:stick");
        if (!(oak && stick) && !last) {
            return false;
        }
        LOGGER.info("[recipegate] {} ticks: empty-hut ask: {}", t, tree(emptyAsk, 0));
        check("empty hut: the builder's ask for 6 palisades goes to the sawmill's crafting resolver", resolvedBy(emptyAsk, huts.get("sawmill")),
                resolver(emptyAsk) + ", sawmill at " + huts.get("sawmill").getPosition().toShortString());
        final boolean otherLog = all.matches(".*minecraft:(?!oak_log)[a-z_]+_(log|stem|hyphae)\\b.*");
        check("empty hut: the sawyer asks for oak logs and sticks and for no other kind of log", oak && stick && !otherLog,
                wanted.isEmpty() ? "no child request after " + t + " ticks" : all);
        try {
            colony.getRequestManager().updateRequestState(emptyAsk, RequestState.CANCELLED);
        } catch (final RuntimeException ex) {
            LOGGER.info("[recipegate] cancelling {}: {}", emptyAsk, ex.toString());
        }
        return true;
    }

    // ------------------------------------------------------------------ teaching

    private static ItemStack first(final Ingredient ingredient) {
        final ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return ItemStack.EMPTY;
        }
        final ItemStack one = items[0].copy();
        one.setCount(1);
        return one;
    }

    /**
     * The recipe as the teach window sends it: the recipe's items laid in the 3x3 grid, the grid's vanilla result as
     * the primary output, its leftovers as secondary outputs, grid size 3, no intermediate block. Registered with the
     * colony manager's recipe manager exactly as {@code AddRemoveRecipeMessage#onExecute} does. Null when the grid
     * does not make the recipe.
     */
    private IToken<?> taught(final String id) {
        final Optional<RecipeHolder<?>> holder = server.getRecipeManager().byKey(ResourceLocation.parse(id));
        if (holder.isEmpty()) {
            LOGGER.info("[recipegate] no recipe {}", id);
            return null;
        }
        final Recipe<?> recipe = holder.get().value();
        final NonNullList<Ingredient> ingredients = recipe.getIngredients();
        final List<ItemStack> grid = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
        if (recipe instanceof ShapedRecipe shaped) {
            for (int y = 0; y < shaped.getHeight(); y++) {
                for (int x = 0; x < shaped.getWidth(); x++) {
                    grid.set(y * 3 + x, first(ingredients.get(y * shaped.getWidth() + x)));
                }
            }
        } else {
            for (int i = 0; i < ingredients.size() && i < 9; i++) {
                grid.set(i, first(ingredients.get(i)));
            }
        }
        final CraftingInput input = CraftingInput.of(3, 3, grid);
        // the teach window lists every recipe the grid makes and lets the player switch between them (ContainerCrafting)
        Optional<RecipeHolder<CraftingRecipe>> match = Optional.empty();
        final List<String> others = new ArrayList<>();
        for (final RecipeHolder<CraftingRecipe> h : server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, level)) {
            if (h.id().toString().equals(id)) {
                match = Optional.of(h);
            } else {
                others.add(h.id().toString());
            }
        }
        if (!others.isEmpty()) {
            LOGGER.info("[recipegate] NOTE shared grid: the grid for {} also makes {}; a crafting table, which cannot switch, gives {}", id,
                    others, server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).map(h -> h.id().toString()).orElse("nothing"));
        }
        if (match.isEmpty()) {
            LOGGER.info("[recipegate] the grid for {} makes only {}", id, others);
            return null;
        }
        final ItemStack out = match.get().value().assemble(input, level.registryAccess());
        final List<ItemStack> leftovers = new ArrayList<>();
        for (final ItemStack s : match.get().value().getRemainingItems(input)) {
            if (!s.isEmpty()) {
                leftovers.add(s);
            }
        }
        final List<ItemStorage> in = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (final ItemStack s : grid) {
            in.add(new ItemStorage(s.copy()));
            if (!s.isEmpty()) {
                names.add(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath());
            }
        }
        final IRecipeStorage storage = RecipeStorage.builder().withInputs(in).withPrimaryOutput(out).withSecondaryOutputs(leftovers)
                .withGridSize(3).withIntermediate(Blocks.AIR).build();
        final IToken<?> token = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
        LOGGER.info("[recipegate] taught grid for {}: {} -> {} x{}", id, names, BuiltInRegistries.ITEM.getKey(out.getItem()), out.getCount());
        return token;
    }

    /** The crafters (table columns) whose hut says yes to this recipe. */
    private List<String> takers(final IToken<?> token) {
        final List<String> yes = new ArrayList<>();
        for (final Map.Entry<String, AbstractCraftingBuildingModule> c : crafters.entrySet()) {
            if (c.getValue().canRecipeBeAdded(token)) {
                yes.add(c.getKey());
            }
        }
        return yes;
    }

    private void teach() {
        final List<String> ids = new ArrayList<>();
        for (final String[] one : NEEDED) {
            ids.add(one[0]);
        }
        for (final String[] one : HUTS) {
            ids.add(one[0]);
        }
        for (final String[] one : VANILLA) {
            ids.add(one[0]);
        }
        Collections.addAll(ids, INFO);
        final Map<String, List<String>> table = new LinkedHashMap<>();
        for (final String id : ids) {
            final IToken<?> token = taught(id);
            if (token == null) {
                check(id + ": the teach grid makes the recipe", false, "no grid");
                continue;
            }
            tokens.put(id, token);
            final List<String> yes = takers(token);
            table.put(id, yes);
            LOGGER.info("[recipegate] TABLE {} -> learnable by {}", id, yes.isEmpty() ? "nobody" : yes);
        }

        for (final String[] one : NEEDED) {
            final List<String> yes = table.get(one[0]);
            if (yes == null) {
                continue;
            }
            final List<String> others = new ArrayList<>();
            for (final String m : MAIN) {
                if (!m.equals(one[1]) && yes.contains(m)) {
                    others.add(m);
                }
            }
            final AbstractCraftingBuildingModule module = crafters.get(one[1]);
            final IToken<?> token = tokens.get(one[0]);
            final boolean learnt = module.addRecipe(token) && module.getRecipes().contains(token);
            check(one[0] + ": the " + one[1] + " learns it through the teach path (canRecipeBeAdded, then addRecipe)",
                    yes.contains(one[1]) && learnt, "learnable by " + yes + ", addRecipe " + learnt);
            check(one[0] + ": no other of sawmill, stonemason, blacksmith, mechanic will learn it", others.isEmpty(),
                    others.isEmpty() ? "only " + one[1] : "also " + others);
        }
        for (final String[] one : HUTS) {
            final List<String> yes = table.get(one[0]);
            if (yes != null) {
                check(one[0] + " (no tag, as MineColonies' own huts): the " + one[1] + " can still learn it", yes.contains(one[1]),
                        "learnable by " + yes);
            }
        }
        for (final String[] one : VANILLA) {
            final List<String> yes = table.get(one[0]);
            if (yes != null) {
                check(one[0] + ": the " + one[1] + " still learns it (the new tags take nothing away)", yes.contains(one[1]),
                        "learnable by " + yes);
            }
        }
    }

    // ------------------------------------------------------------------ a builder's request

    private static Item item(final String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private void put(final IBuilding b, final Item item, final int n) {
        InventoryUtils.addItemStackToProvider(b, new ItemStack(item, n));
    }

    private void ask() {
        final AbstractCraftingBuildingModule masonry = crafters.get("stonemason");
        final AbstractCraftingBuildingModule sawmill = crafters.get("sawmill");
        // the parapets' ingredients come out of the huts, not out of a second craft
        for (final String id : new String[] {"colonies_at_war:stone_rampart", "colonies_at_war:fortified_rampart", "colonies_at_war:fortified_parapet"}) {
            if (tokens.containsKey(id)) {
                masonry.removeRecipe(tokens.get(id));
            }
        }
        if (tokens.containsKey("colonies_at_war:palisade")) {
            sawmill.removeRecipe(tokens.get("colonies_at_war:palisade"));
        }
        final boolean knows = masonry.getRecipes().contains(tokens.get("colonies_at_war:stone_parapet"))
                && sawmill.getRecipes().contains(tokens.get("colonies_at_war:palisade_parapet"));
        check("before the ask: the stonemason knows the stone parapet and the sawmill the palisade parapet", knows,
                "stonemason " + masonry.getRecipes().size() + " recipes, sawmill " + sawmill.getRecipes().size());
        put(huts.get("stonemason"), item("colonies_at_war:stone_rampart"), 3);
        put(huts.get("sawmill"), item("colonies_at_war:palisade"), 3);
        askAt = tick;
        stoneAsk = builderHut.createRequest(builder, new Stack(new ItemStack(item("colonies_at_war:stone_parapet")), 3, 3), false);
        palisadeAsk = builderHut.createRequest(builder, new Stack(new ItemStack(item("colonies_at_war:palisade_parapet")), 3, 3), false);
        LOGGER.info("[recipegate] {} asks for 3 stone parapets ({}) and 3 palisade parapets ({}); the huts hold 3 stone ramparts and 3 palisades",
                builder.getName(), stoneAsk, palisadeAsk);
    }

    private String resolver(final IToken<?> token) {
        try {
            final IRequestResolver<?> r = colony.getRequestManager().getResolverForRequest(token);
            return r == null ? "none" : r.getClass().getSimpleName() + "@" + r.getLocation().getInDimensionLocation().toShortString();
        } catch (final RuntimeException ex) {
            return "none (" + ex.getClass().getSimpleName() + ")";
        }
    }

    private boolean resolvedBy(final IToken<?> token, final IBuilding hut) {
        try {
            final IRequestResolver<?> r = colony.getRequestManager().getResolverForRequest(token);
            return r != null && r.getClass().getSimpleName().contains("Crafting")
                    && r.getLocation().getInDimensionLocation().equals(hut.getPosition());
        } catch (final RuntimeException ex) {
            return false;
        }
    }

    private void assigned() {
        check("the builder's ask for stone parapets goes to the stonemason's crafting resolver", resolvedBy(stoneAsk, huts.get("stonemason")),
                resolver(stoneAsk) + ", stonemason at " + huts.get("stonemason").getPosition().toShortString());
        check("the builder's ask for palisade parapets goes to the sawmill's crafting resolver", resolvedBy(palisadeAsk, huts.get("sawmill")),
                resolver(palisadeAsk) + ", sawmill at " + huts.get("sawmill").getPosition().toShortString());
    }

    private String tree(final IToken<?> token, final int depth) {
        if (depth > 4) {
            return "...";
        }
        final IRequestManager rm = colony.getRequestManager();
        final IRequest<?> r;
        try {
            r = rm.getRequestForToken(token);
        } catch (final RuntimeException ex) {
            return "gone";
        }
        if (r == null) {
            return "gone";
        }
        final StringBuilder sb = new StringBuilder(r.getRequest().getClass().getSimpleName()).append(' ').append(r.getState())
                .append(" by ").append(resolver(token));
        if (!r.getChildren().isEmpty()) {
            sb.append(" [");
            boolean firstChild = true;
            for (final IToken<?> child : r.getChildren()) {
                if (!firstChild) {
                    sb.append("; ");
                }
                firstChild = false;
                sb.append(tree(child, depth + 1));
            }
            sb.append(']');
        }
        return sb.toString();
    }

    private static String ai(final ICitizenData d) {
        try {
            if (d.getJob() == null) {
                return "no job";
            }
            return d.getJob().getWorkerAI() == null ? "no AI" : String.valueOf(d.getJob().getWorkerAI().getState());
        } catch (final RuntimeException ex) {
            return ex.toString();
        }
    }

    /** Parapets made so far: in the crafter's hut and pockets, and in the builder's. */
    private int made(final Item parapet, final IBuilding hut, final ICitizenData worker) {
        return InventoryUtils.getItemCountInProvider(hut, parapet) + InventoryUtils.getItemCountInItemHandler(worker.getInventory(), parapet)
                + InventoryUtils.getItemCountInProvider(builderHut, parapet)
                + InventoryUtils.getItemCountInItemHandler(builder.getInventory(), parapet);
    }

    private void watch(final int t, final boolean last) {
        final int stone = made(item("colonies_at_war:stone_parapet"), huts.get("stonemason"), mason);
        final int palisade = made(item("colonies_at_war:palisade_parapet"), huts.get("sawmill"), sawyer);
        if (stoneDoneAt < 0 && stone >= 3) {
            stoneDoneAt = tick;
        }
        if (palisadeDoneAt < 0 && palisade >= 3) {
            palisadeDoneAt = tick;
        }
        final boolean done = stoneDoneAt > 0 && palisadeDoneAt > 0;
        if (t % 400 == 0 || done || last) {
            LOGGER.info("[recipegate] tick {}: stone parapets {}, palisade parapets {}; stonemason {} ({} ramparts in pocket), sawyer {} ({} palisades in pocket)",
                    tick, stone, palisade, ai(mason), InventoryUtils.getItemCountInItemHandler(mason.getInventory(), item("colonies_at_war:stone_rampart")),
                    ai(sawyer), InventoryUtils.getItemCountInItemHandler(sawyer.getInventory(), item("colonies_at_war:palisade")));
            LOGGER.info("[recipegate]   stone ask: {}", tree(stoneAsk, 0));
            LOGGER.info("[recipegate]   palisade ask: {}", tree(palisadeAsk, 0));
        }
        if (done || last) {
            check("the stonemason crafts the builder's 3 stone parapets out of the ramparts in his hut", stoneDoneAt > 0,
                    stoneDoneAt > 0 ? "made by tick " + stoneDoneAt + " (" + (stoneDoneAt - askAt) + " ticks after the ask)" : "only " + stone + " by tick " + tick);
            check("the sawyer crafts the builder's 3 palisade parapets out of the palisades in his hut", palisadeDoneAt > 0,
                    palisadeDoneAt > 0 ? "made by tick " + palisadeDoneAt + " (" + (palisadeDoneAt - askAt) + " ticks after the ask)" : "only " + palisade + " by tick " + tick);
            finish();
        }
    }
}
