package rearth.oritech.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import rearth.oritech.block.blocks.pipes.FramedPipe;

@Mixin(LevelChunk.class)
abstract class PipeFacadeChunkMixin {
    @Shadow public abstract BlockState getBlockState(BlockPos pos);

    @WrapOperation(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;hasBlockEntity()Z", ordinal = 1))
    private boolean oritech$skipReplacedPipeEntity(BlockState state, Operation<Boolean> original,
                                                     @Local(argsOnly = true) BlockPos pos) {
        // When placement next to a machine replaces a transport pipe, the inner placement owns the interface entity.
        return original.call(state)
                && (!(state.getBlock() instanceof FramedPipe) || getBlockState(pos).is(state.getBlock()));
    }

}
