package rearth.oritech.client.model;

import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;
import rearth.oritech.block.logistics.PipeCoreBlockEntity.ExtractionFitting;
import rearth.oritech.block.logistics.PipeCoreBlockEntity.ModelPart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

final class PipeRibbonMesh {

    static final int MIN_U = 1;
    static final int MAX_U = 2;
    static final int MIN_V = 4;
    static final int MAX_V = 8;
    private static final double SHADOW_REACH = PipeRibbonAtlas.SHADOW_PROFILE_REACH;
    private static final Direction[] DIRECTIONS = Direction.values();

    // build outlines around the exposed surface union, not around the cuboids it came from
    static void build(ModelPart part, Consumer<Panel> output) {
        var complete = new ArrayList<>(part.boxes());
        complete.addAll(part.continuations());
        var fittingBoxes = part.extractingFittings().stream().map(ExtractionFitting::bounds).toList();
        for (var direction : DIRECTIONS) {
            var plane = Plane.of(direction);

            part.boxes().stream().mapToDouble(plane::front).distinct().forEach(depth -> {
                var covers = plane.project(complete, depth, true);
                var visible = subtract(plane.project(part.boxes(), depth, false), covers);
                if (visible.isEmpty()) return;

                // ghost arms influence the perimeter but never emit geometry in this block
                var support = part.continuations().isEmpty() ? visible : subtract(plane.project(complete, depth, false), covers);
                var fittings = plane.project(fittingBoxes, depth, false);
                plane.emit(subtract(visible, fittings), support.toAabbs(), depth, output);
            });
        }
    }

    // bake one shadow per support plane so neighbouring ribbons cannot stack overlapping shadows
    static void buildContactShadows(List<ModelPart> layout, Consumer<Shadow> output) {
        for (var support : DIRECTIONS) {
            var plane = Plane.of(support);
            int step = support.getAxisDirection().getStep();
            double boundary = step > 0 ? 1 : 0;
            var contacts = Shapes.empty();
            for (var part : layout) {
                if (part.supportFaces().contains(support)) contacts = Shapes.or(contacts, plane.project(part.boxes(), boundary, false));
            }
            if (contacts.isEmpty()) continue;

            // clip to this block's backing face. straight runs carry on in the next block's mesh.
            var shadowPlane = Plane.of(support.getOpposite());
            double depth = boundary - step / 512.0;
            var rectangles = contacts.toAabbs();
            if (emitStraightShadows(shadowPlane, rectangles, depth, output)) continue;
            if (emitJunctionShadows(shadowPlane, contacts, rectangles, depth, output)) continue;

            var footprint = Shapes.join(contacts, Shapes.block(), BooleanOp.AND);
            for (var box : footprint.toAabbs()) {
                output.accept(new Shadow(shadowPlane, plane.unflatten(box, depth), List.of(), PipeRibbonAtlas.CONTACT_UV));
            }

            var spread = Shapes.empty();
            for (var box : rectangles) spread = Shapes.or(spread, Shapes.create(box.inflate(SHADOW_REACH, 0, SHADOW_REACH)));
            var border = subtract(Shapes.join(spread, Shapes.block(), BooleanOp.AND), footprint);
            for (var box : border.toAabbs()) {
                emitShadowEdge(shadowPlane, box, depth, rectangles, output);
            }
        }
    }

    // a straight footprint and its two fades fit on one textured quad
    // a parallel set can use the same strips, with shorter fades between neighboring ribbons
    private static boolean emitStraightShadows(Plane plane, List<AABB> rectangles, double depth, Consumer<Shadow> output) {
        var first = rectangles.getFirst();
        var along = first.minX <= 0 && first.maxX >= 1 ? Axis.X : Axis.Z;
        var across = along == Axis.X ? Axis.Z : Axis.X;
        for (var box : rectangles) {
            double width = (box.max(across) - box.min(across)) * 16;
            if (box.min(along) > 0 || box.max(along) < 1 || box.min(across) < 0 || box.max(across) > 1
                || (width != 3 && width != 4)) return false;
        }

        var strips = rectangles.stream().sorted(Comparator.comparingDouble(box -> box.min(across))).toList();
        for (int i = 0; i < strips.size(); i++) {
            var box = strips.get(i);
            double low = box.min(across);
            double high = box.max(across);
            // meet at the middle of a narrow gap so the two shadows don't stack
            double minFade = Math.min(SHADOW_REACH, i == 0 ? low : (low - strips.get(i - 1).max(across)) / 2);
            double maxFade = Math.min(SHADOW_REACH, i + 1 == strips.size() ? 1 - high : (strips.get(i + 1).min(across) - high) / 2);
            boolean acrossU = across == Axis.X;
            var spread = acrossU ? new AABB(low - minFade, 0, 0, high + maxFade, 1, 1)
                : new AABB(0, 0, low - minFade, 1, 1, high + maxFade);
            int width = (int) ((high - low) * 16);
            var uv = PipeRibbonAtlas.straightShadowUv(plane.direction, acrossU, width, minFade, maxFade);
            output.accept(new Shadow(plane, plane.unflatten(spread, depth), List.of(), uv));
        }
        return true;
    }

    // a flat elbow or T can use two strips. check the whole footprint so bridges and fittings keep the outline mesh.
    private static boolean emitJunctionShadows(Plane plane, VoxelShape contacts, List<AABB> rectangles, double depth, Consumer<Shadow> output) {
        var bounds = contacts.bounds();
        if (bounds.minX < 0 || bounds.minZ < 0 || bounds.maxX > 1 || bounds.maxZ > 1) return false;

        boolean hasXArm = bounds.minX == 0 || bounds.maxX == 1;
        boolean hasZArm = bounds.minZ == 0 || bounds.maxZ == 1;
        boolean throughX = bounds.minX == 0 && bounds.maxX == 1;
        boolean throughZ = bounds.minZ == 0 && bounds.maxZ == 1;
        if (!hasXArm || !hasZArm || throughX && throughZ) return false;

        var xEdge = shadowStripAtEdge(rectangles, Axis.X, bounds.minX == 0);
        var zEdge = shadowStripAtEdge(rectangles, Axis.Z, bounds.minZ == 0);
        double width = xEdge.getZsize() * 16;
        if ((width != 3 && width != 4) || zEdge.getXsize() * 16 != width) return false;

        // the through arm owns the join on a T. elbow bars follow the orientation of their mask in the atlas.
        boolean alongZ = throughZ || !throughX && width == 3;
        var along = alongZ ? Axis.Z : Axis.X;
        var across = alongZ ? Axis.X : Axis.Z;
        boolean barStartsAtEdge = bounds.min(along) == 0;
        boolean stemStartsAtEdge = bounds.min(across) == 0;
        var barEdge = alongZ ? zEdge : xEdge;
        var stemEdge = alongZ ? xEdge : zEdge;

        var bar = shadowStrip(along, bounds.min(along), bounds.max(along), barEdge.min(across), barEdge.max(across));
        var stem = shadowStrip(across, bounds.min(across), bounds.max(across), stemEdge.min(along), stemEdge.max(along));
        var strips = Shapes.or(Shapes.create(bar), Shapes.create(stem));
        if (Shapes.joinIsNotEmpty(contacts, strips, BooleanOp.NOT_SAME)) return false;

        // the two quads meet at the edge of the bar's fade without overlapping
        var elbow = throughX || throughZ ? null : bounds;
        int cap = elbow == null ? 0 : barStartsAtEdge ? 1 : -1;
        emitJunctionStrip(plane, bar, along, (int) width, cap, elbow, depth, output);
        double join = stemStartsAtEdge ? bar.min(across) - SHADOW_REACH : bar.max(across) + SHADOW_REACH;
        double low = stemStartsAtEdge ? 0 : join;
        double high = stemStartsAtEdge ? join : 1;
        if (low < high) {
            emitJunctionStrip(plane, shadowStrip(across, low, high, stem.min(along), stem.max(along)), across, (int) width, 0, null, depth, output);
        }
        return true;
    }

    private static AABB shadowStripAtEdge(List<AABB> rectangles, Axis along, boolean low) {
        return rectangles.stream().filter(box -> low ? box.min(along) == 0 : box.max(along) == 1).findFirst().orElseThrow();
    }

    private static AABB shadowStrip(Axis along, double start, double end, double low, double high) {
        return along == Axis.X ? new AABB(start, 0, low, end, 1, high) : new AABB(low, 0, start, high, 1, end);
    }

    private static void emitJunctionStrip(Plane plane, AABB strip, Axis along, int width, int cap, @Nullable AABB elbow, double depth,
                                          Consumer<Shadow> output) {
        var across = along == Axis.X ? Axis.Z : Axis.X;
        double minFade = Math.min(SHADOW_REACH, strip.min(across));
        double maxFade = Math.min(SHADOW_REACH, 1 - strip.max(across));
        double start = Math.max(0, strip.min(along) - (cap < 0 ? SHADOW_REACH : 0));
        double end = Math.min(1, strip.max(along) + (cap > 0 ? SHADOW_REACH : 0));
        var bounds = shadowStrip(along, start, end, strip.min(across) - minFade, strip.max(across) + maxFade);
        var uv = elbow == null ? PipeRibbonAtlas.straightShadowUv(plane.direction, across == Axis.X, width, minFade, maxFade)
            : PipeRibbonAtlas.elbowShadowUv(plane.direction, width, bounds, elbow);
        output.accept(new Shadow(plane, plane.unflatten(bounds, depth), List.of(), uv));
    }

    // split the border at footprint corners so the fade can follow the outline
    private static void emitShadowEdge(Plane plane, AABB border, double depth, List<AABB> rectangles, Consumer<Shadow> output) {
        var uCuts = new TreeSet<>(List.of(border.minX, border.maxX));
        var vCuts = new TreeSet<>(List.of(border.minZ, border.maxZ));
        var nearby = new ArrayList<AABB>();
        for (var box : rectangles) {
            if (!box.inflate(SHADOW_REACH, 0, SHADOW_REACH).intersects(border)) continue;
            nearby.add(box);
            uCuts.add(Math.clamp(box.minX, border.minX, border.maxX));
            uCuts.add(Math.clamp(box.maxX, border.minX, border.maxX));
            vCuts.add(Math.clamp(box.minZ, border.minZ, border.maxZ));
            vCuts.add(Math.clamp(box.maxZ, border.minZ, border.maxZ));
        }

        var us = new ArrayList<>(uCuts);
        var vs = new ArrayList<>(vCuts);
        for (int u = 1; u < us.size(); u++) {
            for (int v = 1; v < vs.size(); v++) {
                emitShadowPatch(plane, us.get(u - 1), vs.get(v - 1), us.get(u), vs.get(v), depth, nearby, output);
            }
        }
    }

    private static void emitShadowPatch(Plane plane, double u0, double v0, double u1, double v1, double depth,
                                        List<AABB> contacts, Consumer<Shadow> output) {
        var uMid = (u0 + u1) * 0.5;
        var vMid = (v0 + v1) * 0.5;
        var middle = shadowCoverage(contacts, uMid, vMid);
        // narrow gaps fade toward their middle, even when both sides touch a pipe
        var us = middle < Math.min(shadowCoverage(contacts, u0, vMid), shadowCoverage(contacts, u1, vMid))
            ? new double[]{u0, uMid, u1} : new double[]{u0, u1};
        var vs = middle < Math.min(shadowCoverage(contacts, uMid, v0), shadowCoverage(contacts, uMid, v1))
            ? new double[]{v0, vMid, v1} : new double[]{v0, v1};
        for (int u = 1; u < us.length; u++) {
            for (int v = 1; v < vs.length; v++) {
                var box = new AABB(us[u - 1], 0, vs[v - 1], us[u], 1, vs[v]);
                output.accept(new Shadow(plane, plane.unflatten(box, depth), contacts, PipeRibbonAtlas.CONTACT_UV));
            }
        }
    }

    private static double shadowCoverage(List<AABB> contacts, double u, double v) {
        double nearest = SHADOW_REACH;
        for (var box : contacts) {
            double du = Math.max(box.minX - u, u - box.maxX);
            double dv = Math.max(box.minZ - v, v - box.maxZ);
            nearest = Math.min(nearest, Math.max(0, Math.max(du, dv)));
        }
        return 1 - nearest / SHADOW_REACH;
    }

    private static VoxelShape subtract(VoxelShape shape, VoxelShape cut) {
        return Shapes.join(shape, cut, BooleanOp.ONLY_FIRST);
    }

    record Panel(Direction direction, AABB bounds, int edges) {}

    record Shadow(Plane plane, AABB bounds, List<AABB> contacts, CuboidFace.UVs uv) {
        Direction direction() {
            return plane.direction;
        }

        double coverage(Vector3fc position) {
            double u = plane.u.choose(position.x(), position.y(), position.z());
            double v = plane.v.choose(position.x(), position.y(), position.z());
            return shadowCoverage(contacts, u, v);
        }
    }

    private record Span(double start, double end) {}

    private record Join(boolean exposed, double split) {}

    private record Plane(Direction direction, Axis normal, Axis u, Axis v) {

        private static Plane of(Direction direction) {
            var axis = direction.getAxis();
            // use the same axes as the vanilla face UVs
            var u = axis == Axis.X ? Axis.Z : Axis.X;
            var v = axis == Axis.Y ? Axis.Z : Axis.Y;
            return new Plane(direction, axis, u, v);
        }

        private double front(AABB box) {
            return direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(normal) : box.min(normal);
        }

        // use the same flat coordinate space for every direction so voxel shapes can union the face rectangles
        private VoxelShape project(List<AABB> boxes, double depth, boolean covering) {
            var projected = Shapes.empty();
            for (var box : boxes) {
                var front = front(box);
                if (covering
                    ? box.min(normal) <= depth && depth <= box.max(normal) && front != depth
                    : front == depth) {
                    projected = Shapes.or(projected, flatten(box));
                }
            }
            return projected;
        }

        private VoxelShape flatten(AABB box) {
            return Shapes.box(box.min(u), 0, box.min(v), box.max(u), 1, box.max(v));
        }

        // figure out which portion of a rectangle's edge continues into another face
        // cut only where covered and exposed spans meet
        private Join join(AABB panel, List<AABB> neighbors, Axis across, boolean high) {
            var along = across == Axis.X ? Axis.Z : Axis.X;
            var boundary = high ? panel.max(across) : panel.min(across);
            var start = panel.min(along);
            var end = panel.max(along);
            var spans = new ArrayList<Span>();
            for (var neighbor : neighbors) {
                var meets = high ? neighbor.min(across) <= boundary && neighbor.max(across) > boundary
                    : neighbor.min(across) < boundary && neighbor.max(across) >= boundary;
                var low = Math.max(start, neighbor.min(along));
                var highEnd = Math.min(end, neighbor.max(along));
                if (meets && low < highEnd) spans.add(new Span(low, highEnd));
            }
            if (spans.isEmpty()) return new Join(true, end);
            spans.sort(Comparator.comparingDouble(Span::start));
            if (spans.getFirst().start() > start) return new Join(true, spans.getFirst().start());

            var covered = start;
            for (var span : spans) {
                if (span.start() > covered) break;
                covered = Math.max(covered, span.end());
            }
            return new Join(false, covered);
        }

        private void emit(VoxelShape shape, List<AABB> neighbors, double depth, Consumer<Panel> output) {
            for (var box : shape.toAabbs()) {
                emit(box, neighbors, depth, output);
            }
        }

        private void emit(AABB box, List<AABB> neighbors, double depth, Consumer<Panel> output) {
            var left = join(box, neighbors, Axis.X, false);
            var right = join(box, neighbors, Axis.X, true);
            var near = join(box, neighbors, Axis.Z, false);
            var far = join(box, neighbors, Axis.Z, true);
            var x = Math.min(near.split(), far.split());
            var z = Math.min(left.split(), right.split());

            // long faces can share open-ended patches and still keep a one-texel border
            x = Math.min(x, box.minX + PipeRibbonAtlas.maxSpan(left.exposed() && right.exposed()));
            z = Math.min(z, box.minZ + PipeRibbonAtlas.maxSpan(near.exposed() && far.exposed()));
            if (x < box.maxX) {
                emit(new AABB(box.minX, 0, box.minZ, x, 1, box.maxZ), neighbors, depth, output);
                emit(new AABB(x, 0, box.minZ, box.maxX, 1, box.maxZ), neighbors, depth, output);
            } else if (z < box.maxZ) {
                emit(new AABB(box.minX, 0, box.minZ, box.maxX, 1, z), neighbors, depth, output);
                emit(new AABB(box.minX, 0, z, box.maxX, 1, box.maxZ), neighbors, depth, output);
            } else {
                var edges = (left.exposed() ? MIN_U : 0) | (right.exposed() ? MAX_U : 0)
                    | (near.exposed() ? MIN_V : 0) | (far.exposed() ? MAX_V : 0);
                output.accept(new Panel(direction, unflatten(box, depth), edges));
            }
        }

        private AABB unflatten(AABB box, double depth) {
            return switch (normal) {
                case X -> new AABB(depth, box.minZ, box.minX, depth, box.maxZ, box.maxX);
                case Y -> new AABB(box.minX, depth, box.minZ, box.maxX, depth, box.maxZ);
                case Z -> new AABB(box.minX, box.minZ, depth, box.maxX, box.maxZ, depth);
            };
        }
    }
}
