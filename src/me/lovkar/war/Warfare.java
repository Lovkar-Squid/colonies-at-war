package me.lovkar.war;

import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.colony.jobs.registry.JobEntry;
import com.minecolonies.core.colony.jobs.views.DefaultJobView;
import com.minecolonies.api.items.ItemBlockHut;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.apiimp.CommonMinecoloniesAPIImpl;
import com.minecolonies.api.sounds.EventType;
import com.minecolonies.api.sounds.ModSoundEvents;
import com.minecolonies.api.util.Tuple;
import me.lovkar.war.block.BlockHutCaravanPost;
import me.lovkar.war.block.BlockHutWallTower;
import me.lovkar.war.block.BlockHutWarRoom;
import me.lovkar.war.block.WarTileEntity;
import me.lovkar.war.colony.BuildingCaravanPost;
import me.lovkar.war.colony.BuildingWallTower;
import me.lovkar.war.colony.BuildingWarRoom;
import me.lovkar.war.colony.CaravanModules;
import me.lovkar.war.colony.WarModules;
import me.lovkar.war.wall.ParapetBlock;
import me.lovkar.war.wall.RampartBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Colonies at War - walls you can build, towers your guards walk, and a room where the marching
 * is decided.
 *
 * <p>Three things MineColonies has no answer for today, in the order they matter. A <b>wall</b>
 * that is a thing the game knows about rather than a thing something has to guess at, because its
 * pieces register themselves. A <b>Wall Tower</b> whose guards patrol that wall, using nothing but
 * MineColonies' own public patrol API. And a <b>War Room</b> that hires a garrison the way the
 * Barracks does, where the level is how many.</p>
 *
 * <p>Standing and war live in {@link me.lovkar.war.colony.Standing}, and two rules are built into
 * that class rather than trusted to discipline: standing only ever falls when somebody is caught,
 * and nothing in this mod ever declares a war by itself.</p>
 */
@Mod(Warfare.MODID)
public class Warfare {
    public static final String MODID = "colonies_at_war";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public static final String WALL_TOWER_HUT = "blockhutwalltower";
    public static final String WAR_ROOM_HUT = "blockhutwarroom";
    public static final String CARAVAN_POST_HUT = "blockhutcaravanpost";
    public static final ResourceLocation WALL_TOWER_ID = ResourceLocation.fromNamespaceAndPath(MODID, "walltower");
    public static final ResourceLocation WAR_ROOM_ID = ResourceLocation.fromNamespaceAndPath(MODID, "warroom");
    public static final ResourceLocation CARAVAN_POST_ID = ResourceLocation.fromNamespaceAndPath(MODID, "caravanpost");

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<BuildingEntry> BUILDINGS =
            DeferredRegister.create(CommonMinecoloniesAPIImpl.BUILDINGS, MODID);
    public static final DeferredRegister<JobEntry> JOBS =
            DeferredRegister.create(CommonMinecoloniesAPIImpl.JOBS, MODID);
    public static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, MODID);

    /**
     * The Mantle wagon's particles (a supporter look): soft mint motes round its hood, code glyphs rising from its screens,
     * a signal ring going up from the hood. Sent by the server ({@link me.lovkar.war.campaign.MantleWagon}), drawn by a small
     * client-only provider registered from the client side alone.
     */
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, me.lovkar.war.particle.MantleParticleType> MANTLE_MOTE =
            PARTICLE_TYPES.register("mantle_mote", me.lovkar.war.particle.MantleParticleType::new);
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, me.lovkar.war.particle.MantleParticleType> MANTLE_GLYPH =
            PARTICLE_TYPES.register("mantle_glyph", me.lovkar.war.particle.MantleParticleType::new);
    public static final DeferredHolder<net.minecraft.core.particles.ParticleType<?>, me.lovkar.war.particle.MantleParticleType> MANTLE_SIGNAL =
            PARTICLE_TYPES.register("mantle_signal", me.lovkar.war.particle.MantleParticleType::new);

    /** The Explorer: the one person in the War Room who goes out to look rather than to fight. */
    public static final ResourceLocation EXPLORER_JOB_ID = ResourceLocation.fromNamespaceAndPath(MODID, "explorer");
    public static final DeferredHolder<JobEntry, JobEntry> EXPLORER_JOB = JOBS.register(EXPLORER_JOB_ID.getPath(),
            () -> new JobEntry.Builder()
                    .setJobProducer(me.lovkar.war.colony.JobExplorer::new)
                    .setJobViewProducer(() -> DefaultJobView::new)
                    .setRegistryName(EXPLORER_JOB_ID)
                    .createJobEntry());

    /**
     * The Carter: the Caravan Post's worker, who packs a caravan and walks it out to the road. He
     * wears the Courier's clothes and speaks with the Courier's lines, like the Explorer.
     */
    public static final ResourceLocation CARTER_JOB_ID = ResourceLocation.fromNamespaceAndPath(MODID, "carter");
    public static final DeferredHolder<JobEntry, JobEntry> CARTER_JOB = JOBS.register(CARTER_JOB_ID.getPath(),
            () -> new JobEntry.Builder()
                    .setJobProducer(me.lovkar.war.colony.JobCarter::new)
                    .setJobViewProducer(() -> DefaultJobView::new)
                    .setRegistryName(CARTER_JOB_ID)
                    .createJobEntry());

    // ------------------------------------------------------------------ the wall

    /**
     * Three tiers, and the tier is the strength. A palisade is what a young colony can afford; a
     * fortified wall is what it has by the time anybody wants to take it. The cosmetics could come
     * from Domum Ornamentum later, but the score comes from the tier and never from the skin -
     * otherwise a palisade painted like granite defends like granite.
     */
    private static BlockBehaviour.Properties wall(final MapColor colour, final float hardness,
                                                  final float blast, final SoundType sound) {
        return BlockBehaviour.Properties.of().mapColor(colour).strength(hardness, blast)
                .sound(sound).requiresCorrectToolForDrops();
    }

    public static final DeferredBlock<RampartBlock> PALISADE = BLOCKS.register("palisade",
            () -> new RampartBlock(wall(MapColor.WOOD, 2.5f, 4.0f, SoundType.WOOD), 1));
    public static final DeferredBlock<ParapetBlock> PALISADE_PARAPET = BLOCKS.register("palisade_parapet",
            () -> new ParapetBlock(wall(MapColor.WOOD, 2.0f, 3.0f, SoundType.WOOD), 1));
    public static final DeferredBlock<RampartBlock> STONE_RAMPART = BLOCKS.register("stone_rampart",
            () -> new RampartBlock(wall(MapColor.STONE, 4.0f, 9.0f, SoundType.STONE), 2));
    public static final DeferredBlock<ParapetBlock> STONE_PARAPET = BLOCKS.register("stone_parapet",
            () -> new ParapetBlock(wall(MapColor.STONE, 3.5f, 8.0f, SoundType.STONE), 2));
    public static final DeferredBlock<RampartBlock> FORTIFIED_RAMPART = BLOCKS.register("fortified_rampart",
            () -> new RampartBlock(wall(MapColor.DEEPSLATE, 6.0f, 14.0f, SoundType.DEEPSLATE_BRICKS), 3));
    public static final DeferredBlock<ParapetBlock> FORTIFIED_PARAPET = BLOCKS.register("fortified_parapet",
            () -> new ParapetBlock(wall(MapColor.DEEPSLATE, 5.5f, 12.0f, SoundType.DEEPSLATE_BRICKS), 3));

    private static DeferredItem<Item> blockItem(final String name, final DeferredBlock<? extends Block> block) {
        return ITEMS.register(name, () -> new net.minecraft.world.item.BlockItem(block.get(), new Item.Properties()));
    }

    public static final DeferredItem<Item> PALISADE_ITEM = blockItem("palisade", PALISADE);
    public static final DeferredItem<Item> PALISADE_PARAPET_ITEM = blockItem("palisade_parapet", PALISADE_PARAPET);
    public static final DeferredItem<Item> STONE_RAMPART_ITEM = blockItem("stone_rampart", STONE_RAMPART);
    public static final DeferredItem<Item> STONE_PARAPET_ITEM = blockItem("stone_parapet", STONE_PARAPET);
    public static final DeferredItem<Item> FORTIFIED_RAMPART_ITEM = blockItem("fortified_rampart", FORTIFIED_RAMPART);
    public static final DeferredItem<Item> FORTIFIED_PARAPET_ITEM = blockItem("fortified_parapet", FORTIFIED_PARAPET);

    /**
     * The Wall Planner: mark two corners and the colony raises a wall between them.
     *
     * <p>A tool rather than a block, and deliberately cheap - it costs a map and some paper,
     * because what it does is draw a line, and the wall itself is paid for a block at a time by
     * the Builder like every other building in the game.</p>
     */
    public static final DeferredItem<Item> WALL_PLANNER = ITEMS.register("wall_planner",
            () -> new me.lovkar.war.item.WallPlannerItem(new Item.Properties()));

    /**
     * The two messenger birds. They are tokens for the loft's birds, never in anyone's inventory or the
     * creative tab: a flying bird is an item display that shows one of these (wings up, or wings down by
     * custom model data) with a model of cubes, so that no client code is needed to draw it.
     */
    public static final DeferredItem<Item> PIGEON = ITEMS.register("pigeon", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> EAGLE = ITEMS.register("eagle", () -> new Item(new Item.Properties().stacksTo(1)));
    /**
     * The caravan wagon: a token like the birds, the picture of a wagon item display. Which of the eight models (four
     * levels, two wheel poses) it shows is its custom model data, see {@link me.lovkar.war.item.WagonItem}.
     */
    public static final DeferredItem<Item> WAGON = ITEMS.register("wagon",
            () -> new me.lovkar.war.item.WagonItem(new Item.Properties()));
    /**
     * The moving parts of a Mantle wagon (eyes, tentacles, wheels, the glow): a token like the wagon's, each part an item display
     * riding on the wagon's. Which part is its custom model data, see {@link me.lovkar.war.campaign.MantleWagon}.
     */
    public static final DeferredItem<Item> WAGON_PART = ITEMS.register("wagon_part",
            () -> new Item(new Item.Properties().stacksTo(1)));

    // ------------------------------------------------------------------ the buildings

    public static final DeferredBlock<BlockHutWallTower> BLOCK_HUT_WALL_TOWER =
            BLOCKS.register(WALL_TOWER_HUT, BlockHutWallTower::new);
    public static final DeferredItem<Item> ITEM_HUT_WALL_TOWER =
            ITEMS.register(WALL_TOWER_HUT, () -> new ItemBlockHut(BLOCK_HUT_WALL_TOWER.get(), new Item.Properties()));
    public static final DeferredBlock<BlockHutWarRoom> BLOCK_HUT_WAR_ROOM =
            BLOCKS.register(WAR_ROOM_HUT, BlockHutWarRoom::new);
    public static final DeferredItem<Item> ITEM_HUT_WAR_ROOM =
            ITEMS.register(WAR_ROOM_HUT, () -> new ItemBlockHut(BLOCK_HUT_WAR_ROOM.get(), new Item.Properties()));
    public static final DeferredBlock<BlockHutCaravanPost> BLOCK_HUT_CARAVAN_POST =
            BLOCKS.register(CARAVAN_POST_HUT, BlockHutCaravanPost::new);
    public static final DeferredItem<Item> ITEM_HUT_CARAVAN_POST =
            ITEMS.register(CARAVAN_POST_HUT, () -> new ItemBlockHut(BLOCK_HUT_CARAVAN_POST.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WarTileEntity>> BUILDING_BE =
            BLOCK_ENTITIES.register("colonybuilding",
                    () -> BlockEntityType.Builder.of(WarTileEntity::new,
                            BLOCK_HUT_WALL_TOWER.get(), BLOCK_HUT_WAR_ROOM.get(), BLOCK_HUT_CARAVAN_POST.get()).build(null));

    public static final DeferredHolder<BuildingEntry, BuildingEntry> WALL_TOWER =
            BUILDINGS.register(WALL_TOWER_ID.getPath(),
                    () -> new BuildingEntry.Builder()
                            .setBuildingBlock(BLOCK_HUT_WALL_TOWER.get())
                            .setBuildingProducer(BuildingWallTower::new)
                            .setBuildingViewProducer(() -> BuildingWallTower.View::new)
                            .setRegistryName(WALL_TOWER_ID)
                            .addBuildingModuleProducer(WarModules.TOWER_KNIGHT)
                            .addBuildingModuleProducer(WarModules.TOWER_RANGER)
                            // MineColonies' OWN producer, never a replacement: AbstractBuildingGuards
                            // looks this exact object up with getModule(), so a substitute is a null
                            // and an NPE in the guard AI every tick. Our own setting is added INTO it,
                            // in BuildingWallTower.
                            .addBuildingModuleProducer(BuildingModules.GUARD_SETTINGS)
                            .addBuildingModuleProducer(BuildingModules.GUARD_ENTITY_LIST)
                            .addBuildingModuleProducer(BuildingModules.GUARD_TOOL)
                            // the men on a wall sleep on the wall: the blueprints give every level
                            // its bunks, and a guard module that works at home needs somewhere to
                            .addBuildingModuleProducer(BuildingModules.BED)
                            .addBuildingModuleProducer(BuildingModules.MIN_STOCK)
                            .addBuildingModuleProducer(BuildingModules.STATS_MODULE)
                            .createBuildingEntry());

    public static final DeferredHolder<BuildingEntry, BuildingEntry> WAR_ROOM =
            BUILDINGS.register(WAR_ROOM_ID.getPath(),
                    () -> new BuildingEntry.Builder()
                            .setBuildingBlock(BLOCK_HUT_WAR_ROOM.get())
                            .setBuildingProducer(BuildingWarRoom::new)
                            .setBuildingViewProducer(() -> BuildingWarRoom.View::new)
                            .setRegistryName(WAR_ROOM_ID)
                            .addBuildingModuleProducer(WarModules.WARROOM_KNIGHT)
                            .addBuildingModuleProducer(WarModules.WARROOM_RANGER)
                            .addBuildingModuleProducer(WarModules.EXPLORER)
                            .addBuildingModuleProducer(WarModules.WAR_TABLE)
                            .addBuildingModuleProducer(WarModules.EXPEDITIONS)
                            .addBuildingModuleProducer(WarModules.CONVOY)
                            .addBuildingModuleProducer(WarModules.WALLS)
                            .addBuildingModuleProducer(BuildingModules.GUARD_SETTINGS)
                            .addBuildingModuleProducer(BuildingModules.GUARD_ENTITY_LIST)
                            .addBuildingModuleProducer(BuildingModules.GUARD_TOOL)
                            .addBuildingModuleProducer(BuildingModules.BED)
                            .addBuildingModuleProducer(BuildingModules.MIN_STOCK)
                            .addBuildingModuleProducer(BuildingModules.STATS_MODULE)
                            .createBuildingEntry());

    /** Where a colony's goods set out for its neighbours: a carter, a pack llama or a wagon, and the guards assigned to it. */
    public static final DeferredHolder<BuildingEntry, BuildingEntry> CARAVAN_POST =
            BUILDINGS.register(CARAVAN_POST_ID.getPath(),
                    () -> new BuildingEntry.Builder()
                            .setBuildingBlock(BLOCK_HUT_CARAVAN_POST.get())
                            .setBuildingProducer(BuildingCaravanPost::new)
                            .setBuildingViewProducer(() -> BuildingCaravanPost.View::new)
                            .setRegistryName(CARAVAN_POST_ID)
                            .addBuildingModuleProducer(CaravanModules.CARTERS)
                            .addBuildingModuleProducer(CaravanModules.BAY)
                            .addBuildingModuleProducer(CaravanModules.ALLIES)
                            .addBuildingModuleProducer(CaravanModules.MARKET)
                            .addBuildingModuleProducer(CaravanModules.LOFT)
                            .addBuildingModuleProducer(CaravanModules.GUARDS)
                            .addBuildingModuleProducer(CaravanModules.LOOK)
                            .addBuildingModuleProducer(BuildingModules.STATS_MODULE)
                            .createBuildingEntry());

    private static final ResourceKey<CreativeModeTab> HUTS_TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            ResourceLocation.fromNamespaceAndPath("minecolonies", "mchuts"));

    public Warfare(IEventBus modEventBus, net.neoforged.fml.ModContainer container) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        JOBS.register(modEventBus);
        BUILDINGS.register(modEventBus);
        PARTICLE_TYPES.register(modEventBus);
        // the warband as a MineColonies colony event - under their namespace, see WarEvents
        me.lovkar.war.campaign.WarEvents.register(modEventBus);
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, WarConfig.SPEC);
        modEventBus.addListener(EventPriority.HIGH, Warfare::registerCapabilities);
        modEventBus.addListener(Warfare::addToCreativeTab);
        modEventBus.addListener(Warfare::registerPayloads);
        modEventBus.addListener(FMLCommonSetupEvent.class, event -> event.enqueueWork(Warfare::lendVoiceLines));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WarCommands::register);
        // /caravan: the same diplomacy for a colony's owner and officers, by rank rather than op
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CaravanCommands::register);
        // alliances: a notice ends by itself even if nobody looks, and owners who were away get their letters
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.colony.Standing::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.colony.Letters::onLogin);
        // ... and at logout where their letters stood, so a login shows only what came while they were away
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.colony.Letters::onLogout);
        // Somebody else's wall: a style pack's walls/ decoration is found where it stands, taken
        // in when its chunk loads and dropped when it is gone. See WallSurvey for why this is a
        // second door into the register and not a replacement for the first.
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.wall.WallSurvey::onChunkLoad);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.wall.WallSurvey::onLevelTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.wall.WallSurvey::onBreak);
        // ...and forgotten when the world closes: the survey's queue is keyed by dimension, and
        // every singleplayer world has a minecraft:overworld.
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> me.lovkar.war.wall.WallSurvey.forget());
        // the campaign clock: warbands arrive, fight, and come home on the server tick
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Campaigns::onServerTick);
        // the alarm bell: with the Find the Raiders research, a raided town's guards are told
        // where the raiders are, every three seconds, and go to them
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.ai.RaidAlarm::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppingEvent e) -> me.lovkar.war.ai.RaidAlarm.standDown());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> me.lovkar.war.ai.RaidAlarm.forget());
        // the captains: every raid on a colony is led by one, named, with a bar and a trophy. The
        // death listener goes last, so a mod that cancels a death has had its say first.
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Captains::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Captains::onJoin);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Captains::onLeave);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,
                me.lovkar.war.campaign.Captains::onDeath);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Captains::onDrops);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> me.lovkar.war.campaign.Captains.forget());
        // caravans: the trip clock, the pack llama that only lives while its caravan is leaving
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Caravans::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.Market::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.CaravanBeast::onJoin);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.CaravanBeast::onInteract);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.CaravanWagon::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.CaravanWagon::onJoin);
        // the Mantle wagon's moving parts are displays of their own, marked and turned away like the wagon's
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.MantleWagon::onJoin);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.BirdFlight::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.lovkar.war.campaign.BirdFlight::onJoin);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> me.lovkar.war.campaign.Caravans.forget());
        // supporter looks: the server reads the supporter list (a salted hash per UUID) and nothing else
        me.lovkar.war.supporters.Supporters.register();
        LOGGER.info("Colonies at War loaded - walls, wall towers, the War Room and the warband");
    }

    /**
     * What the War Room's wall panel may ask the server to do.
     *
     * <p>One packet, four verbs, and every one of them re-checked on the server: a request from a
     * client is a request, never an instruction.</p>
     */
    private static void registerPayloads(final net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(
                me.lovkar.war.network.WallActionMessage.TYPE,
                me.lovkar.war.network.WallActionMessage.STREAM_CODEC,
                me.lovkar.war.network.WallActionMessage::handle);
        event.registrar("1").playToServer(
                me.lovkar.war.network.WarTableMessage.TYPE,
                me.lovkar.war.network.WarTableMessage.STREAM_CODEC,
                me.lovkar.war.network.WarTableMessage::handle);
        event.registrar("1").playToServer(
                me.lovkar.war.network.CaravanActionMessage.TYPE,
                me.lovkar.war.network.CaravanActionMessage.STREAM_CODEC,
                me.lovkar.war.network.CaravanActionMessage::handle);
    }

    /**
     * MineColonies looks citizen voice lines up by job path and crashes the server tick for a job
     * it has no entry for: in 0.2.0 a player who bumped into an Explorer took the game down with
     * him. The Explorer wears the Courier's clothes and speaks with the Courier's lines, falling
     * back to the unemployed citizen's if that map is ever missing. A job of that name that
     * already has lines of its own keeps them. The Carter is lent the same lines.
     */
    private static void lendVoiceLines() {
        final Map<String, Map<EventType, List<Tuple<SoundEvent, SoundEvent>>>> voices = ModSoundEvents.CITIZEN_SOUND_EVENTS;
        final Map<EventType, List<Tuple<SoundEvent, SoundEvent>>> lines =
                voices.containsKey("deliveryman") ? voices.get("deliveryman") : voices.get("unemployed");
        if (lines == null) {
            LOGGER.warn("No citizen voice lines found to lend to the Explorer");
            return;
        }
        if (voices.putIfAbsent(EXPLORER_JOB_ID.getPath(), lines) == null) {
            LOGGER.info("Explorers speak with the Courier's voice lines");
        }
        if (voices.putIfAbsent(CARTER_JOB_ID.getPath(), lines) == null) {
            LOGGER.info("Carters speak with the Courier's voice lines");
        }
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, BUILDING_BE.get(),
                (be, side) -> be.getItemHandlerCap(side));
    }

    private static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(HUTS_TAB)) {
            return;
        }
        event.accept(ITEM_HUT_WALL_TOWER.get());
        event.accept(ITEM_HUT_WAR_ROOM.get());
        event.accept(ITEM_HUT_CARAVAN_POST.get());
        event.accept(PALISADE_ITEM.get());
        event.accept(PALISADE_PARAPET_ITEM.get());
        event.accept(STONE_RAMPART_ITEM.get());
        event.accept(STONE_PARAPET_ITEM.get());
        event.accept(FORTIFIED_RAMPART_ITEM.get());
        event.accept(FORTIFIED_PARAPET_ITEM.get());
        event.accept(WALL_PLANNER.get());
    }
}
