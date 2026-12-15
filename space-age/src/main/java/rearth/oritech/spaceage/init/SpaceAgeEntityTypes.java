package rearth.oritech.spaceage.init;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.DroneVehicleEntity;
import rearth.oritech.spaceage.entity.AlienDeityEntity;

public final class SpaceAgeEntityTypes {

    public static final DeferredRegister.Entities ENTITY_TYPES = DeferredRegister.createEntities(OritechSpaceAge.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<DroneVehicleEntity>> DRONE_VEHICLE =
            ENTITY_TYPES.registerEntityType("drone_vehicle", DroneVehicleEntity::new, MobCategory.MISC,
                    builder -> builder.sized(1.1f, .5f).passengerAttachments(new Vec3(0, .28 + 2.0 / 16, -3.0 / 16))
                            .clientTrackingRange(8).updateInterval(2).noLootTable());

    public static final DeferredHolder<EntityType<?>, EntityType<AlienDeityEntity>> ALIEN_DEITY =
            ENTITY_TYPES.registerEntityType("alien_deity", AlienDeityEntity::new, MobCategory.CREATURE,
                    builder -> builder.sized(3, 15).eyeHeight(13.1f)
                            .clientTrackingRange(16).updateInterval(1).noLootTable());

    private SpaceAgeEntityTypes() {
    }
}
