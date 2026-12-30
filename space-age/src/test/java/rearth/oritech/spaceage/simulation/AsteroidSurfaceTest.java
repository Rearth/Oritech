package rearth.oritech.spaceage.simulation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsteroidSurfaceTest {

    @Test
    void largeAsteroidsShrinkToFewCubesWithTheSameOutline() {

        for (int volume : new int[]{1, 40, 900, 30_000, 800_000}) {
            var size = AsteroidShape.measure(AsteroidShape.columns(volume, volume));
            var surface = AsteroidShape.surface(volume, 12);
            var step = surface.step();
            assertTrue(!surface.cubes().isEmpty() && surface.cubes().size() < 900, volume + ": " + surface.cubes().size() + " cubes");
            var width = surface.cubes().stream().mapToInt(cube -> cube.getX()).summaryStatistics();
            assertEquals(size.width(), (width.getMax() - width.getMin() + 1) * step, step * 2, volume + " blocks");
            var height = surface.cubes().stream().mapToInt(cube -> cube.getY()).summaryStatistics();
            assertEquals(size.height(), (height.getMax() + 1) * step, step * 2, volume + " blocks");
            assertTrue(surface.cubes().stream().anyMatch(cube -> cube.getY() == 0
                    && cube.getX() == Math.floorDiv(surface.contact().getX(), step)
                    && cube.getZ() == Math.floorDiv(surface.contact().getZ(), step)), "the shell still touches the rocket");
        }
        assertTrue(AsteroidShape.surface(0, 12).cubes().isEmpty());
    }
}
