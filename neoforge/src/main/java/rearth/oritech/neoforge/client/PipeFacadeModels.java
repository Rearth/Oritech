package rearth.oritech.neoforge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.Oritech;
import rearth.oritech.client.other.PipeFacadeQuads;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.data.ModelProperty;

@EventBusSubscriber(modid = Oritech.MOD_ID, value = Dist.CLIENT)
public final class PipeFacadeModels {
    public static final ModelProperty<BlockState> MATERIAL = new ModelProperty<>();

    private PipeFacadeModels() {}

    @SubscribeEvent
    public static void wrapModels(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((id, model) -> PipeFacadeQuads.isFramedModel(id) ? new FramedPipeModel(model) : model);
    }

    @SubscribeEvent
    public static void registerColors(RegisterColorHandlersEvent.Block event) {
        event.register((state, world, pos, tint) -> {
            if (world == null || pos == null) {
                return -1;
            }
            var material = world.getModelData(pos).get(MATERIAL);
            return material == null ? -1 : Minecraft.getInstance().getBlockColors().getColor(material, world, pos, tint);
        }, PipeFacadeQuads.framedBlocks());
    }
}
