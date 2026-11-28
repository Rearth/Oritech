package rearth.oritech.block.logistics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.shapes.VoxelShape;
import rearth.oritech.block.logistics.PipeCore.PipeKind;

import java.util.Map;
import java.util.Optional;

// bend height is measured from the supporting face
// an empty lane ends in a short stub
record PipeMachineRoute(double height, boolean stub) {

    private static final double SURFACE_RANGE = 3 / 16.0;

    private static final Codec<PipeMachineRoute> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.doubleRange(0, 1).fieldOf("height").forGetter(PipeMachineRoute::height),
        Codec.BOOL.optionalFieldOf("stub", false).forGetter(PipeMachineRoute::stub),
        // older saves represented stubs with a reach of zero
        // read that value without saving it again
        Codec.DOUBLE.optionalFieldOf("reach").forGetter(route -> Optional.empty())
    ).apply(instance, (height, stub, oldReach) -> new PipeMachineRoute(height, stub || oldReach.orElse(1.0) == 0)));
    static final Codec<Map<Direction, PipeMachineRoute>> ROUTES_CODEC = Codec.unboundedMap(Direction.CODEC, CODEC);

    // find a solid point in the machine shape that the arm can meet without leaving its lane
    static PipeMachineRoute find(PipeKind kind, Direction surface, Direction direction, VoxelShape shape) {
        var center = PipeCoreShape.partCenter(kind, surface);
        var travel = direction.getAxis();
        var normal = surface.getAxis();
        var lane = direction.getClockWise(normal).getAxis();
        var laneCoordinate = center.get(lane);
        var ribbonHeight = Math.min(center.get(normal), 1 - center.get(normal));
        var nearestHeight = ribbonHeight;
        var nearestOffset = Double.POSITIVE_INFINITY;

        for (var box : shape.toAabbs()) {
            if (box.min(lane) > laneCoordinate || box.max(lane) < laneCoordinate || box.max(travel) <= 0 || box.min(travel) >= 1) continue;

            var min = height(surface, box.min(normal));
            var max = height(surface, box.max(normal));
            var low = Math.min(min, max);
            var high = Math.max(min, max);
            var nearFace = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE
                ? box.min(travel) <= SURFACE_RANGE : box.max(travel) >= 1 - SURFACE_RANGE;
            if (nearFace && low <= ribbonHeight && ribbonHeight <= high) return new PipeMachineRoute(ribbonHeight, false);

            // prefer the middle, or the closest solid height along the lane if the middle is hollow
            var candidate = Mth.clamp(Mth.clamp(0.5, low, high), ribbonHeight, 1 - ribbonHeight);
            if (candidate + ribbonHeight <= low || candidate - ribbonHeight >= high) continue;
            var offset = Math.abs(candidate - 0.5);
            if (offset < nearestOffset || (offset == nearestOffset && candidate < nearestHeight)) {
                nearestHeight = candidate;
                nearestOffset = offset;
            }
        }

        return new PipeMachineRoute(nearestHeight, !Double.isFinite(nearestOffset));
    }

    double coordinate(Direction surface) {
        return height(surface, height);
    }

    private static double height(Direction surface, double coordinate) {
        return surface.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - coordinate : coordinate;
    }
}
