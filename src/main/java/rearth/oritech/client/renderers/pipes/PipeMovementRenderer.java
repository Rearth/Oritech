package rearth.oritech.client.renderers.pipes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import rearth.oritech.Oritech;
import rearth.oritech.block.entity.pipes.ItemPipeInterfaceEntity;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.payload.PipeMovementPayload;
import rearth.oritech.client.init.OritechClientConfig;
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
    private static final int MAX_ACTIVE_EFFECTS = 8192;
    private static final int ENERGY_HOLD_TICKS = 8;
    private static final float TEXELS_PER_BLOCK = 16;
    private static final double FLUID_SCROLL_SPEED = 0.06;
    private static final Identifier ENERGY_TEXTURE = Oritech.id("textures/entity/ribbon_energy_matter.png");
    private static final RenderType ENERGY_OVERLAY = RenderType.create("oritech_ribbon_energy",
        RenderSetup.builder(RenderPipelines.EYES).withTexture("Sampler0", ENERGY_TEXTURE)
            .setOutputTarget(new OutputTarget("oritech_ribbon_energy", () -> Minecraft.getInstance().levelRenderer.getTranslucentTarget()))
            .sortOnUpload().createRenderSetup());
    // each frame has a one-pixel gutter on either side. the sheet includes the in-between frames.
    private static final int ENERGY_FRAME_COUNT = 90;
    private static final int ENERGY_FRAME_WIDTH = 16;
    private static final int ENERGY_FRAME_STRIDE = ENERGY_FRAME_WIDTH + 2;
    private static final int ENERGY_SHEET_WIDTH = ENERGY_FRAME_COUNT * ENERGY_FRAME_STRIDE;
    private static final int CLOCK_RESYNC_TICKS = 3;
    // give the next pulse time to arrive before the previous tail leaves the inlet
    private static final int FLUID_DELAY_TICKS = CLOCK_RESYNC_TICKS + 1;
    private static final ContextKey<Frame> FRAME = new ContextKey<>(Oritech.id("ribbon_movements"));
    private static final ArrayDeque<Motion> active = new ArrayDeque<>();
    private static final LinkedHashMap<BeamRoute, EnergyBeam> energy = new LinkedHashMap<>(16, 0.75f, true);
    private static ClientLevel level;
    private static long clockOffset;

    private record Item(Vec3 position, ItemStackRenderState model) {}
    private record BeamRoute(List<Vec3> path, List<Byte> thinAxes) {}
    private record Stream(Motion motion, int segment, double begin, double end, double scroll, TextureAtlasSprite sprite, int tint,
                          boolean capTail, boolean capHead) {}
    // keep the data for this frame separate from the effects that packets update
    private record Frame(List<Item> items, Map<PipeFillSection, Float> beams, Vec3 camera, List<Stream> streams, int energyFrame) {}

    private static final class EnergyBeam {
        final AABB bounds;
        final List<PipeFillSection> segments;
        long lastDelivery;
        float target;
        float previous;
        float brightness;

        // cache the line segments and bounds so each frame can work from the same route
        EnergyBeam(BeamRoute route) {
            var path = route.path;
            var box = new AABB(path.getFirst(), path.getFirst());
            segments = PipeFillSection.build(path, route.thinAxes, PipeKind.ENERGY);
            for (int i = 1; i < path.size(); i++) {
                var point = path.get(i);
                box = box.minmax(new AABB(point, point));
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
        final List<PipeFillSection> sections;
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
            sections = fluid ? PipeFillSection.build(points, List.of(), PipeKind.FLUID) : List.of();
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
        if (current == null || !OritechClientConfig.renderEffects() || movement.path().size() < 2) return;
        if (level != current) {
            active.clear();
            energy.clear();
            level = current;
        }
        if (movement.item().isEmpty() && movement.fluid().isEmpty()) {
            if (movement.thinAxes().size() != movement.path().size() - 1) return;
            var route = new BeamRoute(movement.path(), movement.thinAxes());
            var beam = energy.get(route);
            if (beam == null) {
                if (energy.size() >= MAX_ACTIVE_EFFECTS) energy.pollFirstEntry();
                beam = new EnergyBeam(route);
                energy.put(route, beam);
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

    // expire finished effects and discard them when the player leaves or turns them off
    public static void tick(ClientTickEvent.Post event) {
        if (level == null) return;
        if (level != Minecraft.getInstance().level || !OritechClientConfig.renderEffects()) {
            level = null;
            active.clear();
            energy.clear();
            return;
        }

        long now = level.getGameTime();
        energy.values().removeIf(beam -> beam.tick(now));
        active.removeIf(motion -> motion.age(now) >= motion.duration);
    }

    // work out which effects are visible and prepare their data before the render pass
    public static void extract(ExtractLevelRenderStateEvent event) {
        if ((active.isEmpty() && energy.isEmpty()) || event.getLevel() != level || !OritechClientConfig.renderEffects()) return;

        var camera = event.getCamera().position();
        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        long tick = level.getGameTime();
        double now = tick + (double) partialTick;
        var frame = new Frame(new ArrayList<>(), new HashMap<>(), camera, new ArrayList<>(), Math.floorMod(tick, ENERGY_FRAME_COUNT));
        double fluidScroll = -now * FLUID_SCROLL_SPEED;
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

            frame.streams.add(new Stream(motion, i, begin, end, scroll, sprite, tint, begin == tail, end == head));
        }
    }

    // blend brightness between ticks and combine segments shared by several routes
    private static void extractEnergy(Frame frame, Frustum frustum, float partialTick) {
        for (var beam : energy.values()) {
            if (!frustum.isVisible(beam.bounds)) continue;

            float light = beam.previous + (beam.brightness - beam.previous) * partialTick;
            if (light <= 0) continue;

            // draw shared segments once at the strongest brightness
            for (var segment : beam.segments) {
                frame.beams.merge(segment, light, Math::max);
            }
        }
    }

    // send the item models and group the fluid geometry for the frame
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

        if (!frame.streams.isEmpty()) {
            collector.submitCustomGeometry(pose, Sheets.translucentBlockSheet(), (snapshot, buffer) -> {
                for (var stream : frame.streams) drawStream(snapshot, buffer, frame.camera, stream);
            });
        }
    }

    // draw after the tinted terrain so it does not blend over the emissive strip again
    public static void renderEnergy(RenderLevelStageEvent.AfterTranslucentBlocks event) {
        var frame = event.getLevelRenderState().getRenderData(FRAME);
        if (frame == null || frame.beams.isEmpty()) return;

        // keep the animation frames across U so V can repeat along long runs
        int frameStart = frame.energyFrame * ENERGY_FRAME_STRIDE + 1;
        float uCenter = (frameStart + ENERGY_FRAME_WIDTH * 0.5f) / ENERGY_SHEET_WIDTH;
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var buffer = buffers.getBuffer(ENERGY_OVERLAY);
        var pose = event.getPoseStack().last();
        frame.beams.forEach((section, light) -> drawBeam(pose, buffer, section, frame.camera, light, uCenter));
        buffers.endBatch(ENERGY_OVERLAY);
    }

    // every frame uses the same world coordinates along the pipe
    private static void drawBeam(PoseStack.Pose pose, VertexConsumer buffer, PipeFillSection section, Vec3 camera, float light, float uCenter) {
        int color = ((int) (light * 255) << 24) | 0xFFFFFF;
        double start = energyTextureCoordinate(section.start());
        double end = energyTextureCoordinate(section.end());
        double tile = Math.floor(start);

        float v0 = (float) (start - tile);
        float v1 = (float) (end - tile);
        float halfU = 0.5f / ENERGY_SHEET_WIDTH;
        for (int face = 0; face < 4; face++) {
            double span = (face % 2 == 0 ? section.width() : section.height()) * TEXELS_PER_BLOCK;
            // a two-texel side has two opaque rails and no tinted strip between them
            if (span < 3) continue;

            int other = (face + 1) % 4;
            double inset = 0.5 - 0.5 / span;
            var a = section.start().corner(face);
            var b = section.end().corner(face);
            var c = section.end().corner(other);
            var d = section.start().corner(other);
            drawStripVertex(pose, buffer, a, d, inset, camera, color, uCenter - halfU, v0);
            drawStripVertex(pose, buffer, b, c, inset, camera, color, uCenter - halfU, v1);
            drawStripVertex(pose, buffer, c, b, inset, camera, color, uCenter + halfU, v1);
            drawStripVertex(pose, buffer, d, a, inset, camera, color, uCenter + halfU, v0);
        }
    }

    // opposite corners give the ring center even on a bend
    private static double energyTextureCoordinate(PipeFillSection.Ring ring) {
        var a = ring.a();
        var c = ring.c();
        return (a.x + a.y + a.z + c.x + c.y + c.z) * 0.5;
    }

    // clip the solid profile at the moving head and tail and scroll the texture along it
    private static void drawStream(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera, Stream stream) {
        var section = stream.motion.sections.get(stream.segment);
        double sectionStart = stream.motion.distances[stream.segment];
        double length = stream.motion.distances[stream.segment + 1] - sectionStart;
        var previous = section.at((stream.begin - sectionStart) / length);

        var sprite = stream.sprite;
        int spriteWidth = sprite.contents().width();
        float halfWidth = halfSpriteSpan(section.width(), spriteWidth);
        float halfHeight = halfSpriteSpan(section.height(), spriteWidth);
        float uCenter = sprite.getU(fluidTexelCenter(spriteWidth, Math.max(halfWidth, halfHeight)));
        float uRange = sprite.getU1() - sprite.getU0();

        if (stream.capTail) drawCap(pose, buffer, stream, section, previous, camera, false);

        // walk one sprite pixel per world texel and split at tile boundaries to stay inside the atlas sprite
        double tileLength = sprite.contents().height() / (double) TEXELS_PER_BLOCK;
        double scroll = (stream.scroll / tileLength) % 1;
        double startUv = stream.begin / tileLength + scroll;
        double endUv = stream.end / tileLength + scroll;
        for (double tile = Math.floor(startUv); tile < endUv; tile++) {
            double nextUv = Math.min(tile + 1, endUv);
            double distance = nextUv == endUv ? stream.end : (nextUv - scroll) * tileLength;
            var next = section.at((distance - sectionStart) / length);
            float v0 = sprite.getV((float) (Math.max(startUv, tile) - tile));
            float v1 = sprite.getV((float) (nextUv - tile));
            drawSides(pose, buffer, previous, next, camera, stream.tint, uCenter, halfWidth * uRange, halfHeight * uRange, v0, v1);
            previous = next;
        }
        if (stream.capHead) drawCap(pose, buffer, stream, section, previous, camera, true);
    }

    // tiny custom sprites can use their full width without sampling a neighbor in the atlas
    private static float halfSpriteSpan(double size, int pixels) {
        return (float) Math.min(0.5, size * TEXELS_PER_BLOCK / (2 * pixels));
    }

    // center the window on a texel, which shifts an even-sized sprite by half a texel
    private static float fluidTexelCenter(int pixels, float halfSpan) {
        return Math.min((pixels / 2 + 0.5f) / pixels, 1 - halfSpan);
    }

    private static void drawSides(PoseStack.Pose pose, VertexConsumer buffer, PipeFillSection.Ring start, PipeFillSection.Ring end,
                                  Vec3 camera, int color, float uCenter, float halfWidth, float halfHeight, float v0, float v1) {
        for (int face = 0; face < 4; face++) {
            int other = (face + 1) % 4;
            float halfU = face % 2 == 0 ? halfWidth : halfHeight;
            float u0 = uCenter - halfU;
            float u1 = uCenter + halfU;
            drawVertex(pose, buffer, start.corner(face), camera, color, u0, v0);
            drawVertex(pose, buffer, end.corner(face), camera, color, u0, v1);
            drawVertex(pose, buffer, end.corner(other), camera, color, u1, v1);
            drawVertex(pose, buffer, start.corner(other), camera, color, u1, v0);
        }
    }

    // only cap the pulse itself, leaving the intermediate texture tiles and elbows open
    private static void drawCap(PoseStack.Pose pose, VertexConsumer buffer, Stream stream, PipeFillSection section,
                                PipeFillSection.Ring ring, Vec3 camera, boolean head) {
        var sprite = stream.sprite;
        float halfU = halfSpriteSpan(section.width(), sprite.contents().width());
        float halfV = halfSpriteSpan(section.height(), sprite.contents().height());
        float uCenter = fluidTexelCenter(sprite.contents().width(), halfU);
        float vCenter = fluidTexelCenter(sprite.contents().height(), halfV);
        float u0 = sprite.getU(uCenter - halfU);
        float u1 = sprite.getU(uCenter + halfU);
        float v0 = sprite.getV(vCenter - halfV);
        float v1 = sprite.getV(vCenter + halfV);
        drawVertex(pose, buffer, ring.a(), camera, stream.tint, u0, v0);
        drawVertex(pose, buffer, head ? ring.d() : ring.b(), camera, stream.tint, head ? u0 : u1, head ? v1 : v0);
        drawVertex(pose, buffer, ring.c(), camera, stream.tint, u1, v1);
        drawVertex(pose, buffer, head ? ring.b() : ring.d(), camera, stream.tint, head ? u1 : u0, head ? v0 : v1);
    }

    private static void drawVertex(PoseStack.Pose pose, VertexConsumer buffer, Vec3 point, Vec3 camera, int color, float u, float v) {
        drawVertex(pose, buffer, point.x - camera.x, point.y - camera.y, point.z - camera.z, color, u, v);
    }

    // crop across the mitered ring without allocating new points for every visible strip
    private static void drawStripVertex(PoseStack.Pose pose, VertexConsumer buffer, Vec3 edge, Vec3 opposite, double inset,
                                        Vec3 camera, int color, float u, float v) {
        drawVertex(pose, buffer, Mth.lerp(inset, edge.x, opposite.x) - camera.x,
            Mth.lerp(inset, edge.y, opposite.y) - camera.y, Mth.lerp(inset, edge.z, opposite.z) - camera.z, color, u, v);
    }

    private static void drawVertex(PoseStack.Pose pose, VertexConsumer buffer, double x, double y, double z, int color, float u, float v) {
        buffer.addVertex(pose.pose(), (float) x, (float) y, (float) z)
            .setColor(color).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(RenderHelpers.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
