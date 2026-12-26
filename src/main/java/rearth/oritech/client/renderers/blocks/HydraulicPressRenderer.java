package rearth.oritech.client.renderers.blocks;

import com.geckolib.cache.model.GeoBone;
import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.PerBoneRender;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.GeoRenderLayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import rearth.oritech.block.entity.processing.HydraulicPressBlockEntity;

import java.util.function.BiConsumer;

public class HydraulicPressRenderer<R extends BlockEntityRenderState & GeoRenderState> extends MachineRenderer<HydraulicPressBlockEntity, R> {

    private static final String ITEM_PIVOT = "processed_item_pivot";
    private static final DataTicket<PressItems> ITEMS = DataTicket.create("hydraulic_press_items", PressItems.class);
    private final ItemModelResolver itemModelResolver;

    public HydraulicPressRenderer(BlockEntityRendererProvider.Context context) {
        super(context, "models/hydraulic_press");
        itemModelResolver = context.itemModelResolver();
        withRenderLayer(new PressItemLayer<>(this));
    }

    @Override
    public void addRenderData(HydraulicPressBlockEntity press, @Nullable Void relatedObject, R renderState, float partialTick) {
        super.addRenderData(press, relatedObject, renderState, partialTick);
        if (!press.isAssembled(press.getBlockState()) || !press.isActivelyWorking() || press.getVisualInput().isEmpty()) return;

        renderState.addGeckolibData(ITEMS, new PressItems(resolveItem(press, press.getVisualInput()), resolveItem(press, press.getVisualResult())));
    }

    private ItemStackRenderState resolveItem(HydraulicPressBlockEntity press, ItemStack stack) {
        var state = new ItemStackRenderState();
        itemModelResolver.updateForTopItem(state, stack, ItemDisplayContext.NONE, press.getLevel(), null, 0);
        return state;
    }

    private record PressItems(ItemStackRenderState input, ItemStackRenderState result) {}

    private static final class PressItemLayer<R extends BlockEntityRenderState & GeoRenderState> extends GeoRenderLayer<HydraulicPressBlockEntity, Void, R> {

        private PressItemLayer(HydraulicPressRenderer<R> renderer) {
            super(renderer);
        }

        @Override
        public void addPerBoneRender(RenderPassInfo<R> pass, BiConsumer<GeoBone, PerBoneRender<R>> consumer) {
            var items = pass.getGeckolibData(ITEMS);
            var controllers = pass.getGeckolibData(DataTickets.ANIMATION_CONTROLLER_STATES);
            if (!pass.willRender() || items == null || controllers == null || controllers.length == 0) return;

            var point = controllers[0].animationPoint();
            if (!point.animation().name().equals("working")) return;
            var phase = point.animTime() / point.animation().length();
            var item = phase < HydraulicPressBlockEntity.IMPACT_PHASE ? items.input() : items.result();
            if (item.isEmpty()) return;

            pass.model().getBone(ITEM_PIVOT).ifPresent(bone -> consumer.accept(bone, (info, ignored, tasks) -> {
                var pose = info.poseStack();
                // At rest the pivot is three model units above the top of the base.
                pose.scale(0.375f, 0.375f, 0.375f);
                item.submit(pose, tasks, info.packedLight(), OverlayTexture.NO_OVERLAY, 0);
            }));
        }
    }
}
