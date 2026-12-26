package rearth.oritech.block.blocks.interaction;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import org.jspecify.annotations.Nullable;

public final class IndustrialDripstoneBlock extends PointedDripstoneBlock {

    public static final int SPEED_MULTIPLIER = 20;
    public static final MapCodec<PointedDripstoneBlock> CODEC = simpleCodec(IndustrialDripstoneBlock::new);

    public IndustrialDripstoneBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<PointedDripstoneBlock> codec() {
        return CODEC;
    }

    @Override
    public PathType getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, @Nullable Mob mob) {
        return PathType.DAMAGE_CAUTIOUS;
    }
}
