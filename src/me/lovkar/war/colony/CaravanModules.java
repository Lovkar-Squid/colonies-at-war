package me.lovkar.war.colony;

import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.moduleviews.WorkerBuildingModuleView;

/**
 * The Caravan Post's own modules: its carters, and its bay.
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
}
