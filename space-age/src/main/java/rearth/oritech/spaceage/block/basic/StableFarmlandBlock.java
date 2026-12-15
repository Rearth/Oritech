package rearth.oritech.spaceage.block.basic;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class StableFarmlandBlock extends FarmlandBlock {

    public static final MapCodec<FarmlandBlock> CODEC = simpleCodec(StableFarmlandBlock::new);

    public StableFarmlandBlock(Properties properties) {

        super(properties);
        registerDefaultState(defaultBlockState().setValue(MOISTURE, MAX_MOISTURE));
    }

    @Override
    public MapCodec<FarmlandBlock> codec() {

        return CODEC;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {

        var above = pos.above();
        var plant = level.getBlockState(above);
        if (!(plant.getBlock() instanceof BonemealableBlock target) || !target.isValidBonemealTarget(level, above, plant))
            return;

        // Corn handles its own section placement and rotation when bonemealed.
        if (target instanceof CropBlock crop && !(crop instanceof CornCropBlock)) {
            var nextAge = Math.min(crop.getAge(plant) + 1, crop.getMaxAge());
            level.setBlock(above, crop.getStateForAge(nextAge), UPDATE_CLIENTS);
        } else {
            target.performBonemeal(level, random, above, plant);
        }
    }
}
