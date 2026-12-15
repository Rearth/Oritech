package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;

/**
 * Non-ticking render anchor for oversized vanilla thruster models.
 */
public final class ThrusterBlockEntity extends BlockEntity {

    public ThrusterBlockEntity(BlockPos pos, BlockState state) {

        super(SpaceAgeBlockEntities.THRUSTER.get(), pos, state);
    }

    public AssemblyBlock.Footprint footprint() {

        return ((AssemblyBlock) getBlockState().getBlock()).footprint();
    }

    public interface Provider extends EntityBlock {

        @Override
        default @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {

            return AssemblyBlock.isOrigin(state) ? new ThrusterBlockEntity(pos, state) : null;
        }
    }
}
