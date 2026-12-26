package rearth.oritech.gametest;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.Oritech;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.datamap.DataMapContent;

import java.util.ArrayList;
import java.util.List;

public final class CornGameTests {

    public static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, Oritech.MOD_ID);

    static {
        FUNCTIONS.register("stable_farmland", () -> CornGameTests::stableFarmland);
        FUNCTIONS.register("corn_worldgen", () -> CornGameTests::worldgen);
        FUNCTIONS.register("corn_growth_and_harvest", () -> CornGameTests::growthAndHarvest);
    }

    public static void register(RegisterGameTestsEvent event) {

        var environment = event.registerEnvironment(Oritech.id("crops"));
        var data = new TestData<>(environment, Identifier.parse("minecraft:empty"), 20, 1, true);
        for (var function : FUNCTIONS.getEntries()) {
            event.registerTest(function.getId(), new FunctionGameTestInstance(function.getKey(), data));
        }
    }

    private CornGameTests() {
    }

    private static void stableFarmland(GameTestHelper test) {

        var level = test.getLevel();
        var soil = new BlockPos(2, 1, 2);
        var pos = test.absolutePos(soil);
        var plant = soil.above();
        var farmland = BlockContent.STABLE_FARMLAND.get();
        test.setBlock(soil, farmland);
        var state = level.getBlockState(pos);
        test.assertTrue(state.isRandomlyTicking(), "Stable farmland needs random ticks");
        for (var tick = 0; tick < 10; tick++) level.getBlockState(pos).randomTick(level, pos, level.getRandom());
        test.assertBlockPresent(farmland, soil);
        test.assertBlockProperty(soil, BlockStateProperties.MOISTURE, 7);

        var cow = test.spawn(EntityType.COW, plant);
        var health = cow.getHealth();
        farmland.fallOn(level, state, pos, cow, 10.0);
        test.assertBlockPresent(farmland, soil);
        test.assertTrue(cow.getHealth() < health, "Stable farmland must still deal fall damage");
        cow.discard();

        test.setBlock(plant, Blocks.WHEAT);
        test.assertTrue(level.getBlockState(pos.above()).canSurvive(level, pos.above()), "Wheat must grow on stable farmland");
        state.randomTick(level, pos, level.getRandom());
        test.assertBlockProperty(plant, BlockStateProperties.AGE_7, 1);

        var corn = BlockContent.CORN_GOLDEN.get();
        test.setBlock(plant, corn.defaultBlockState().setValue(CornCropBlock.ROTATION, 1));
        for (var tick = 0; tick <= CornCropBlock.RIPE_AGE; tick++) state.randomTick(level, pos, level.getRandom());
        for (var section = 0; section < corn.matureHeight(); section++) {
            test.assertBlockProperty(plant.above(section), CornCropBlock.AGE, CornCropBlock.RIPE_AGE);
            test.assertBlockProperty(plant.above(section), CornCropBlock.ROTATION, 1);
        }
        test.succeed();
    }

    private static void worldgen(GameTestHelper test) {

        var level = test.getLevel();
        var registries = level.registryAccess();
        var id = Oritech.id("wild_corn");
        var placed = registries.lookupOrThrow(Registries.PLACED_FEATURE).getValueOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, id));
        var biomes = registries.lookupOrThrow(Registries.BIOME);
        for (var biome : List.of(Biomes.PLAINS, Biomes.SUNFLOWER_PLAINS, Biomes.MEADOW)) {
            test.assertTrue(biomes.getValueOrThrow(biome).getGenerationSettings().hasFeature(placed), "Missing wild corn in " + biome);
        }
        test.assertTrue(!biomes.getValueOrThrow(Biomes.DESERT).getGenerationSettings().hasFeature(placed), "Corn in desert");

        var feature = placed.feature().value();
        var generator = level.getChunkSource().getGenerator();
        var random = RandomSource.create(42);
        var corn = BlockContent.CORN_TALL.get();
        var heights = new ArrayList<Integer>();
        for (var i = 0; i < 9; i++) {
            var root = new BlockPos(1 + i % 3, 2, 1 + i / 3);
            var pos = test.absolutePos(root);
            test.setBlock(root.below(), Blocks.GRASS_BLOCK);
            test.assertTrue(feature.place(level, generator, random, pos), "Wild corn should generate on grass");
            var state = level.getBlockState(pos);
            test.assertTrue(state.is(corn) && state.canSurvive(level, pos), "Wild corn must survive on grass");
            var height = corn.heightAtAge(corn.getAge(state));
            heights.add(height);
            if (height == 2) test.assertBlockState(root.above(), state.setValue(CornCropBlock.SECTION, 1));
            test.assertTrue(!feature.place(level, generator, random, pos), "Existing stalks must be preserved");
        }
        test.assertTrue(heights.contains(1) && heights.contains(2), "Expected different growth stages");
        test.succeed();
    }

    private static void growthAndHarvest(GameTestHelper test) {

        var level = test.getLevel();
        var index = 0;
        for (var corn : ItemContent.CORN) {
            var root = new BlockPos(1 + index % 2 * 2, 2, 1 + index / 2 * 2);
            index++;
            var pos = test.absolutePos(root);
            var block = corn.block().get();
            var height = block.matureHeight();
            var top = root.above(height - 1);
            test.setBlock(root.below(), Blocks.FARMLAND);
            var seed = corn.seeds().get();
            var planting = new DirectionalPlaceContext(level, pos, Direction.DOWN, new ItemStack(seed), Direction.UP);
            test.assertTrue(seed.place(planting).consumesAction(), "Corn seeds must plant on farmland");
            test.assertBlockProperty(root, CornCropBlock.AGE, 0);
            var rotation = level.getBlockState(pos).getValue(CornCropBlock.ROTATION);
            var blockedAge = height == 2 ? 3 : 6;
            test.setBlock(top, Blocks.STONE);
            for (var age = 1; age <= blockedAge; age++) {
                block.performBonemeal(level, level.getRandom(), pos, level.getBlockState(pos));
                test.assertBlockProperty(root, CornCropBlock.AGE, age);
            }
            test.assertTrue(!block.isValidBonemealTarget(level, pos, level.getBlockState(pos)), "The ceiling must block growth");

            test.setBlock(top, Blocks.AIR);
            for (var age = blockedAge; age < CornCropBlock.RIPE_AGE; age++) {
                var exposed = pos.above(block.heightAtAge(age) - 1);
                block.performBonemeal(level, level.getRandom(), exposed, level.getBlockState(exposed));
                test.assertBlockProperty(root, CornCropBlock.AGE, age + 1);
            }
            for (var section = 0; section < height; section++) {
                test.assertBlockProperty(root.above(section), CornCropBlock.AGE, CornCropBlock.RIPE_AGE);
                test.assertBlockProperty(root.above(section), CornCropBlock.SECTION, section);
                test.assertBlockProperty(root.above(section), CornCropBlock.ROTATION, rotation);
            }

            var crop = block.builtInRegistryHolder().getData(DataMapContent.DESTROYER_CROP_HEIGHT);
            test.assertTrue(crop != null && crop.height() == height && crop.state().orElseThrow().matches(level.getBlockState(test.absolutePos(top)))
                    && !crop.state().orElseThrow().matches(level.getBlockState(pos)), "Destroyer must target only the ripe top");

            var drops = new ArrayList<ItemStack>();
            for (var section = 0; section < height; section++) {
                var sectionPos = pos.above(section);
                drops.addAll(Block.getDrops(level.getBlockState(sectionPos), level, sectionPos, null));
            }
            var ears = corn == ItemContent.CORN_GOLDEN ? 3 : 1;
            test.assertTrue(countDrops(drops, corn.ear().get()) == ears, "Unexpected ear count for " + corn.block().getId());
            test.assertTrue(countDrops(drops, corn.plantMatter().get()) == 1, "Expected one plant matter");
            var seeds = countDrops(drops, corn.seeds().get());
            test.assertTrue(seeds >= 2 && seeds <= 3, "Expected two or three seeds");

            level.destroyBlock(test.absolutePos(height == 2 ? top : root), true);
            for (var section = 0; section < height; section++) test.assertBlockPresent(Blocks.AIR, root.above(section));
        }
        test.succeed();
    }

    private static int countDrops(List<ItemStack> drops, Item item) {

        return drops.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }
}
