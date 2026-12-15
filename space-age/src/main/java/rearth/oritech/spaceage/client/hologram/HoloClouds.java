package rearth.oritech.spaceage.client.hologram;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import rearth.oritech.spaceage.block.hologram.HoloSettings;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot;
import rearth.oritech.spaceage.block.hologram.HoloView;
import rearth.oritech.spaceage.block.hologram.HoloView.Frame;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Bounded, stable 3D fog samples; reveals region geometry, never hidden asteroid positions.
 */
final class HoloClouds {

    private List<SpaceObjectData> objects = List.of();
    private List<Region> regions = List.of();
    private Layout layout;
    private List<Puff> puffs = List.of();

    private static void add(List<Puff> result, double x, double z, double radius, int width, int depth, double height) {

        var edge = Math.min(Math.min(x - .08, width - .08 - x), Math.min(z - .08, depth - .08 - z));
        if (edge <= .01) return;
        result.add(new Puff(new Vec3(x, HoloView.PLANE_HEIGHT + (height - .5) * .26, z), Math.min(radius, edge)));
    }

    static Vec3 edge(Puff puff, Vector3f right, Vector3f up, double angle) {

        var a = Math.cos(angle) * puff.radius;
        var b = Math.sin(angle) * puff.radius;
        var center = puff.center;
        return new Vec3(center.x + right.x * a + up.x * b,
                Math.clamp(center.y + right.y * a + up.y * b, .12, .88),
                center.z + right.z * a + up.z * b);
    }

    List<Puff> puffs(HoloSnapshot snapshot, Frame frame) {

        if (!snapshot.settings().shows(HoloSettings.SURVEYS)) return List.of();
        if (objects != snapshot.objects()) {
            objects = snapshot.objects();
            var updated = objects.stream().filter(object -> object.type() == ObjectType.SURVEY_REGION).map(Region::new).toList();
            if (!regions.equals(updated)) {
                regions = updated;
                layout = null;
            }
        }
        var next = new Layout(frame, snapshot.surface().width(), snapshot.surface().depth(), snapshot.settings().rotation() + snapshot.facing());
        if (!next.equals(layout)) {
            puffs = build(snapshot, next);
            layout = next;
        }
        return puffs;
    }

    private List<Puff> build(HoloSnapshot snapshot, Layout layout) {

        if (regions.isEmpty()) return List.of();
        var width = layout.width();
        var depth = layout.depth();
        var frame = layout.frame();
        var planeSize = Math.max(.1, Math.min(width, depth) - .5);
        var scale = planeSize / frame.coverage();
        var halfWidth = width / 2d;
        var halfDepth = depth / 2d;
        var angle = Math.toRadians(layout.rotation());
        var cos = Math.cos(angle);
        var sin = Math.sin(angle);
        var visible = new ArrayList<Region>();
        for (var region : regions) {
            var dx = region.object().x() - frame.x();
            var dy = region.object().y() - frame.y();
            var outsideX = Math.max(0, Math.abs(dx * cos - dy * sin) - halfWidth / scale);
            var outsideZ = Math.max(0, Math.abs(dx * sin + dy * cos) - halfDepth / scale);
            if (outsideX * outsideX + outsideZ * outsideZ <= region.reachSquared()) visible.add(region);
        }
        if (visible.isEmpty()) return List.of();

        var result = new ArrayList<Puff>();
        var step = Math.max(width, depth) / 24d;
        var random = new Random(42);
        for (var x = step / 2; x < width; x += step) {
            for (var z = step / 2; z < depth; z += step) {
                var px = x + (random.nextDouble() - .5) * step * .4;
                var pz = z + (random.nextDouble() - .5) * step * .4;
                var height = random.nextDouble();
                var dx = (px - halfWidth) / scale;
                var dz = (pz - halfDepth) / scale;
                var worldX = frame.x() + dx * cos + dz * sin;
                var worldY = frame.y() - dx * sin + dz * cos;
                for (var region : visible) {
                    if (region.contains(worldX, worldY)) {
                        add(result, px, pz, step * .9, width, depth, height);
                        break;
                    }
                }
            }
        }
        // Small fields must remain visible even when they fall between grid samples.
        for (var region : visible) {
            var object = region.object();
            var radius = object.radius() * planeSize / frame.coverage();
            if (radius >= step) continue;
            var centers = SurveyRules.beltSegment(object) ? SurveyRules.fogCenters(object) : List.of(new SurveyRules.Point(object.x(), object.y()));
            for (var point : centers) {
                var center = HoloView.project(point.x(), point.y(), frame, snapshot);
                if (HoloView.inside(center, snapshot.surface()))
                    add(result, center.x(), center.y(), Math.max(.05, radius), width, depth, random.nextDouble());
            }
        }
        return List.copyOf(result);
    }

    record Puff(Vec3 center, double radius) {
    }

    private record Layout(Frame frame, int width, int depth, double rotation) {
    }

    private record Region(SpaceObjectData object, double reachSquared) {

        private Region(SpaceObjectData object) {

            // SurveyRules.contains includes the area within one unit of the region boundary.
            this(object, Math.pow(SurveyRules.boundingRadius(object) + 1, 2));
        }

        private boolean contains(double x, double y) {

            var dx = x - object.x();
            var dy = y - object.y();
            return dx * dx + dy * dy <= reachSquared && SurveyRules.contains(object, x, y);
        }
    }
}
