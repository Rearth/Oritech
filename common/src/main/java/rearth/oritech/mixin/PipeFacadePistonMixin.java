package rearth.oritech.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.block.blocks.pipes.GenericPipeConnectionBlock;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;

@Mixin(PistonBaseBlock.class)
abstract class PipeFacadePistonMixin {
    @WrapOperation(method = "isPushable", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;hasBlockEntity()Z"))
    private static boolean oritech$keepBarePipesMovable(BlockState state, Operation<Boolean> original,
                                                         @Local(argsOnly = true) Level level,
                                                         @Local(argsOnly = true) BlockPos pos) {
        if (state.getBlock() instanceof FramedPipe pipe && !(pipe instanceof GenericPipeConnectionBlock)
                && level.getBlockEntity(pos) instanceof PipeFacadeBlockEntity entity) {
            return entity.getFacade() != null;
        }
        return original.call(state);
    }
}
