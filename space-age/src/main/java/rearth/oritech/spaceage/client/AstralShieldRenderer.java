package rearth.oritech.spaceage.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.client.HexSphere.Cell;
import rearth.oritech.spaceage.network.AstralShieldNetworking;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the astral shield only when it forms or blocks something, and lets it fade right after.
 */
public final class AstralShieldRenderer {

    private static final ContextKey<List<Bubble>> BUBBLES = new ContextKey<>(OritechSpaceAge.id("astral_shield"));
    private static final int EDGE_COLOR = 0xE4A0FF;
    private static final int FILL_COLOR = 0x51CDD3;

    // The bubble matches block pixels around a standing player, and is stretched a little for other sizes. In blocks.
    private static final float PIXEL = 1 / 16f;
    private static final float WIDTH = 1.3f;
    private static final float HEIGHT = 1.4f;
    private static final List<Cell> CELLS = HexSphere.create(3, WIDTH / PIXEL, HEIGHT / PIXEL);

    private static final List<Pulse> PULSES = new ArrayList<>();

    // durations in ticks
    private static final float FORM_TICKS = 50;
    private static final float HIT_TICKS = 22;
    // A hit lights cells up to this angle away from it, in radians.
    private static final double HIT_ANGLE = .85;

    private AstralShieldRenderer() {
    }

    public static void clear() {

        PULSES.clear();
    }

    public static void receive(AstralShieldNetworking.Pulse payload) {

        // Equipping several pieces at once restarts the same bubble.
        var forming = payload.direction().equals(Vec3.ZERO);
        if (forming) PULSES.removeIf(pulse -> pulse.wearer == payload.wearer() && pulse.forming());
        PULSES.add(new Pulse(payload.wearer(), payload.direction(), Minecraft.getInstance().level.getGameTime()));
    }

    public static void extract(ExtractLevelRenderStateEvent event) {

        if (PULSES.isEmpty()) return;

        var level = event.getLevel();
        var partial = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var time = level.getGameTime() + partial;
        PULSES.removeIf(pulse -> time - pulse.start > (pulse.forming() ? FORM_TICKS : HIT_TICKS));

        var minecraft = Minecraft.getInstance();
        var camera = event.getCamera().position();
        var bubbles = new ArrayList<Bubble>();
        for (var pulse : PULSES) {
            var wearer = level.getEntity(pulse.wearer);
            if (wearer == null) continue;

            // Keep the view clear while looking out of the own bubble.
            var inside = wearer == minecraft.player && minecraft.options.getCameraType().isFirstPerson();
            var center = wearer.getPosition(partial).add(0, wearer.getBbHeight() / 2, 0).subtract(camera);
            bubbles.add(new Bubble(pulse, center, wearer.getBbWidth() + .7f, wearer.getBbHeight() * .5f + .5f,
                    time - pulse.start, inside ? .4f : 1));
        }
        event.getRenderState().setRenderData(BUBBLES, bubbles);
    }

    public static void submit(SubmitCustomGeometryEvent event) {

        var bubbles = event.getLevelRenderState().getRenderData(BUBBLES);
        if (bubbles == null) return;

        var stack = event.getPoseStack();
        for (var bubble : bubbles) {
            stack.pushPose();
            stack.translate(bubble.center.x, bubble.center.y, bubble.center.z);
            var width = PIXEL * bubble.width / WIDTH;
            var height = PIXEL * bubble.height / HEIGHT;
            stack.scale(width, height, width);
            var camera = bubble.center.multiply(-1 / width, -1 / height, -1 / width);
            event.getSubmitNodeCollector().submitCustomGeometry(stack, RenderTypes.dragonRays(), (pose, consumer) -> {
                for (var cell : CELLS) {
                    var alpha = bubble.opacity * bubble.pulse.alpha(cell.center(), bubble.age);
                    if (alpha > .01f) drawCell(pose, consumer, cell, alpha, camera);
                }
            });
            stack.popPose();
        }
    }

    private static void drawCell(PoseStack.Pose pose, VertexConsumer consumer, Cell cell, float alpha, Vec3 camera) {

        // Dim the far half when looking at the bubble from outside, so the two grids don't blur together.
        var outside = camera.subtract(cell.pixels().getFirst().pos()).dot(cell.center()) > 0;
        if (!outside && camera.length() > HEIGHT / PIXEL) alpha *= .3f;

        var rim = ARGB.color(alpha * .8f, EDGE_COLOR);
        var fleck = ARGB.color(alpha * .3f, EDGE_COLOR);
        var pane = ARGB.color(alpha * .15f, FILL_COLOR);

        // The pipeline culls back faces, so turn every cell towards the camera.
        var right = cell.right().scale(outside ? .5 : -.5);
        var up = cell.up().scale(.5);
        for (var pixel : cell.pixels()) {
            // Sparse brighter flecks break up the panes, like in the resonator's scan.
            var color = pixel.rim() ? rim : Mth.getSeed(BlockPos.containing(pixel.pos())) % 9 == 0 ? fleck : pane;
            var a = pixel.pos().subtract(right).subtract(up);
            var b = pixel.pos().add(right).subtract(up);
            var c = pixel.pos().add(right).add(up);
            var d = pixel.pos().subtract(right).add(up);
            vertex(pose, consumer, a, color);
            vertex(pose, consumer, b, color);
            vertex(pose, consumer, c, color);
            vertex(pose, consumer, a, color);
            vertex(pose, consumer, c, color);
            vertex(pose, consumer, d, color);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, Vec3 point, int color) {

        consumer.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(color);
    }

    private record Pulse(int wearer, Vec3 direction, long start) {

        boolean forming() {

            return direction.equals(Vec3.ZERO);
        }

        float alpha(Vec3 cell, float age) {

            if (forming()) {
                // The bubble closes from the ground up, then fades as a whole.
                var local = age - (float) (cell.y + 1) * 7;
                return .45f * Mth.clamp(local / 5, 0, 1) * Mth.clamp((FORM_TICKS - age) / 25, 0, 1);
            }

            // The impact ripples outwards and gets weaker with distance.
            var angle = Math.acos(Mth.clamp(cell.dot(direction), -1, 1));
            if (angle > HIT_ANGLE) return 0;
            var local = age - (float) angle * 8;
            var strength = 1 - (float) (angle / HIT_ANGLE) * .8f;
            return strength * Mth.clamp(local / 2, 0, 1) * Mth.clamp((HIT_TICKS - age) / 14, 0, 1);
        }
    }

    private record Bubble(Pulse pulse, Vec3 center, float width, float height, float age, float opacity) {
    }
}
