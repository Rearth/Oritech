package rearth.oritech.neoforge.mixin;

import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;
import rearth.oritech.neoforge.client.PipeFacadeModels;

@Mixin(PipeFacadeBlockEntity.class)
abstract class PipeFacadeModelDataMixin {

    public ModelData getModelData() {
        var material = ((PipeFacadeBlockEntity) (Object) this).getFacadeMaterial();
        return material == null ? ModelData.EMPTY : ModelData.builder().with(PipeFacadeModels.MATERIAL, material).build();
    }

    @Inject(method = "onFacadeUpdated", at = @At("HEAD"), remap = false)
    private void oritech$refreshModelData(CallbackInfo ci) {
        ((PipeFacadeBlockEntity) (Object) this).requestModelDataUpdate();
    }
}
