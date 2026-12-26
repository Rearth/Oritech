package rearth.oritech.block.blocks.interaction;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Permanently hydrated, trample-proof farmland that gives the crop above a growth step on each random tick.
 */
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
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double fallDistance) {

        entity.causeFallDamage(fallDistance, 1.0F, entity.damageSources().fall());
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {

        var above = pos.above();
        var plant = level.getBlockState(above);
        if (!(plant.getBlock() instanceof BonemealableBlock target) || !target.isValidBonemealTarget(level, above, plant))
            return;

        // Vanilla crops gain one age at a time. Corn's bonemeal hook also updates its upper sections.
        if (target instanceof CropBlock crop && !(crop instanceof CornCropBlock)) {
            var nextAge = Math.min(crop.getAge(plant) + 1, crop.getMaxAge());
            level.setBlock(above, crop.getStateForAge(nextAge), UPDATE_CLIENTS);
        } else {
            target.performBonemeal(level, random, above, plant);
        }
    }
}
