package me.lovkar.recipegate;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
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
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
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
 */
@Mod("recipegate")
public final class RecipeGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("recipegate");
    private static final int SETUP = 40;
    private static final int HIRE = 70;
    private static final int TEACH = 110;
    private static final int ASK = 160;
    private static final int ASSIGNED = ASK + 20;
    private static final int DEADLINE = ASK + 5400;
    private static final int[] CENTRE = {8, 8};

    /** The Colonies at War items CaW's blueprints make the builder ask for, and the crafter that must learn each. */
    private static final String[][] NEEDED = {
            {"colonies_at_war:palisade", "sawmill"},
            {"colonies_at_war:palisade_parapet", "sawmill"},
            {"colonies_at_war:stone_rampart", "stonemason"},
            {"colonies_at_war:stone_parapet", "stonemason"},
            {"colonies_at_war:fortified_rampart", "stonemason"},
            {"colonies_at_war:fortified_parapet", "stonemason"}};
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

    private int tick;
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
                hire();
            } else if (tick == TEACH) {
                teach();
                if (tableOnly()) {
                    LOGGER.info("[recipegate] mode 'table': no builder's ask in this run");
                    finish();
                }
            } else if (tick == ASK) {
                ask();
            } else if (tick == ASSIGNED) {
                assigned();
            } else if (tick > ASSIGNED && tick % 40 == 0) {
                watch();
            }
            if (!finished && tick >= DEADLINE) {
                check("the gate finished before the time ran out", false, "tick " + tick);
                finish();
            }
        } catch (final Throwable t) {
            LOGGER.error("[recipegate] the probe broke at tick {}", tick, t);
            check("probe runs", false, t.toString());
            finish();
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

    private void watch() {
        final int stone = made(item("colonies_at_war:stone_parapet"), huts.get("stonemason"), mason);
        final int palisade = made(item("colonies_at_war:palisade_parapet"), huts.get("sawmill"), sawyer);
        if (stoneDoneAt < 0 && stone >= 3) {
            stoneDoneAt = tick;
        }
        if (palisadeDoneAt < 0 && palisade >= 3) {
            palisadeDoneAt = tick;
        }
        final boolean done = stoneDoneAt > 0 && palisadeDoneAt > 0;
        if (tick % 400 == 0 || done || tick + 40 >= DEADLINE) {
            LOGGER.info("[recipegate] tick {}: stone parapets {}, palisade parapets {}; stonemason {} ({} ramparts in pocket), sawyer {} ({} palisades in pocket)",
                    tick, stone, palisade, ai(mason), InventoryUtils.getItemCountInItemHandler(mason.getInventory(), item("colonies_at_war:stone_rampart")),
                    ai(sawyer), InventoryUtils.getItemCountInItemHandler(sawyer.getInventory(), item("colonies_at_war:palisade")));
            LOGGER.info("[recipegate]   stone ask: {}", tree(stoneAsk, 0));
            LOGGER.info("[recipegate]   palisade ask: {}", tree(palisadeAsk, 0));
        }
        if (done || tick + 40 >= DEADLINE) {
            check("the stonemason crafts the builder's 3 stone parapets out of the ramparts in his hut", stoneDoneAt > 0,
                    stoneDoneAt > 0 ? "made by tick " + stoneDoneAt + " (" + (stoneDoneAt - ASK) + " ticks after the ask)" : "only " + stone + " by tick " + tick);
            check("the sawyer crafts the builder's 3 palisade parapets out of the palisades in his hut", palisadeDoneAt > 0,
                    palisadeDoneAt > 0 ? "made by tick " + palisadeDoneAt + " (" + (palisadeDoneAt - ASK) + " ticks after the ask)" : "only " + palisade + " by tick " + tick);
            finish();
        }
    }
}
