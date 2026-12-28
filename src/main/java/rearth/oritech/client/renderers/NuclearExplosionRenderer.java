package rearth.oritech.client.renderers;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.GeoObjectRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Util;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import rearth.oritech.Oritech;
import rearth.oritech.client.init.OritechClientConfig;
import rearth.oritech.client.renderers.models.OritechBlockGeoModel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The cloud outlives the temporary explosion block and can be seen outside its chunk. */
public final class NuclearExplosionRenderer extends GeoObjectRenderer<NuclearExplosionRenderer.Blast, Void, GeoRenderState> {
    private static final NuclearExplosionRenderer RENDERER = new NuclearExplosionRenderer();
    private static final RawAnimation DETONATE = RawAnimation.begin().thenPlayAndHold("detonate");
    private static final int DURATION_SECONDS = 10;
    private static final Function<Identifier, RenderType> SMOKE = Util.memoize(texture ->
            RenderType.create("oritech_explosion_smoke", RenderSetup.builder(RenderPipelines.ENTITY_TRANSLUCENT_CULL)
                    .withTexture("Sampler0", texture).useLightmap().useOverlay().sortOnUpload().createRenderSetup()));
    private static final List<Blast> ACTIVE = new ArrayList<>();
    private static final ContextKey<List<Frame>> FRAMES = new ContextKey<>(Oritech.id("nuclear_explosion"));

    private NuclearExplosionRenderer() {
        super(new OritechBlockGeoModel<>(Oritech.id("models/nuclear_explosion")));
        withRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    static final class Blast implements GeoAnimatable {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this, false);
        private final Level level;
        private final Vec3 center;
        private final float scale;
        private final long expires;

        Blast(Level level, Vec3 center, int size) {
            this.level = level;
            this.center = center;
            // Scale the model's ten-block wave radius to three times the blast size.
            this.scale = 3 * size / 10f;
            this.expires = level.getGameTime() + DURATION_SECONDS * 20;
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<Blast>(state -> state.setAndContinue(DETONATE)));
        }
    }

    private record Frame(Vec3 center, float scale, GeoRenderState state) {}

    public static void start(Level level, Vec3 center, int size) {
        ACTIVE.add(new Blast(level, center, size));
    }

    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
    }

    public static void extract(ExtractLevelRenderStateEvent event) {
        if (ACTIVE.isEmpty()) return;
        var level = event.getLevel();
        ACTIVE.removeIf(blast -> blast.level != level || level.getGameTime() >= blast.expires);
        if (ACTIVE.isEmpty() || !OritechClientConfig.renderEffects()) return;

        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var frames = new ArrayList<Frame>(ACTIVE.size());
        for (var blast : ACTIVE) {
            var state = RENDERER.createRenderState(blast, null);
            RENDERER.fillRenderState(blast, null, state, partialTick);
            var cloud = BlockPos.containing(blast.center.add(0, 9 * blast.scale, 0));
            int light = LevelRenderer.getLightCoords(level, cloud);
            state.addGeckolibData(DataTickets.PACKED_LIGHT, LightCoordsUtil.max(light, LightCoordsUtil.pack(5, 0)));
            frames.add(new Frame(blast.center, blast.scale, state));
        }
        event.getRenderState().setRenderData(FRAMES, frames);
    }

    public static void submit(SubmitCustomGeometryEvent event) {
        var frames = event.getLevelRenderState().getRenderData(FRAMES);
        if (frames == null) return;
        var camera = event.getLevelRenderState().cameraRenderState;
        var pose = event.getPoseStack();
        for (var frame : frames) {
            var offset = frame.center.subtract(camera.pos);
            pose.pushPose();
            pose.translate(offset.x, offset.y, offset.z);
            pose.scale(frame.scale, frame.scale, frame.scale);
            RENDERER.performRenderPass(frame.state, pose, event.getSubmitNodeCollector(), camera);
            pose.popPose();
        }
    }

    @Override
    public void adjustRenderPose(RenderPassInfo<GeoRenderState> renderPassInfo) {
        // Already centered in world space. Skip GeoObjectRenderer's half-block offset.
    }

    @Override
    public RenderType getRenderType(GeoRenderState state, Identifier texture) {
        return SMOKE.apply(texture);
    }

    // Both the smoke and glowmask passes use the same animated roots and fade timings.
    @Override
    public void submitRenderTasks(RenderPassInfo<GeoRenderState> pass, OrderedSubmitNodeCollector tasks, RenderType type) {
        var controllers = pass.getGeckolibData(DataTickets.ANIMATION_CONTROLLER_STATES);
        if (type == null || controllers == null || controllers.length == 0) return;

        float seconds = (float) controllers[0].animationPoint().animTime();
        int light = pass.packedLight();
        var stack = pass.poseStack();
        tasks.submitCustomGeometry(stack, type, (pose, vertices) -> {
            stack.pushPose();
            stack.last().set(pose);
            pass.renderPosed(() -> {
                for (var root : pass.model().topLevelBones()) {
                    float alpha = switch (root.name()) {
                        case "ground_zero" -> seconds < 3.5f ? 1f : 0f;
                        case "dust_leading" -> fade(seconds, 1.3f, 4.8f);
                        case "dust_trailing" -> fade(seconds, 2f, 6f);
                        case "column" -> fade(seconds, 8f, 9.5f);
                        default -> fade(seconds, 8.25f, DURATION_SECONDS);
                    };
                    if (alpha > 0)
                        root.positionAndRender(pass, vertices, light, pass.packedOverlay(), ARGB.white(alpha));
                }
            });
            stack.popPose();
        });
    }

    private static float fade(float time, float start, float end) {
        float t = Math.clamp((time - start) / (end - start), 0f, 1f);
        return 1f - t * t * (3f - 2f * t);
    }
}
