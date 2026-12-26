package rearth.oritech.client.renderers.blocks;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import org.jspecify.annotations.Nullable;
import rearth.oritech.block.entity.generators.ArcaneGeneratorEntity;

import java.util.List;

public class ArcaneGeneratorRenderer<R extends BlockEntityRenderState & GeoRenderState> extends MachineRenderer<ArcaneGeneratorEntity, R> {

    private static final DataTicket<Integer> ACTIVE_CHANNELS = DataTicket.create("arcane_generator_active_channels", Integer.class);
    private static final List<String> PROJECTOR_PULSES = List.of("pulse_sw", "pulse_ne", "pulse_se", "pulse_nw");

    public ArcaneGeneratorRenderer(BlockEntityRendererProvider.Context context) {
        super(context, "models/arcane_generator", true);
    }

    @Override
    public void addRenderData(ArcaneGeneratorEntity entity, @Nullable Void relatedObject, R renderState, float partialTick) {

        super.addRenderData(entity, relatedObject, renderState, partialTick);
        renderState.addGeckolibData(ACTIVE_CHANNELS, entity.getActiveChannels());
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<R> renderPassInfo, BoneSnapshots boneSnapshots) {

        super.adjustModelBonesForRender(renderPassInfo, boneSnapshots);
        var activeChannels = renderPassInfo.getOrDefaultGeckolibData(ACTIVE_CHANNELS, 0);
        // Channels beyond four share the animated projectors.
        for (int i = activeChannels; i < PROJECTOR_PULSES.size(); i++) {
            boneSnapshots.ifPresent(PROJECTOR_PULSES.get(i), snapshot -> snapshot.skipRender(true));
        }
    }
}
