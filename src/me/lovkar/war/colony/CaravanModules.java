package me.lovkar.war.colony;

import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.moduleviews.WorkerBuildingModuleView;

/**
 * The Caravan Post's own modules: its carters, its bay, its Allies tab, its Market tab, its loft and its guards.
 *
 * <p>The carter is an ordinary MineColonies worker - hired like any other, one more at levels 3
 * and 5 - so the hiring window, the skills and the pay are the game's. Strength carries the bales,
 * Agility keeps the llama walking.</p>
 */
public final class CaravanModules {
    private CaravanModules() {
    }

    /** One carter at levels 1-2, two at 3-4, three at 5. */
    public static final BuildingEntry.ModuleProducer<WorkerBuildingModule, WorkerBuildingModuleView> CARTERS =
            new BuildingEntry.ModuleProducer<>("caravanpost_carters",
                    () -> new WorkerBuildingModule(me.lovkar.war.Warfare.CARTER_JOB.get(), Skill.Strength,
                            Skill.Agility, false, BuildingCaravanPost::carters),
                    () -> WorkerBuildingModuleView::new);

    /** The bay: where to, what goes, who rides along, and every caravan on the road. */
    public static final BuildingEntry.ModuleProducer<CaravanBayModule, CaravanBayModuleView> BAY =
            new BuildingEntry.ModuleProducer<>("caravanpost_bay", CaravanBayModule::new, () -> CaravanBayModuleView::new);

    /** The Allies tab: every colony around and where we stand with it, the buttons to change that, and the letters. */
    public static final BuildingEntry.ModuleProducer<AlliesModule, AlliesModuleView> ALLIES =
            new BuildingEntry.ModuleProducer<>("caravanpost_allies", AlliesModule::new, () -> AlliesModuleView::new);

    /** The Market tab: the builders' waiting requests, trades, asks and calls for help between allies. */
    public static final BuildingEntry.ModuleProducer<MarketModule, MarketModuleView> MARKET =
            new BuildingEntry.ModuleProducer<>("caravanpost_market", MarketModule::new, () -> MarketModuleView::new);

    /** The loft: the post's pigeons and eagles, which are home and which are out. */
    public static final BuildingEntry.ModuleProducer<LoftModule, LoftModuleView> LOFT =
            new BuildingEntry.ModuleProducer<>("caravanpost_loft", LoftModule::new, () -> LoftModuleView::new);

    /** The Guards tab: the colony's guards assigned to this post, who ride with its caravans (slots 1, 2, 4, 5, 8). */
    public static final BuildingEntry.ModuleProducer<CaravanGuardsModule, CaravanGuardsModuleView> GUARDS =
            new BuildingEntry.ModuleProducer<>("caravanpost_guards", CaravanGuardsModule::new, () -> CaravanGuardsModuleView::new);

    /** The Wagon tab: the look the post's wagons wear (Merchant for everyone; Country and Painted for supporters). Cosmetic only. */
    public static final BuildingEntry.ModuleProducer<CaravanLookModule, CaravanLookModuleView> LOOK =
            new BuildingEntry.ModuleProducer<>("caravanpost_look", CaravanLookModule::new, () -> CaravanLookModuleView::new);
}
