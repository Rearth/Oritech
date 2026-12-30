package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Optional;

// stores where a rocket is going and when each phase happens so the server can persist the simulation and clients can
// reproduce the same movement without receiving a packet every tick
public record RocketFlight(
        ResourceKey<Level> dimension,
        RocketPerformance performance,
        BlockPos launchPosition,
        BlockPos orbitPosition,
        BlockPos impactPosition,
        double impactSpeedMetersPerSecond,
        long orbitArrivalTick,
        long reentryTick,
        long impactTick,
        BlockPos takeoffCollisionPosition,
        long takeoffCollisionTick,
        RocketAscent ascent,
        Optional<CarriedAsteroid> asteroid) {

    public static final Codec<RocketFlight> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(RocketFlight::dimension),
            RocketPerformance.CODEC.fieldOf("performance").forGetter(RocketFlight::performance),
            BlockPos.CODEC.fieldOf("launch_position").forGetter(RocketFlight::launchPosition),
            BlockPos.CODEC.fieldOf("orbit_position").forGetter(RocketFlight::orbitPosition),
            BlockPos.CODEC.fieldOf("impact_position").forGetter(RocketFlight::impactPosition),
            Codec.DOUBLE.fieldOf("impact_speed").forGetter(RocketFlight::impactSpeedMetersPerSecond),
            Codec.LONG.fieldOf("orbit_arrival_tick").forGetter(RocketFlight::orbitArrivalTick),
            Codec.LONG.fieldOf("reentry_tick").forGetter(RocketFlight::reentryTick),
            Codec.LONG.fieldOf("impact_tick").forGetter(RocketFlight::impactTick),
            BlockPos.CODEC.optionalFieldOf("takeoff_collision_position").forGetter(flight -> Optional.ofNullable(flight.takeoffCollisionPosition)),
            Codec.LONG.optionalFieldOf("takeoff_collision_tick", -1L).forGetter(RocketFlight::takeoffCollisionTick),
            RocketAscent.CODEC.fieldOf("ascent").forGetter(RocketFlight::ascent),
            CarriedAsteroid.CODEC.optionalFieldOf("asteroid").forGetter(RocketFlight::asteroid)
    ).apply(instance, (dimension, performance, launchPosition, orbitPosition, impactPosition, impactSpeed,
                       orbitArrivalTick, reentryTick, impactTick, takeoffCollisionPosition, takeoffCollisionTick, ascent, asteroid) ->
            new RocketFlight(dimension, performance, launchPosition, orbitPosition, impactPosition, impactSpeed,
                    orbitArrivalTick, reentryTick, impactTick, takeoffCollisionPosition.orElse(null), takeoffCollisionTick, ascent, asteroid)));

    public RocketFlight(ResourceKey<Level> dimension, RocketPerformance performance, BlockPos launchPosition, BlockPos orbitPosition,
                        BlockPos impactPosition, double impactSpeed, long orbitArrivalTick, long reentryTick, long impactTick,
                        BlockPos takeoffCollisionPosition, long takeoffCollisionTick, RocketAscent ascent) {

        this(dimension, performance, launchPosition, orbitPosition, impactPosition, impactSpeed, orbitArrivalTick, reentryTick, impactTick,
                takeoffCollisionPosition, takeoffCollisionTick, ascent, Optional.empty());
    }

    RocketFlight scheduledAt(long launchTick) {

        return new RocketFlight(dimension, performance, launchPosition, orbitPosition,
                impactPosition, impactSpeedMetersPerSecond,
                launchTick + orbitArrivalTick, reentryTick < 0 ? -1 : launchTick + reentryTick,
                impactTick < 0 ? -1 : launchTick + impactTick, takeoffCollisionPosition,
                takeoffCollisionTick < 0 ? -1 : launchTick + takeoffCollisionTick, ascent);
    }

    public long launchTick() {

        var height = Math.max(0, orbitPosition.getY() - launchPosition.getY());
        return orbitArrivalTick - (long) Math.ceil(ascent.secondsTo(height) * RocketSimulationController.TICKS_PER_SECOND);
    }

    public boolean isInSpace(double gameTime) {

        return gameTime >= orbitArrivalTick && (reentryTick < 0 || gameTime < reentryTick);
    }

    RocketFlight withTakeoffCollision(BlockPos position, long relativeCollisionTick) {

        return new RocketFlight(dimension, performance, launchPosition, orbitPosition,
                impactPosition, impactSpeedMetersPerSecond,
                orbitArrivalTick, reentryTick, impactTick, position, relativeCollisionTick, ascent);
    }
}
