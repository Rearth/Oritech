package rearth.oritech.spaceage.datagen;

import com.geckolib.renderer.internal.GeckolibItemSpecialRenderer;
import net.minecraft.client.data.models.BlockModelGenerators;
import net.minecraft.client.data.models.ItemModelGenerators;
import net.minecraft.client.data.models.ModelProvider;
import net.minecraft.client.data.models.blockstates.MultiVariantGenerator;
import net.minecraft.client.data.models.blockstates.PropertyDispatch;
import net.minecraft.client.data.models.model.ItemModelUtils;
import net.minecraft.client.data.models.model.ModelLocationUtils;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.client.data.models.model.TextureSlot;
import net.minecraft.client.data.models.model.TexturedModel;
import net.minecraft.client.renderer.block.dispatch.VariantMutator;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Holder;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rearth.oritech.Oritech;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;
import rearth.oritech.spaceage.block.basic.AssemblyBlock;
import rearth.oritech.spaceage.block.basic.AsteroidBlock.Ore;
import rearth.oritech.spaceage.block.basic.AsteroidBlock;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock.Connection;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock.Part;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.simulation.DenseOres.Family;

import java.util.stream.Stream;

import static net.minecraft.client.data.models.BlockModelGenerators.ROTATIONS_COLUMN_WITH_FACING;
import static net.minecraft.client.data.models.BlockModelGenerators.ROTATION_FACING;
import static net.minecraft.client.data.models.BlockModelGenerators.ROTATION_HORIZONTAL_FACING;
import static net.minecraft.client.data.models.BlockModelGenerators.plainVariant;

public class SpaceAgeModelProvider extends ModelProvider {

    public SpaceAgeModelProvider(PackOutput output) {

        super(output, OritechSpaceAge.MOD_ID);
    }

    private static void registerCelestialModels(BlockModelGenerators blocks) {

        // The star map renders these display blocks as the Sun, planets and resource bodies.
        createCustomModelBlock(blocks, SpaceAgeBlocks.SUN.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.EARTH.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.MARS.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.LUNA.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.PHOBOS.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.CERES.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.VESTA.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.NYX.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.ECHO.get());

        createAsteroidBlock(blocks, SpaceAgeBlocks.ASTEROID_1.get());
        createAsteroidBlock(blocks, SpaceAgeBlocks.ASTEROID_2.get());
        createAsteroidBlock(blocks, SpaceAgeBlocks.ASTEROID_3.get());

        var particle = new Material(Oritech.id("block/machine_particle_texture"));
        var oreModel = TexturedModel.CUBE.updateTexture(textures -> textures.putForced(TextureSlot.PARTICLE, particle));
        for (var family : Family.values()) {
            blocks.createTrivialBlock(family.block(), oreModel);
        }
    }

    private static void registerRocketModels(BlockModelGenerators blocks, ItemModelGenerators items) {

        createDirectionalModelBlock(blocks, SpaceAgeBlocks.ROCKET_ASSEMBLER.get(), ROTATION_HORIZONTAL_FACING);
        createCustomModelBlock(blocks, SpaceAgeBlocks.ROCKET_PAD.get());
        createAnimatedItemBlock(blocks, items, SpaceAgeBlocks.LAUNCH_RAMP.get());

        createCustomModelBlock(blocks, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get());
        createEngine(blocks, SpaceAgeBlocks.ION_BOOSTER_ROCKET.get(), AssemblyBlock.ION);
        createEngine(blocks, SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(), AssemblyBlock.LARGE_ENGINE);
        createEngine(blocks, SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get(), AssemblyBlock.LARGE_ENGINE);
        var processor = SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get();
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(processor, plainVariant(ModelLocationUtils.getModelLocation(processor))));
        items.itemModelOutput.accept(processor.asItem(),
                ItemModelUtils.specialModel(ModelLocationUtils.getModelLocation(processor.asItem()), new GeckolibItemSpecialRenderer.Unbaked()));
        createCouplingBlock(blocks);
        createFaceAttachedModelBlock(blocks, SpaceAgeBlocks.NAVIGATION_COMPUTER.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.PARACHUTE.get());
        // Placed cubes render their own contents, the item shows a generic folded rocket.
        var cube = SpaceAgeBlocks.CUBE_SAT.get();
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(cube, plainVariant(ModelLocationUtils.getModelLocation(cube))));
        items.itemModelOutput.accept(cube.asItem(), ItemModelUtils.plainModel(ModelLocationUtils.getModelLocation(cube.asItem())));
        createCustomModelBlock(blocks, SpaceAgeBlocks.ASTEROID_ANCHOR.get());

        createCustomModelBlock(blocks, SpaceAgeBlocks.STRANGE_ASTEROID.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.SPACECRAFT_ICON.get());
        createCustomModelBlock(blocks, SpaceAgeBlocks.SPACECRAFT_ICON_ALT.get());
    }

    private static void registerStationModels(BlockModelGenerators blocks, ItemModelGenerators items) {

        createAnimatedItemBlock(blocks, items, SpaceAgeBlocks.MISSION_CONTROL.get());
        createDirectionalModelBlock(blocks, SpaceAgeBlocks.ANTENNA.get(), ROTATIONS_COLUMN_WITH_FACING);
        createFaceAttachedModelBlock(blocks, SpaceAgeBlocks.SPACE_SCANNER.get());

        createDirectionalModelBlock(blocks, SpaceAgeBlocks.BEAM_APERTURE.get(), ROTATIONS_COLUMN_WITH_FACING);
        blocks.createAmethystCluster(SpaceAgeBlocks.STELLAR_GEMS.get());
        blocks.registerSimpleFlatItemModel(SpaceAgeBlocks.STELLAR_GEMS.get());
        blocks.createTrivialCube(SpaceAgeBlocks.LUNAR_REGOLITH.get());
        blocks.createTrivialCube(SpaceAgeBlocks.LUNAR_TILES.get());
        blocks.createTrivialCube(SpaceAgeBlocks.LUNAR_BRICKS.get());
        blocks.createTrivialCube(SpaceAgeBlocks.LUNAR_PANEL.get());
        blocks.createTrivialCube(SpaceAgeBlocks.LUNAR_VENT.get());
        blocks.createTrivialCube(SpaceAgeBlocks.VOID_REGOLITH.get());
        blocks.createTrivialCube(SpaceAgeBlocks.MOON_DUST_BLOCK.get());
        blocks.createTrivialCube(SpaceAgeBlocks.ASTRAL_FIBRE.get());
        var core = SpaceAgeBlocks.STELLAR_CORE.get();
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(core, plainVariant(ModelLocationUtils.getModelLocation(core))));
        items.itemModelOutput.accept(core.asItem(),
                ItemModelUtils.specialModel(ModelLocationUtils.getModelLocation(core.asItem()), new GeckolibItemSpecialRenderer.Unbaked()));
        items.generateFlatItem(SpaceAgeItems.MOON_DUST.get(), ModelTemplates.FLAT_ITEM);
        astralArmor(items, SpaceAgeItems.ASTRAL_HELMET.get(), ItemModelGenerators.TRIM_PREFIX_HELMET);
        astralArmor(items, SpaceAgeItems.ASTRAL_CHESTPLATE.get(), ItemModelGenerators.TRIM_PREFIX_CHESTPLATE);
        astralArmor(items, SpaceAgeItems.ASTRAL_LEGGINGS.get(), ItemModelGenerators.TRIM_PREFIX_LEGGINGS);
        astralArmor(items, SpaceAgeItems.ASTRAL_BOOTS.get(), ItemModelGenerators.TRIM_PREFIX_BOOTS);
        createCustomModelBlock(blocks, SpaceAgeBlocks.CRYSTAL_GLASS.get());
        items.itemModelOutput.accept(SpaceAgeItems.MISSION_CARD.get(),
                ItemModelUtils.plainModel(OritechSpaceAge.id("item/mission_card")));
    }

    private static void astralArmor(ItemModelGenerators items, Item armor, Identifier trim) {

        var model = items.createFlatItemModel(armor, ModelTemplates.FLAT_ITEM);
        items.generateDynamicTrimmableItem(armor, model, trim);
    }

    private static void registerWorkshopModels(BlockModelGenerators blocks, ItemModelGenerators items) {

        createDirectionalModelBlock(blocks, SpaceAgeBlocks.CARGO.get(), ROTATION_FACING);
        createDirectionalModelBlock(blocks, SpaceAgeBlocks.VACUUM_CRAFTER.get(), ROTATION_FACING);
        createAnimatedItemBlock(blocks, items, SpaceAgeBlocks.ROBOT_ARM.get());
        createAnimatedItemBlock(blocks, items, SpaceAgeBlocks.DEITY_SIPHON.get());

        items.generateFlatItem(SpaceAgeItems.ALIEN_DEITY_SPAWN_EGG.get(), ModelTemplates.FLAT_ITEM);
        items.itemModelOutput.accept(SpaceAgeItems.ACTION_CARD.get(),
                ItemModelUtils.plainModel(OritechSpaceAge.id("item/action_card")));
    }

    private static void registerDisplayModels(BlockModelGenerators blocks, ItemModelGenerators items) {

        createDirectionalModelBlock(blocks, SpaceAgeBlocks.MINI_SUN.get(), ROTATION_HORIZONTAL_FACING);
        createDirectionalModelBlock(blocks, SpaceAgeBlocks.MINI_EARTH.get(), ROTATION_HORIZONTAL_FACING);
        createDirectionalModelBlock(blocks, SpaceAgeBlocks.MINI_MARS.get(), ROTATION_HORIZONTAL_FACING);
        createDirectionalModelBlock(blocks, SpaceAgeBlocks.HOLO_CONTROLLER.get(), ROTATION_HORIZONTAL_FACING);
        createCustomModelBlock(blocks, SpaceAgeBlocks.HOLO_SCREEN.get());
        createGalleryLightBlock(blocks);
        createAnimatedItemBlock(blocks, items, SpaceAgeBlocks.SPACE_TROPHY.get());
    }

    private static void createAsteroidBlock(BlockModelGenerators blocks, Block block) {

        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(AsteroidBlock.ORE)
                .generate(ore -> plainVariant(model.withSuffix("_" + ore.getSerializedName())));
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants));
        blocks.registerSimpleItemModel(block, model.withSuffix("_" + Ore.IRON.getSerializedName()));
    }

    // Blocks with an authored model and a custom state-to-model mapping.

    private static void createEngine(BlockModelGenerators blocks, Block block, AssemblyBlock.Footprint shape) {

        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(shape.part()).generate(part ->
                plainVariant(part == 0 ? model : OritechSpaceAge.id("block/assembly_part")));
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants));
        blocks.registerSimpleItemModel(block, model);
    }

    private static void createCouplingBlock(BlockModelGenerators blocks) {

        var block = SpaceAgeBlocks.ROCKET_COUPLING.get();
        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(RocketCouplingBlock.PART).generate(part ->
                plainVariant(part == Part.FULL ? model : model.withSuffix("_" + part.getSerializedName())));
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants).with(ROTATION_FACING));
        blocks.registerSimpleItemModel(block, model);
    }

    private static void createFaceAttachedModelBlock(BlockModelGenerators blocks, Block block) {

        // The model starts on the floor, so tilt it before rotating it horizontally.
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
        createDirectionalModelBlock(blocks, block, rotations);
    }

    private static void createGalleryLightBlock(BlockModelGenerators blocks) {

        var block = SpaceAgeBlocks.GALLERY_LIGHT.get();
        var model = ModelLocationUtils.getModelLocation(block);
        var variants = PropertyDispatch.initial(GalleryLightBlock.CONNECTION).generate(connection ->
                plainVariant(connection == Connection.SINGLE ? model : model.withSuffix("_" + connection.getSerializedName())));
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block).with(variants).with(ROTATION_HORIZONTAL_FACING));
        blocks.registerSimpleItemModel(block, model);
    }

    private static void createCustomModelBlock(BlockModelGenerators blocks, Block block) {

        var model = ModelLocationUtils.getModelLocation(block);
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, plainVariant(model)));
        if (block.asItem() != Items.AIR) {
            blocks.registerSimpleItemModel(block, model);
        }
    }

    // Shared registrations for blocks that already have a model in the resource pack.

    private static void createDirectionalModelBlock(BlockModelGenerators blocks, Block block, PropertyDispatch<VariantMutator> rotations) {

        var model = ModelLocationUtils.getModelLocation(block);
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, plainVariant(model)).with(rotations));
        blocks.registerSimpleItemModel(block, model);
    }

    private static void createAnimatedItemBlock(BlockModelGenerators blocks, ItemModelGenerators items, Block block) {

        var model = ModelLocationUtils.getModelLocation(block);
        blocks.blockStateOutput.accept(MultiVariantGenerator.dispatch(block, plainVariant(model)).with(ROTATION_HORIZONTAL_FACING));
        items.itemModelOutput.accept(block.asItem(),
                ItemModelUtils.specialModel(ModelLocationUtils.getModelLocation(block.asItem()), new GeckolibItemSpecialRenderer.Unbaked()));
    }

    @Override
    protected Stream<? extends Holder<Block>> getKnownBlocks() {

        // The addons' blockstates are hand-authored, like those of Oritech's addons.
        return super.getKnownBlocks().filter(block -> !(block.value() instanceof AstralAddonBlock));
    }

    @Override
    protected void registerModels(BlockModelGenerators blockModels, ItemModelGenerators itemModels) {

        registerCelestialModels(blockModels);
        registerRocketModels(blockModels, itemModels);
        registerStationModels(blockModels, itemModels);
        registerWorkshopModels(blockModels, itemModels);
        registerDisplayModels(blockModels, itemModels);

    }
}
