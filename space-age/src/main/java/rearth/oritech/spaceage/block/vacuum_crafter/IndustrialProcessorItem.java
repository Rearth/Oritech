package rearth.oritech.spaceage.block.vacuum_crafter;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import rearth.oritech.spaceage.OritechSpaceAge;

import java.util.function.Consumer;

public final class IndustrialProcessorItem extends BlockItem implements GeoItem {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public IndustrialProcessorItem(Block block, Properties properties) {

        super(block, properties);
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {

        consumer.accept(new GeoRenderProvider() {
            private GeoItemRenderer<IndustrialProcessorItem> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {

                if (renderer == null) renderer = new GeoItemRenderer<>(new Model());
                return renderer;
            }
        });
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }

    private static final class Model extends GeoModel<IndustrialProcessorItem> {

        @Override
        public Identifier getModelResource(GeoRenderState state) {

            return OritechSpaceAge.id("industrial_vacuum_processor");
        }

        @Override
        public Identifier getTextureResource(GeoRenderState state) {

            return OritechSpaceAge.id("textures/models/industrial_vacuum_processor.png");
        }

        @Override
        public Identifier getAnimationResource(IndustrialProcessorItem item) {

            return OritechSpaceAge.id("industrial_vacuum_processor");
        }
    }
}
