package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.entity.AlienDeityPose.Limb;
import rearth.oritech.spaceage.init.SpaceAgeSounds;

final class AlienDeityCombat {

    static final int BEAM_RANGE = 48;
    static final int CHARGE = 70;
    private static final int SLAM_LOCK = 14;
    private static final int IMPACT = 44;
    private static final double SLAM_RADIUS = 3.5;
    private static final int LOCK = 50;
    private static final int FIRE = 50;
    private static final DustParticleOptions WARNING = new DustParticleOptions(0xFF512B, 1.4f);
    private static final float HARDNESS = 100;

    private final AlienDeityEntity mob;
    int slamReady;
    int beamReady;
    int limb;
    Vec3 landing;
    Vec3 lock;
    private Vec3 end;

    AlienDeityCombat(AlienDeityEntity mob) {

        this.mob = mob;
    }

    int closest(Vec3 aim) {

        var best = Double.MAX_VALUE;
        var choice = 0;
        for (var leg : Limb.values()) {
            var distance = mob.position().add(leg.rest.yRot(mob.angle())).distanceToSqr(aim);
            if (distance < best) {
                best = distance;
                choice = leg.ordinal();
            }
        }
        return choice;
    }

    boolean prepareSlam(Vec3 aim) {

        limb = closest(aim);
        landing = ground(aim);
        if (landing == null) return false;
        slamReady = mob.tickCount + 100;
        return true;
    }

    private Vec3 ground(Vec3 aim) {

        var hit = mob.probe(aim.add(0, 3, 0), aim.add(0, -6, 0));
        if (hit == null || hit.getDirection() != Direction.UP) return null;
        var point = hit.getLocation();
        var hip = mob.surface(Limb.values()[limb].hip.subtract(AlienDeityPose.CENTER), 1);
        return hip.distanceTo(point) < 18.5 ? point : null;
    }

    // Lift away from the striking side, drive down into impact, then recover.
    float weight(int age) {

        if (age < IMPACT - 12) return Math.min(1, age / 22f);
        if (age < IMPACT) return 1 - 2.4f * (age - IMPACT + 12) / 12;
        return -1.4f * Math.max(0, 1 - (age - IMPACT) / 16f);
    }

    Vec3 foot(Vec3 planted, int age) {

        var reach = Mth.clamp(age / 30d, 0, 1);
        var drop = Mth.clamp((age - IMPACT + 8) / 8d, 0, 1);
        var recovery = Mth.clamp((age - IMPACT - 3) / 14d, 0, 1);
        var height = 6 * Math.sin(reach * Math.PI / 2) * (1 - drop * drop) + 2 * Math.sin(recovery * Math.PI);
        return planted.lerp(landing, reach * (1 - recovery)).add(0, height, 0);
    }

    boolean slam(ServerLevel world, int age, Vec3 aim) {

        // Stop tracking before the warning ring appears. Leave time to dodge.
        if (age <= SLAM_LOCK) {
            var next = ground(aim);
            if (next != null) landing = next;
        }
        if (age >= SLAM_LOCK && age < IMPACT && (age - SLAM_LOCK) % 4 == 0) warnSlam(world);

        if (age == IMPACT) {
            var hit = mob.probe(landing.add(0, .4, 0), landing.add(0, -.5, 0));
            if (hit == null) return true;
            impact(world, hit);
        }
        return age >= IMPACT + 17;
    }

    private void warnSlam(ServerLevel world) {

        for (int i = 0; i < 24; i++) {
            var point = landing.add(new Vec3(0, .15, SLAM_RADIUS).yRot(i * Mth.TWO_PI / 24));
            var floor = mob.probe(point.add(0, 2, 0), point.add(0, -2, 0));
            if (floor != null) point = floor.getLocation().add(0, .15, 0);
            world.sendParticles(WARNING, point.x, point.y, point.z, 1, .05, .02, .05, 0);
        }
    }

    private void impact(ServerLevel world, BlockHitResult hit) {

        mob.kickUpDust(world, hit, 100);
        mob.playSound(SpaceAgeSounds.DEITY_SLAM.value(), 1, 1);
        for (int i = 0; i < 32; i++) {
            var out = new Vec3(0, .15, 1).yRot(i * Mth.TWO_PI / 32);
            var p = landing.add(out);
            world.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 0, out.x, .2, out.z, .35);
            var debris = mob.probe(p.add(0, 1, 0), p.add(0, -1, 0));
            if (debris != null) mob.kickUpDust(world, debris, 5);
        }

        var diameter = SLAM_RADIUS * 2;
        for (var target : world.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(landing, diameter, diameter, diameter))) {
            if (target == mob || target.getBoundingBox().distanceToSqr(landing) > SLAM_RADIUS * SLAM_RADIUS) continue;
            if (target.hurtServer(world, mob.damageSources().mobAttack(mob), 30))
                target.knockback(1.6, landing.x - target.getX(), landing.z - target.getZ());
        }
    }

    void beginBeam() {

        lock = null;
        beamReady = mob.tickCount + 240;
        mob.playSound(SoundEvents.BEACON_ACTIVATE, 2, .65f);
    }

    private Vec3 rayEnd(ServerLevel world, Vec3 eye) {

        // A distant unloaded chunk must not hide a nearby wall from the raycast.
        var direction = lock.subtract(eye).normalize();
        for (int i = 1; i <= BEAM_RANGE; i++) {
            if (!world.hasChunkAt(BlockPos.containing(eye.add(direction.scale(i)))))
                return eye.add(direction.scale(i - 1));
        }
        return eye.add(direction.scale(BEAM_RANGE));
    }

    boolean beam(ServerLevel world, int age, Vec3 aim) {

        var eye = mob.eye();
        // Smooth the tracking phase, then lock a world point through charge and fire.
        if (age <= LOCK) lock = lock == null ? aim : lock.lerp(aim, .42);
        mob.face(lock, 4);

        if (age <= CHARGE) {
            var delta = lock.subtract(eye);
            var ray = delta.length() > BEAM_RANGE ? eye.add(delta.normalize().scale(BEAM_RANGE)) : lock;
            var hit = mob.probe(eye, ray);
            mob.beam(hit == null ? ray : hit.getLocation(), false);
            return false;
        }

        // Bore once. New obstructions can still stop later damage pulses.
        if (age == CHARGE + 1) {
            end = bore(world, eye, rayEnd(world, eye));
            mob.playSound(SoundEvents.WARDEN_SONIC_BOOM, 3, .75f);
        }
        var hit = mob.probe(eye, end);
        var stop = hit == null ? end : hit.getLocation();
        mob.beam(stop, true);
        if ((age - CHARGE - 1) % 12 == 0) damageBeam(world, eye, stop);
        return age >= CHARGE + FIRE;
    }

    private void damageBeam(ServerLevel world, Vec3 eye, Vec3 stop) {

        for (var target : world.getEntitiesOfClass(LivingEntity.class, new AABB(eye, stop).inflate(.65))) {
            if (target == mob) continue;
            var box = target.getBoundingBox().inflate(.65);
            if (box.contains(eye) || box.clip(eye, stop).isPresent())
                target.hurtServer(world, mob.damageSources().mobProjectile(mob, mob), 8);
        }
    }

    // A pierced egg fractures across the height of the creature. Never widen a combat shot.
    boolean openShell(ServerLevel world, Direction direction) {

        if (!mob.behavior.terrain.canChange(world)) return false;
        var origin = mob.blockPosition();
        var from = mob.position().add(0, 1.5, 0);
        var lining = mob.probe(from, from.add(direction.getUnitVec3().scale(10)));
        if (lining == null || !world.getBlockState(lining.getBlockPos()).is(Blocks.CALCITE)) return false;
        var opened = false;
        for (var y = 0; y < mob.getBbHeight(); y++) {
            for (var side = -2; side <= 2; side++) {
                var row = origin.above(y).relative(direction.getClockWise(), side);
                for (var depth = 1; depth <= 10; depth++) {
                    var pos = row.relative(direction, depth);
                    if (!world.hasChunkAt(pos)) break;
                    var state = world.getBlockState(pos);
                    if (state.isAir()) continue;
                    if (!state.is(Blocks.CALCITE) && !state.is(Blocks.OBSIDIAN)) break;
                    if (!state.canEntityDestroy(world, pos, mob)) break;
                    opened |= world.destroyBlock(pos, false, mob);
                }
            }
        }
        return opened;
    }

    // One budget for the entire shot, spent in collision order, including diagonal shots.
    private Vec3 bore(ServerLevel world, Vec3 eye, Vec3 ray) {

        var grief = mob.behavior.terrain.canChange(world);

        // A tight cage can put its wall between the torso and the eye.
        var inside = mob.probe(mob.center(), eye);
        if (inside != null) eye = mob.center();

        // Bound repeated probes even through zero-hardness blocks.
        var remaining = HARDNESS;
        for (int i = 0; i < 96; i++) {
            var hit = mob.probe(eye, ray);
            if (hit == null) return ray;
            var pos = hit.getBlockPos();
            var state = world.getBlockState(pos);
            var cost = state.getDestroySpeed(world, pos);
            if (!grief || cost < 0 || cost > remaining || !state.canEntityDestroy(world, pos, mob)
                    || !world.destroyBlock(pos, false, mob)) return hit.getLocation();
            remaining -= cost;
            if (remaining <= 0) return hit.getLocation();
        }
        return eye;
    }
}
