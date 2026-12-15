package rearth.oritech.spaceage.entity;

import com.geckolib.loading.loader.GeckoLibGsonLoader;
import com.geckolib.loading.math.MathParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.AlienDeityFooting.Contact;
import rearth.oritech.spaceage.entity.AlienDeityPose.Leg;
import rearth.oritech.spaceage.entity.AlienDeityPose.Limb;
import rearth.oritech.spaceage.entity.AlienDeityPose.Tilt;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlienDeityPoseTest {

    @Test
    void bakedRigMatchesTheSolver() throws IOException {

        var loader = new GeckoLibGsonLoader();
        var model = "models/entity/alien_deity.geo.json";
        var animation = "animations/entity/alien_deity.animation.json";
        var rig = loader.bakeGeckoLibModelFile(OritechSpaceAge.id(model), resource(model));
        var clips = loader.bakeGeckoLibAnimationsFile(OritechSpaceAge.id(animation), resource(animation), MathParser.create());
        assertNotNull(clips.getAnimation("idle"));
        assertNotNull(clips.getAnimation("investigate"));
        assertNotNull(clips.getAnimation("consume"));
        assertNotNull(clips.getAnimation("beam"));
        assertEquals(AlienDeityPose.CENTER.y * 16, rig.getBone("root").orElseThrow().pivotY(), .001);
        for (var limb : Limb.values()) {
            var hip = rig.getBone(limb.bone + "_hip").orElseThrow();
            var elbow = rig.getBone(limb.bone + "_elbow").orElseThrow();
            var knee = rig.getBone(limb.bone + "_knee").orElseThrow();
            var talon = rig.getBone(limb.bone + "_talon").orElseThrow();
            assertEquals(limb.hip.x * 16, hip.pivotX(), .001);
            assertEquals(limb.hip.y * 16, hip.pivotY(), .001);
            assertEquals(limb.hip.z * 16, hip.pivotZ(), .001);
            assertEquals(65, hip.pivotY() - elbow.pivotY(), .001);
            assertEquals(82, elbow.pivotY() - knee.pivotY(), .001);
            assertEquals(96, knee.pivotY() - talon.pivotY(), .001);
        }
    }

    private JsonObject resource(String path) throws IOException {

        var stream = getClass().getResourceAsStream("/assets/oritech_space_age/geckolib/" + path);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test
    void chainAnchorsSitInsideTheOuterArmor() throws IOException {

        var rig = resource("models/entity/alien_deity.geo.json").getAsJsonArray("minecraft:geometry")
                .get(0).getAsJsonObject().getAsJsonArray("bones");
        var names = new String[]{"crown", "brow", "temple", "cheek", "jaw", "chin"};
        for (int i = 0; i < 12; i++) {
            var name = (i < 6 ? "r_" : "l_") + names[i % 6];
            var anchor = AlienDeityRestraint.anchor(i).scale(16);
            var parent = rig.asList().stream().map(b -> b.getAsJsonObject())
                    .filter(b -> b.get("name").getAsString().equals(name)).findFirst().orElseThrow();
            var scale = rig.asList().stream().map(b -> b.getAsJsonObject())
                    .filter(b -> b.get("name").getAsString().equals(name + "_scale")).findFirst().orElseThrow();
            var cube = scale.getAsJsonArray("cubes").get(0).getAsJsonObject();
            var top = cube.getAsJsonArray("origin").get(1).getAsDouble() + cube.getAsJsonArray("size").get(1).getAsDouble();
            var local = anchor.zRot((float) Math.toRadians(parent.getAsJsonArray("rotation").get(2).getAsDouble()));
            assertEquals(0, local.x, .01);
            assertEquals(2, top - AlienDeityPose.CENTER.y * 16 - local.y, .01);
        }
    }

    @Test
    void tiltFollowsTheSlopeAndCapsTheCombinedAngle() {

        assertEquals(Tilt.LEVEL, slope(0, 0));
        assertEquals(Math.atan(.2) * .6, slope(.2, 0).roll(), .0001);
        assertEquals(Math.atan(.2) * .6, slope(0, -.2).pitch(), .0001);
        var steep = slope(-1, 1);
        assertTrue(steep.roll() < 0 && steep.pitch() < 0);
        assertEquals(Math.cos(Math.toRadians(12)), Math.cos(steep.pitch()) * Math.cos(steep.roll()), .0001);
    }

    private Tilt slope(double x, double z) {

        var supports = new Vec3[Limb.values().length];
        for (var limb : Limb.values()) {
            var p = limb.rest;
            supports[limb.ordinal()] = p.add(0, x * p.x + z * p.z, 0);
        }
        return Tilt.terrain(supports);
    }

    @Test
    void feetStayPlantedAsTheBodyMoves() {

        for (var limb : Limb.values()) {
            for (float lift : new float[]{-1, 0, 1}) {
                for (int step = -2; step <= 2; step++) {
                    var target = limb.rest.add(.3, step, -.7);
                    for (Tilt tilt : new Tilt[]{Tilt.LEVEL, slope(.3, -.4), slope(-.2, .15)}) {
                        var joints = Leg.solve(limb, target, lift, tilt).joints(lift, tilt);
                        assertEquals(0, target.distanceTo(joints[4]), .003);
                        var rotation = new Quaternionf().rotateZ(tilt.roll()).rotateX(tilt.pitch());
                        var offset = rotation.transform(limb.hip.subtract(AlienDeityPose.CENTER).toVector3f());
                        var hip = AlienDeityPose.CENTER.add(new Vec3(offset)).add(0, lift, 0);
                        assertEquals(0, hip.distanceTo(joints[0]), .001);
                    }
                }
            }
        }
    }

    private AlienDeityFooting terrain(Limb limb, float angle, UnaryOperator<Vec3> floor) {

        return new AlienDeityFooting(limb, Vec3.ZERO, angle, 0, Tilt.LEVEL, (from, to) -> {
            if (from.x != to.x || from.z != to.z || from.y <= to.y) return null;
            var hit = floor.apply(from.horizontal());
            if (hit == null || hit.y < to.y || hit.y > from.y) return null;
            return new BlockHitResult(hit, Direction.UP, BlockPos.containing(hit), false);
        }, new Vec3[0]);
    }

    @Test
    void smallMovementsDoNotLiftPlantedFeet() {

        var foot = new AlienDeityFoot();
        var limb = Limb.WEST_FORE;
        var flat = terrain(limb, 0, Vec3::horizontal);
        for (int tick = 0; tick <= 40; tick++) {
            var home = limb.rest.add(tick / 20d, Math.sin(tick), 0);
            var planted = foot.advance(home, true, flat);
            assertNull(foot.stepSurface);
            assertEquals(0, limb.rest.distanceTo(planted), .0001);
        }
        var moved = limb.rest.add(2.1, 0, 0);
        assertTrue(foot.advance(moved, true, flat).y > 0);
        assertEquals(BlockPos.containing(limb.rest), foot.stepSurface.getBlockPos());
        for (int i = 0; i < AlienDeityFoot.SWING_TICKS - 2; i++) {
            foot.advance(moved, true, flat);
            assertNull(foot.stepSurface);
        }
        var landing = foot.advance(moved, true, flat);
        assertEquals(BlockPos.containing(landing), foot.stepSurface.getBlockPos());
        var settled = foot.advance(moved, true, flat);
        assertNull(foot.stepSurface);
        assertTrue(settled.distanceTo(limb.rest) > 2);
        assertEquals(0, settled.y);
    }

    @Test
    void feetReachDownhillAndFindSupportAtCliffs() {

        for (var limb : Limb.values()) {
            var foot = new AlienDeityFoot();
            var planted = foot.advance(limb.rest, true, terrain(limb, 0, point -> point.add(0, -9, 0)));
            assertEquals(-9, planted.y);
            var lift = (float) Leg.maxLift(limb.hip, planted);
            assertTrue(lift >= -5 && lift < 0);
            var tip = Leg.solve(limb, planted, lift, Tilt.LEVEL).joints(lift, Tilt.LEVEL)[4];
            assertEquals(0, planted.distanceTo(tip), .003);

            var edge = new AlienDeityFoot();
            for (int tick = 0; tick < 30; tick++) {
                var contact = edge.advance(limb.rest, true, terrain(limb, 0,
                        point -> point.horizontalDistance() > 8 ? null : point.add(0, -6, 0)));
                assertTrue(contact.horizontalDistance() <= 8);
                assertEquals(-6, contact.y);
                var joints = Leg.solve(limb, contact, 0, Tilt.LEVEL).joints(0, Tilt.LEVEL);
                assertEquals(0, contact.distanceTo(joints[4]), .003);
            }
        }
    }

    @Test
    void highStepsDoNotFoldTheKneeBackUnderTheBody() {

        for (var limb : Limb.values()) {
            var target = limb.rest.scale(.7).add(0, 6, 0);
            var leg = Leg.solve(limb, target, 0, Tilt.LEVEL);
            var joints = leg.joints(0, Tilt.LEVEL);
            assertEquals(0, target.distanceTo(joints[4]), .003);
            assertOutward(limb, joints);
            var raised = Leg.solve(limb, target, 3, Tilt.LEVEL).joints(3, Tilt.LEVEL);
            assertEquals(0, target.distanceTo(raised[4]), .003);
        }
    }

    @Test
    void foldsOntoAHighShelfWithoutWaitingForBodyLift() {

        var shelf = Shapes.box(7, -10, -20, 20, 6, 0);
        var limb = Limb.EAST_FORE;
        var search = new AlienDeityFooting(limb, Vec3.ZERO, 0, 0, Tilt.LEVEL,
                (from, to) -> shelf.clip(from, to, BlockPos.ZERO), new Vec3[0]);
        var contact = search.find(limb.rest, false);
        assertNotNull(contact);
        assertEquals(Direction.UP, contact.face());
        assertEquals(6, contact.point().y);
        var joints = Leg.solve(limb, contact.point(), 0, Tilt.LEVEL).joints(0, Tilt.LEVEL);
        assertEquals(0, contact.point().distanceTo(joints[4]), .003);
        for (int i = 1; i < joints.length; i++) {
            assertNull(shelf.clip(joints[i - 1], joints[i].lerp(joints[i - 1], .01), BlockPos.ZERO));
        }
        assertTrue(search.clearStep(new Vec3(8, 4, -5), 8).y > 6);
    }

    @Test
    void shinClearanceTriggersReplantEvenWhenTheTipIsSupported() {

        var limb = Limb.EAST_FORE;
        var planted = new Contact(limb.rest, Direction.UP, 0);
        var joints = Leg.solve(limb, limb.rest, 0, Tilt.LEVEL).joints(0, Tilt.LEVEL);
        var p = joints[2].lerp(joints[3], .5);
        var slope = Shapes.or(Shapes.box(-30, -10, -30, 30, 0, 30),
                Shapes.box(p.x - .1, 0, p.z - .1, p.x + .1, p.y - .4, p.z + .1));
        var search = new AlienDeityFooting(limb, Vec3.ZERO, 0, 0, Tilt.LEVEL,
                (from, to) -> slope.clip(from, to, BlockPos.ZERO), new Vec3[0]);
        assertTrue(search.supported(planted));
        assertNull(slope.clip(joints[2], joints[3], BlockPos.ZERO));
        assertTrue(search.obstructed(planted));
        var alternate = search.find(limb.rest, false);
        assertNotNull(alternate);
        assertFalse(search.obstructed(alternate));
    }

    @Test
    void staleTargetsStayOnTheirOwnSideDuringTurns() {

        for (var limb : Limb.values()) {
            for (int angle = 0; angle < 360; angle += 5) {
                var target = limb.rest.yRot((float) Math.toRadians(angle));
                var tilt = slope(.3, -.4);
                var joints = Leg.solve(limb, target, 0, tilt).joints(0, tilt);
                for (int i = 0; i < joints.length; i++) joints[i] = tilt.undo(joints[i]);
                assertOutward(limb, joints);
            }
        }
    }

    private void assertOutward(Limb limb, Vec3[] joints) {

        for (var joint : joints) {
            assertTrue(Math.signum(limb.hip.x) * joint.x >= Math.abs(limb.hip.x) - .01, limb + " " + joint);
            assertTrue(Math.signum(limb.hip.z) * joint.z >= Math.abs(limb.hip.z) - .01, limb + " " + joint);
        }
    }

    @Test
    void ledgeSearchPrefersNearbyGroundOverTheCenter() {

        for (var limb : Limb.values()) {
            var foot = new AlienDeityFoot();
            Vec3 planted = foot.advance(limb.rest, true, terrain(limb, 0, point ->
                    point.horizontalDistance() < 3 || point.distanceTo(limb.rest) > 1.5 && point.horizontalDistance() > 11
                            ? point.add(0, -2, 0) : null));
            assertTrue(planted.horizontalDistance() > 11);
            assertEquals(-2, planted.y);
        }
    }

    @Test
    void feetStaySeparatedWhenTurningOverADrop() {

        for (var limb : Limb.values()) {
            var foot = new AlienDeityFoot();
            for (int tick = 0; tick <= 360; tick++) {
                var yaw = (float) Math.toRadians(tick);
                var home = limb.rest.yRot(yaw);
                Vec3 contact = foot.advance(home, tick % 20 == 0, terrain(limb, yaw,
                        point -> point.horizontalDistance() < 5 ? point : null));
                var local = contact.yRot(-yaw);
                assertNull(foot.stepSurface);
                assertTrue(local.x * limb.hip.x > 0 && local.z * limb.hip.z > 0);
                assertTrue(local.horizontalDistance() > 7);
            }
        }
    }

    @Test
    void correctionCanReplantWithoutHorizontalMovementAndSettles() {

        var foot = new AlienDeityFoot();
        var limb = Limb.EAST_FORE;
        var low = terrain(limb, 0, point -> point.add(0, -9, 0));
        var flat = terrain(limb, 0, Vec3::horizontal);
        assertEquals(-9, foot.advance(limb.rest, true, low).y);
        for (int tick = 1; tick < AlienDeityFoot.SWING_TICKS; tick++)
            assertEquals(-9, foot.advance(limb.rest, true, flat).y);
        for (int tick = 0; tick < AlienDeityFoot.SWING_TICKS; tick++) foot.advance(limb.rest, true, flat);
        for (int tick = 0; tick < 40; tick++) {
            assertEquals(0, foot.advance(limb.rest, true, flat).distanceTo(limb.rest), .001);
        }
    }

    @Test
    void swingClearsTheLipInBothDirectionsAndAroundASideCorner() {

        var floor = new Contact(new Vec3(6, 0, 3), Direction.UP, 0);
        var side = new Contact(new Vec3(8.24, -2, 4), Direction.EAST, 1);
        var adjacent = new Contact(new Vec3(6, -2, 6.24), Direction.SOUTH, 1);
        for (int i = 0; i <= 20; i++) {
            var t = i / 20d;
            var descending = floor.swingTo(side, t);
            assertTrue(descending.y >= 0 || descending.x > 8);
            assertEquals(0, descending.distanceTo(side.swingTo(floor, 1 - t)), .001);
            var wrapping = side.swingTo(adjacent, t);
            assertTrue(wrapping.x > 8 || wrapping.z > 6);
        }
    }

    @Test
    void bracesAgainstAWallAndHooksOverAnOutsideEdge() {

        var wall = Shapes.or(Shapes.box(-30, -10, -30, 30, 0, 30), Shapes.box(8, 0, -30, 30, 30, 30));
        checkWall(wall, Direction.WEST, -1);
        checkWall(Shapes.box(-30, -20, -30, 8, 0, 30), Direction.EAST, 1);
    }

    private void checkWall(VoxelShape terrain, Direction expected, int curl) {

        var limb = Limb.EAST_FORE;
        var search = new AlienDeityFooting(limb, Vec3.ZERO, 0, 0, Tilt.LEVEL,
                (from, to) -> terrain.clip(from, to, BlockPos.ZERO), new Vec3[0]);
        var contact = search.find(limb.rest, false);
        assertNotNull(contact);
        assertEquals(expected, contact.face(), contact.toString());
        assertEquals(expected, search.surface(contact).getDirection());
        assertEquals(curl, contact.wall());
        var leg = Leg.solve(limb, contact.point(), 0, Tilt.LEVEL, contact.wall());
        var joints = leg.joints(0, Tilt.LEVEL);
        assertEquals(0, joints[4].distanceTo(contact.point()), .003);
        assertTrue(joints[3].subtract(joints[4]).dot(contact.normal()) > .35);
    }

    @Test
    void unreachableTargetsPreserveBoneLengths() {

        int[] pixels = {65, 82, 96, 79};
        for (var limb : Limb.values()) {
            var joints = Leg.solve(limb, limb.rest.scale(10), 0, Tilt.LEVEL).joints(0, Tilt.LEVEL);
            for (int i = 0; i < pixels.length; i++) {
                assertEquals(pixels[i] / 16d, joints[i].distanceTo(joints[i + 1]), .001);
            }
        }
    }
}
