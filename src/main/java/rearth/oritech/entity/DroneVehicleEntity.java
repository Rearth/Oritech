package rearth.oritech.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.PlayState;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import rearth.oritech.client.init.ParticleContent;
import rearth.oritech.init.ItemContent;

/**
 * A rideable drone that uses vanilla vehicle tracking and settles just above the floor when left idle.
 */
public final class DroneVehicleEntity extends VehicleEntity implements GeoEntity {

    private static final RawAnimation FLY = RawAnimation.begin().thenLoop("fly");
    private static final double FLIGHT_SPEED = .54;
    private static final double VERTICAL_SPEED = .36;
    private static final double IDLE_SPEED = .14;
    private static final double HOVER_HEIGHT = 1;
    private static final double GROUND_SEARCH_DEPTH = 6;
    private static final int GROUND_CHECK_INTERVAL = 20;

    private final AnimatableInstanceCache animationCache = GeckoLibUtil.createInstanceCache(this);
    private final InterpolationHandler interpolation = new InterpolationHandler(this);
    private Input flightInput = Input.EMPTY;
    private double hoverY;
    private int nextGroundCheck;
    private float previousBank;
    private float bank;

    public DroneVehicleEntity(EntityType<?> type, Level level) {

        super(type, level);
        blocksBuilding = true;
    }

    @Override
    public void tick() {

        super.tick();
        if (getHurtTime() > 0) setHurtTime(getHurtTime() - 1);
        if (getDamage() > 0) setDamage(Math.max(0, getDamage() - 1));

        var oldPosition = position();
        var oldYaw = getYRot();
        interpolation.interpolate();
        // Vanilla gives the pilot's client control in flight and the server control after dismount.
        if (isLocalInstanceAuthoritative()) {
            var pilot = getControllingPassenger();
            if (pilot != null) {
                fly(pilot);
            } else {
                hover();
            }
        } else {
            setDeltaMovement(Vec3.ZERO);
            nextGroundCheck = 0; // Reacquire the floor when the pilot dismounts.
        }
        applyEffectsFromBlocks();

        if (!level().isClientSide()) return;

        // Use the movement seen by each client so observers see the drone bank too.
        var left = Vec3.directionFromRotation(0, getYRot() - 90);
        var sideways = position().subtract(oldPosition).dot(left) / FLIGHT_SPEED;
        var turn = Mth.wrapDegrees(getYRot() - oldYaw);
        previousBank = bank;
        bank = Mth.lerp(.28f, bank, (float) Mth.clamp(turn * 1.4 - sideways * 12, -25, 25));
        var piloted = isVehicle();
        var particleInterval = piloted ? 3 : 20;
        if (rotorsActive() && (tickCount + getId()) % particleInterval == 0) emitRotorWash(left, piloted);
    }

    private void hover() {

        if (tickCount >= nextGroundCheck) {
            // Sample below the whole hull so slabs and ledges count as floor.
            var clearance = getAvailableSpaceBelow(GROUND_SEARCH_DEPTH);
            hoverY = clearance < GROUND_SEARCH_DEPTH ? getY() - clearance + HOVER_HEIGHT : Double.NEGATIVE_INFINITY;
            nextGroundCheck = tickCount + GROUND_CHECK_INTERVAL;
        }

        setXRot(Mth.lerp(.2f, getXRot(), 0));
        moveTowards(new Vec3(0, Mth.clamp((hoverY - getY()) * .25, -IDLE_SPEED, IDLE_SPEED), 0));
    }

    private void fly(Player pilot) {

        var input = flightInput;
        flightInput = Input.EMPTY;
        var yawDifference = Mth.wrapDegrees(pilot.getYRot() - getYRot());
        setYRot(getYRot() + Mth.clamp(yawDifference * .2f, -14, 14));

        // Flatten the flight path near the horizon so small changes in aim give finer altitude control.
        var playerLook = pilot.getLookAngle();
        var verticalAim = Math.copySign(Math.pow(Math.abs(playerLook.y), 1.3), playerLook.y);
        playerLook = new Vec3(playerLook.x, verticalAim, playerLook.z);

        // Forward and reverse follow the pilot's look angle. Strafe and lift keep their own axes.
        var left = Vec3.directionFromRotation(0, pilot.getYRot() - 90);
        var forward = (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0);
        var strafe = (input.left() ? 1 : 0) - (input.right() ? 1 : 0);
        var lift = (input.jump() ? 1 : 0) - (input.sprint() ? 1 : 0);
        var travel = playerLook.scale(forward).add(left.scale(strafe)).normalize().scale(FLIGHT_SPEED);
        moveTowards(travel.add(0, lift * VERTICAL_SPEED, 0));

        var nose = Vec3.directionFromRotation(0, getYRot());
        var velocity = getDeltaMovement();
        // Tip into horizontal motion and lift the nose when climbing.
        var pitch = (float) ((velocity.dot(nose) * 16 - velocity.y * 24) / FLIGHT_SPEED);
        setXRot(Mth.lerp(.25f, getXRot(), Mth.clamp(pitch, -30, 30)));
    }

    private void moveTowards(Vec3 targetVelocity) {

        var velocity = getDeltaMovement().lerp(targetVelocity, .18);
        setDeltaMovement(velocity.lengthSqr() < 1e-6 ? Vec3.ZERO : velocity);
        move(MoverType.SELF, getDeltaMovement());
        if (verticalCollision) setDeltaMovement(getDeltaMovement().multiply(1, 0, 1));
    }

    private void emitRotorWash(Vec3 left, boolean stirDust) {

        var center = position().add(0, .22, 0);
        for (var side = -1; side <= 1; side += 2) {
            var origin = center.add(left.scale(side * .73));
            ParticleContent.addParticle(level(), ParticleTypes.CLOUD, origin.x, origin.y, origin.z,
                    left.x * side * .06, -.15, left.z * side * .06);
        }

        // A parked drone gives off the occasional rotor puff without kicking up dust.
        if (!stirDust) return;
        var ground = level().clip(new ClipContext(center, center.add(0, -3.25, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (ground.getType() == HitResult.Type.MISS) return;

        var surface = ground.getLocation();
        var proximity = 1 - center.distanceTo(surface) / 3.25;
        var dust = new BlockParticleOption(ParticleTypes.BLOCK, level().getBlockState(ground.getBlockPos()));
        for (var i = 0; i < 1 + proximity * 3; i++) {
            var angle = random.nextDouble() * Math.TAU;
            var x = Math.cos(angle);
            var z = Math.sin(angle);
            ParticleContent.addParticle(level(), i == 0 ? ParticleTypes.CLOUD : dust, surface.x + x * .7, surface.y + .1,
                    surface.z + z * .7, x * .16, .04, z * .16);
        }
    }

    public void setFlightInput(Input input) {

        flightInput = input;
    }

    private boolean rotorsActive() {

        return isVehicle() || !onGround();
    }

    public float getBank(float partialTick) {

        return Mth.lerp(partialTick, previousBank, bank);
    }

    @Override
    public InterpolationHandler getInterpolation() {

        return interpolation;
    }

    @Override
    public @Nullable Player getControllingPassenger() {

        return getFirstPassenger() instanceof Player player ? player : null;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {

        return passenger instanceof Player && super.canAddPassenger(passenger);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {

        if (player.isSecondaryUseActive() || isVehicle() || player.isPassenger()) return InteractionResult.PASS;
        return level().isClientSide() || player.startRiding(this) ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    @Override
    public boolean isFlyingVehicle() {

        // Hovering is valid even on servers with allow-flight disabled.
        return true;
    }

    @Override
    public boolean isPickable() {

        return !isRemoved();
    }

    @Override
    public boolean canBeCollidedWith(@Nullable Entity other) {

        return other == null || !isPassengerOfSameVehicle(other);
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource source) {

        return false;
    }

    @Override
    protected Item getDropItem() {

        return ItemContent.DRONE_VEHICLE.get();
    }

    @Override
    public ItemStack getPickResult() {

        return new ItemStack(getDropItem());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("rotors", state -> rotorsActive() ? state.setAndContinue(FLY) : PlayState.STOP));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return animationCache;
    }
}
