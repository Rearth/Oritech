package rearth.oritech.spaceage.block.launch_ramp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.util.Geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParticleLauncherGeometryTest {

    @Test
    void coresAndBeamFollowAllHorizontalFacings() {

        for (var facing : Direction.Plane.HORIZONTAL) {
            var state = SpaceAgeBlocks.LAUNCH_RAMP.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            var launcher = new LaunchRampBlockEntity(BlockPos.ZERO, state);
            var cores = launcher.getCorePositions().stream().map(pos -> Geometry.rotatePosition(pos, facing)).toList();
            assertEquals(2, cores.size());
            assertEquals(BlockPos.ZERO.above(), cores.get(0));
            assertEquals(BlockPos.ZERO.above().relative(facing), cores.get(1));
            var direction = launcher.launchDirection();
            assertEquals(1, direction.length(), 1e-10);
            assertEquals(40, Math.toDegrees(Math.asin(direction.y)), 1e-10);
            assertEquals(facing.getStepX() * Math.cos(Math.toRadians(40)), direction.x, 1e-10);
            assertEquals(facing.getStepZ() * Math.cos(Math.toRadians(40)), direction.z, 1e-10);
        }
    }
}
