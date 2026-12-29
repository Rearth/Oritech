package rearth.oritech.client.renderers.blocks;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import org.jspecify.annotations.Nullable;
import rearth.oritech.block.entity.processing.ArboretumBlockEntity;
import rearth.oritech.client.renderers.util.RenderHelpers;

public class ArboretumRenderer<R extends BlockEntityRenderState & GeoRenderState> extends MachineRenderer<ArboretumBlockEntity, R> {

    private static final DataTicket<Plant> PLANT = DataTicket.create("arboretum_plant", Plant.class);
    private final ItemModelResolver itemModelResolver;

    public ArboretumRenderer(BlockEntityRendererProvider.Context context) {
        super(context, "models/arboretum");
        itemModelResolver = context.itemModelResolver();
    }

    @Override
    public void addRenderData(ArboretumBlockEntity machine, @Nullable Void relatedObject, R state, float partialTick) {
        super.addRenderData(machine, relatedObject, state, partialTick);
        var stack = machine.getDisplayPlant();
        if (stack.isEmpty() || !machine.isAssembled(machine.getBlockState()) || !machine.isActivelyWorking()) return;

        var item = new ItemStackRenderState();
        itemModelResolver.updateForTopItem(item, stack, ItemDisplayContext.NONE, machine.getLevel(), null, 0);
        var time = machine.getLevel().getGameTime() % 40 + partialTick;
        state.addGeckolibData(PLANT, new Plant(item, Math.sin(time * Math.PI / 20)));
    }

    @Override
    public void postRenderPass(RenderPassInfo<R> pass, SubmitNodeCollector tasks) {
        var plant = pass.getGeckolibData(PLANT);
        if (plant == null) return;

        // Float above the moving tray and keep flat seed sprites visible from every side.
        var pose = pass.poseStack();
        pose.pushPose();
        pose.translate(0.5, (19 + plant.bob()) / 16, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-pass.cameraState().yRot));
        pose.scale(0.55f, 0.55f, 0.55f);
        plant.item().submit(pose, tasks, RenderHelpers.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
    }

    private record Plant(ItemStackRenderState item, double bob) {}
}
