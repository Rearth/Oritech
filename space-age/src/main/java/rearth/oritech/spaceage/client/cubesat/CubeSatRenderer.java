package rearth.oritech.spaceage.client.cubesat;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import rearth.oritech.block.entity.generators.BigSolarPanelEntity;
import rearth.oritech.client.ui.render.BlockPreviewEntities;
import rearth.oritech.spaceage.block.cubesat.CubeSatBlockEntity;
import rearth.oritech.spaceage.client.rocket.RocketRenderer;
import rearth.oritech.spaceage.simulation.rocket.CubeSatData;

import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Draws a miniature of the contained rocket inside the cube-sat's frame.
 */
public class CubeSatRenderer implements BlockEntityRenderer<CubeSatBlockEntity, CubeSatRenderer.State> {

    private static final BlockDisplayContext DISPLAY_CONTEXT = BlockDisplayContext.create();
    // Share of the frame used by the miniature.
    private static final float INNER_SIZE = 0.75f;
    // Holds block entities of the current level, so it is cleared with the level and on resource reloads.
    private static final Map<Long, Miniature> MINIATURES = new LinkedHashMap<>();

    public CubeSatRenderer(BlockEntityRendererProvider.Context context) {

        // Renderers are recreated on resource reload, cached models must not outlive their resources.
        clear();
    }

    public static void clear() {

        MINIATURES.clear();
    }

    private static Miniature miniature(CubeSatData data, Level level) {

        var resolver = Minecraft.getInstance().getBlockModelResolver();
        var models = new HashMap<BlockState, BlockModelRenderState>();
        var cells = new LinkedHashMap<BlockPos, Cell>();
        for (var part : data.parts()) {
            for (var block : part.structure().blocks())
                cells.put(block.relativePos(), cell(block.relativePos(), block.state(), level, models, resolver));
            part.structure().originalCouplings().values().forEach(couplings -> couplings.forEach(coupling ->
                    cells.put(coupling.relativePos(), cell(coupling.relativePos(), coupling.state(), level, models, resolver))));
        }

        BoundingBox bounds = null;
        for (var cell : cells.values()) {
            // Solar sheets unfold beyond their own cells.
            var reach = cell.entity() instanceof BigSolarPanelEntity ? 2 : 0;
            var box = new BoundingBox(cell.pos().getX() - reach, cell.pos().getY(), cell.pos().getZ() - reach,
                    cell.pos().getX() + reach, cell.pos().getY() + reach, cell.pos().getZ() + reach);
            bounds = bounds == null ? box : BoundingBox.encapsulating(bounds, box);
        }
        if (bounds == null) return new Miniature(level, List.of(), 1, Vec3.ZERO);
        var scale = INNER_SIZE / Math.max(bounds.getXSpan(), Math.max(bounds.getYSpan(), bounds.getZSpan()));
        var offset = new Vec3(.5 - (bounds.minX() + bounds.getXSpan() / 2d) * scale, .5 - (bounds.minY() + bounds.getYSpan() / 2d) * scale,
                .5 - (bounds.minZ() + bounds.getZSpan() / 2d) * scale);
        return new Miniature(level, List.copyOf(cells.values()), scale, offset);
    }

    private static Cell cell(BlockPos pos, BlockState state, Level level, HashMap<BlockState, BlockModelRenderState> models, BlockModelResolver resolver) {

        // Animated parts and oversized thrusters only have a renderer. Machine cores inside them stay hidden.
        return new Cell(pos, model(models, resolver, state), BlockPreviewEntities.create(pos, state, level));
    }

    private static BlockModelRenderState model(HashMap<BlockState, BlockModelRenderState> models,
                                               BlockModelResolver resolver, BlockState state) {

        return models.computeIfAbsent(state, ignored -> {
            var result = new BlockModelRenderState();
            if (state.getRenderShape() != RenderShape.INVISIBLE) resolver.update(result, state, DISPLAY_CONTEXT);
            return result;
        });
    }

    @Override
    public State createRenderState() {

        return new State();
    }

    @Override
    public void extractRenderState(CubeSatBlockEntity entity, State state, float partialTick, Vec3 cameraPosition,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {

        BlockEntityRenderer.super.extractRenderState(entity, state, partialTick, cameraPosition, breakProgress);
        var data = entity.data();
        state.entities = List.of();
        if (data == null) {
            state.cells = List.of();
            return;
        }
        var miniature = MINIATURES.get(data.fingerprint());
        if (miniature == null || miniature.level() != entity.getLevel()) {
            miniature = miniature(data, entity.getLevel());
            if (MINIATURES.size() >= 64) MINIATURES.remove(MINIATURES.keySet().iterator().next());
            MINIATURES.put(data.fingerprint(), miniature);
        }
        state.cells = miniature.cells();
        state.scale = miniature.scale();
        state.offset = miniature.offset();
        // The miniature is shared by equal cubes, but its lighting follows each one.
        state.entities = miniature.cells().stream().filter(cell -> cell.entity() != null)
                .map(cell -> new EntityState(cell.pos(), RocketRenderer.extractBlockEntity(cell.entity(), entity.getBlockPos(), partialTick, entity.getLevel(),
                        Minecraft.getInstance().getBlockEntityRenderDispatcher()))).filter(cell -> cell.state() != null).toList();
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {

        if (state.cells.isEmpty()) return;
        poseStack.pushPose();
        poseStack.translate(state.offset.x, state.offset.y, state.offset.z);
        poseStack.scale(state.scale, state.scale, state.scale);
        for (var cell : state.cells) {
            poseStack.pushPose();
            poseStack.translate(cell.pos().getX(), cell.pos().getY(), cell.pos().getZ());
            cell.model().submitMultiLayer(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
            poseStack.popPose();
        }
        for (var entity : state.entities) {
            poseStack.pushPose();
            poseStack.translate(entity.pos().getX(), entity.pos().getY(), entity.pos().getZ());
            Minecraft.getInstance().getBlockEntityRenderDispatcher().submit(entity.state(), poseStack, collector, camera);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    private record Miniature(Level level, List<Cell> cells, float scale, Vec3 offset) {

    }

    private record EntityState(BlockPos pos, @Nullable BlockEntityRenderState state) {

    }

    private record Cell(BlockPos pos, BlockModelRenderState model, @Nullable BlockEntity entity) {

    }

    public static class State extends BlockEntityRenderState {

        private List<Cell> cells = List.of();
        private List<EntityState> entities = List.of();
        private float scale;
        private Vec3 offset = Vec3.ZERO;
    }
}
