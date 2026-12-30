package rearth.oritech.spaceage.client;

import com.geckolib.cache.model.GeoBone;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoBlockRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rearth.oritech.client.renderers.util.RenderHelpers;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.StellarCoreBlockEntity;

public final class StellarCoreRenderer<R extends BlockEntityRenderState & GeoRenderState> extends GeoBlockRenderer<StellarCoreBlockEntity, R> {

    private static final Identifier GLOW = OritechSpaceAge.id("effect/bright_node");
    private static final DataTicket<Boolean> LIT = DataTicket.create("stellar_core_lit", Boolean.class);
    private static final int SUNLIGHT = 0xEEFFF5C4;
    private static final int HALO = 0xA8FFBE52;

    public StellarCoreRenderer(BlockEntityRendererProvider.Context context) {

        super(context, new Model());
        withRenderLayer(new AutoGlowingGeoLayer<>(this) {
            @Override
            public void submitRenderTask(RenderPassInfo<R> pass, SubmitNodeCollector collector) {

                if (pass.getGeckolibData(LIT)) super.submitRenderTask(pass, collector);
            }
        });
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float u, float v, int color) {

        buffer.addVertex(pose, x, y, 0).setUv(u, v).setColor(color)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(RenderHelpers.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }

    @Override
    public void addRenderData(StellarCoreBlockEntity core, Void related, R state, float partialTick) {

        state.addGeckolibData(LIT, core.getBlockState().getValue(BlockStateProperties.LIT));
    }

    @Override
    protected void tryRotateByBlockstate(RenderPassInfo<R> pass, PoseStack stack) {

        // GeckoLib starts at the base. Rotate around the block center to keep the base flush with the clicked face.
        stack.rotateAround(pass.getGeckolibData(DIRECTION_FACING).getRotation(), 0, .5f, 0);
    }

    @Override
    public void preRenderPass(RenderPassInfo<R> pass, SubmitNodeCollector collector) {

        super.preRenderPass(pass, collector);
        if (!pass.getGeckolibData(LIT)) return;
        // The suspension follows the star's bob without inheriting its spin.
        pass.model().getBone("suspension").ifPresent(bone -> pass.addPerBoneRender(bone, this::submitGlow));
    }

    private void submitGlow(RenderPassInfo<R> pass, GeoBone bone, SubmitNodeCollector collector) {

        var sprite = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES).getSprite(GLOW);
        var stack = pass.poseStack();
        // Keep the bone's position but undo the mount rotation before facing the camera.
        stack.mulPose(pass.getGeckolibData(DIRECTION_FACING).getRotation().conjugate());
        stack.mulPose(pass.cameraState().orientation);
        // Bring the glow just in front of the crystal, inside the rotating rings.
        stack.translate(0, 0, 3.5f / 16);
        // GeckoLib draws the model's glow mask at order 1.
        collector.order(2).submitCustomGeometry(stack, RenderTypes.eyes(TextureAtlas.LOCATION_PARTICLES), (pose, buffer) -> {
            var vertices = sprite.wrap(buffer);
            // Every frame has a white center. Fade it out radially behind the animated rings.
            float x = .55f;
            float y = 0;
            // The buffer expects quads. Repeat the center to draw each triangular slice with a transparent outer edge.
            for (int i = 1; i <= 16; i++) {
                double angle = i * Math.PI / 8;
                vertex(vertices, pose, 0, 0, .5f, .5f, HALO);
                vertex(vertices, pose, x, y, .5f, .5f, HALO & 0xFFFFFF);
                x = .55f * (float) Math.cos(angle);
                y = .55f * (float) Math.sin(angle);
                vertex(vertices, pose, x, y, .5f, .5f, HALO & 0xFFFFFF);
                vertex(vertices, pose, 0, 0, .5f, .5f, HALO);
            }
            vertex(vertices, pose, -.5f, -.5f, 0, 1, SUNLIGHT);
            vertex(vertices, pose, .5f, -.5f, 1, 1, SUNLIGHT);
            vertex(vertices, pose, .5f, .5f, 1, 0, SUNLIGHT);
            vertex(vertices, pose, -.5f, .5f, 0, 0, SUNLIGHT);
        });
    }

    private static final class Model extends GeoModel<StellarCoreBlockEntity> {

        @Override
        public Identifier getModelResource(GeoRenderState state) {

            return OritechSpaceAge.id("stellar_core");
        }

        @Override
        public Identifier getTextureResource(GeoRenderState state) {

            return OritechSpaceAge.id("textures/models/stellar_core.png");
        }

        @Override
        public Identifier getAnimationResource(StellarCoreBlockEntity core) {

            return OritechSpaceAge.id("stellar_core");
        }
    }
}
