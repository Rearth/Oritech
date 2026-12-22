package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class StellarGemsBlock extends AmethystClusterBlock {

    public StellarGemsBlock(Properties properties) {

        super(14, 12, properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {

        if (random.nextInt(5) != 0) return;
        var point = pos.getCenter().add(state.getValue(FACING).getUnitVec3().scale(.3));
        level.addParticle(ParticleTypes.END_ROD, point.x + random.nextDouble() - .5,
                point.y + random.nextDouble() - .5, point.z + random.nextDouble() - .5, 0, .012, 0);
    }
}
