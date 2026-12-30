package rearth.oritech.spaceage.client.starmap;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keep pan, zoom and rebuilt-screen placement unchanged after extracting the camera.
 */
class StarMapCameraTest {

    private static StarMapCamera camera() {

        var camera = new StarMapCamera();
        camera.fit(List.of(new StarMapCamera.Point(-3_000, 0), new StarMapCamera.Point(5_000, 6_000)),
                15, 42, 590, 373);
        return camera;
    }

    @Test
    void fitCentersTheViewAndProjectionRoundTrips() {

        var camera = camera();
        var center = camera.project(1_000, 3_000, 15, 42, 590, 373);
        assertEquals(310, center.x(), 1e-9);
        assertEquals(228.5, center.y(), 1e-9);
        assertTrue(camera.zoom() > 0);
        var projected = camera.project(-1_234, 5_678, 15, 42, 590, 373);
        var restored = camera.unproject(projected.x(), projected.y(), 15, 42, 590, 373);
        assertEquals(-1_234, restored.x(), 1e-8);
        assertEquals(5_678, restored.y(), 1e-8);
    }

    @Test
    void zoomKeepsThePointUnderThePointerFixed() {

        var camera = camera();
        var originalZoom = camera.zoom();
        var before = camera.unproject(123, 234, 15, 42, 590, 373);
        camera.zoomAt(123, 234, -1, 15, 42, 590, 373);
        camera.advanceZoom();
        var after = camera.project(before.x(), before.y(), 15, 42, 590, 373);
        assertEquals(123, after.x(), 1e-8);
        assertEquals(234, after.y(), 1e-8);
        var firstStep = camera.zoom();
        assertTrue(firstStep > 0 && firstStep < originalZoom);
        camera.advanceZoom();
        assertTrue(camera.zoom() > 0 && camera.zoom() < firstStep);
    }
}
