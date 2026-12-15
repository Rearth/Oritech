package rearth.oritech.spaceage.client.hologram;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.block.hologram.HoloSettings;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Point;
import rearth.oritech.spaceage.block.hologram.HoloSurface;
import rearth.oritech.spaceage.block.hologram.HoloView;
import rearth.oritech.spaceage.block.hologram.HoloView.Frame;
import rearth.oritech.spaceage.client.hologram.HoloClouds.Puff;
import rearth.oritech.spaceage.simulation.FleetCategories;
import rearth.oritech.spaceage.simulation.SpaceObjects.DetectionState;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoloCloudsTest {

    private static SpaceObjectData region(float x, float y, float radius, float halfAngle) {

        return new SpaceObjectData(new UUID(0, 1), ObjectType.SURVEY_REGION, x, y, 0, 0, radius, 0, 0,
                DetectionState.PRECISE, "", List.of(), halfAngle);
    }

    private static HoloSnapshot snapshot(List<SpaceObjectData> objects, HoloSurface surface, int facing, long tick) {

        return new HoloSnapshot(HoloSettings.DEFAULT, surface, List.copyOf(objects), List.of(),
                FleetCategories.Saved.EMPTY, tick, 1, facing, "ready");
    }

    // Sample every region with the shared geometry as a reference for the culling and cached transform.
    private static List<Puff> unculledPuffs(HoloSnapshot snapshot, Frame frame) {

        var result = new ArrayList<Puff>();
        var width = snapshot.surface().width();
        var depth = snapshot.surface().depth();
        var step = Math.max(width, depth) / 24d;
        var random = new Random(42);
        for (var x = step / 2; x < width; x += step) {
            for (var z = step / 2; z < depth; z += step) {
                var px = x + (random.nextDouble() - .5) * step * .4;
                var pz = z + (random.nextDouble() - .5) * step * .4;
                var height = random.nextDouble();
                var point = HoloView.unproject(new Point(px, pz), frame, snapshot);
                if (snapshot.objects().stream().anyMatch(region -> SurveyRules.contains(region, point.x(), point.y())))
                    addReferencePuff(result, snapshot.surface(), px, pz, step * .9, height);
            }
        }
        for (var region : snapshot.objects()) {
            var radius = region.radius() * Math.max(.1, Math.min(width, depth) - .5) / frame.coverage();
            if (radius >= step) continue;
            var centers = SurveyRules.beltSegment(region) ? SurveyRules.fogCenters(region) : List.of(new SurveyRules.Point(region.x(), region.y()));
            for (var point : centers) {
                var center = HoloView.project(point.x(), point.y(), frame, snapshot);
                if (HoloView.inside(center, snapshot.surface()))
                    addReferencePuff(result, snapshot.surface(), center.x(), center.y(), Math.max(.05, radius), random.nextDouble());
            }
        }
        return result;
    }

    private static void addReferencePuff(List<Puff> puffs, HoloSurface surface, double x, double z, double radius, double height) {

        var edge = Math.min(Math.min(x - .08, surface.width() - .08 - x), Math.min(z - .08, surface.depth() - .08 - z));
        if (edge > .01)
            puffs.add(new Puff(new Vec3(x, HoloView.PLANE_HEIGHT + (height - .5) * .26, z), Math.min(radius, edge)));
    }

    @Test
    void cachesTheLayoutAcrossUpdatesAndRebuildsWhenItsInputsChange() {

        var clouds = new HoloClouds();
        var region = region(0, 0, 200, 0);
        var asteroid = new SpaceObjectData(new UUID(0, 2), ObjectType.ASTEROID, 300, 0, 10, 0, DetectionState.PRECISE);
        var frame = new Frame(0, 0, 1_000);
        var surface = new HoloSurface(BlockPos.ZERO, 6, 4);
        var first = clouds.puffs(snapshot(List.of(region, asteroid), surface, 0, 0), frame);
        assertFalse(first.isEmpty());

        var update = snapshot(List.of(region.withMotion(0, 0, 0, 0), asteroid.withMotion(320, 0, 20, 0)), surface, 0, 20);
        assertSame(first, clouds.puffs(update, frame));
        var turned = snapshot(update.objects(), surface, 90, 21);
        var afterTurn = clouds.puffs(turned, frame);
        assertNotSame(first, afterTurn);
        var resized = snapshot(update.objects(), new HoloSurface(BlockPos.ZERO, 7, 4), 90, 22);
        var afterResize = clouds.puffs(resized, frame);
        assertNotSame(afterTurn, afterResize);
        var shifted = new Frame(100, 0, 1_000);
        assertNotSame(afterResize, clouds.puffs(resized, shifted));
        assertTrue(clouds.puffs(snapshot(List.of(asteroid), resized.surface(), 90, 23), shifted).isEmpty());
    }

    @Test
    void cullingPreservesThePuffLayoutAroundBeltEdgesAndSmallFields() {

        var clouds = new HoloClouds();
        var regions = new ArrayList<SpaceObjectData>();
        for (int i = 0; i < 16; i++) {
            var angle = i * Math.PI / 8;
            regions.add(region((float) (6_500_000 * Math.cos(angle)), (float) (6_500_000 * Math.sin(angle)), 310_000, (float) (Math.PI / 16)));
        }
        regions.add(region(6_750_000, 1_380_000, 1_000, 0));
        regions.add(region(6_680_000, 1_425_000, 25_000, 0));
        var surface = new HoloSurface(BlockPos.ZERO, 9, 4);
        var snapshot = snapshot(regions, surface, 90, 0);
        for (var frame : List.of(new Frame(0, 0, 20_000_000), new Frame(6_700_000, 1_350_000, 1_200_000),
                new Frame(-6_300_000, -100_000, 800_000), new Frame(0, -30_000_000, 1_000_000))) {
            assertEquals(unculledPuffs(snapshot, frame), clouds.puffs(snapshot, frame), frame.toString());
        }
    }
}
