package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.AlienDeityEntity.Mood;
import rearth.oritech.spaceage.entity.AlienDeityPose.Limb;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeSounds;

final class AlienDeityBehavior {

    static final int CONSUME_TICKS = 160;
    private static final int ANGER_TICKS = 600;
    private static final int PROD_TICKS = 140;
    private static final int REACH_TICKS = 55;
    private static final int STRAIN_TICKS = 60; // between creaks while held

    final AlienDeityCombat combat;
    final AlienDeityTerrain terrain;
    private final AlienDeityEntity mob;

    State state = State.WANDER;
    int restTicks;
    int friendliness = 50;

    // Posture read by the entity, which syncs it for rendering and hitboxes.
    Vec3 gaze;
    Vec3 recoil = Vec3.ZERO;
    float lean;
    float roll;
    float crouch;

    private int age;

    // What it is angry at, in order of preference.
    private LivingEntity attacker;
    private BlockPos machineTarget;
    private BlockPos siphonTarget;
    private Vec3 obstruction;

    // Closest fluxite nearby. It stays around while wandering.
    private BlockPos fluxite;

    private int anger;

    // Escape from an enclosure.
    private int trapped;
    private Direction exit;
    private int escapeTicks;

    // Subject it currently investigates.
    private LivingEntity subject;
    private Vec3 capture;
    private Vec3 prodTarget;
    private int prod;

    // wandering
    private float wanderHeading;
    private int headingTicks;
    private int nextWaypoint;
    private Vec3 waypointStart;

    // Countdowns until it looks for something new.
    private int curiosity;
    private int glance;
    private int call;

    private int aligned;
    private int digestion;

    // Posture offsets composed with terrain tilt after movement.
    private Vec3 impulse = Vec3.ZERO;
    private double strugglePhase;
    private float stunDepth;

    AlienDeityBehavior(AlienDeityEntity mob) {

        this.mob = mob;
        combat = new AlienDeityCombat(mob);
        terrain = new AlienDeityTerrain(mob);
        curiosity = 300 + mob.getRandom().nextInt(900);
        resetCall();
    }

    private static boolean edible(LivingEntity target) {

        return target instanceof Mob && !(target instanceof AlienDeityEntity || target instanceof AbstractVillager)
                && !(target instanceof OwnableEntity pet && pet.getOwnerReference() != null)
                && !target.hasCustomName() && !target.typeHolder().is(Tags.EntityTypes.BOSSES);
    }

    void enter(State next) {

        state = next;
        waypointStart = null;
        if (next == State.CONSUME) capture = subject.position();
        mob.consuming(next == State.CONSUME ? subject.getId() : -1);

        aligned = 0;
        logState();
        age = 0;
        mob.getNavigation().stop();

        if (next == State.BEAM) combat.beginBeam();
        else mob.beam(null, false);
        announce();
    }

    private void announce() {

        var sound = switch (state) {
            case APPROACH, TEMPTED -> SpaceAgeSounds.DEITY_NOTICE;
            // Mobs were already noticed on approach.
            case WATCH -> subject instanceof Player ? SpaceAgeSounds.DEITY_NOTICE : null;
            case PROD -> SpaceAgeSounds.DEITY_PROD;
            case STUN -> SpaceAgeSounds.DEITY_STUNNED;
            default -> null;
        };
        if (sound != null) mob.playSound(sound.value());
    }

    private void resetCall() {

        call = mob.getRandom().nextIntBetweenInclusive(1800, 4800);
    }

    // Long, distant calls are the first hint of a deity nearby.
    private void callOut() {

        if (--call > 0) return;
        resetCall();
        if (!fighting()) mob.playSound(SpaceAgeSounds.DEITY_CALL.value(), 1, .85f + mob.getRandom().nextFloat() * .3f);
    }

    private void logState() {

        var target = switch (state) {
            case APPROACH, WATCH, PROD, CONSUME -> subject;
            case HUNT, SLAM, BEAM -> attacker;
            default -> null;
        };

        var activity = state == State.WANDER && mob.getNavigation().isDone() ? "IDLE" : state.name();
        if (state == State.BEAM && mob.firing()) activity = "FIRING";

        OritechSpaceAge.LOGGER.info("[AlienDeity {}] {} target={} friendliness={} grips={}", mob.getId(), activity,
                target == null ? environmentalTarget() : target.getName().getString(), friendliness, mob.restraint.count());
    }

    boolean fighting() {

        return state == State.HUNT || state == State.SLAM || state == State.BEAM;
    }

    void feed(ServerLevel world, Player player) {

        anger = 0;
        attacker = null;
        machineTarget = null;
        siphonTarget = null;
        obstruction = null;
        trapped = 0;
        escapeTicks = 0;

        friendliness = Math.min(100, friendliness + 20);
        mob.heal(100);
        restTicks = mob.getRandom().nextIntBetweenInclusive(1200, 2400);
        enter(State.RESTING);
        mob.playSound(SpaceAgeSounds.DEITY_FEED.value());

        var from = player.getEyePosition();
        var eye = mob.eye();
        var pull = eye.subtract(from);

        for (int i = 0; i < 16; i++) {
            var point = from.lerp(eye, i / 16d);
            world.sendParticles(ParticleTypes.REVERSE_PORTAL, point.x, point.y, point.z, 0, pull.x, pull.y, pull.z, .08);
        }

        world.sendParticles(ParticleTypes.HEART, eye.x, eye.y, eye.z, 16, 1.5, 1, 1.5, .04);
    }

    void hit(LivingEntity source, Vec3 origin, boolean eye) {

        if (restTicks > 0) {
            restTicks = 0;
            anger = ANGER_TICKS;
            enter(State.WANDER);
        }

        var away = origin == null ? mob.forward().scale(-1) : mob.position().subtract(origin).horizontal().normalize();
        impulse = away.scale(mob.restraint.held() ? .12 : .78).add(0, -.14, 0);

        if (source != null && source != mob) {
            attacker = source;
            obstruction = null;
            anger = ANGER_TICKS;
            if (source instanceof Player) friendliness = Math.max(0, friendliness - 8);
        }

        if (eye && state == State.BEAM) {
            enter(State.STUN);
            combat.beamReady = mob.tickCount + 200;
        }
    }

    void provoke() {

        anger = ANGER_TICKS;
        friendliness = Math.max(0, friendliness - 5);
    }

    void siphonedBy(BlockPos siphon) {

        // Commit to one machine through the beam charge, even if it runs out of power.
        if (siphonTarget != null) return;
        siphonTarget = siphon;
        restTicks = 0;
        provoke();
    }

    private Vec3 environmentalTarget() {

        return machineTarget == null ? obstruction : machineTarget.getCenter();
    }

    void tick(ServerLevel world) {

        age++;
        gaze = null;
        if (mob.tickCount == 1 || age % 200 == 0) logState();
        callOut();

        if (restTicks > 0) {
            if (state != State.RESTING) enter(State.RESTING);
            restTicks--;
            animate();
            return;
        }

        if (state == State.RESTING) enter(State.WANDER);

        updateAnger(world);
        var held = mob.restraint.held();
        if (mob.tickCount % 100 == 1) environment(world, held);
        updateMachineTarget(world, held);

        if (held) {
            if (state != State.HELD && state != State.TRANSFORM) enter(State.HELD);
            if (state == State.HELD && age % STRAIN_TICKS == 1) mob.playSound(SpaceAgeSounds.DEITY_HELD.value());
            transform(world, true);
        } else if (state != State.STUN || age >= 80) {
            chooseActivity(world);
        }

        if (state == State.WANDER || state == State.TEMPTED || state == State.APPROACH) terrain.walk(world);
        if (state != State.WANDER && state != State.HUNT && state != State.APPROACH && state != State.TEMPTED
                && state != State.TRANSFORM) mob.getNavigation().stop();
        animate();
    }

    private void updateAnger(ServerLevel world) {

        if (anger > 0) anger--;
        if (attacker != null && (!attacker.isAlive() || attacker.level() != world || attacker.isSpectator()
                || attacker instanceof Player player && player.isCreative())) anger = 0;
        if (anger == 0) {
            attacker = null;
            obstruction = null;
        }
    }

    private void updateMachineTarget(ServerLevel world, boolean held) {

        if (siphonTarget != null && (held || anger == 0 || !world.hasChunkAt(siphonTarget)
                || !world.getBlockState(siphonTarget).is(SpaceAgeBlocks.DEITY_SIPHON.get()))) {
            siphonTarget = null;
        }

        // Finish retaliation for a snapped chain before turning on a siphon.
        BlockPos next = null;
        if (!held && attacker == null) {
            next = mob.restraint.retaliationTarget();
            if (next == null) next = siphonTarget;
        }
        if (machineTarget != null && !machineTarget.equals(next) && state == State.BEAM) enter(State.WANDER);
        machineTarget = next;
    }

    private void chooseActivity(ServerLevel world) {

        if (machineTarget != null || anger > 0 && (attacker != null || obstruction != null)) {
            fight(world);
            return;
        }

        if (escapeTicks > 0) {
            escapeTicks--;
            if (state != State.WANDER) enter(State.WANDER);
            var toward = mob.position().add(exit.getUnitVec3().scale(4));
            mob.face(toward, 4);
            mob.getMoveControl().setWantedPosition(toward.x, toward.y, toward.z, 2.5);
            return;
        }

        if (fighting() || state == State.HELD || state == State.STUN) enter(State.WANDER);

        if (anger == 0 && (state == State.TEMPTED || mob.tickCount % 10 == 1) && followPrometheum(world.players()))
            return;

        if (state == State.TEMPTED) enter(State.WANDER);
        if ((state == State.WANDER && trapped == 0 || state == State.TRANSFORM) && transform(world, false)) return;

        if (state == State.WANDER) wander(world);
        else investigate(world);
    }

    private boolean transform(ServerLevel world, boolean held) {

        if (state != State.TRANSFORM) {
            if (!terrain.findTarget(world)) return false;
            enter(State.TRANSFORM);
        }
        if (!terrain.investigate(world, held, age)) enter(held ? State.HELD : State.WANDER);
        return true;
    }

    boolean followPrometheum(Iterable<? extends Player> players) {

        Player player = null;
        double nearest = 24 * 24;
        for (var candidate : players) {
            var distance = mob.distanceToSqr(candidate);
            if (distance > nearest || !candidate.isAlive() || candidate.isSpectator()
                    || !candidate.isHolding(ItemContent.PROMETHEUM_INGOT.get()) || !mob.hasLineOfSight(candidate))
                continue;
            nearest = distance;
            player = candidate;
        }
        if (player == null) return false;

        if (state != State.TEMPTED) enter(State.TEMPTED);
        gaze = player.getEyePosition();
        mob.face(gaze, 3);
        if (mob.distanceToSqr(player) > 25) pursue(player, 1.8);
        else mob.getNavigation().stop();
        return true;
    }

    private void fight(ServerLevel world) {

        if (!fighting()) enter(State.HUNT);
        var aim = attacker == null ? environmentalTarget() : attacker.getBoundingBox().getCenter();
        if (aim == null) return;
        gaze = aim;

        if (state == State.BEAM) {
            var finished = combat.beam(world, age, aim);
            if (machineTarget == null && obstruction != null && age == AlienDeityCombat.CHARGE + 1 && combat.openShell(world, exit)) {
                escapeTicks = 100;
                anger = 0;
            }
            if (finished) enter(State.HUNT);
            gaze = combat.lock;
            if (age == AlienDeityCombat.CHARGE + 1) logState();
            return;
        }
        if (state == State.SLAM) {
            if (combat.slam(world, age, aim)) enter(State.HUNT);
            gaze = combat.landing;
            return;
        }

        var range = mob.position().subtract(aim).horizontalDistance();
        if (attacker != null && range > 6) pursue(attacker, range > 12 ? 4.7 : 3.6);
        else if (attacker != null) mob.getNavigation().stop();

        // Pull away from the restraint while the beam recharges.
        if (attacker == null && mob.restraint.count() > 0 && mob.tickCount < combat.beamReady) {
            if (age % 40 == 1) {
                var away = mob.position().subtract(aim).horizontal().normalize().scale(12).add(mob.position());
                mob.getNavigation().moveTo(away.x, away.y, away.z, 2);
            }
            return;
        }

        if (!mob.face(aim, 4) || age < (range > 11 ? 50 : 22)) return;
        if (attacker != null && range <= 14 && mob.tickCount >= combat.slamReady && combat.prepareSlam(aim)) {
            enter(State.SLAM);
        } else if (mob.eye().distanceTo(aim) <= AlienDeityCombat.BEAM_RANGE && mob.tickCount >= combat.beamReady) {
            enter(State.BEAM);
        }
    }

    private void pursue(LivingEntity target, double speed) {

        var navigation = mob.getNavigation();
        if (age % 10 == 1) navigation.moveTo(target, speed);
        // Tall mobs often have no full path through foliage. Still approach across open ground.
        if (navigation.isDone() && mob.hasLineOfSight(target))
            mob.getMoveControl().setWantedPosition(target.getX(), mob.getY(), target.getZ(), speed);
    }

    private boolean visible(LivingEntity candidate) {

        return candidate.isAlive() && !candidate.isSpectator() && mob.distanceToSqr(candidate) <= 24 * 24
                && mob.forward().dot(candidate.position().subtract(mob.position()).horizontal().normalize()) >= .5
                && mob.hasLineOfSight(candidate);
    }

    void approach(LivingEntity candidate) {

        subject = candidate;
        curiosity = 900 + mob.getRandom().nextInt(601);
        enter(State.APPROACH);
    }

    private void travelOnHeading() {

        var navigation = mob.getNavigation();
        var random = mob.getRandom();
        if (headingTicks-- <= 0) {
            wanderHeading = random.nextFloat() * Mth.TWO_PI;
            headingTicks = random.nextIntBetweenInclusive(2400, 4800);
        }
        if (!navigation.isDone() || mob.tickCount < nextWaypoint || !mob.onGround()) return;

        // Vary each leg around the original heading so small turns never accumulate into circles.
        var turn = (random.nextFloat() - .5f) * .45f;
        if (waypointStart != null && mob.position().subtract(waypointStart).horizontalDistanceSqr() < 9)
            turn += random.nextBoolean() ? Mth.HALF_PI : -Mth.HALF_PI;
        waypointStart = mob.position();
        var target = waypointStart.add(new Vec3(0, 0, 14).yRot(wanderHeading + turn));
        navigation.moveTo(target.x, target.y, target.z, 1);
        nextWaypoint = mob.tickCount + 20;
    }

    private void wander(ServerLevel world) {

        if (fluxite != null && !fluxite.closerToCenterThan(mob.position(), 10)) {
            if (mob.tickCount % 40 == 0) mob.getNavigation().moveTo(fluxite.getX(), fluxite.getY(), fluxite.getZ(), 1);
        } else if (trapped == 0) travelOnHeading();

        if (--glance <= 0) {
            glance = 120 + mob.getRandom().nextInt(121);
            for (var player : world.players()) {
                if (!visible(player) || !mob.getRandom().nextBoolean()) continue;
                subject = player;
                enter(State.WATCH);
                return;
            }
        }

        if (--curiosity > 0) return;
        curiosity = 100;
        for (var candidate : world.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(24, 4, 24))) {
            if (!(candidate instanceof Mob) || candidate instanceof AlienDeityEntity
                    || !visible(candidate) || mob.getRandom().nextFloat() > .55) continue;
            approach(candidate);
            break;
        }
    }

    private void investigate(ServerLevel world) {

        if (!subject.isAlive() || subject.level() != world || subject.isSpectator() || mob.distanceToSqr(subject) > 900) {
            enter(State.WANDER);
            return;
        }

        var point = subject.getBoundingBox().getCenter();
        gaze = subject.getEyePosition();
        var facing = mob.face(gaze, .65f);
        if (subject instanceof Player) {
            if (facing) aligned++;
            if (aligned >= 70 || age >= 200) enter(State.WANDER);
            return;
        }

        var range = mob.position().subtract(point).horizontalDistance();
        var clear = mob.hasLineOfSight(subject);
        switch (state) {
            case APPROACH -> approachSubject(point, range, clear);
            case PROD -> {
                // Losing the subject skips straight to the return stroke.
                if (clear && range < 11) prodTarget = prodTarget.lerp(point, .18);
                else age = Math.max(age, PROD_TICKS - REACH_TICKS);
                if (age >= PROD_TICKS) enter(State.WANDER);
            }
            case WATCH, CONSUME -> {
                if (!clear || range > 11) enter(State.WANDER);
                else if (state == State.CONSUME) consume(world);
                else if (age >= 60) interact(point);
            }
        }
    }

    private void approachSubject(Vec3 point, double range, boolean clear) {

        if (age > 600) {
            enter(State.WANDER);
            return;
        }
        if (range > 8 || !clear) pursue(subject, 1.65);
        else if (range < 2 && age < 100) {
            var back = point.subtract(mob.forward().scale(5));
            mob.getNavigation().moveTo(back.x, mob.getY(), back.z, 1);
        } else mob.getNavigation().stop();

        // The mantle can finish aiming while the feet settle.
        boolean ready = clear && range <= 9 && (range >= 2 || age >= 100)
                && mob.forward().dot(point.subtract(mob.position()).horizontal().normalize()) > .85;
        aligned = ready ? aligned + 1 : Math.max(0, aligned - 1);
        if (ready && aligned >= 8) enter(State.WATCH);
    }

    private void interact(Vec3 point) {

        if (edible(subject) && mob.tickCount >= digestion && mob.getRandom().nextFloat() < .2) {
            enter(State.CONSUME);
            return;
        }

        prod = combat.closest(point);
        prodTarget = point;
        enter(State.PROD);
    }

    private void consume(ServerLevel world) {

        if (!edible(subject)) {
            enter(State.WANDER);
            return;
        }

        // No persistent AI/gravity flags to restore if the ritual is interrupted.
        ((Mob) subject).stopInPlace();
        if (subject.position().distanceToSqr(capture) > .001) subject.setPos(capture);
        mob.consumptionProgress(age);
        absorb(world, subject.getBoundingBox().getCenter());

        if (age >= CONSUME_TICKS) {
            subject.discard();
            mob.playSound(SpaceAgeSounds.DEITY_ABSORB.value());
            digestion = mob.tickCount + 2400;
            enter(State.WANDER);
        }
    }

    private void absorb(ServerLevel world, Vec3 point) {

        var glow = new DustParticleOptions(0xB44AFF, .7f + age * .01f);
        world.sendParticles(glow, point.x, point.y, point.z, 2 + age / 10,
                subject.getBbWidth() * .6, subject.getBbHeight() * .5, subject.getBbWidth() * .6, .01);
        if (age < 55) return;

        var eye = mob.eye();
        var pull = eye.subtract(point);
        world.sendParticles(ParticleTypes.REVERSE_PORTAL, point.x, point.y, point.z, 0, pull.x, pull.y, pull.z, .12);
        for (int i = 0; i < 4; i++) {
            var p = point.lerp(eye, (age * .045 + i * .25) % 1);
            world.sendParticles(glow, p.x, p.y, p.z, 2, .14, .14, .14, 0);
        }
    }

    private void environment(ServerLevel world, boolean held) {

        checkFluxite(world);
        if (held || attacker != null) {
            trapped = 0;
            return;
        }

        // Test room for the whole body. A beam-sized opening can't free the deity.
        var body = AABB.ofSize(mob.position().add(0, 8.5, 0), 2.95, 13, 2.95);
        Vec3 barrier = null;
        for (int i = 0; i < 8; i++) {
            var delta = new Vec3(0, 0, 3).yRot(i * Mth.PI / 4);
            var obstacles = world.getBlockCollisions(mob, body.expandTowards(delta)).iterator();
            if (!obstacles.hasNext()) {
                trapped = 0;
                if (obstruction != null && world.getBlockState(BlockPos.containing(obstruction)).isAir()) anger = 0;
                return;
            }
            if (barrier == null) barrier = obstacles.next().bounds().getCenter();
        }

        if (++trapped >= 2) {
            friendliness = Math.max(0, friendliness - 6);
            exit = Direction.getApproximateNearest(barrier.subtract(mob.position()).horizontal());
            obstruction = barrier;
            anger = 120;
        }
    }

    private void checkFluxite(ServerLevel world) {

        var origin = mob.blockPosition();
        fluxite = null;
        var blocks = 0;
        for (var pos : BlockPos.betweenClosed(origin.offset(-14, -4, -14), origin.offset(14, 8, 14))) {
            if (!world.hasChunkAt(pos) || !world.getBlockState(pos).is(BlockContent.FLUXITE.get())) continue;
            if (fluxite == null || pos.distSqr(origin) < fluxite.distSqr(origin)) fluxite = pos.immutable();
            blocks++;
        }

        if (blocks > 0) friendliness = Math.min(100, friendliness + Math.min(4, blocks));
        else if (mob.tickCount % 400 == 1) friendliness += Integer.compare(50, friendliness);
    }

    int reaching() {

        if (state == State.SLAM) return combat.limb;
        if (state == State.PROD) return prod;
        return -1;
    }

    // Called only for the leg selected by reaching().
    Vec3 reach(Vec3 planted) {

        if (state == State.SLAM) return combat.foot(planted, age);

        var progress = Math.min(1, Math.min(age, PROD_TICKS - age) / (double) REACH_TICKS);
        var t = progress * progress * (3 - 2 * progress);
        return planted.lerp(prodTarget, t).add(0, Math.sin(t * Math.PI) * 2.5, 0);
    }

    private void animate() {

        // Let anger ebb over the same 30 seconds as pursuit. Integrate the phase
        // so slowing down never jumps backwards in the struggle animation.
        var upset = .12f * (1 - friendliness / 100f) + .88f * (anger / (float) ANGER_TICKS);
        // Siphons strain the chains even once the deity has calmed down.
        var tension = Math.max(upset, mob.tension());
        mob.strain(state != State.RESTING && mob.restraint.count() > 0 ? tension : 0);
        var struggle = state == State.HELD ? tension : 0;
        strugglePhase += .09 + .24 * struggle;

        recoil = impulse;
        impulse = impulse.lengthSqr() < .0001 ? Vec3.ZERO : impulse.scale(.78);
        updatePosture(struggle);
        mob.mood(mood());
    }

    private void updatePosture(double struggle) {

        var study = state == State.TRANSFORM || state == State.CONSUME || state == State.PROD || state == State.WATCH && !(subject instanceof Player);
        float pitch = 0;
        if (gaze != null) {
            var delta = gaze.subtract(mob.center());
            var minPitch = study ? -.32 : state == State.APPROACH ? -.14 : -.24;
            pitch = (float) Mth.clamp(Math.atan2(delta.y, delta.horizontalDistance()), minPitch, .24);
        }

        float weight = 0;
        float side = 0;
        if (state == State.SLAM) {
            weight = combat.weight(age);
            side = Math.signum((float) Limb.values()[combat.limb].hip.x);
            pitch = pitch * .6f + weight * .23f;
        }
        if (state == State.STUN) {
            pitch = -.38f;
            if (age == 1 || age % 10 == 0) {
                var from = mob.position().add(0, 14, 0);
                var ground = mob.probe(from, from.add(0, -22, 0));
                stunDepth = ground == null ? -6 : (float) Mth.clamp(ground.getLocation().y - mob.getY() - 8.3, -10, 0);
            }
        }

        var slam = state == State.SLAM;
        var lower = study ? -6 : state == State.STUN ? stunDepth : weight * 1.8f;
        if (state == State.TEMPTED) {
            lower = -2.5f;
            side = (float) Math.sin(age * .055);
        }

        if (state == State.RESTING) lower = -8.2f;

        lean = Mth.lerp(slam ? .4f : .18f, lean, pitch + (float) (struggle * .09 * Math.sin(strugglePhase)));
        roll = Mth.lerp(slam ? .4f : .2f, roll, (state == State.TEMPTED ? .065f : weight * .31f) * side + (float) (struggle * .1 * Math.sin(strugglePhase * 1.7)));
        crouch = Mth.lerp(slam ? .35f : state == State.RESTING ? .055f : .12f, crouch, lower + (float) (struggle * .55 * Math.cos(strugglePhase)));
    }

    private Mood mood() {

        return switch (state) {
            case TEMPTED -> Mood.TEMPTED;
            case RESTING -> Mood.RESTING;
            case STUN -> Mood.STUNNED;
            case APPROACH, WATCH, PROD, TRANSFORM -> Mood.INVESTIGATING;
            case CONSUME -> Mood.CONSUMING;
            case BEAM -> mob.firing() ? Mood.FIRING : Mood.CHARGING;
            case HUNT, SLAM -> Mood.ANGRY;
            case HELD, WANDER -> {
                if (anger > 0 || state == State.WANDER && friendliness < 25) yield Mood.ANGRY;
                yield friendliness >= 65 ? Mood.HAPPY : Mood.NEUTRAL;
            }
        };
    }

    enum State {WANDER, APPROACH, WATCH, PROD, CONSUME, HUNT, SLAM, BEAM, STUN, HELD, TEMPTED, RESTING, TRANSFORM}
}
