package rearth.oritech.neoforge.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.block.blocks.pipes.GenericPipeBlock;
import rearth.oritech.neoforge.client.PipeFacadeModels;

@Mixin(value = GenericPipeBlock.class, remap = false)
abstract class PipeFacadeAppearanceMixin {
    public BlockState getAppearance(BlockState state, BlockAndTintGetter world, BlockPos pos, Direction side,
                                    @Nullable BlockState queryState, @Nullable BlockPos queryPos) {
        if (state.getBlock() instanceof FramedPipe && !FramedPipe.connected(state, side)) {
            var material = world.getModelData(pos).get(PipeFacadeModels.MATERIAL);
            if (material != null) {
                return material;
            }
        }
        return state;
    }
}
