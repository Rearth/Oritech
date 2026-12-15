package rearth.oritech.spaceage.entity;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.entity.AlienDeityPose.Leg;
import rearth.oritech.spaceage.entity.AlienDeityPose.Limb;
import rearth.oritech.spaceage.entity.AlienDeityPose.Tilt;

// Coordinates are world-space except during the trial IK solve.
record AlienDeityFooting(Limb limb, Vec3 center, float angle, float lift, Tilt tilt, Probe probe, Vec3[] neighbors) {

    // Sweep from the preferred footprint outwards. Flat ground usually takes one ray.
    private static final int[] OFFSETS = {0, 2, -2, 4, -4, 6, -6};
    private static final int[] RADII = {0, 2, -1, -2, -3, -4, -5, -6, 4, 6};
    private static final double[] HEIGHTS = {.65, 1.75, 3.5, -1.25, -2.75, -4.25};

    private Vec3 local(Vec3 point) {

        return point.subtract(center).yRot(-angle);
    }

    private Vec3 world(Vec3 point) {

        return center.add(point.yRot(angle));
    }

    BlockHitResult surface(Contact contact) {

        if (contact.face == null) return null;
        var normal = contact.normal();
        var hit = probe.cast(contact.point.add(normal.scale(.15)), contact.point.subtract(normal.scale(.45)));
        return hit != null && !hit.isInside() && hit.getDirection() == contact.face ? hit : null;
    }

    boolean supported(Contact contact) {

        return surface(contact) != null;
    }

    boolean obstructed(Contact contact) {

        var target = local(contact.point);
        var leg = Leg.solve(limb, target, lift, tilt, contact.wall);
        var joints = leg.joints(lift, tilt);
        return joints[4].distanceToSqr(target) > .25 || !clear(joints, contact);
    }

    boolean stretched(Contact contact) {

        var span = tilt.apply(limb.hip).add(0, lift, 0).distanceTo(local(contact.point));
        return span < 8 || span > 18.5;
    }

    // Test the live pose as well as new placements. The lower edge of the
    // armored shin can catch a step even when its centerline clears it.
    private boolean clear(Vec3[] joints, Contact contact) {

        var from = world(joints[0]);
        for (int i = 1; i <= 3; i++) {
            var to = world(joints[i]);
            if (probe.cast(from, to) != null || probe.cast(from.add(0, -.6, 0), to.add(0, -.6, 0)) != null)
                return false;
            from = to;
        }

        var tip = contact.point;
        if (from.subtract(tip).dot(contact.normal()) < .35) return false;
        return probe.cast(from, tip.lerp(from, .05)) == null;
    }

    Contact hanging(Vec3 home) {

        var hip = world(tilt.apply(limb.hip).add(0, lift, 0));
        var hit = probe.cast(hip, home);
        var point = hit == null ? home : hit.getLocation().add(hit.getDirection().getUnitVec3().scale(.6));
        return new Contact(clearStep(point, hip.y + 2), null, 0);
    }

    Vec3 clearStep(Vec3 point, double top) {

        // A step between two valid contacts can pass through a terrace in between.
        if (point.y >= top) return point;
        var hit = probe.cast(point.with(Direction.Axis.Y, top), point);
        if (hit == null || hit.isInside() || hit.getDirection() != Direction.UP) return point;
        return hit.getLocation().add(0, .1, 0);
    }

    Contact find(Vec3 desired, boolean recovery) {

        var radial = desired.subtract(center).horizontal();
        var direction = radial.normalize();
        var lateral = new Vec3(-direction.z, 0, direction.x);
        var radius = radial.length();
        var search = new Search(desired, recovery);
        for (var offset : OFFSETS) {
            var base = center.add(lateral.scale(offset));
            for (var adjustment : RADII) {
                var distance = radius + adjustment;
                if (distance < 7) continue;
                var point = base.add(direction.scale(distance));
                search.tryRay(point.add(0, 20, 0), point.add(0, -26, 0), 0);
                if (search.bestScore < .5) return search.best;
            }

            // Probe out from the body for a facing wall, and back from beyond
            // the lip for a side face below the platform. Never start in solid terrain.
            for (var y : HEIGHTS) {
                var inner = base.add(direction.scale(3)).add(0, y, 0);
                var outer = base.add(direction.scale(radius + 6)).add(0, y, 0);
                if (y > 0) search.tryRay(inner, outer, -1);
                else search.tryRay(outer, inner, 1);
            }
        }
        return search.best;
    }

    interface Probe {

        BlockHitResult cast(Vec3 from, Vec3 to);
    }

    // Null face = hanging. Signed wall blend distinguishes ledges (+) and facing walls (-).
    record Contact(Vec3 point, Direction face, float wall) {

        Vec3 normal() {

            return face == null ? Direction.UP.getUnitVec3() : face.getUnitVec3();
        }

        Vec3 swingTo(Contact next, double t) {

            if ((wall > 0 || next.wall > 0) && face != next.face) {
                // Clear both planes at a convex corner instead of cutting through the lip.
                var side = next.wall > 0 ? next : this;
                var other = side == this ? next : this;
                var corner = side.point.add(side.normal().scale(.8));
                if (other.wall != 0 && other.face.getAxis() != side.face.getAxis()) {
                    var axis = other.face.getAxis();
                    corner = corner.with(axis, other.point.get(axis) + .8 * other.normal().get(axis));
                }
                corner = corner.with(Direction.Axis.Y, Math.max(point.y, next.point.y) + 1);
                return t < .5 ? point.lerp(corner, 2 * t) : corner.lerp(next.point, 2 * t - 1);
            }

            var away = normal().lerp(next.normal(), t);
            return point.lerp(next.point, t).add(away.scale(1.3 * Math.sin(Math.PI * t)));
        }
    }

    private final class Search {

        private final Vec3 desired;
        private final boolean recovery;
        private Contact best;
        private double bestScore = Double.POSITIVE_INFINITY;

        Search(Vec3 desired, boolean recovery) {

            this.desired = desired;
            this.recovery = recovery;
        }

        void tryRay(Vec3 from, Vec3 to, float wall) {

            var hit = probe.cast(from, to);
            if (hit == null || hit.isInside()) return;
            var face = hit.getDirection();
            if (wall == 0 ? face != Direction.UP : face.getAxis().isVertical()) return;

            // Keep each foot in its own quadrant, even on steep slopes.
            var point = hit.getLocation().add(face.getUnitVec3().scale(wall == 0 ? 0 : .24));
            var target = local(point);
            if (target.x * Math.signum(limb.hip.x) < 3.5 || target.z * Math.signum(limb.hip.z) < 3) return;

            // Test a lowered torso before rejecting a contact below a ledge.
            var hip = tilt.apply(limb.hip);
            var maxLift = Leg.maxLift(hip, target, wall);
            if (maxLift < Math.min(-5, lift)) return;
            var trialLift = (float) Math.min(lift, maxLift - .25);
            var leg = Leg.solve(limb, target, trialLift, tilt, wall);
            var joints = leg.joints(trialLift, tilt);
            if (joints[4].distanceToSqr(target) > .04) return;

            var span = joints[0].distanceTo(target);
            double score = point.subtract(desired).horizontalDistanceSqr() + 2 * leg.restError()
                    + 2 * Math.abs(trialLift - lift) + .25 * Math.abs(target.y - lift);
            if (recovery) score += 4 * Math.max(0, Math.max(9 - span, span - 18));

            var torso = AlienDeityPose.CENTER.add(0, trialLift, 0);
            for (int i = 2; i < joints.length; i++) {
                var clearance = joints[i].distanceTo(torso);
                if (clearance < 4.5) return;
                score += Math.max(0, 6 - clearance);
            }

            // Prefer a brace on an intervening face over crowding the talon
            // against its base or perching it on the very edge of a drop.
            if (wall != 0 && desired.subtract(point).dot(face.getUnitVec3()) * wall > 0) score -= 4;
            for (var neighbor : neighbors) {
                if (neighbor == null) continue;
                var clearance = neighbor.distanceTo(point);
                if (clearance < 3) return;
                score += Math.max(0, 6 - clearance);
            }

            // Only pay for segment raycasts if this candidate could win.
            if (score >= bestScore) return;
            var contact = new Contact(point, face, wall);
            if (!clear(joints, contact)) return;
            best = contact;
            bestScore = score;
        }
    }
}
