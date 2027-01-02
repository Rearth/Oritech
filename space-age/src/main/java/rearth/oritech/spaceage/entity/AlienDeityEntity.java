package rearth.oritech.spaceage.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import org.joml.Vector3fc;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ComponentContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.spaceage.client.alien_deity.AlienDeitySound;
import rearth.oritech.spaceage.entity.AlienDeityBehavior.State;
import rearth.oritech.spaceage.entity.AlienDeityPose.Leg;
import rearth.oritech.spaceage.entity.AlienDeityPose.Limb;
import rearth.oritech.spaceage.entity.AlienDeityPose.Tilt;
import rearth.oritech.spaceage.init.SpaceAgeSounds;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class AlienDeityEntity extends PathfinderMob implements GeoEntity {

    // One box per slice keeps hits close to the mesh on diagonal segments.
    static final int EYE_PART = 3;
    private static final EntityDataAccessor<Integer> SUBJECT = data(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CONSUMPTION = data(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> STRAIN = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TENSION = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> MOOD = data(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> REACH = data(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Vector3fc> BEAM = data(EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Boolean> FIRING = data(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Vector3fc> OFFSET = data(EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3fc> LOOK = data(EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Float> YAW = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LIFT = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PITCH = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ROLL = data(EntityDataSerializers.FLOAT);
    private static final List<EntityDataAccessor<Vector3fc>> FEET = Arrays.stream(Limb.values())
            .map(limb -> data(EntityDataSerializers.VECTOR3)).toList();
    private static final List<EntityDataAccessor<Float>> CURL = Arrays.stream(Limb.values())
            .map(limb -> data(EntityDataSerializers.FLOAT)).toList();
    private static final Mood[] PALETTE = Mood.values();

    private static final RawAnimation INVESTIGATE = RawAnimation.begin().thenLoop("investigate");
    private static final RawAnimation CONSUME = RawAnimation.begin().thenLoop("consume");
    private static final RawAnimation BEAM_ANIMATION = RawAnimation.begin().thenLoop("beam");
    private static final RawAnimation REST = RawAnimation.begin().thenLoop("rest");
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final int BODY_PARTS = 4;
    private static final int[] SLICES = {3, 4, 5, 4};
    private static final double[] RADII = {.72, .65, .82, .42};
    public final AlienDeityRestraint restraint = new AlienDeityRestraint(this);
    final AlienDeityBehavior behavior = new AlienDeityBehavior(this);
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final AlienDeityPart[] parts = new AlienDeityPart[BODY_PARTS + FEET.size() * Arrays.stream(SLICES).sum()];
    private final AlienDeityFoot[] feet = new AlienDeityFoot[FEET.size()];
    private int nextStep;
    private int firstPair;
    private double supportHeight;
    private float requestedYaw = Float.NaN;
    private Frame previous;
    private Frame current;

    public AlienDeityEntity(EntityType<? extends AlienDeityEntity> type, Level level) {

        super(type, level);
        setPersistenceRequired();
        Arrays.setAll(parts, i -> new AlienDeityPart(this));
        Arrays.setAll(feet, i -> new AlienDeityFoot());
        current = readFrame();
        previous = current;

        // Reserve consecutive IDs as on the vanilla dragon, including on client re-spawn.
        setId(ENTITY_COUNTER.getAndAdd(parts.length + 1) + 1);
    }

    public static AttributeSupplier.Builder attributes() {

        return createMobAttributes().add(Attributes.MAX_HEALTH, 300).add(Attributes.MOVEMENT_SPEED, .09)
                .add(Attributes.STEP_HEIGHT, 1.5).add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    private static <T> EntityDataAccessor<T> data(EntityDataSerializer<T> serializer) {

        return SynchedEntityData.defineId(AlienDeityEntity.class, serializer);
    }

    // Minecraft faces +Z at yaw zero, the authored rig faces -Z.
    private static float modelAngle(float yaw) {

        return (180 - yaw) * Mth.DEG_TO_RAD;
    }

    // Fill missing corners at mean height so dangling feet don't tip the torso.
    private static double fillUnsupported(Vec3[] supports) {

        double height = 0;
        var contacts = 0;
        for (var support : supports) {
            if (support == null) continue;
            height += support.y;
            contacts++;
        }

        var mean = height / Math.max(1, contacts);
        for (var limb : Limb.values()) {
            var i = limb.ordinal();
            if (supports[i] == null) supports[i] = limb.rest.add(0, mean, 0);
        }
        return mean;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {

        super.defineSynchedData(builder);
        builder.define(SUBJECT, -1);
        builder.define(CONSUMPTION, 0);
        builder.define(STRAIN, 0f);
        builder.define(TENSION, 0f);
        builder.define(MOOD, 0);
        builder.define(REACH, -1);
        builder.define(BEAM, Vec3.ZERO.toVector3f());
        builder.define(FIRING, false);
        builder.define(OFFSET, Vec3.ZERO.toVector3f());
        builder.define(LOOK, Vec3.ZERO.toVector3f());
        builder.define(YAW, 0f);
        builder.define(LIFT, 0f);
        builder.define(PITCH, 0f);
        builder.define(ROLL, 0f);
        for (var data : CURL) builder.define(data, 0f);
        for (var limb : Limb.values()) builder.define(FEET.get(limb.ordinal()), limb.rest.toVector3f());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {

        super.onSyncedDataUpdated(accessor);
        if (MOOD.equals(accessor) && level().isClientSide()) AlienDeitySound.moodChanged(this);
    }

    @Override
    protected SoundEvent getAmbientSound() {

        return behavior.fighting() || behavior.state == State.CONSUME ? null : SpaceAgeSounds.DEITY_IDLE.value();
    }

    @Override
    public int getAmbientSoundInterval() {

        return 200;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {

        return SpaceAgeSounds.DEITY_HURT.value();
    }

    @Override
    protected SoundEvent getDeathSound() {

        return SpaceAgeSounds.DEITY_DEATH.value();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {

        // The feet play their own steps when they land.
    }

    @Override
    public void tick() {

        super.tick();
        if (level() instanceof ServerLevel server) walk(server);

        previous = current;
        current = readFrame();
        updateParts(pose(1));
    }

    private Frame readFrame() {

        var contacts = new Vec3[FEET.size()];
        var curl = new float[FEET.size()];
        for (int i = 0; i < contacts.length; i++) {
            contacts[i] = new Vec3(entityData.get(FEET.get(i)));
            curl[i] = entityData.get(CURL.get(i));
        }

        var tilt = new Tilt(entityData.get(PITCH), entityData.get(ROLL));
        return new Frame(entityData.get(YAW), entityData.get(LIFT), tilt, new Vec3(entityData.get(OFFSET)),
                new Vec3(entityData.get(LOOK)), beam(), contacts, curl);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {

        super.customServerAiStep(level);
        restraint.tick();
        behavior.tick(level);
    }

    @Override
    public void travel(Vec3 input) {

        var arms = restraint.count();
        if (arms >= 2) {
            var pull = restraint.pull();
            if (pull.lengthSqr() > 1e-8) move(MoverType.SELF, pull);
        }

        if (arms >= AlienDeityRestraint.REQUIRED_GRIPS) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        super.travel(input.scale(1 - (double) arms / AlienDeityRestraint.REQUIRED_GRIPS));
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {

        super.addAdditionalSaveData(output);
        output.putInt("RestTicks", behavior.restTicks);
        output.putInt("HumanFriendliness", behavior.friendliness);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {

        super.readAdditionalSaveData(input);
        setPersistenceRequired();
        behavior.restTicks = input.getIntOr("RestTicks", 0);
        if (behavior.restTicks > 0) behavior.crouch = -8.2f;
        behavior.friendliness = Mth.clamp(input.getIntOr("HumanFriendliness", 50), 0, 100);
    }

    @Override
    public boolean hurtServer(ServerLevel server, DamageSource source, float damage) {

        return damage(server, source, damage, false);
    }

    boolean damage(ServerLevel server, DamageSource source, float damage, boolean eye) {

        var hurt = super.hurtServer(server, source, damage);
        // Eye hits interrupt the beam even during damage immunity.
        if (hurt || eye && behavior.state == State.BEAM) {
            var attacker = source.getEntity();
            var origin = attacker == null ? source.getSourcePosition() : attacker.position();
            behavior.hit(attacker instanceof LivingEntity living ? living : null, origin, eye);
        }
        return hurt;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel server, DamageSource source, boolean killedByPlayer) {

        super.dropCustomDeathLoot(server, source, killedByPlayer);

        var capacity = OritechConfig.portableTankCapacityBuckets.get() * FluidType.BUCKET_VOLUME;
        var fluid = new FluidStack(FluidContent.STILL_STRANGE_MATTER.get(), capacity);
        var tank = new ItemStack(BlockContent.PORTABLE_TANK.get());
        tank.set(ComponentContent.STORED_FLUID, SimpleFluidContent.copyOf(fluid));
        tank.set(DataComponents.MAX_STACK_SIZE, 1);
        spawnAtLocation(server, tank);
    }

    public int friendliness() {

        return behavior.friendliness;
    }

    void consuming(int id) {

        entityData.set(SUBJECT, id);
        consumptionProgress(0);
    }

    void consumptionProgress(int age) {

        entityData.set(CONSUMPTION, age);
    }

    public float consumptionProgress() {

        return entityData.get(CONSUMPTION) / (float) AlienDeityBehavior.CONSUME_TICKS;
    }

    public int subjectId() {

        return entityData.get(SUBJECT);
    }

    public float strain() {

        return entityData.get(STRAIN);
    }

    void strain(float value) {

        entityData.set(STRAIN, value);
    }

    /**
     * How close the chains are to snapping, from 0 to 1.
     */
    public float tension() {

        return entityData.get(TENSION);
    }

    void tension(float value) {

        entityData.set(TENSION, value);
    }

    public Mood mood() {

        return PALETTE[entityData.get(MOOD)];
    }

    void mood(Mood mood) {

        entityData.set(MOOD, mood.ordinal());
    }

    public Vec3 beam() {

        return new Vec3(entityData.get(BEAM));
    }

    public Vec3 beam(float partial) {

        if (current.beam.lengthSqr() == 0 || previous.beam.lengthSqr() == 0) return current.beam;
        return previous.beam.lerp(current.beam, partial);
    }

    public boolean firing() {

        return entityData.get(FIRING);
    }

    void beam(Vec3 end, boolean firing) {

        entityData.set(BEAM, (end == null ? Vec3.ZERO : end.subtract(position())).toVector3f());
        entityData.set(FIRING, firing);
    }

    float angle() {

        return modelAngle(current.yaw);
    }

    Vec3 forward() {

        return new Vec3(0, 0, -1).yRot(angle());
    }

    boolean face(Vec3 point, float speed) {

        var delta = point.subtract(position());
        var desired = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        requestedYaw = Mth.approachDegrees(current.yaw, desired, speed);
        return Math.abs(Mth.wrapDegrees(desired - current.yaw)) < 6;
    }

    Vec3 center() {

        return position().add(current.offset).add(AlienDeityPose.CENTER).add(0, current.lift, 0);
    }

    // Armor anchors and the eye share the mantle's pivot and rotation order.
    Vec3 surface(Vec3 anchor, float partial) {

        var tilt = previous.tilt.lerp(current.tilt, partial);
        var head = previous.look.lerp(current.look, partial);
        var yaw = Mth.rotLerp(partial, previous.yaw, current.yaw);
        var lift = Mth.lerp(partial, previous.lift, current.lift);
        var origin = getPosition(partial).add(previous.offset.lerp(current.offset, partial)).add(0, lift, 0);
        var local = anchor.xRot((float) -head.x).yRot((float) head.y);
        return origin.add(tilt.apply(AlienDeityPose.CENTER.add(local)).yRot(modelAngle(yaw)));
    }

    public Vec3 eye(float partial) {

        return surface(new Vec3(0, 0, -37 / 16d), partial);
    }

    Vec3 eye() {

        return eye(1);
    }

    private void walk(ServerLevel server) {

        var yaw = nextYaw();
        requestedYaw = Float.NaN;
        var angle = modelAngle(yaw);
        var reach = behavior.reaching();
        entityData.set(YAW, yaw);
        entityData.set(OFFSET, behavior.recoil.toVector3f());
        entityData.set(REACH, reach);

        var supports = advanceFeet(server, angle, reach);
        var meanHeight = fillUnsupported(supports);
        var terrain = Tilt.terrain(supports);
        var desired = new Tilt(terrain.pitch() + behavior.lean, terrain.roll() + behavior.roll);
        var tilt = current.tilt.lerp(desired, behavior.state == State.SLAM ? .38f : .16f);
        var lift = bodyLift(supports, meanHeight, tilt, reach);

        entityData.set(PITCH, tilt.pitch());
        entityData.set(ROLL, tilt.roll());
        entityData.set(LIFT, lift);
        entityData.set(LOOK, current.look.lerp(aim(angle, lift, tilt), .26).toVector3f());
    }

    private float nextYaw() {

        // Held and stunned override both explicit gaze and navigation.
        if (behavior.state == State.RESTING || behavior.state == State.HELD || behavior.state == State.STUN)
            return current.yaw;
        if (!Float.isNaN(requestedYaw)) return requestedYaw;
        if (tickCount == 1) return getYRot();
        return Mth.approachDegrees(current.yaw, getYRot(), behavior.fighting() ? 4 : .55f);
    }

    private Vec3[] advanceFeet(ServerLevel server, float angle, int reach) {

        var swingTicks = behavior.fighting() ? 6 : AlienDeityFoot.SWING_TICKS;
        var supports = new Vec3[feet.length];
        var movingPair = -1;

        // Alternate diagonals so a tight turn can't starve the trailing pair.
        var limbs = Limb.values();
        for (int index = 0; index < limbs.length; index++) {
            var i = (index + 2 * firstPair) % limbs.length;
            var limb = limbs[i];
            var foot = feet[i];
            var home = position().add(limb.rest.yRot(angle));
            var search = new AlienDeityFooting(limb, position(), angle, current.lift, current.tilt, this::probe, neighbors(i));

            var canStep = behavior.state != State.RESTING && reach != i && tickCount >= nextStep && (movingPair == -1 || movingPair == i / 2);
            var planted = foot.advance(home, canStep, search, swingTicks);
            if (reach == i) planted = behavior.reach(planted);
            if (foot.lifting()) movingPair = i / 2;
            if (foot.stepSurface != null) {
                kickUpDust(server, foot.stepSurface, foot.lifting() ? 4 : 7);
                if (!foot.lifting()) stepSound(server, foot.stepSurface.getLocation());
            }

            entityData.set(FEET.get(i), planted.subtract(position()).yRot(-angle).toVector3f());
            entityData.set(CURL.get(i), foot.curl);

            // A prodding or striking leg carries no body weight.
            if (foot.support != null && reach != i) supports[i] = foot.support.subtract(position()).yRot(-angle);
        }

        if (movingPair != -1) {
            nextStep = tickCount + swingTicks;
            firstPair = 1 - movingPair;
        }
        return supports;
    }

    private void stepSound(ServerLevel server, Vec3 point) {

        if (isSilent()) return;
        server.playSound(null, point.x, point.y, point.z, SpaceAgeSounds.DEITY_STEP, getSoundSource(), 1, .9f + random.nextFloat() * .2f);
    }

    private Vec3[] neighbors(int index) {

        var targets = new Vec3[feet.length];
        for (int i = 0; i < feet.length; i++) {
            if (i != index) targets[i] = feet[i].destination();
        }
        return targets;
    }

    private float bodyLift(Vec3[] supports, double meanHeight, Tilt tilt, int reach) {

        double maxLift = 4;
        double correction = 0;
        var compressed = 0;
        var stretched = 0;
        for (var limb : Limb.values()) {
            var i = limb.ordinal();
            if (feet[i].support == null || i == reach) continue;
            var hip = tilt.apply(limb.hip);
            maxLift = Math.min(maxLift, Leg.maxLift(hip, supports[i], feet[i].curl));

            // Measure at the uncorrected height so adjusting it cannot toggle
            // compression on and off every tick.
            var span = hip.add(0, meanHeight, 0).distanceTo(supports[i]);
            if (span < 11) compressed++;
            if (span > 16) stretched++;
        }

        if (compressed >= 2) correction += 1.5;
        if (stretched >= 2) correction -= 1.5;
        var desired = Math.min(meanHeight + correction, maxLift - .25);
        supportHeight += (Mth.clamp(desired, -5, 4) - supportHeight) * .15;

        if (behavior.state == State.RESTING)
            return behavior.crouch + .085f * (float) Math.sin(tickCount * Math.PI / 140);
        var breathing = .16 * Math.sin(tickCount * Math.PI / 80);
        var base = behavior.state == State.STUN ? 0 : supportHeight;
        return (float) Math.max(-10, Math.min(maxLift, base + breathing + behavior.crouch));
    }

    // Aim in the tilted torso frame while the slower feet catch up.
    private Vec3 aim(float angle, float lift, Tilt tilt) {

        if (behavior.gaze == null) return Vec3.ZERO;

        var local = behavior.gaze.subtract(position()).subtract(behavior.recoil).subtract(0, lift, 0).yRot(-angle);
        var delta = tilt.undo(local).subtract(AlienDeityPose.CENTER);
        var pitch = Mth.clamp(Math.atan2(delta.y, delta.horizontalDistance()), -1.08, 1.08);
        var yaw = Mth.clamp(Math.atan2(-delta.x, -delta.z), -.65, .65);
        return new Vec3(pitch, yaw, 0);
    }

    void kickUpDust(ServerLevel server, BlockHitResult hit, int count) {

        var pos = hit.getBlockPos();
        var state = server.getBlockState(pos);
        if (state.getRenderShape() == RenderShape.INVISIBLE) return;

        var dust = new BlockParticleOption(ParticleTypes.BLOCK, state, pos);
        var normal = hit.getDirection().getUnitVec3();
        var point = hit.getLocation().add(normal.scale(.1));
        server.sendParticles(dust, point.x, point.y, point.z, count,
                normal.x == 0 ? .24 : .04, normal.y == 0 ? .24 : .04, normal.z == 0 ? .24 : .04, .09);
    }

    BlockHitResult probe(Vec3 from, Vec3 to) {

        if (!level().hasChunkAt(BlockPos.containing(from)) || !level().hasChunkAt(BlockPos.containing(to))) return null;
        var hit = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.MISS ? null : hit;
    }

    public AlienDeityPose pose(float partial) {

        if (tickCount <= 1) partial = 1;
        var height = Mth.lerp(partial, previous.lift, current.lift);
        var lean = previous.tilt.lerp(current.tilt, partial);
        var rotation = Mth.rotLerp(partial, previous.yaw, current.yaw);
        var shift = previous.offset.lerp(current.offset, partial);
        var look = previous.look.lerp(current.look, partial);

        // Counter the body's recoil so planted feet stay fixed in world space.
        var localShift = shift.yRot(-modelAngle(rotation));
        var reach = entityData.get(REACH);
        var legs = new ArrayList<Leg>(feet.length);
        for (var limb : Limb.values()) {
            var i = limb.ordinal();
            var foot = previous.feet[i].lerp(current.feet[i], partial).subtract(localShift);
            var curl = Mth.lerp(partial, previous.curl[i], current.curl[i]);
            legs.add(Leg.solve(limb, foot, height, lean, curl, reach == i));
        }
        return new AlienDeityPose(rotation, height, lean, shift, look, legs);
    }

    private void updateParts(AlienDeityPose pose) {

        var origin = position().add(pose.offset());
        var angle = modelAngle(pose.yaw());
        var center = origin.add(AlienDeityPose.CENTER).add(0, pose.lift(), 0);
        var up = pose.tilt().apply(AlienDeityPose.CENTER.add(0, 1, 0)).subtract(AlienDeityPose.CENTER).yRot(angle);
        parts[0].place(AABB.ofSize(center, 7.5, 5, 7.5));
        parts[1].place(AABB.ofSize(center.add(up.scale(3.25)), 5, 2, 5));
        parts[2].place(AABB.ofSize(center.add(up.scale(-3.5)), 4.5, 2.75, 4.5));
        parts[EYE_PART].place(AABB.ofSize(eye().add(forward().scale(.45)), 3.9, 3.9, 3.9));

        var index = BODY_PARTS;
        for (var leg : pose.legs()) {
            var joints = leg.joints(pose.lift(), pose.tilt());
            var from = origin.add(joints[0].yRot(angle));
            for (int i = 0; i < SLICES.length; i++) {
                var to = origin.add(joints[i + 1].yRot(angle));
                var a = from;
                for (int slice = 1; slice <= SLICES[i]; slice++) {
                    var b = from.lerp(to, slice / (double) SLICES[i]);
                    parts[index++].place(new AABB(a, b).inflate(RADII[i]));
                    a = b;
                }
                from = to;
            }
        }
    }

    @Override
    public void setId(int id) {

        super.setId(id);
        for (int i = 0; i < parts.length; i++) parts[i].setId(id + i + 1);
    }

    @Override
    public boolean isMultipartEntity() {

        return true;
    }

    @Override
    public AlienDeityPart[] getParts() {

        return parts;
    }

    @Override
    public boolean isPickable() {

        return false;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("body", 5, state -> state.setAndContinue(switch (mood()) {
            case RESTING -> REST;
            case INVESTIGATING -> INVESTIGATE;
            case CONSUMING -> CONSUME;
            case CHARGING, FIRING -> BEAM_ANIMATION;
            default -> IDLE;
        })));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }

    // Palette indices are shared with alien_deity.fsh via vertex alpha.
    public enum Mood {
        NEUTRAL, STUNNED, INVESTIGATING, CONSUMING, ANGRY, HAPPY, CHARGING, FIRING, TEMPTED, RESTING
    }

    // Synced foot contacts drive the same IK solve for rendering and hitboxes.
    private record Frame(float yaw, float lift, Tilt tilt, Vec3 offset, Vec3 look, Vec3 beam, Vec3[] feet,
                         float[] curl) {
    }
}
