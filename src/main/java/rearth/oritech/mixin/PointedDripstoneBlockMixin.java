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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import rearth.oritech.block.blocks.interaction.ProductiveDripstoneBlock;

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
    private static boolean oritech$recognizeProductiveDripstone(BlockState state, Object block, Operation<Boolean> original) {
        return state.getBlock() instanceof ProductiveDripstoneBlock || original.call(state, block);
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

    // At this point vanilla has found a hanging root, so its fluid source is two blocks above.
    // Mud keeps its usual drying chance. With a liquid source, check for a cauldron on every random tick.
    @ModifyExpressionValue(
        method = "maybeTransferFluid",
        at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/fluids/FluidType$DripstoneDripInfo;chance()F")
    )
    private static float oritech$productiveCauldronFillChance(float chance, @Local(argsOnly = true) BlockState state,
                                                              @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        if (state.getBlock() instanceof ProductiveDripstoneBlock && !level.getBlockState(pos.above(2)).is(Blocks.MUD)) {
            return 1.0F;
        }
        return chance;
    }
}
