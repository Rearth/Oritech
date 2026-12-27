package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class StellarCoreBlock extends Block implements EntityBlock {

    public StellarCoreBlock(Properties properties) {

        super(properties);
    }

    @Override
    public StellarCoreBlockEntity newBlockEntity(BlockPos pos, BlockState state) {

        return new StellarCoreBlockEntity(pos, state);
    }
}
