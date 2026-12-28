package rearth.oritech.spaceage.block.basic;

import com.geckolib.animatable.GeoBlockEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;

public final class StellarCoreBlockEntity extends BlockEntity implements GeoBlockEntity {

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public StellarCoreBlockEntity(BlockPos pos, BlockState state) {

        super(SpaceAgeBlockEntities.STELLAR_CORE.get(), pos, state);
    }

    @Override
    public void onLoad() {

        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getValue(BlockStateProperties.LIT))
            StellarLighting.get(server).add(worldPosition);
    }

    @Override
    public void setRemoved() {

        if (level instanceof ServerLevel server) StellarLighting.get(server).remove(worldPosition);
        super.setRemoved();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("idle", 0, state -> state.setAndContinue(IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }
}
