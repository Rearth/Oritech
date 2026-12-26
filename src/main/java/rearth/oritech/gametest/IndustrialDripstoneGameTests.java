package rearth.oritech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.Oritech;
import rearth.oritech.init.BlockContent;

import java.util.function.Consumer;

public final class IndustrialDripstoneGameTests {

    public static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, Oritech.MOD_ID);

    static {
        FUNCTIONS.register("industrial_dripstone", () -> IndustrialDripstoneGameTests::growthAndFilling);
    }

    private IndustrialDripstoneGameTests() {
    }

    public static void register(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(Oritech.id("industrial_dripstone"));
        var data = new TestData<>(environment, Identifier.parse("minecraft:empty"), 10, 1, true);
        for (var function : FUNCTIONS.getEntries()) {
            event.registerTest(function.getId(), new FunctionGameTestInstance(function.getKey(), data));
        }
    }

    private static void growthAndFilling(GameTestHelper test) {
        var industrial = BlockContent.INDUSTRIAL_DRIPSTONE.get();
        var industrialTip = industrial.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN);
        var vanillaTip = Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN);
        var growthRoot = new BlockPos(1, 3, 1);
        var dripRoot = new BlockPos(3, 3, 1);
        var cauldron = dripRoot.below(3);

        test.setBlock(growthRoot.above(), Blocks.DRIPSTONE_BLOCK);
        test.setBlock(growthRoot.above(2), Blocks.WATER);
        test.setBlock(growthRoot, industrialTip);
        PointedDripstoneBlock.growStalactiteOrStalagmiteIfPossible(
            test.getBlockState(growthRoot), test.getLevel(), test.absolutePos(growthRoot), RandomSource.create(0L));
        test.assertBlockPresent(industrial, growthRoot.below());
        test.assertBlockProperty(growthRoot, PointedDripstoneBlock.THICKNESS, DripstoneThickness.FRUSTUM);

        // A mixed column must carry the drip from its industrial root to the vanilla tip and back to the source during filling.
        test.setBlock(dripRoot.above(), Blocks.STONE);
        test.setBlock(dripRoot.above(2), Blocks.LAVA);
        test.setBlock(dripRoot, industrialTip);
        test.setBlock(dripRoot.below(), vanillaTip);
        test.setBlock(cauldron, Blocks.CAULDRON);
        PointedDripstoneBlock.maybeTransferFluid(
            test.getBlockState(dripRoot), test.getLevel(), test.absolutePos(dripRoot), 0);
        test.succeedWhenBlockPresent(Blocks.LAVA_CAULDRON, cauldron);
    }
}
