package rearth.oritech.client.renderers.pipes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import rearth.oritech.Oritech;
import rearth.oritech.block.entity.pipes.ItemPipeInterfaceEntity;
import rearth.oritech.block.logistics.payload.PipeMovementPayload;
import rearth.oritech.client.init.OritechClientConfig;
import rearth.oritech.client.renderers.blocks.EndericLaserRenderer;
import rearth.oritech.client.renderers.util.RenderHelpers;
import rearth.oritech.util.ColorHelper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PipeMovementRenderer {
    // lift all three effects above the opaque ribbon while testing its routing
    private static final double Y_OFFSET = 0.16;
    private static final int MAX_ACTIVE_EFFECTS = 8192;
    private static final int ENERGY_HOLD_TICKS = 8;
    private static final int CLOCK_RESYNC_TICKS = 3;
    // give the next pulse time to arrive before the previous tail leaves the inlet
    private static final int FLUID_DELAY_TICKS = CLOCK_RESYNC_TICKS + 1;
    private static final ContextKey<Frame> FRAME = new ContextKey<>(Oritech.id("ribbon_movements"));
    private static final ArrayDeque<Motion> active = new ArrayDeque<>();
    private static final LinkedHashMap<List<Vec3>, EnergyBeam> energy = new LinkedHashMap<>(16, 0.75f, true);
    private static ClientLevel level;
    private static long clockOffset;

    private record Item(Vec3 position, ItemStackRenderState model) {}
    private record BeamSegment(Vec3 start, Vec3 end) {
        // give the segment the same key in either direction so overlapping beams can share it
        static BeamSegment of(Vec3 start, Vec3 end) {
            // routes can share geometry in either direction
            var direction = end.subtract(start);
            double sign = direction.x != 0 ? direction.x : direction.y != 0 ? direction.y : direction.z;
            return sign >= 0 ? new BeamSegment(start, end) : new BeamSegment(end, start);
        }
    }
    private record Stream(Motion motion, int segment, double begin, double end, Vec3 camera, double scroll, TextureAtlasSprite sprite, int tint) {}
    // keep the data for this frame separate from the effects that packets update
    private record Frame(List<Item> items, Map<BeamSegment, Float> beams, Vec3 camera, List<Stream> streams) {}

    private static final class EnergyBeam {
        final AABB bounds;
        final List<BeamSegment> segments;
        long lastDelivery;
        float target;
        float previous;
        float brightness;

        // cache the line segments and bounds so each frame can work from the same route
        EnergyBeam(List<Vec3> path) {
            var box = new AABB(path.getFirst(), path.getFirst());
            segments = new ArrayList<>(path.size() - 1);
            for (int i = 1; i < path.size(); i++) {
                var point = path.get(i);
                box = box.minmax(new AABB(point, point));
                segments.add(BeamSegment.of(path.get(i - 1), point));
            }
            bounds = box.inflate(0.4);
        }

        boolean tick(long now) {
            previous = brightness;
            // hold the beam through short gaps and fade from its current brightness
            float wanted = now - lastDelivery <= ENERGY_HOLD_TICKS ? target : 0;
            brightness += (wanted - brightness) * (wanted > brightness ? 0.4f : 0.25f);
            return wanted == 0 && previous < 0.005f;
        }
    }

    private static final class Motion {
        final PipeMovementPayload movement;
        final double[] distances;
        final AABB bounds;
        final boolean fluid;
        final long start;
        final double travelTime;
        final double duration;

        Motion(PipeMovementPayload movement, long clientStart) {
            this.movement = movement;
            fluid = !movement.fluid().isEmpty();
            start = fluid ? movement.tick() : clientStart;
            var points = movement.path();
            // save the distance to each bend so we can find where each effect goes
            distances = new double[points.size()];
            var box = new AABB(points.getFirst(), points.getFirst());
            for (int i = 1; i < points.size(); i++) {
                var point = points.get(i);
                distances[i] = distances[i - 1] + point.distanceTo(points.get(i - 1));
                box = box.minmax(new AABB(point, point));
            }
            bounds = box.inflate(0.4);
            double length = length();
            // the original item timing already speeds up on long routes
            // fluid uses the same curve with a shorter trip
            double itemTime = ItemPipeInterfaceEntity.calculatePathLength((int) Math.ceil(length));
            travelTime = fluid ? Math.min(length / 0.65, itemTime * 0.55) : itemTime;
            duration = travelTime + (fluid ? movement.period() : 0);
        }

        // keep fluid pulses on the same server clock so a clock correction moves them together
        double age(double now) {
            return now - start - (fluid ? clockOffset + FLUID_DELAY_TICKS : 0);
        }

        // use the item easing curve to start and finish gently without slowing down long trips too much
        double distanceAt(double age) {
            double t = Math.clamp(age / travelTime, 0, 1) * 2 - 1;
            return length() * (0.5 + t / (1 + Math.abs(t)));
        }

        double length() {
            return distances[distances.length - 1];
        }

        // jump to the right section by distance instead of walking the path again every frame
        int segment(double distance) {
            int index = Arrays.binarySearch(distances, distance);
            return Math.clamp(index < 0 ? -index - 2 : index, 0, distances.length - 2);
        }

        Vec3 point(int i, double distance) {
            var points = movement.path();
            return points.get(i).lerp(points.get(i + 1), (distance - distances[i]) / (distances[i + 1] - distances[i]));
        }
    }

    // refresh a sustained beam in place and queue each item or fluid pulse with its server timing
    public static void receive(PipeMovementPayload movement, IPayloadContext context) {
        var current = Minecraft.getInstance().level;
        if (current == null || movement.path().size() < 2) return;
        if (level != current) {
            active.clear();
            energy.clear();
            level = current;
        }
        if (movement.item().isEmpty() && movement.fluid().isEmpty()) {
            var path = movement.path();
            var beam = energy.get(path);
            if (beam == null) {
                if (energy.size() >= MAX_ACTIVE_EFFECTS) energy.pollFirstEntry();
                beam = new EnergyBeam(path);
                energy.put(path, beam);
            }

            beam.lastDelivery = current.getGameTime();
            beam.target = 0.2f + 0.8f * (float) Math.min(1, Math.log1p(movement.amount()) / Math.log1p(25000));
            return;
        }

        // preserve the server spacing between pulses even if two packets arrive in a single client tick
        long offset = level.getGameTime() - movement.tick();
        if (active.isEmpty() || Math.abs(offset - clockOffset) > CLOCK_RESYNC_TICKS) clockOffset = offset;
        if (active.size() >= MAX_ACTIVE_EFFECTS) active.removeFirst();
        active.addLast(new Motion(movement, movement.tick() + clockOffset));
    }

    // expire finished effects and clear them when the player leaves the level
    public static void tick(ClientTickEvent.Post event) {
        if (level != Minecraft.getInstance().level) {
            level = null;
            active.clear();
            energy.clear();
        } else if (level != null) {
            long now = level.getGameTime();
            energy.values().removeIf(beam -> beam.tick(now));
            active.removeIf(motion -> motion.age(now) >= motion.duration);
        }
    }

    // work out which effects are visible and prepare their data before the render pass
    public static void extract(ExtractLevelRenderStateEvent event) {
        if ((active.isEmpty() && energy.isEmpty()) || event.getLevel() != level) return;

        var camera = event.getCamera().position().subtract(0, Y_OFFSET, 0);
        var frame = new Frame(new ArrayList<>(), new HashMap<>(), camera, new ArrayList<>());
        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double now = level.getGameTime() + (double) partialTick;
        double fluidScroll = -(now % 100) * 0.12;
        var frustum = event.getFrustum();

        for (var motion : active) {
            double age = motion.age(now);
            if (age < 0 || age >= motion.duration || !frustum.isVisible(motion.bounds)) continue;

            if (motion.fluid) {
                extractFluid(frame, motion, age, fluidScroll);
            } else {
                extractItem(frame, motion, age);
            }
        }

        extractEnergy(frame, frustum, partialTick);
        event.getRenderState().setRenderData(FRAME, frame);
    }

    // resolve the item model while the client level is available for the frame
    private static void extractItem(Frame frame, Motion motion, double age) {
        double distance = motion.distanceAt(age);
        var position = motion.point(motion.segment(distance), distance);
        var model = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(model, motion.movement.item(), ItemDisplayContext.GUI, level, null, 0);
        frame.items.add(new Item(position.subtract(frame.camera), model));
    }

    // draw only the part of the route between the head and tail of this pulse
    private static void extractFluid(Frame frame, Motion motion, double age, double scroll) {
        // delay the tail by one extraction period so the next pulse's head can meet it on the same curve
        double head = motion.distanceAt(age);
        double tail = motion.distanceAt(age - motion.movement.period());

        var fluid = motion.movement.fluid();
        var sprite = RenderHelpers.getFluidSprite(fluid.getFluid());
        int tint = ColorHelper.makeOpaque(ColorHelper.getFluidTint(fluid));

        for (int i = motion.segment(tail); i < motion.distances.length - 1 && motion.distances[i] < head; i++) {
            double begin = Math.max(tail, motion.distances[i]);
            double end = Math.min(head, motion.distances[i + 1]);
            if (end <= begin) continue;

            frame.streams.add(new Stream(motion, i, begin, end, frame.camera, scroll, sprite, tint));
        }
    }

    // blend brightness between ticks and combine segments shared by several routes
    private static void extractEnergy(Frame frame, Frustum frustum, float partialTick) {
        for (var beam : energy.values()) {
            if (!frustum.isVisible(beam.bounds)) continue;

            float light = beam.previous + (beam.brightness - beam.previous) * partialTick;
            if (light <= 0) continue;

            // draw shared segments once using the brightest beam
            for (var segment : beam.segments) {
                frame.beams.merge(segment, light, Math::max);
            }
        }
    }

    // send the item models and group fluid and beam geometry by render type for the frame
    public static void submit(SubmitCustomGeometryEvent event) {
        var frame = event.getLevelRenderState().getRenderData(FRAME);
        if (frame == null) return;
        var pose = event.getPoseStack();
        var collector = event.getSubmitNodeCollector();
        for (var item : frame.items) {
            pose.pushPose();
            pose.translate(item.position);
            pose.scale(0.25f, 0.25f, 0.25f);
            pose.mulPose(Axis.YP.rotationDegrees(-140));
            pose.mulPose(Axis.XP.rotationDegrees(-30));
            item.model.submit(pose, collector, RenderHelpers.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }

        if (OritechClientConfig.renderBeams() && !frame.beams.isEmpty()) {
            collector.submitCustomGeometry(pose, RenderTypes.eyes(EndericLaserRenderer.BEAM_TEXTURE), (snapshot, buffer) -> {
                frame.beams.forEach((segment, light) -> drawBeam(snapshot, buffer, segment, frame.camera, light));
            });
        }

        if (!frame.streams.isEmpty()) {
            collector.submitCustomGeometry(pose, Sheets.translucentBlockSheet(), (snapshot, buffer) -> {
                for (var stream : frame.streams) drawStream(snapshot, buffer, stream);
            });
        }
    }

    // face the camera so the bright center and soft edges read as one beam from most angles
    private static void drawBeam(PoseStack.Pose pose, VertexConsumer buffer, BeamSegment segment, Vec3 camera, float light) {
        var start = segment.start.subtract(camera);
        var end = segment.end.subtract(camera);
        var axis = end.subtract(start);
        var side = start.add(end).cross(axis).normalize();
        if (side.lengthSqr() == 0) {
            // use a sideways axis when the camera looks straight along the beam
            var reference = Math.abs(axis.y) > Math.abs(axis.x) ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            side = axis.cross(reference).normalize();
        }

        var core = side.scale(0.025 + 0.023 * light);
        var glow = side.scale(0.13 + 0.05 * light);
        int bright = beamColor(light, 190, 245, 255);
        int blue = beamColor(light * 0.65f, 45, 155, 255);
        // draw the soft glow with flat strips to avoid rotating a pose for each segment
        beamQuad(pose, buffer, start, end, core.reverse(), core, bright, bright);
        beamQuad(pose, buffer, start, end, glow.reverse(), core.reverse(), 0, blue);
        beamQuad(pose, buffer, start, end, core, glow, blue, 0);
    }

    private static int beamColor(float light, int red, int green, int blue) {
        return ((int) (light * 255) << 24) | (red << 16) | (green << 8) | blue;
    }

    private static void beamQuad(PoseStack.Pose pose, VertexConsumer buffer, Vec3 start, Vec3 end, Vec3 left, Vec3 right, int leftColor, int rightColor) {
        drawVertex(pose, buffer, start.add(left), leftColor, 0, 0);
        drawVertex(pose, buffer, start.add(right), rightColor, 1, 0);
        drawVertex(pose, buffer, end.add(right), rightColor, 1, 1);
        drawVertex(pose, buffer, end.add(left), leftColor, 0, 1);
    }

    // tile the texture along the pipe while keeping the fluid surface steady
    private static void drawStream(PoseStack.Pose pose, VertexConsumer buffer, Stream stream) {
        // split where the texture repeats so both ends stay inside the fluid sprite
        double startUv = stream.begin * 2 + stream.scroll;
        double endUv = stream.end * 2 + stream.scroll;
        var previous = ring(stream, stream.begin);
        for (double tile = Math.floor(startUv); tile < endUv; tile++) {
            double nextUv = Math.min(tile + 1, endUv);
            double distance = nextUv == endUv ? stream.end : (nextUv - stream.scroll) / 2;
            var next = ring(stream, distance);
            float v0 = (float) (Math.max(startUv, tile) - tile);
            float v1 = (float) (nextUv - tile);
            for (int face = 0; face < 4; face++) {
                int other = (face + 1) % 4;
                vertex(pose, buffer, stream, previous[face], 0, v0);
                vertex(pose, buffer, stream, next[face], 0, v1);
                vertex(pose, buffer, stream, next[other], 1, v1);
                vertex(pose, buffer, stream, previous[other], 1, v0);
            }
            previous = next;
        }
    }

    // line up the four corners where two fluid sections meet so bends do not leave gaps
    private static Vec3[] ring(Stream stream, double distance) {
        var motion = stream.motion;
        var points = motion.movement.path();
        int i = stream.segment;
        double fromStart = distance - motion.distances[i];
        double toEnd = motion.distances[i + 1] - distance;
        var direction = points.get(i + 1).subtract(points.get(i)).normalize();
        // use the same cross-section on both sides of a bend
        double join = Math.min(0.16, (fromStart + toEnd) / 2);
        if (i > 0 && fromStart < join) {
            var incoming = points.get(i).subtract(points.get(i - 1)).normalize();
            direction = direction.add(incoming.scale(1 - fromStart / join)).normalize();
        } else if (i + 2 < points.size() && toEnd < join) {
            var outgoing = points.get(i + 2).subtract(points.get(i + 1)).normalize();
            direction = direction.add(outgoing.scale(1 - toEnd / join)).normalize();
        }
        var side = Math.abs(direction.y) > 0.99 ? new Vec3(1, 0, 0) : direction.cross(new Vec3(0, 1, 0)).normalize();
        var up = side.cross(direction);
        var center = motion.point(i, distance).subtract(stream.camera);
        var width = side.scale(0.052);
        var bottom = center.subtract(up.scale(0.035));
        var top = center.add(up.scale(0.045));
        return new Vec3[]{bottom.subtract(width), bottom.add(width), top.add(width), top.subtract(width)};
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, Stream stream, Vec3 point, int u, float v) {
        drawVertex(pose, buffer, point, stream.tint, stream.sprite.getU(u), stream.sprite.getV(v));
    }

    private static void drawVertex(PoseStack.Pose pose, VertexConsumer buffer, Vec3 point, int color, float u, float v) {
        buffer.addVertex(pose.pose(), (float) point.x, (float) point.y, (float) point.z)
            .setColor(color).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(RenderHelpers.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
