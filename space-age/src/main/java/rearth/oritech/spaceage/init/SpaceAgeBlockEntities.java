package rearth.oritech.spaceage.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.StellarCoreBlockEntity;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerBlockEntity;
import rearth.oritech.spaceage.block.basic.ThrusterBlockEntity;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureBlockEntity;
import rearth.oritech.spaceage.block.cubesat.CubeSatBlockEntity;
import rearth.oritech.spaceage.block.hologram.HoloControllerBlockEntity;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampBlockEntity;
import rearth.oritech.spaceage.block.mission_control.GroundStationBlockEntity;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;
import rearth.oritech.spaceage.block.robot_arm.RobotArmBlockEntity;
import rearth.oritech.spaceage.block.trophy.SpaceTrophyBlockEntity;
import rearth.oritech.spaceage.block.vacuum_crafter.IndustrialProcessorBlockEntity;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlockEntity;

import java.util.function.Supplier;

public final class SpaceAgeBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, OritechSpaceAge.MOD_ID);

    private SpaceAgeBlockEntities() {
    }

    public static final Supplier<BlockEntityType<HoloControllerBlockEntity>> HOLO_CONTROLLER = BLOCK_ENTITY_TYPES.register("holo_controller",
            () -> new BlockEntityType<>(HoloControllerBlockEntity::new, SpaceAgeBlocks.HOLO_CONTROLLER.get()));

    public static final Supplier<BlockEntityType<StellarCoreBlockEntity>> STELLAR_CORE = BLOCK_ENTITY_TYPES.register("stellar_core",
            () -> new BlockEntityType<>(StellarCoreBlockEntity::new, SpaceAgeBlocks.STELLAR_CORE.get()));

    public static final Supplier<BlockEntityType<SpaceTrophyBlockEntity>> SPACE_TROPHY = BLOCK_ENTITY_TYPES.register("space_trophy",
            () -> new BlockEntityType<>(SpaceTrophyBlockEntity::new, SpaceAgeBlocks.SPACE_TROPHY.get()));

    public static final Supplier<BlockEntityType<IndustrialProcessorBlockEntity>> INDUSTRIAL_VACUUM_PROCESSOR =
            BLOCK_ENTITY_TYPES.register("industrial_vacuum_processor", () -> new BlockEntityType<>(
                    IndustrialProcessorBlockEntity::new, SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get()));

    public static final Supplier<BlockEntityType<ThrusterBlockEntity>> THRUSTER =
            BLOCK_ENTITY_TYPES.register("thruster", () -> new BlockEntityType<>(ThrusterBlockEntity::new,
                    SpaceAgeBlocks.ION_BOOSTER_ROCKET.get(), SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(), SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get()));


    public static final Supplier<BlockEntityType<RocketAssemblerBlockEntity>> ROCKET_ASSEMBLER =
            BLOCK_ENTITY_TYPES.register("rocket_assembler", () -> new BlockEntityType<>(
                    RocketAssemblerBlockEntity::new,
                    SpaceAgeBlocks.ROCKET_ASSEMBLER.get()
            ));

    public static final Supplier<BlockEntityType<GroundStationBlockEntity>> GROUND_STATION =
            BLOCK_ENTITY_TYPES.register("ground_station", () -> new BlockEntityType<>(
                    GroundStationBlockEntity::new, SpaceAgeBlocks.MISSION_CONTROL.get()));

    public static final Supplier<BlockEntityType<VacuumCrafterBlockEntity>> VACUUM_CRAFTER =
            BLOCK_ENTITY_TYPES.register("vacuum_crafter", () -> new BlockEntityType<>(
                    VacuumCrafterBlockEntity::new, SpaceAgeBlocks.VACUUM_CRAFTER.get(), SpaceAgeBlocks.CARGO.get()));

    public static final Supplier<BlockEntityType<BeamApertureBlockEntity>> BEAM_APERTURE =
            BLOCK_ENTITY_TYPES.register("beam_aperture", () -> new BlockEntityType<>(
                    BeamApertureBlockEntity::new, SpaceAgeBlocks.BEAM_APERTURE.get()));

    public static final Supplier<BlockEntityType<RobotArmBlockEntity>> ROBOT_ARM = BLOCK_ENTITY_TYPES.register("robot_arm", () -> new BlockEntityType<>(RobotArmBlockEntity::new, SpaceAgeBlocks.ROBOT_ARM.get()));

    public static final Supplier<BlockEntityType<DeitySiphonBlockEntity>> DEITY_SIPHON = BLOCK_ENTITY_TYPES.register("deity_siphon", () -> new BlockEntityType<>(
            DeitySiphonBlockEntity::new, SpaceAgeBlocks.DEITY_SIPHON.get()));

    public static final Supplier<BlockEntityType<CubeSatBlockEntity>> CUBE_SAT = BLOCK_ENTITY_TYPES.register("cube_sat", () -> new BlockEntityType<>(
            CubeSatBlockEntity::new, SpaceAgeBlocks.CUBE_SAT.get()));

    public static final Supplier<BlockEntityType<LaunchRampBlockEntity>> LAUNCH_RAMP = BLOCK_ENTITY_TYPES.register("launch_ramp", () -> new BlockEntityType<>(
            LaunchRampBlockEntity::new, SpaceAgeBlocks.LAUNCH_RAMP.get()));


}
