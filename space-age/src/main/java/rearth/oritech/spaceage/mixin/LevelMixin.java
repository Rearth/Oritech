package rearth.oritech.spaceage.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rearth.oritech.spaceage.block.basic.StellarLighting;

@Mixin(Level.class)
abstract class LevelMixin implements StellarLighting.Access {

    @Unique
    private final StellarLighting oritechSpaceAge$lighting = new StellarLighting();

    @Override
    public StellarLighting oritechSpaceAge$stellarLighting() {

        return oritechSpaceAge$lighting;
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void oritechSpaceAge$surfaceChanged(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {

        oritechSpaceAge$lighting.blockChanged(pos, before, after);
    }
}
