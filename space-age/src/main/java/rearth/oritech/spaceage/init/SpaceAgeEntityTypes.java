package rearth.oritech.spaceage.init;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.DroneVehicleEntity;

public final class SpaceAgeEntityTypes {

    public static final DeferredRegister.Entities ENTITY_TYPES = DeferredRegister.createEntities(OritechSpaceAge.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<DroneVehicleEntity>> DRONE_VEHICLE =
            ENTITY_TYPES.registerEntityType("drone_vehicle", DroneVehicleEntity::new, MobCategory.MISC,
                    builder -> builder.sized(1.1f, .5f).passengerAttachments(.28f)
                            .clientTrackingRange(8).updateInterval(2).noLootTable());

    private SpaceAgeEntityTypes() {
    }
}
