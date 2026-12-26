package rearth.oritech.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.Oritech;
import rearth.oritech.entity.DroneVehicleEntity;
import rearth.oritech.util.PortalEntity;

import java.util.function.Supplier;

public class EntitiesContent {

    public static final DeferredRegister.Entities ENTITY_TYPES = DeferredRegister.createEntities(Oritech.MOD_ID);

    public static final Supplier<EntityType<PortalEntity>> PORTAL_ENTITY = ENTITY_TYPES.register("portal_entity", () -> EntityType.Builder.of(PortalEntity::new, MobCategory.MISC)
            .sized(1, 2)
            .noSave()
            .noSummon()
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Oritech.id("portal_entity"))));

    public static final DeferredHolder<EntityType<?>, EntityType<DroneVehicleEntity>> DRONE_VEHICLE =
            ENTITY_TYPES.registerEntityType("drone_vehicle", DroneVehicleEntity::new, MobCategory.MISC,
                    builder -> builder.sized(1.1f, .5f).passengerAttachments(new Vec3(0, .28 + 2.0 / 16, -3.0 / 16))
                            .clientTrackingRange(8).updateInterval(2).noLootTable());

}
