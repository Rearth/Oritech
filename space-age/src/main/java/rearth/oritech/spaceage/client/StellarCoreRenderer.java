package rearth.oritech.spaceage.client;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoBlockRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.resources.Identifier;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.StellarCoreBlockEntity;

public final class StellarCoreRenderer<R extends BlockEntityRenderState & GeoRenderState> extends GeoBlockRenderer<StellarCoreBlockEntity, R> {

    public StellarCoreRenderer(BlockEntityRendererProvider.Context context) {

        super(context, new Model());
        withRenderLayer(new AutoGlowingGeoLayer<>(this));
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
