package rearth.oritech.client.renderers.pipes;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.block.logistics.PipeCore.PipeKind;

import java.util.ArrayList;
import java.util.List;

// a flat-sided fill uses the same profile as the ribbon model
record PipeFillSection(Ring start, Ring end, double width, double height) {
    // sit a little deeper than the baked machine fitting, which already has a 1/1024 inset
    private static final double INSET = 2 / 1024.0;
    private static final double ENERGY_OVERLAY_OFFSET = 1 / 1024.0;
    private static final Direction.Axis[] AXES = Direction.Axis.values();

    record Ring(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        Vec3 corner(int index) {
            return switch (index) {
                case 0 -> a;
                case 1 -> b;
                case 2 -> c;
                default -> d;
            };
        }
    }

    // get the moving head or tail without changing the width or height of the section
    Ring at(double fraction) {
        if (fraction <= 0) return start;
        if (fraction >= 1) return end;
        return new Ring(start.a.lerp(end.a, fraction), start.b.lerp(end.b, fraction),
            start.c.lerp(end.c, fraction), start.d.lerp(end.d, fraction));
    }

    static List<PipeFillSection> build(List<Vec3> path, List<Byte> thinAxes, PipeKind kind) {
        // keep the energy strips just outside the shell while preserving the joints at bends
        double surfaceOffset = kind == PipeKind.ENERGY ? ENERGY_OVERLAY_OFFSET : -INSET;
        var spans = new ArrayList<Span>(path.size() - 1);
        for (int i = 0; i + 1 < path.size(); i++) {
            var direction = Direction.getApproximateNearest(path.get(i + 1).subtract(path.get(i)));
            int thin = thinAxes.isEmpty() ? 0 : thinAxes.get(i);
            var thinAxis = thin > 0 && thin <= AXES.length ? AXES[thin - 1] : null;
            var half = kind.width() / 2 + surfaceOffset;
            var radii = new Vec3(half, half, half);
            if (thinAxis != null) radii = radii.with(thinAxis, kind.surfaceThickness() / 2 + surfaceOffset);
            spans.add(new Span(direction, radii));
        }

        var sections = new ArrayList<PipeFillSection>(spans.size());
        for (int i = 0; i < spans.size(); i++) {
            var span = spans.get(i);
            var before = i == 0 ? span : spans.get(i - 1);
            var after = i + 1 == spans.size() ? span : spans.get(i + 1);
            var from = path.get(i);
            var to = path.get(i + 1);

            // stop just inside the end faces, including the caps on a fluid pulse
            // leave the shared rings at intermediate bends in place
            if (i == 0 || i + 1 == spans.size()) {
                var trim = Math.min(0.25, INSET / from.distanceTo(to));
                if (i + 1 == spans.size()) to = to.lerp(from, trim);
                if (i == 0) from = from.lerp(path.get(i + 1), trim);
            }

            // energy paths in opposite directions can share the same glowing geometry
            if (kind == PipeKind.ENERGY && span.direction.getAxisDirection() == Direction.AxisDirection.NEGATIVE) {
                sections.add(span.reversed().between(to, from, after.reversed(), before.reversed()));
            } else {
                sections.add(span.between(from, to, before, after));
            }
        }
        return sections;
    }

    private record Span(Direction direction, Vec3 radii) {
        Span reversed() {
            return new Span(direction.getOpposite(), radii);
        }

        PipeFillSection between(Vec3 from, Vec3 to, Span before, Span after) {
            var axis = direction.getAxis();
            var along = direction.getUnitVec3();
            var side = axis == Direction.Axis.Y ? new Vec3(1, 0, 0) : along.cross(new Vec3(0, 1, 0));
            var up = side.cross(along);
            var across = side.scale(Math.abs(side.dot(radii)));
            var upright = up.scale(Math.abs(up.dot(radii)));
            var a = across.add(upright);
            var b = across.subtract(upright);

            // keep the profile dimensions before the miter skews the ring at a bend
            return new PipeFillSection(ring(from, a.reverse(), b, a, b.reverse(), before),
                ring(to, a.reverse(), b, a, b.reverse(), after), across.length() * 2, upright.length() * 2);
        }

        private Ring ring(Vec3 center, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Span neighbor) {
            var axis = direction.getAxis();
            var turn = neighbor.direction.getAxis();
            if (axis == turn) return new Ring(center.add(a), center.add(b), center.add(c), center.add(d));

            // slide each corner along the run so the two rings meet on the diagonal of the elbow
            // the cross-section itself stays aligned to the pipe faces
            var normal = neighbor.direction.getUnitVec3().scale(neighbor.radii.get(axis) / radii.get(turn));
            var along = direction.getUnitVec3();
            return new Ring(miter(center, a, normal, along), miter(center, b, normal, along),
                miter(center, c, normal, along), miter(center, d, normal, along));
        }

        private static Vec3 miter(Vec3 center, Vec3 offset, Vec3 normal, Vec3 along) {
            return center.add(offset).subtract(along.scale(offset.dot(normal)));
        }
    }
}
