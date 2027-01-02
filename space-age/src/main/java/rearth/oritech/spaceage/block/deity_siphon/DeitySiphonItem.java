package rearth.oritech.spaceage.block.deity_siphon;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.TooltipProvider;
import net.minecraft.world.level.block.Block;
import rearth.oritech.block.base.entity.MachineBlockEntity;
import rearth.oritech.spaceage.OritechSpaceAge;

import java.util.function.Consumer;

public final class DeitySiphonItem extends BlockItem implements GeoItem {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public DeitySiphonItem(Block block, Properties properties) {

        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {

        super.appendHoverText(stack, context, display, lines, flag);
        if (getBlock() instanceof TooltipProvider provider) provider.addToTooltip(context, lines, flag, stack);
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {

        consumer.accept(new GeoRenderProvider() {
            private GeoItemRenderer<DeitySiphonItem> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {

                if (renderer == null) renderer = new GeoItemRenderer<>(new Model());
                return renderer;
            }
        });
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("machine", 0, state -> state.setAndContinue(MachineBlockEntity.IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }

    private static final class Model extends GeoModel<DeitySiphonItem> {

        @Override
        public Identifier getModelResource(GeoRenderState state) {
            return OritechSpaceAge.id("deity_siphon");
        }

        @Override
        public Identifier getTextureResource(GeoRenderState state) {
            return OritechSpaceAge.id("textures/models/deity_siphon.png");
        }

        @Override
        public Identifier getAnimationResource(DeitySiphonItem item) {
            return OritechSpaceAge.id("deity_siphon");
        }
    }
}
