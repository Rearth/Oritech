package rearth.oritech.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import rearth.oritech.block.blocks.interaction.IndustrialDripstoneBlock;

@Mixin(PointedDripstoneBlock.class)
public abstract class PointedDripstoneBlockMixin {

    @Unique
    private static final ScopedValue<Block> oritech$growthBlock = ScopedValue.newInstance();

    // Both variants can support and merge with each other, and either can carry a drip along the column.
    @WrapOperation(
        method = {"isTip", "isStalactiteStartPos", "isPointedDripstoneWithDirection",
                  "lambda$findTip$0", "lambda$findRootBlock$0", "lambda$findRootBlock$1"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Ljava/lang/Object;)Z"),
        require = 6
    )
    private static boolean oritech$recognizeIndustrialDripstone(BlockState state, Object block, Operation<Boolean> original) {
        return state.getBlock() instanceof IndustrialDripstoneBlock || original.call(state, block);
    }

    // Vanilla creates both hanging and rising segments from this call. Keep their source material available to the placement helper.
    @WrapMethod(method = "growStalactiteOrStalagmiteIfPossible")
    private static void oritech$useGrowthSource(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, Operation<Void> original) {
        ScopedValue.where(oritech$growthBlock, state.getBlock()).run(() -> original.call(state, level, pos, random));
    }

    @ModifyExpressionValue(
        method = "createDripstone",
        at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/block/Blocks;POINTED_DRIPSTONE:Lnet/minecraft/world/level/block/Block;")
    )
    private static Block oritech$preserveDripstoneMaterial(Block vanilla, LevelAccessor level, BlockPos pos,
                                                          Direction direction, DripstoneThickness thickness) {
        var existing = level.getBlockState(pos).getBlock();
        return existing instanceof PointedDripstoneBlock ? existing : oritech$growthBlock.orElse(vanilla);
    }

    // Shorten the drip's travel delay too, so scheduled fills can keep up with the extra random ticks.
    @WrapOperation(
        method = "maybeTransferFluid",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;scheduleTick(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;I)V")
    )
    private static void oritech$accelerateCauldronFill(ServerLevel level, BlockPos pos, Block cauldron, int delay,
                                                      Operation<Void> original, @Local(argsOnly = true) BlockState state) {
        if (state.getBlock() instanceof IndustrialDripstoneBlock) {
            delay = Math.max(1, delay / IndustrialDripstoneBlock.SPEED_MULTIPLIER);
        }
        original.call(level, pos, cauldron, delay);
    }
}
