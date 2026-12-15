package rearth.oritech.spaceage.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;

// Model space in blocks, facing -Z. The renderer and multipart collision use the same joint angles.
public record AlienDeityPose(float yaw, float lift, Tilt tilt, Vec3 offset, Vec3 look, List<Leg> legs) {

    static final Vec3 CENTER = new Vec3(0, 209.61771 / 16, 0);

    // Adjacent entries form one diagonal stepping pair. Order also indexes synced contacts.
    public enum Limb {
        WEST_FORE("west_fore", -1, -1), EAST_HIND("east_hind", 1, 1),
        EAST_FORE("east_fore", 1, -1), WEST_HIND("west_hind", -1, 1);

        public final String bone;
        final Vec3 hip;
        final Vec3 rest;

        Limb(String bone, int side, int end) {

            this.bone = bone;
            hip = new Vec3(side * 38, 167.61771, end * 32).scale(1 / 16d);
            var spread = Math.toRadians(end < 0 ? 31 : 51);
            rest = new Vec3(hip.x + side * 9.138 * Math.cos(spread), 0, hip.z + end * 9.138 * Math.sin(spread));
        }
    }

    public record Tilt(float pitch, float roll) {

        static final Tilt LEVEL = new Tilt(0, 0);

        static Tilt terrain(Vec3[] supports) {

            var westFore = supports[Limb.WEST_FORE.ordinal()];
            var eastFore = supports[Limb.EAST_FORE.ordinal()];
            var westHind = supports[Limb.WEST_HIND.ordinal()];
            var eastHind = supports[Limb.EAST_HIND.ordinal()];

            // Connect opposite edge midpoints so an uneven stance still gives the correct slope.
            var forward = westFore.add(eastFore).subtract(westHind).subtract(eastHind);
            var east = eastFore.add(eastHind).subtract(westFore).subtract(westHind);
            var normal = east.cross(forward);
            var run = normal.horizontalDistance();
            if (normal.y <= 0 || run < 1e-6) return LEVEL;

            // Limit the combined lean, including on diagonal slopes.
            var angle = Math.min(Math.toRadians(12), .6 * Math.atan2(run, normal.y));
            var scale = Math.sin(angle) / run;
            return new Tilt((float) Math.asin(normal.z * scale),
                    (float) Math.atan2(-normal.x * scale, Math.cos(angle)));
        }

        Tilt lerp(Tilt target, float t) {

            return new Tilt(Mth.lerp(t, pitch, target.pitch), Mth.lerp(t, roll, target.roll));
        }

        // GeckoLib applies X then Z around the root. Vec3 uses the opposite angle convention.
        Vec3 apply(Vec3 point) {

            return point.subtract(CENTER).xRot(-pitch).zRot(-roll).add(CENTER);
        }

        Vec3 undo(Vec3 point) {

            return point.subtract(CENTER).zRot(roll).xRot(pitch).add(CENTER);
        }
    }

    public record Leg(Limb limb, float swivel, float hip, float elbow, float knee, float talon) {

        // Pivot distances from alien_deity.geo.json, converted from pixels.
        private static final double UPPER = 65 / 16d;
        private static final double MIDDLE = 82 / 16d;
        private static final double SHIN = 96 / 16d;
        private static final double CLAW = 79 / 16d;
        private static final double BEND = Math.toRadians(14);
        private static final double PREFERRED_MIDDLE = Math.toRadians(145);

        private static double lowerLength(double bend) {

            return Math.sqrt(SHIN * SHIN + CLAW * CLAW + 2 * SHIN * CLAW * Math.cos(bend));
        }

        // Positive on an outside lip (hook back), negative when bracing against a wall.
        private static double curl(float wall) {

            return BEND + wall * Math.toRadians(wall > 0 ? 48 : 36);
        }

        // Highest body position that still lets the talon touch this foothold.
        static double maxLift(Vec3 hip, Vec3 foot) {

            return maxLift(hip, foot, 0);
        }

        static double maxLift(Vec3 hip, Vec3 foot, float wall) {

            var reach = UPPER + MIDDLE + lowerLength(curl(wall));
            var horizontalSq = foot.subtract(hip).horizontalDistanceSqr();
            return foot.y - hip.y + Math.sqrt(Math.max(0, reach * reach - horizontalSq));
        }

        static Leg solve(Limb limb, Vec3 foot, float lift, Tilt tilt) {

            return solve(limb, foot, lift, tilt, 0);
        }

        static Leg solve(Limb limb, Vec3 foot, float lift, Tilt tilt, float wall) {

            return solve(limb, foot, lift, tilt, wall, false);
        }

        static Leg solve(Limb limb, Vec3 foot, float lift, Tilt tilt, float wall, boolean reaching) {

            // Solve in the root bone's frame so applying the torso transform restores the planted foot.
            var local = tilt.undo(foot.subtract(0, lift, 0));
            var delta = local.subtract(limb.hip);
            var side = Math.signum(limb.hip.x);

            // A planted foot can lag behind a turn. Keep the bend plane pointing
            // out from this hip even between steps and during pose interpolation.
            var end = Math.signum(limb.hip.z);
            var across = reaching ? side * delta.x : Math.max(1, side * delta.x);
            var along = reaching ? end * delta.z : Math.max(1, end * delta.z);
            var swivel = Math.atan2(-side * end * along, across);
            var radial = Math.max(reaching ? .01 : 3, Math.hypot(across, along));

            // Collapse shin and claw to one link to find the feasible hip angle.
            var preferredHip = Math.toRadians(30) + Mth.clamp(local.y, -3, 3) * .06;
            var distance = Math.hypot(radial, delta.y);
            var direction = Math.atan2(radial, -delta.y);
            var bend = curl(wall);
            var lower = lowerLength(bend);
            var maxAngle = hipAngle(distance, lower + MIDDLE);
            var upper = Mth.clamp(preferredHip, direction - maxAngle, direction);
            var out = radial - UPPER * Math.sin(upper);
            var down = -delta.y - UPPER * Math.cos(upper);

            // Solve the remaining triangle, then split the lower link at the talon.
            bend = fitBend(out, down, wall, bend, lower);
            lower = lowerLength(bend);
            var offset = Math.atan2(CLAW * Math.sin(bend), SHIN + CLAW * Math.cos(bend));
            var cosine = (out * out + down * down - MIDDLE * MIDDLE - lower * lower) / (2 * MIDDLE * lower);
            var fold = Math.acos(Mth.clamp(cosine, -1, 1));
            var middle = Math.atan2(out, down) + Math.atan2(lower * Math.sin(fold), MIDDLE + lower * cosine);
            return new Leg(limb, (float) swivel, (float) (side * upper), (float) (side * (middle - upper)),
                    (float) (side * (offset - fold)), (float) (-side * bend));
        }

        private static double fitBend(double out, double down, float wall, double bend, double lower) {

            // Choose a comfortable curl, then enforce only the triangle inequalities.
            // Clamping joint angles after the solve would push the tip off its contact.
            var folded = Math.hypot(out - MIDDLE * Math.sin(PREFERRED_MIDDLE), down - MIDDLE * Math.cos(PREFERRED_MIDDLE));
            var span = Math.hypot(out, down);
            if (folded < lower) {
                // Interpolate signed angles so the claw uncurls smoothly onto a wall.
                bend = Mth.lerp(Math.abs(wall), bendForLength(folded), bend);
                lower = lowerLength(bend);
            }
            var feasible = Mth.clamp(lower, Math.abs(span - MIDDLE), span + MIDDLE);
            if (feasible != lower) {
                return Math.copySign(bendForLength(feasible), bend);
            }
            return bend;
        }

        private static double bendForLength(double length) {

            var cosine = (length * length - SHIN * SHIN - CLAW * CLAW) / (2 * SHIN * CLAW);
            return Math.acos(Mth.clamp(cosine, -1, 1));
        }

        private static double hipAngle(double distance, double span) {

            if (distance < 1e-6) return 0;
            var cosine = (distance * distance + UPPER * UPPER - span * span) / (2 * distance * UPPER);
            return Math.acos(Mth.clamp(cosine, -1, 1));
        }

        // Candidate cost relative to the authored resting pose, in radians.
        double restError() {

            return Math.abs(Math.abs(hip) - Math.toRadians(30)) + Math.abs(Math.abs(elbow) - Math.toRadians(102))
                    + Math.abs(Math.abs(knee) - Math.toRadians(108)) + Math.abs(Math.abs(talon) - BEND);
        }

        // Forward kinematics for both obstacle checks and multipart hitboxes.
        Vec3[] joints(float lift, Tilt tilt) {

            var start = limb.hip;
            var a = start.add(link(hip, UPPER));
            var b = a.add(link(hip + elbow, MIDDLE));
            var c = b.add(link(hip + elbow + knee, SHIN));
            Vec3[] joints = {start, a, b, c, c.add(link(hip + elbow + knee + talon, CLAW))};
            for (int i = 0; i < joints.length; i++) joints[i] = tilt.apply(joints[i]).add(0, lift, 0);
            return joints;
        }

        private Vec3 link(float angle, double length) {

            return new Vec3(Math.sin(angle), -Math.cos(angle), 0).scale(length).yRot(swivel);
        }
    }
}
