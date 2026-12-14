package rearth.oritech.spaceage.client.vacuum_crafter;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoBlockRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.vacuum_crafter.IndustrialProcessorBlockEntity;

public final class IndustrialProcessorRenderer<R extends BlockEntityRenderState & GeoRenderState> extends GeoBlockRenderer<IndustrialProcessorBlockEntity, R> {

    public IndustrialProcessorRenderer(BlockEntityRendererProvider.Context context) {

        super(context, new Model());
    }

    @Override
    public AABB getRenderBoundingBox(IndustrialProcessorBlockEntity processor) {

        return new AABB(processor.getBlockPos()).inflate(1, 0, 1).expandTowards(0, 3, 0);
    }

    private static final class Model extends GeoModel<IndustrialProcessorBlockEntity> {

        @Override
        public Identifier getModelResource(GeoRenderState state) {

            return OritechSpaceAge.id("industrial_vacuum_processor");
        }

        @Override
        public Identifier getTextureResource(GeoRenderState state) {

            return OritechSpaceAge.id("textures/models/industrial_vacuum_processor.png");
        }

        @Override
        public Identifier getAnimationResource(IndustrialProcessorBlockEntity processor) {

            return OritechSpaceAge.id("industrial_vacuum_processor");
        }
    }
}
