package rearth.oritech.spaceage.simulation;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/**
 * A few thousand columns describe even a large asteroid; no voxel list or spherical scan is needed.
 */
public final class AsteroidShape {

    private static final LoadingCache<Integer, Size> SIZES = CacheBuilder.newBuilder().maximumSize(4096)
            .build(new CacheLoader<>() {
                @Override
                public Size load(Integer volume) {

                    return measure(columns(volume, volume));
                }
            });

    private AsteroidShape() {
    }

    public static int volume(List<AsteroidMaterial> materials) {

        return materials.stream().mapToInt(material -> Math.max(0, material.amount())).sum();
    }

    /**
     * Volume also seeds the shape, so forecasts, tooltips and normal delivery agree without extra saved fields.
     */
    public static Size size(List<AsteroidMaterial> materials) {

        return SIZES.getUnchecked(volume(materials));
    }

    /**
     * Dimensions of a shape, and the radius of the sphere around its center.
     */
    public static Size measure(List<Column> columns) {

        if (columns.isEmpty()) return new Size(0, 0, 0, 0);

        var minX = columns.stream().mapToInt(Column::x).min().orElseThrow();
        var maxX = columns.stream().mapToInt(Column::x).max().orElseThrow();
        var minZ = columns.stream().mapToInt(Column::z).min().orElseThrow();
        var maxZ = columns.stream().mapToInt(Column::z).max().orElseThrow();
        var height = columns.stream().mapToInt(column -> column.bottom + column.height).max().orElseThrow();

        var centerX = (minX + maxX) / 2.0;
        var centerZ = (minZ + maxZ) / 2.0;
        double radiusSquared = 0;

        for (var column : columns) {
            var dx = Math.abs(column.x - centerX) + .5;
            var dz = Math.abs(column.z - centerZ) + .5;
            var dy = Math.max(Math.abs(column.bottom - height / 2.0), Math.abs(column.bottom + column.height - height / 2.0));
            radiusSquared = Math.max(radiusSquared, dx * dx + dy * dy + dz * dz);
        }

        return new Size(maxX - minX + 1, height, maxZ - minZ + 1, (float) Math.sqrt(radiusSquared));
    }

    public static List<Column> columns(int volume, long seed) {

        return columns(volume, seed, Integer.MAX_VALUE);
    }

    public static List<Column> columns(int volume, long seed, int heightLimit) {

        return columns(volume, seed, Math.max(1, heightLimit), 1);
    }

    /**
     * The lowest column closest to the center, where a delivered asteroid touches its rocket.
     */
    public static Column contact(List<Column> columns) {

        return columns.stream().filter(column -> column.bottom == 0)
                .min(Comparator.comparingInt(column -> column.x * column.x + column.z * column.z)).orElseThrow();
    }

    /**
     * Visible surface of the shape, rebuilt from cubes large enough that at most {@code detail} of them span it.
     * Positions count whole cubes from the shape's origin.
     */
    public static Surface surface(int volume, int detail) {

        var columns = columns(volume, volume);
        if (columns.isEmpty()) return new Surface(List.of(), 1, BlockPos.ZERO);

        var size = measure(columns);
        var step = Math.max(1, Math.ceilDiv(Math.max(size.width, Math.max(size.height, size.depth)), detail));

        // Count how much of each cube is filled.
        var filled = new HashMap<BlockPos, Integer>();
        for (var column : columns) {
            var top = column.bottom + column.height;
            for (var y = column.bottom; y < top; ) {
                var next = Math.min(top, (Math.floorDiv(y, step) + 1) * step);
                filled.merge(new BlockPos(Math.floorDiv(column.x, step), Math.floorDiv(y, step), Math.floorDiv(column.z, step)), next - y, Integer::sum);
                y = next;
            }
        }

        // Remove cubes that are mostly empty, except the one touching the rocket.
        var contact = contact(columns);
        var touching = new BlockPos(Math.floorDiv(contact.x, step), 0, Math.floorDiv(contact.z, step));
        filled.entrySet().removeIf(cell -> cell.getValue() * 2 < step * step * step && !cell.getKey().equals(touching));

        var visible = filled.keySet().stream()
                .filter(cell -> Arrays.stream(Direction.values()).anyMatch(face -> !filled.containsKey(cell.relative(face)))).toList();

        return new Surface(visible, step, new BlockPos(contact.x, 0, contact.z));
    }

    /**
     * Builds the shape as vertical columns of a wavy ellipsoid. It is widened until it fits below the height limit.
     */
    private static List<Column> columns(int volume, long seed, int heightLimit, double footprintScale) {

        if (volume <= 0) return List.of();
        var radius = Math.max(1, Math.cbrt(volume * 3 / (4 * Math.PI)));

        var rx = radius * 1.4 * footprintScale;
        var rz = radius * .85 * footprintScale;

        var mixed = (seed ^ seed >>> 30) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94d049bb133111ebL;
        var phase = ((mixed ^ mixed >>> 31) & 65535) / 65535.0 * Math.PI * 2;

        // Weight of each column, highest in the middle.
        var weights = new ArrayList<Weight>();
        double sum = 0;
        for (var z = -(int) rz; z <= (int) rz; z++) {
            for (var x = -(int) rx; x <= (int) rx; x++) {
                var nx = x / rx;
                var nz = z / rz;
                var edge = 1 - nx * nx - nz * nz;
                if (edge <= 0) continue;

                var broad = 1 + .22 * Math.sin(nx * 5 + phase) * Math.cos(nz * 4 - phase)
                        + .12 * Math.cos(nx * 9 + nz * 5 + phase);

                var weight = Math.sqrt(edge) * broad;
                weights.add(new Weight(x, z, weight));
                sum += weight;
            }
        }

        // Largest remainders preserve the exact block budget without flattening one end of the shape.
        var heights = new int[weights.size()];
        var order = new ArrayList<Integer>();
        var remainders = new double[weights.size()];
        var assigned = 0;

        for (var i = 0; i < weights.size(); i++) {
            var exact = volume * weights.get(i).value / sum;
            heights[i] = (int) exact;
            assigned += heights[i];
            remainders[i] = exact - heights[i];
            order.add(i);
        }

        order.sort(Comparator.<Integer>comparingDouble(i -> remainders[i]).reversed());
        for (var i = 0; i < volume - assigned; i++) heights[order.get(i)]++;

        var tallest = 0;
        for (var height : heights) tallest = Math.max(tallest, height);

        // High-altitude deliveries spread sideways instead of losing blocks at the build ceiling.
        if (tallest > heightLimit)
            return columns(volume, seed, heightLimit, footprintScale * Math.sqrt((double) tallest / heightLimit) * 1.05);

        // Bend the shape, and move it up so the lowest block is at zero.
        var result = new ArrayList<Column>();
        var bottom = Integer.MAX_VALUE;
        for (var i = 0; i < weights.size(); i++) {
            if (heights[i] == 0) continue;
            var weight = weights.get(i);

            var bend = (int) Math.round(Math.min(radius, heightLimit / 4.0) * .12 * Math.sin(weight.x / rx * 4 + phase));
            var y = bend - heights[i] / 2;

            result.add(new Column(weight.x, weight.z, y, heights[i]));
            bottom = Math.min(bottom, y);
        }

        var offset = bottom;
        var normalized = result.stream().map(column -> new Column(column.x, column.z, column.bottom - offset, column.height)).toList();

        var top = normalized.stream().mapToInt(column -> column.bottom + column.height).max().orElse(0);
        if (top > heightLimit)
            return columns(volume, seed, heightLimit, footprintScale * Math.sqrt((double) top / heightLimit) * 1.05);
        return normalized;
    }

    public record Column(int x, int z, int bottom, int height) {
    }

    public record Size(int width, int height, int depth, float radius) {
    }

    /**
     * @param step    cube edge length in blocks.
     * @param contact lowest block of the shape, in blocks.
     */
    public record Surface(List<BlockPos> cubes, int step, BlockPos contact) {
    }

    private record Weight(int x, int z, double value) {
    }
}
