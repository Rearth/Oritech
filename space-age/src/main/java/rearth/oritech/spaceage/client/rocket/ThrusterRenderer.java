package rearth.oritech.spaceage.client.rocket;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import rearth.oritech.client.ui.render.OverlayRenderState;
import rearth.oritech.spaceage.block.basic.ThrusterBlockEntity;

public final class ThrusterRenderer implements BlockEntityRenderer<ThrusterBlockEntity, ThrusterRenderer.State> {

    private static final BlockDisplayContext DISPLAY_CONTEXT = BlockDisplayContext.create();

    public ThrusterRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public State createRenderState() {

        return new State();
    }

    @Override
    public AABB getRenderBoundingBox(ThrusterBlockEntity entity) {

        return entity.footprint().preview().bounds().move(entity.getBlockPos());
    }

    @Override
    public void extractRenderState(ThrusterBlockEntity entity, State state, float partialTick, Vec3 cameraPosition,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {

        BlockEntityRenderer.super.extractRenderState(entity, state, partialTick, cameraPosition, breakProgress);
        Minecraft.getInstance().getBlockModelResolver().update(state.model, entity.getBlockState(), DISPLAY_CONTEXT);

        // A wall beside the base must not darken the exposed upper half of the same model.
        var level = entity.getLevel();
        if (level == null) return;
        for (var offset : entity.footprint().offsets()) {
            if (offset.equals(BlockPos.ZERO)) continue;
            var pos = entity.getBlockPos().offset(offset);
            if (level.hasChunkAt(pos))
                state.lightCoords = LightCoordsUtil.max(state.lightCoords, LevelRenderer.getLightCoords(level, pos));
        }
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {

        state.model.submitMultiLayer(poseStack, collector, state.lightCoords, state.overlay, 0);
    }

    public static final class State extends BlockEntityRenderState implements OverlayRenderState {

        private final BlockModelRenderState model = new BlockModelRenderState();
        private int overlay = OverlayTexture.NO_OVERLAY;

        @Override
        public void setOverlayCoords(int overlay) {

            this.overlay = overlay;
        }
    }
}
