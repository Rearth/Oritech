package rearth.oritech.spaceage.datagen;

import net.minecraft.client.data.models.BlockModelGenerators;
import net.minecraft.client.data.models.ItemModelGenerators;
import net.minecraft.client.data.models.ModelProvider;
import net.minecraft.client.data.models.blockstates.MultiVariantGenerator;
import net.minecraft.client.data.models.blockstates.PropertyDispatch;
import net.minecraft.client.data.models.model.ItemModelUtils;
import net.minecraft.client.data.models.model.ModelLocationUtils;
import net.minecraft.client.renderer.block.dispatch.Variant;
import com.geckolib.renderer.internal.GeckolibItemSpecialRenderer;
import net.minecraft.core.Direction;
import net.minecraft.data.PackOutput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.AsteroidBlock;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock.Connection;
import rearth.oritech.spaceage.block.basic.AsteroidBlock.Ore;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.simulation.DenseOres.Family;

public class SpaceAgeModelProvider extends ModelProvider {

    public SpaceAgeModelProvider(PackOutput output) {

        super(output, OritechSpaceAge.MOD_ID);
    }

    private static void createPairBlock(Block block, BlockModelGenerators blockModels) {

        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(BlockStateProperties.FACING);
        variants.select(Direction.NORTH, BlockModelGenerators.variant(new Variant(model)));
        variants.select(Direction.SOUTH, BlockModelGenerators.variant(new Variant(model)).with(BlockModelGenerators.Y_ROT_180));
        variants.select(Direction.WEST, BlockModelGenerators.variant(new Variant(model)).with(BlockModelGenerators.Y_ROT_270));
        variants.select(Direction.EAST, BlockModelGenerators.variant(new Variant(model)).with(BlockModelGenerators.Y_ROT_90));
        variants.select(Direction.UP, BlockModelGenerators.variant(new Variant(model)).with(BlockModelGenerators.X_ROT_270));
        variants.select(Direction.DOWN, BlockModelGenerators.variant(new Variant(model)).with(BlockModelGenerators.X_ROT_90));
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants));
        blockModels.registerSimpleItemModel(block, model);
    }

    private static void createCustomModelBlock(Block block, BlockModelGenerators blockModels) {

        var model = ModelLocationUtils.getModelLocation(block);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, BlockModelGenerators.variant(new Variant(model))));
        if (block.asItem() != Items.AIR)
            blockModels.registerSimpleItemModel(block, model);
    }

    private static void createHorizontalModelBlock(Block block, BlockModelGenerators blockModels) {

        var model = ModelLocationUtils.getModelLocation(block);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, BlockModelGenerators.variant(new Variant(model)))
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        blockModels.registerSimpleItemModel(block, model);
    }

    private static void createFaceAttachedModelBlock(Block block, BlockModelGenerators blockModels) {

        var model = ModelLocationUtils.getModelLocation(block);
        // The scanner model is upright by default, so tilt it before turning it toward the wall.
        var rotations = PropertyDispatch.modify(BlockStateProperties.ATTACH_FACE, BlockStateProperties.HORIZONTAL_FACING)
                .generate((face, facing) -> {
                    var tilt = switch (face) {
                        case FLOOR -> BlockModelGenerators.NOP;
                        case WALL -> BlockModelGenerators.X_ROT_90;
                        case CEILING -> BlockModelGenerators.X_ROT_180;
                    };
                    var direction = face == AttachFace.CEILING ? facing.getOpposite() : facing;
                    var turn = switch (direction) {
                        case EAST -> BlockModelGenerators.Y_ROT_90;
                        case SOUTH -> BlockModelGenerators.Y_ROT_180;
                        case WEST -> BlockModelGenerators.Y_ROT_270;
                        default -> BlockModelGenerators.NOP;
                    };
                    return tilt.then(turn);
                });
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, BlockModelGenerators.variant(new Variant(model))).with(rotations));
        blockModels.registerSimpleItemModel(block, model);
    }

    private static void createAsteroidBlock(Block block, BlockModelGenerators blockModels) {

        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(AsteroidBlock.ORE);
        for (var ore : Ore.values()) {
            variants.select(ore, BlockModelGenerators.variant(new Variant(model.withSuffix("_" + ore.getSerializedName()))));
        }
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants));
        blockModels.registerSimpleItemModel(block, model.withSuffix("_iron"));
    }

    @Override
    protected void registerModels(BlockModelGenerators blockModels, ItemModelGenerators itemModels) {

        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(SpaceAgeBlocks.ROBOT_ARM.get(),
                        BlockModelGenerators.variant(new Variant(OritechSpaceAge.id("block/robot_arm"))))
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        itemModels.itemModelOutput.accept(SpaceAgeBlocks.ROBOT_ARM.asItem(),
                ItemModelUtils.specialModel(OritechSpaceAge.id("item/robot_arm"), new GeckolibItemSpecialRenderer.Unbaked()));
        itemModels.itemModelOutput.accept(SpaceAgeItems.ACTION_CARD.get(), ItemModelUtils.plainModel(OritechSpaceAge.id("item/action_card")));
        itemModels.itemModelOutput.accept(SpaceAgeItems.DRONE_VEHICLE.get(),
                ItemModelUtils.specialModel(OritechSpaceAge.id("item/drone_vehicle"), new GeckolibItemSpecialRenderer.Unbaked()));
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(SpaceAgeBlocks.SPACE_TROPHY.get(),
                        BlockModelGenerators.variant(new Variant(OritechSpaceAge.id("block/space_trophy"))))
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        itemModels.itemModelOutput.accept(SpaceAgeBlocks.SPACE_TROPHY.asItem(),
                ItemModelUtils.specialModel(OritechSpaceAge.id("item/space_trophy"), new GeckolibItemSpecialRenderer.Unbaked()));
        createCustomModelBlock(SpaceAgeBlocks.SPACECRAFT_ICON.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.SPACECRAFT_ICON_ALT.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.EARTH.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.SUN.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.MARS.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.LUNA.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.PHOBOS.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.CERES.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.VESTA.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.NYX.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.ECHO.get(), blockModels);
        for (var family : Family.values()) blockModels.createTrivialCube(family.block());
        createHorizontalModelBlock(SpaceAgeBlocks.MINI_EARTH.get(), blockModels);
        createHorizontalModelBlock(SpaceAgeBlocks.MINI_MARS.get(), blockModels);
        createHorizontalModelBlock(SpaceAgeBlocks.MINI_SUN.get(), blockModels);
        var light = SpaceAgeBlocks.GALLERY_LIGHT.get();
        var lightModel = ModelLocationUtils.getModelLocation(light);
        var lightVariants = PropertyDispatch.initial(GalleryLightBlock.CONNECTION);
        for (var connection : Connection.values()) {
            var model = connection == Connection.SINGLE ? lightModel : lightModel.withSuffix("_" + connection.getSerializedName());
            lightVariants.select(connection, BlockModelGenerators.variant(new Variant(model)));
        }
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(light).with(lightVariants)
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        blockModels.registerSimpleItemModel(light, lightModel);
        createAsteroidBlock(SpaceAgeBlocks.ASTEROID_1.get(), blockModels);
        createAsteroidBlock(SpaceAgeBlocks.ASTEROID_2.get(), blockModels);
        createAsteroidBlock(SpaceAgeBlocks.ASTEROID_3.get(), blockModels);
        createHorizontalModelBlock(SpaceAgeBlocks.ROCKET_ASSEMBLER.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.ROCKET_PAD.get(), blockModels);
        blockModels.createTrivialCube(SpaceAgeBlocks.ROCKET_COUPLING.get());
        createCustomModelBlock(SpaceAgeBlocks.NAVIGATION_COMPUTER.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.PARACHUTE.get(), blockModels);
        createPairBlock(SpaceAgeBlocks.VACUUM_CRAFTER.get(), blockModels);
        createPairBlock(SpaceAgeBlocks.CARGO.get(), blockModels);
        var aperture = SpaceAgeBlocks.BEAM_APERTURE.get();
        var apertureModel = ModelLocationUtils.getModelLocation(aperture);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(aperture, BlockModelGenerators.variant(new Variant(apertureModel)))
                .with(BlockModelGenerators.ROTATIONS_COLUMN_WITH_FACING));
        blockModels.registerSimpleItemModel(aperture, apertureModel);
        createCustomModelBlock(SpaceAgeBlocks.CRYSTAL_GLASS.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.CUBE_SAT.get(), blockModels);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(SpaceAgeBlocks.LAUNCH_RAMP.get(),
                        BlockModelGenerators.variant(new Variant(OritechSpaceAge.id("block/launch_ramp"))))
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        itemModels.itemModelOutput.accept(SpaceAgeBlocks.LAUNCH_RAMP.asItem(),
                ItemModelUtils.specialModel(OritechSpaceAge.id("item/launch_ramp"), new GeckolibItemSpecialRenderer.Unbaked()));
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(SpaceAgeBlocks.MISSION_CONTROL.get(),
                        BlockModelGenerators.variant(new Variant(OritechSpaceAge.id("block/mission_control"))))
                .with(BlockModelGenerators.ROTATION_HORIZONTAL_FACING));
        itemModels.itemModelOutput.accept(SpaceAgeBlocks.MISSION_CONTROL.asItem(),
                ItemModelUtils.specialModel(OritechSpaceAge.id("item/mission_control"), new GeckolibItemSpecialRenderer.Unbaked()));
        createCustomModelBlock(SpaceAgeBlocks.HOLO_SCREEN.get(), blockModels);
        createHorizontalModelBlock(SpaceAgeBlocks.HOLO_CONTROLLER.get(), blockModels);
        createFaceAttachedModelBlock(SpaceAgeBlocks.SPACE_SCANNER.get(), blockModels);
        var antenna = SpaceAgeBlocks.ANTENNA.get();
        var antennaModel = ModelLocationUtils.getModelLocation(antenna);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(antenna, BlockModelGenerators.variant(new Variant(antennaModel)))
                .with(BlockModelGenerators.ROTATIONS_COLUMN_WITH_FACING));
        blockModels.registerSimpleItemModel(antenna, antennaModel);
        itemModels.itemModelOutput.accept(SpaceAgeItems.MISSION_CARD.get(),
                ItemModelUtils.plainModel(OritechSpaceAge.id("item/mission_card")));
        createCustomModelBlock(SpaceAgeBlocks.ASTEROID_ANCHOR.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get(), blockModels);
        createCustomModelBlock(SpaceAgeBlocks.ION_BOOSTER_ROCKET.get(), blockModels);
    }
}
