package rearth.oritech.spaceage.client.alien_deity;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.DefaultedEntityGeoModel;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import rearth.oritech.client.renderers.util.RenderHelpers;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.entity.AlienDeityPose;

public final class AlienDeityRenderer<R extends LivingEntityRenderState & GeoRenderState> extends GeoEntityRenderer<AlienDeityEntity, R> {

    private static final DataTicket<Aura> AURA = DataTicket.create("oritech_space_age.alien_deity_aura", Aura.class);
    private static final DataTicket<Beam> BEAM = DataTicket.create("oritech_space_age.alien_deity_beam", Beam.class);
    private static final DataTicket<AlienDeityPose> POSE = DataTicket.create("oritech_space_age.alien_deity_pose", AlienDeityPose.class);
    private static final Identifier FLOW = OritechSpaceAge.id("textures/effect/ground_beam_flow.png");
    private static final Identifier CORE = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static final Identifier HAZE = OritechSpaceAge.id("textures/effect/ground_beam_haze.png");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(OritechSpaceAge.id("pipeline/alien_deity"))
            .withFragmentShader(OritechSpaceAge.id("core/alien_deity"))
            .withSampler("Sampler1").withSampler("Glow").withSampler("Stars")
            .withSampler("Streamers").withSampler("Barbels").withSampler("Swirl")
            .withShaderDefine("PER_FACE_LIGHTING").withCull(false).build();
    private static final RenderType TYPE = RenderType.create("alien_deity", RenderSetup.builder(PIPELINE)
            .withTexture("Sampler0", texture("alien_deity"))
            .withTexture("Glow", texture("alien_deity_glow"))
            .withTexture("Stars", texture("alien_deity_stars"))
            .withTexture("Streamers", texture("alien_deity_streamers"))
            .withTexture("Barbels", texture("alien_deity_barbels"))
            .withTexture("Swirl", texture("alien_deity_swirl"))
            .useLightmap().useOverlay().setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE).createRenderSetup());

    public AlienDeityRenderer(EntityRendererProvider.Context context) {

        super(context, new DefaultedEntityGeoModel<>(OritechSpaceAge.id("alien_deity")));
        shadowRadius = 3;
    }

    private static Identifier texture(String name) {

        return OritechSpaceAge.id("textures/entity/" + name + ".png");
    }

    public static void registerPipelines(RegisterRenderPipelinesEvent event) {

        event.registerPipeline(PIPELINE);
    }

    private static Aura aura(AlienDeityEntity entity, float partialTick) {

        if (entity.subjectId() < 0) return null;
        var subject = entity.level().getEntity(entity.subjectId());
        if (subject == null) return null;

        var center = subject.getPosition(partialTick).add(0, subject.getBbHeight() * .5, 0).subtract(entity.getPosition(partialTick));
        var size = Math.max(.65, Math.max(subject.getBbWidth(), subject.getBbHeight()) * .65);
        return new Aura(center, size, entity.consumptionProgress(), entity.tickCount + partialTick);
    }

    private static Beam beam(AlienDeityEntity entity, float partialTick) {

        var end = entity.beam(partialTick);
        if (end.lengthSqr() == 0) return null;

        // Visual overrun hides the end cap at impact. Damage stops at the server hit.
        var start = entity.eye(partialTick).subtract(entity.getPosition(partialTick));
        if (entity.firing()) end = end.add(end.subtract(start).normalize().scale(1.75));
        return new Beam(start, end, entity.firing(), entity.tickCount + partialTick);
    }

    private static void submitAura(PoseStack stack, SubmitNodeCollector tasks, Vec3 camera, Aura aura) {

        var view = camera.subtract(aura.center).normalize();
        var right = new Vec3(0, 1, 0).cross(view).normalize();
        var horizontal = right.lengthSqr() < .001 ? new Vec3(1, 0, 0) : right;
        var vertical = view.cross(horizontal);
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(CORE), (pose, consumer) -> {
            var size = aura.radius * (1.45 + aura.power * .85 + .09 * Math.sin(aura.time * .26));
            glow(pose, consumer, aura.center, horizontal, vertical, size, 0xEB9825FF);
            var front = aura.center.add(view.scale(aura.radius));
            var alpha = (int) (90 + aura.power * 150);
            glow(pose, consumer, front, horizontal, vertical, size * .72, alpha << 24 | 0xE285FF);
            for (int i = 0; i < 9; i++) {
                var angle = aura.time * .09 + i * Math.PI * 2 / 9;
                var spark = front.add(horizontal.scale(Math.cos(angle) * aura.radius))
                        .add(vertical.scale(Math.sin(angle * 2 + aura.time * .04) * aura.radius * .75));
                glow(pose, consumer, spark, horizontal, vertical, size * .17, 0xFFFFDAFF);
            }
        });
    }

    private static void submitBeam(PoseStack stack, SubmitNodeCollector tasks, Vec3 camera, Beam beam) {

        var delta = beam.end.subtract(beam.start);
        var length = delta.length();
        if (length < .01) return;

        // Camera-facing width, with a fallback for views straight down the beam.
        var axis = delta.normalize();
        var view = camera.subtract(beam.start).normalize();
        var cross = axis.cross(view);
        var right = cross.lengthSqr() > 1e-6 ? cross.normalize()
                : axis.cross(Math.abs(axis.y) > .95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
        var up = axis.cross(right);
        var radius = beam.firing ? .32 : .042;

        // Keep the axial core visible even when looking straight down the shot.
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(CORE), (pose, consumer) -> {
            var edge = right.scale(radius * .42);
            for (int i = 1; i <= 10; i++) {
                var angle = i * Math.PI / 5;
                var next = right.scale(Math.cos(angle)).add(up.scale(Math.sin(angle))).scale(radius * .42);
                var color = beam.firing ? 0xFFD59AFF : 0xFFEB88FF;
                vertex(pose, consumer, beam.start.add(edge), 0, 0, color);
                vertex(pose, consumer, beam.start.add(next), 1, 0, color);
                vertex(pose, consumer, beam.end.add(next), 1, 1, color);
                vertex(pose, consumer, beam.end.add(edge), 0, 1, color);
                edge = next;
            }
        });
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(HAZE), (pose, consumer) -> {
            ribbon(pose, consumer, beam.start, beam.end, right.scale(radius * 2.4), 0, 1, 0x505A26FF);
            ribbon(pose, consumer, beam.start, beam.end, right.scale(radius * 1.25), 0, 1, 0xB39730FF);
        });

        if (!beam.firing) return;
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(FLOW), (pose, consumer) ->
                flow(pose, consumer, beam, axis, right, radius, length));
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(HAZE), (pose, consumer) ->
                ribbon(pose, consumer, beam.start, beam.end, right.scale(radius * .52), 0, 1, 0x9FEAD0FF));
        tasks.submitCustomGeometry(stack, RenderTypes.eyes(CORE), (pose, consumer) ->
                crests(pose, consumer, beam, axis, right, view.cross(right), length));
    }

    private static void flow(Pose pose, VertexConsumer consumer, Beam beam, Vec3 axis, Vec3 right, double radius, double length) {

        // Moving peaks in the two edges travel at a constant world speed.
        var steps = (int) Math.ceil(length * 4);
        for (int side = -1; side <= 1; side += 2) {
            var previous = beam.start;
            float lastV = 0;
            for (int i = 0; i <= steps; i++) {
                var distance = length * i / steps;
                var phase = (distance - beam.travel()) * 1.35;
                var pulse = Math.pow(.5 + .5 * Math.cos(phase), 5);
                var width = radius * (.72 + .26 * pulse + .09 * Math.sin(phase * 2 + side));
                var point = beam.start.add(axis.scale(distance)).add(right.scale(side * width));
                var v = (float) (distance - beam.travel()) / 4;
                if (i > 0) ribbon(pose, consumer, previous, point, right.scale(radius * (.17 + .14 * pulse)),
                        lastV, v, 0xDAEA95FF);
                previous = point;
                lastV = v;
            }
        }
    }

    private static void crests(Pose pose, VertexConsumer consumer, Beam beam, Vec3 axis, Vec3 right, Vec3 up, double length) {

        var spacing = 5.5;
        var width = .72;
        for (double d = beam.travel() % spacing; d < length; d += spacing) {
            var head = beam.start.add(axis.scale(d));
            // Overlapping falloffs fade the sides and leading edge of each crest.
            for (int i = 1; i <= 8; i++) {
                var t = i / 9d;
                var behind = t * spacing * .5;
                if (behind > d) break;
                var alpha = (int) (135 * (1 - t) * (1 - t));
                glow(pose, consumer, head.subtract(axis.scale(behind)), right, up,
                        width * (1.3 - .75 * t), alpha << 24 | 0xEDAAFF);
            }
            glow(pose, consumer, head, right, up, width * 1.65, 0xFFC768FF);
            glow(pose, consumer, head, right, up, width, 0xFFFFFFFF);
        }
    }

    private static void glow(Pose pose, VertexConsumer consumer, Vec3 center, Vec3 right, Vec3 up,
                             double size, int color) {

        // Degenerate quads form a triangle fan. Fade alpha to zero at the rim.
        var previous = center.add(right.scale(size));
        for (int i = 1; i <= 24; i++) {
            var angle = i * Math.PI / 12;
            var next = center.add(right.scale(size * Math.cos(angle))).add(up.scale(size * Math.sin(angle)));
            vertex(pose, consumer, center, .5f, .5f, color);
            vertex(pose, consumer, previous, 0, 0, color & 0xFFFFFF);
            vertex(pose, consumer, next, 1, 0, color & 0xFFFFFF);
            vertex(pose, consumer, center, .5f, .5f, color);
            previous = next;
        }
    }

    private static void ribbon(Pose pose, VertexConsumer consumer, Vec3 start, Vec3 end, Vec3 edge,
                               float from, float to, int color) {

        vertex(pose, consumer, start.subtract(edge), 0, from, color);
        vertex(pose, consumer, start.add(edge), 1, from, color);
        vertex(pose, consumer, end.add(edge), 1, to, color);
        vertex(pose, consumer, end.subtract(edge), 0, to, color);
    }

    private static void vertex(Pose pose, VertexConsumer consumer, Vec3 p, float u, float v, int color) {

        consumer.addVertex(pose.pose(), (float) p.x, (float) p.y, (float) p.z).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(RenderHelpers.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    @Override
    public RenderType getRenderType(R state, Identifier texture) {

        return state.isInvisible ? super.getRenderType(state, texture) : TYPE;
    }

    @Override
    public void addRenderData(AlienDeityEntity entity, Void related, R state, float partialTick) {

        var pose = entity.pose(partialTick);
        state.bodyRot = pose.yaw();
        state.addGeckolibData(POSE, pose);
        state.addGeckolibData(AURA, aura(entity, partialTick));
        state.addGeckolibData(BEAM, beam(entity, partialTick));
    }

    @Override
    public int getRenderColor(AlienDeityEntity entity, Void related, float partialTick) {

        // The opaque shader uses vertex alpha to select an emissive palette.
        if (entity.isInvisible()) return super.getRenderColor(entity, related, partialTick);
        return (255 - entity.mood().ordinal()) << 24 | 0xFFFFFF;
    }

    @Override
    public void submit(R state, PoseStack stack, SubmitNodeCollector tasks, CameraRenderState camera) {

        var shift = state.getGeckolibData(POSE).offset();
        stack.pushPose();
        stack.translate(shift.x, shift.y, shift.z);
        super.submit(state, stack, tasks, camera);
        stack.popPose();

        // Beam and aura positions already include recoil relative to the entity.
        var view = camera.pos.subtract(state.x, state.y, state.z);
        var aura = state.getGeckolibData(AURA);
        var beam = state.getGeckolibData(BEAM);
        if (aura != null) submitAura(stack, tasks, view, aura);
        if (beam != null) submitBeam(stack, tasks, view, beam);
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<R> pass, BoneSnapshots bones) {

        var pose = pass.getGeckolibData(POSE);
        bones.ifPresent("root", bone -> bone.setTranslateY(pose.lift() * 16)
                .setRotation(pose.tilt().pitch(), 0, pose.tilt().roll()));
        bones.ifPresent("mantle", bone -> bone.setRotX(bone.getRotX() + (float) pose.look().x)
                .setRotY(bone.getRotY() + (float) pose.look().y));

        // GeckoLib owns the mantle animation. IK owns the complete leg chain.
        for (var leg : pose.legs()) {
            var name = leg.limb().bone;
            bones.ifPresent(name, bone -> bone.setRotY(leg.swivel()));
            bones.ifPresent(name + "_hip", bone -> bone.setRotZ(leg.hip()));
            bones.ifPresent(name + "_elbow", bone -> bone.setRotZ(leg.elbow()));
            bones.ifPresent(name + "_knee", bone -> bone.setRotZ(leg.knee()));
            bones.ifPresent(name + "_talon", bone -> bone.setRotZ(leg.talon()));
        }
    }

    @Override
    protected AABB getBoundingBoxForCulling(AlienDeityEntity entity) {

        return super.getBoundingBoxForCulling(entity).inflate(entity.beam().lengthSqr() > 0 ? 49 : 14);
    }

    private record Aura(Vec3 center, double radius, float power, float time) {
    }

    private record Beam(Vec3 start, Vec3 end, boolean firing, float time) {

        float travel() {

            return time * .52f;
        }
    }
}
