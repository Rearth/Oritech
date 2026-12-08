package rearth.oritech.spaceage.block.basic;

import com.mojang.math.OctahedralGroup;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;

public class NavigationComputerBlock extends FaceAttachedHorizontalDirectionalBlock {

    public static final MapCodec<NavigationComputerBlock> CODEC = simpleCodec(NavigationComputerBlock::new);
    private static final VoxelShape FLOOR_SHAPE = Shapes.or(
            Block.box(0, 0, 4, 16, 2, 11),
            Block.box(3, 0, 2, 13, 2, 13),
            Block.box(1, 0, 3, 14, 2, 12),
            Block.box(1, 2, 4, 15, 4, 11),
            Block.box(13, 2, 3, 14, 5, 12),
            Block.box(10, 2, 3, 11, 5, 12),
            Block.box(5, 2, 3, 6, 5, 12),
            Block.box(2, 2, 3, 3, 5, 12));
    private static final Map<AttachFace, Map<Direction, VoxelShape>> SHAPES = Shapes.rotateAttachFace(FLOOR_SHAPE, OctahedralGroup.BLOCK_ROT_X_90);

    public NavigationComputerBlock(Properties properties) {

        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR).setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<NavigationComputerBlock> codec() {

        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {

        builder.add(FACE, FACING);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {

        return SHAPES.get(state.getValue(FACE)).get(state.getValue(FACING));
    }
}
