package rearth.oritech.spaceage.client;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * A bubble of flat hexagons, each drawn with block pixels. The cells surround the vertices of a subdivided icosahedron,
 * so twelve of them are pentagons.
 */
final class HexSphere {

    private static final double GOLDEN = (1 + Math.sqrt(5)) / 2;
    private static final double[][] CORNERS = {
            {-1, GOLDEN, 0}, {1, GOLDEN, 0}, {-1, -GOLDEN, 0}, {1, -GOLDEN, 0}, {0, -1, GOLDEN}, {0, 1, GOLDEN},
            {0, -1, -GOLDEN}, {0, 1, -GOLDEN}, {GOLDEN, 0, -1}, {GOLDEN, 0, 1}, {-GOLDEN, 0, -1}, {-GOLDEN, 0, 1}};
    private static final int[][] FACES = {
            {0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11}, {1, 5, 9}, {5, 11, 4}, {11, 10, 2}, {10, 7, 6}, {7, 1, 8},
            {3, 9, 4}, {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9}, {4, 9, 5}, {2, 4, 11}, {6, 2, 10}, {8, 6, 7}, {9, 8, 1}};

    // Distances from the border between two cells, in pixels. Neighbouring cells share a line of one to two pixels.
    private static final double GAP = .1;
    private static final double RIM = .95;

    private HexSphere() {
    }

    /**
     * Creates the cells of the bubble. Both radii are in pixels.
     */
    static List<Cell> create(int subdivisions, float width, float height) {

        var cells = cells(subdivisions);
        // No cell is wider than this.
        var reach = Mth.ceil(width / subdivisions);
        for (var cell : cells) {
            var middle = cell.center.multiply(width, height, width);
            for (int x = -reach; x <= reach; x++) {
                for (int y = -reach; y <= reach; y++) {
                    var pos = middle.add(cell.right().scale(x)).add(cell.up().scale(y));
                    var border = borderDistance(cells, cell, pos.multiply(1 / width, 1 / height, 1 / width).normalize()) * width;
                    if (border > GAP) cell.pixels.add(new Pixel(pos, border < RIM));
                }
            }
        }
        return cells;
    }

    private static double borderDistance(List<Cell> cells, Cell cell, Vec3 direction) {

        var distance = Double.MAX_VALUE;
        for (var other : cells) {
            if (other != cell) distance = Math.min(distance, direction.dot(cell.center.subtract(other.center).normalize()));
        }
        return distance;
    }

    private static List<Cell> cells(int subdivisions) {

        // Neighbouring faces share vertices that differ only by rounding.
        var cells = new LinkedHashMap<BlockPos, Cell>();
        for (var face : FACES) {
            var a = corner(face[0]);
            var ab = corner(face[1]).subtract(a).scale(1d / subdivisions);
            var ac = corner(face[2]).subtract(a).scale(1d / subdivisions);
            for (int i = 0; i <= subdivisions; i++) {
                for (int j = 0; j <= subdivisions - i; j++) {
                    var center = a.add(ab.scale(i)).add(ac.scale(j)).normalize();
                    cells.putIfAbsent(BlockPos.containing(center.scale(1e4).add(.5, .5, .5)), new Cell(center, new ArrayList<>()));
                }
            }
        }
        return List.copyOf(cells.values());
    }

    private static Vec3 corner(int index) {

        return new Vec3(CORNERS[index][0], CORNERS[index][1], CORNERS[index][2]).normalize();
    }

    /**
     * The centre is a direction from the middle of the bubble. The pixels lie in a flat grid that stays as upright as possible.
     */
    record Cell(Vec3 center, List<Pixel> pixels) {

        Vec3 right() {

            return new Vec3(0, 1, 0).cross(Math.abs(center.y) > .99 ? new Vec3(0, 0, 1) : center).normalize();
        }

        Vec3 up() {

            return center.cross(right());
        }
    }

    record Pixel(Vec3 pos, boolean rim) {
    }
}
