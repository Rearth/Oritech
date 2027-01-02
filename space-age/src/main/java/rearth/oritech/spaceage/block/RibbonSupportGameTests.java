package rearth.oritech.spaceage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import rearth.oritech.block.base.block.MultiblockMachine;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;

public final class RibbonSupportGameTests {

    private RibbonSupportGameTests() {
    }

    public static void support(GameTestHelper test) {

        var level = test.getLevel();
        var siphonPos = test.absolutePos(new BlockPos(2, 2, 1));
        var fencePos = siphonPos.south(4);
        var siphon = SpaceAgeBlocks.DEITY_SIPHON.get().defaultBlockState().setValue(MultiblockMachine.ASSEMBLED, true);

        test.assertTrue(!siphon.isFaceSturdy(level, siphonPos, Direction.WEST), "The assembled siphon stops short of a full face");
        // without its core the siphon would take itself apart again
        level.setBlockAndUpdate(siphonPos.above(), BlockContent.MACHINE_CORE_1.get().defaultBlockState());
        level.setBlockAndUpdate(siphonPos, siphon.setValue(MultiblockMachine.ASSEMBLED, false));
        ((DeitySiphonBlockEntity) level.getBlockEntity(siphonPos)).initMultiblock(level.getBlockState(siphonPos));
        test.assertTrue(level.getBlockState(siphonPos).equals(siphon), "The siphon assembles");
        placeRibbon(level, siphonPos);
        level.setBlockAndUpdate(fencePos, Blocks.OAK_FENCE.defaultBlockState());
        placeRibbon(level, fencePos);
        test.assertTrue(isOnSurface(test, siphonPos), "A ribbon attaches to the siphon's side");
        test.assertTrue(!isOnSurface(test, fencePos), "A ribbon next to a fence still floats");

        // changing the support makes the ribbon check its backing again
        level.setBlockAndUpdate(siphonPos, siphon.setValue(MultiblockMachine.ASSEMBLED, false));
        level.setBlockAndUpdate(siphonPos, siphon);
        test.runAfterDelay(5, () -> {
            test.assertTrue(level.getBlockState(siphonPos).getValue(MultiblockMachine.ASSEMBLED), "The siphon stays assembled");
            test.assertTrue(isOnSurface(test, siphonPos), "The ribbon stays on the siphon after an update");

            level.setBlockAndUpdate(siphonPos, Blocks.AIR.defaultBlockState());
            test.runAfterDelay(5, () -> {
                test.assertTrue(level.getBlockState(siphonPos.west()).isAir(), "The ribbon drops without its support");
                test.succeed();
            });
        });
    }

    private static void placeRibbon(ServerLevel level, BlockPos support) {

        var player = FakePlayerFactory.getMinecraft(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ItemContent.PIPE_PLACER.get()));
        var hit = new BlockHitResult(Vec3.atCenterOf(support).relative(Direction.WEST, 0.5), Direction.WEST, support, false);
        player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    // a surface ribbon only fills the last quarter in front of its support, while a floating one reaches past the center
    private static boolean isOnSurface(GameTestHelper test, BlockPos support) {

        var pos = support.west();
        var state = test.getLevel().getBlockState(pos);
        test.assertTrue(state.is(BlockContent.PIPE_CORE.get()), "The ribbon exists");
        return state.getShape(test.getLevel(), pos).min(Direction.Axis.X) > 0.7;
    }
}
