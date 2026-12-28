package rearth.oritech.spaceage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rearth.oritech.spaceage.block.basic.StellarLighting;

@Mixin(BlockLightEngine.class)
abstract class BlockLightEngineMixin {

    // Keep vanilla's section-enabled check and allow mods that replace the light engine to skip this hook.
    @WrapOperation(method = "getEmission", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getLightEmission(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int oritechSpaceAge$emission(BlockState state, BlockGetter level, BlockPos pos, Operation<Integer> original) {

        // This runs during propagation. Only consult the cache here and preserve stronger light from the block itself.
        int emission = original.call(state, level, pos);
        if (level instanceof Level world) return Math.max(emission, StellarLighting.get(world).emission(pos));
        return emission;
    }
}
