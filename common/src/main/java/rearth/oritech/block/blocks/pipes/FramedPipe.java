package rearth.oritech.block.blocks.pipes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;

public interface FramedPipe extends EntityBlock {

    // Machine connections inherit their more specific factory from the connection block.
    @Override
    default BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PipeFacadeBlockEntity(pos, state);
    }

    static boolean connected(BlockState state, Direction side) {
        return state.getBlock() instanceof GenericPipeBlock pipe
          && pipe.directionToPropertyValue(state, side) >= GenericPipeBlock.CONNECTION;
    }
}
