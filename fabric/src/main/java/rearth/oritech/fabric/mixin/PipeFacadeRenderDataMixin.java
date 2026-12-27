package rearth.oritech.fabric.mixin;

import net.fabricmc.fabric.api.blockview.v2.RenderDataBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;

@Mixin(PipeFacadeBlockEntity.class)
abstract class PipeFacadeRenderDataMixin implements RenderDataBlockEntity {

    @Override
    public @Nullable Object getRenderData() {
        return ((PipeFacadeBlockEntity) (Object) this).getFacadeMaterial();
    }
}
