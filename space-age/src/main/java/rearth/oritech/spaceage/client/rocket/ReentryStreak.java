package rearth.oritech.spaceage.client.rocket;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import rearth.oritech.client.init.OritechClientConfig;
import rearth.oritech.client.renderers.util.RenderHelpers;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;

/**
 * Plasma sheath and burning trails above a rocket falling through the upper atmosphere.
 *
 * @param base   world position below the lowest rocket block.
 * @param radius horizontal rocket radius in blocks.
 */
record ReentryStreak(Vec3 base, double radius, double height, double heat, double time, int seed) {

    private static final Identifier TRAIL = OritechSpaceAge.id("textures/effect/reentry_streak.png");
    private static final Identifier GLOW = OritechSpaceAge.id("textures/effect/reentry_glow.png");
    private static final int SECTIONS = 18;

    static ReentryStreak of(ActiveRocketData rocket, @Nullable AsteroidVisual asteroid, Vec3 position, double heat, double time) {

        var radius = 1d;
        var bottom = Integer.MAX_VALUE;
        var top = Integer.MIN_VALUE;
        for (var segment : rocket.getStaticSegments().values())
            for (var block : segment.blocks()) {
                var pos = block.relativePos();
                radius = Math.max(radius, Math.max(Math.abs(pos.getX()), Math.abs(pos.getZ())) + .5);
                bottom = Math.min(bottom, pos.getY());
                top = Math.max(top, pos.getY() + 1);
            }
        if (top < bottom) {
            bottom = 0;
            top = 1;
        }
        if (asteroid != null) {
            radius = Math.max(radius, asteroid.radius());
            top = Math.max(top, (int) asteroid.top());
        }
        return new ReentryStreak(position.add(0, bottom, 0), radius, top - bottom, heat, time, rocket.getRocketId().hashCode());
    }

    void submit(PoseStack stack, SubmitNodeCollector collector, Vec3 camera, double viewDistance) {

        // Tall and slim, so the trail still reads as a vertical line from close to the landing site.
        var length = height + (220 + radius * 24) * heat;
        var offset = base.subtract(camera);
        // Pull distant streaks inside the fog and far plane. Shrinking them equally keeps their apparent size and place.
        var farthest = Math.max(offset.length(), offset.add(0, length, 0).length());
        var scale = (float) Math.min(1, viewDistance * .6 / farthest);
        var toCamera = new Vec3(-offset.x, 0, -offset.z);
        var right = toCamera.lengthSqr() < .01 ? new Vec3(1, 0, 0) : new Vec3(-toCamera.z, 0, toCamera.x).normalize();

        stack.pushPose();
        stack.scale(scale, scale, scale);
        stack.translate(offset.x, offset.y, offset.z);
        collector.submitCustomGeometry(stack, RenderTypes.eyes(TRAIL), (pose, consumer) -> {
            // Hotter layers sit closer to the camera and share section heights, which keeps translucent sorting stable.
            var layer = toCamera.lengthSqr() < .01 ? Vec3.ZERO : toCamera.normalize().scale(.15);
            trail(pose, consumer, right, Vec3.ZERO, radius * 1.5 + .7, length, SECTIONS, .035, .8, 0xFF5A1E);
            trail(pose, consumer, right, layer, radius * .9 + .4, length * 2 / 3, SECTIONS * 2 / 3, .05, .9, 0xFFA63C);
            trail(pose, consumer, right, layer.scale(2), radius * .5 + .2, length / 3, SECTIONS / 3, .07, 1, 0xFFF2C8);
            if (!OritechClientConfig.renderFullEffects()) return;
            // Thin filaments tear off the hull at different lengths.
            for (var i = 0; i < 6; i++) {
                var angle = i * Math.PI / 3 + seed;
                var flicker = .65 + .35 * Math.sin(time * (.5 + i * .07) + i * 2.4);
                var origin = new Vec3(Math.cos(angle), 0, Math.sin(angle)).scale(radius);
                trail(pose, consumer, right, origin, .18 + radius * .1, length * (.45 + .1 * i) * flicker, 6, .09, .85, 0xFFC262);
            }
        });
        // The shock front faces the camera, so it also shows to players directly below.
        var view = offset.normalize();
        var side = Math.abs(view.y) > .99 ? new Vec3(1, 0, 0) : view.cross(new Vec3(0, 1, 0)).normalize();
        var up = side.cross(view);
        var pulse = 1 + .06 * Math.sin(time * 1.3 + seed);
        collector.submitCustomGeometry(stack, RenderTypes.eyes(GLOW), (pose, consumer) -> {
            glow(pose, consumer, side, up, (radius * 2.2 + 1.5) * pulse, .8, 0xFF6A22);
            glow(pose, consumer, side, up, (radius * 1.2 + .8) * pulse, 1, 0xFFE3A6);
        });
        stack.popPose();
    }

    private void trail(PoseStack.Pose pose, VertexConsumer consumer, Vec3 right, Vec3 origin, double halfWidth, double length,
                       int sections, double speed, double alpha, int color) {

        // Flames travel upwards along the ribbon.
        var scroll = time * speed;
        scroll -= Math.floor(scroll);
        var repeat = Math.max(8, halfWidth * 8);
        for (var i = 0; i < sections; i++) {
            var lower = i / (double) sections;
            var upper = (i + 1d) / sections;
            edge(pose, consumer, right, origin, halfWidth, length, lower, repeat, scroll, alpha, color, false);
            edge(pose, consumer, right, origin, halfWidth, length, upper, repeat, scroll, alpha, color, true);
            // The eyes pass culls back faces.
            edge(pose, consumer, right, origin, -halfWidth, length, lower, repeat, scroll, alpha, color, false);
            edge(pose, consumer, right, origin, -halfWidth, length, upper, repeat, scroll, alpha, color, true);
        }
    }

    /**
     * One end of a ribbon section. The upper end runs backwards to close the quad.
     */
    private void edge(PoseStack.Pose pose, VertexConsumer consumer, Vec3 right, Vec3 origin, double halfWidth, double length,
                      double along, double repeat, double scroll, double alpha, int color, boolean upper) {

        var width = halfWidth * (1 - .75 * along);
        var sway = right.scale(Math.sin(time * .35 + along * 9 + seed) * Math.abs(halfWidth) * .05 * along);
        var center = origin.add(sway).add(0, along * length, 0);
        var opacity = alpha * heat * Math.pow(1 - along, 1.2);
        var v = (float) (along * length / repeat - scroll);
        var first = center.add(right.scale(upper ? width : -width));
        var second = center.add(right.scale(upper ? -width : width));
        vertex(pose, consumer, first, upper ? 1 : 0, v, opacity, color);
        vertex(pose, consumer, second, upper ? 0 : 1, v, opacity, color);
    }

    private void glow(PoseStack.Pose pose, VertexConsumer consumer, Vec3 side, Vec3 up, double size, double alpha, int color) {

        var x = side.scale(size);
        var y = up.scale(size);
        vertex(pose, consumer, x.add(y).scale(-1), 0, 1, alpha * heat, color);
        vertex(pose, consumer, x.subtract(y), 1, 1, alpha * heat, color);
        vertex(pose, consumer, x.add(y), 1, 0, alpha * heat, color);
        vertex(pose, consumer, y.subtract(x), 0, 0, alpha * heat, color);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, Vec3 point, float u, float v, double alpha, int color) {

        consumer.addVertex(pose.pose(), (float) point.x, (float) point.y, (float) point.z)
                .setColor((int) (Math.clamp(alpha, 0, 1) * 255) << 24 | color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(RenderHelpers.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
