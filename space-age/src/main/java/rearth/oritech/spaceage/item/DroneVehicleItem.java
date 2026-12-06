package rearth.oritech.spaceage.item;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.gameevent.GameEvent;
import rearth.oritech.spaceage.client.drone.DroneVehicleModel;
import rearth.oritech.spaceage.entity.DroneVehicleEntity;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;

import java.util.function.Consumer;

public final class DroneVehicleItem extends Item implements GeoItem {

    private final AnimatableInstanceCache animationCache = GeckoLibUtil.createInstanceCache(this);

    public DroneVehicleItem(Properties properties) {

        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {

        var player = context.getPlayer();
        if (player == null || context.getClickedFace() != Direction.UP) return InteractionResult.PASS;

        var level = context.getLevel();
        var drone = SpaceAgeEntityTypes.DRONE_VEHICLE.get().create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (drone == null) return InteractionResult.FAIL;

        drone.snapTo(context.getClickLocation(), player.getYRot(), 0);
        if (!level.getWorldBorder().isWithinBounds(drone.getBoundingBox()) || !level.noCollision(drone)
                || !level.isUnobstructed(drone)) return InteractionResult.FAIL;

        if (level instanceof ServerLevel serverLevel) {
            var stack = context.getItemInHand();
            EntityType.<DroneVehicleEntity>createDefaultStackConfig(serverLevel, stack, player).accept(drone);
            if (!serverLevel.addFreshEntity(drone)) return InteractionResult.FAIL;
            serverLevel.gameEvent(player, GameEvent.ENTITY_PLACE, drone.position());
            stack.consume(1, player);
            player.awardStat(Stats.ITEM_USED.get(this));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {

        consumer.accept(new GeoRenderProvider() {
            private GeoItemRenderer<DroneVehicleItem> renderer;

            @Override
            public GeoItemRenderer<?> getGeoItemRenderer() {

                if (renderer == null) renderer = new GeoItemRenderer<>(new DroneVehicleModel<>());
                return renderer;
            }
        });
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return animationCache;
    }
}
