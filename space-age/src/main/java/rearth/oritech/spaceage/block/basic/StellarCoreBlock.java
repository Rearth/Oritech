package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.redstone.Orientation;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

public final class StellarCoreBlock extends Block implements EntityBlock {

    public StellarCoreBlock(Properties properties) {

        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP).setValue(LIT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {

        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {

        return defaultBlockState().setValue(FACING, context.getClickedFace())
                .setValue(LIT, !context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {

        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {

        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {

        if (!(level instanceof ServerLevel)) return;
        // Redstone inhibits the core so existing installations work without wiring.
        boolean lit = !level.hasNeighborSignal(pos);
        if (lit != state.getValue(LIT)) level.setBlock(pos, state.setValue(LIT, lit), UPDATE_CLIENTS);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {

        // State changes keep the same block entity, so onLoad won't run again.
        if (!oldState.is(this) || state.getValue(LIT) == oldState.getValue(LIT)) return;
        if (state.getValue(LIT)) StellarLighting.get(level).add(pos.immutable());
        else StellarLighting.get(level).remove(pos);
    }

    @Override
    public StellarCoreBlockEntity newBlockEntity(BlockPos pos, BlockState state) {

        return new StellarCoreBlockEntity(pos, state);
    }
}
