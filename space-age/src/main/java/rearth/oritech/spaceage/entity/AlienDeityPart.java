package rearth.oritech.spaceage.entity;

import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.block.robot_arm.ActionCardItem;

final class AlienDeityPart extends PartEntity<AlienDeityEntity> {

    AlienDeityPart(AlienDeityEntity parent) {

        super(parent);
    }

    void place(AABB box) {

        setOldPosAndRot();
        var center = box.getCenter();
        setPos(center.x, box.minY, center.z);
        setBoundingBox(box);
        if (getParent().tickCount <= 1) setOldPosAndRot();
    }

    @Override
    public boolean isPickable() {

        return getParent().isAlive();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {

        return getParent().damage(level, source, damage, this == getParent().getParts()[AlienDeityEntity.EYE_PART]);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {

        var stack = player.getItemInHand(hand);
        var behavior = getParent().behavior;
        if (stack.is(ItemContent.PROMETHEUM_INGOT.get()) && behavior.restTicks == 0) {
            if (level() instanceof ServerLevel server) {
                stack.consume(1, player);
                behavior.feed(server, player);
            }
            return InteractionResult.SUCCESS;
        }
        return ActionCardItem.target(player, hand, getParent());
    }

    @Override
    public boolean is(Entity other) {

        return this == other || getParent() == other;
    }

    @Override
    public boolean shouldBeSaved() {

        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
    }
}
