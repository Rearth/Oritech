package rearth.oritech.spaceage.simulation;

import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AsteroidMotionTest {

    @Test
    void driftKeepsPartialBatchesAcrossReloadAndStartsAtRelease() {

        var systems = new SpaceSimulationSavedData();
        var owner = UUID.randomUUID();
        var system = systems.getOrCreate(owner);
        var asteroid = system.truth().stream().filter(o -> o.type() == SpaceObjects.ObjectType.ASTEROID).findFirst().orElseThrow();
        for (int i = 0; i < 3; i++) systems.tickAsteroids(null, List.of(), 5);
        systems.flushAsteroids(null, List.of());
        system.releaseAsteroid(asteroid.id(), 0, 1_000_000, 1000, 0, null);
        for (int i = 0; i < 2; i++) systems.tickAsteroids(null, List.of(), 5);
        var saved = SpaceSimulationSavedData.CODEC.encodeStart(JsonOps.INSTANCE, systems).getOrThrow();
        var restored = SpaceSimulationSavedData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        for (int i = 0; i < 3; i++) restored.tickAsteroids(null, List.of(), 5);
        var moved = restored.getOrCreate(owner).asteroidData(asteroid.id()).orElseThrow();
        assertEquals(1000 * AsteroidMotion.distanceFactor(1000, .25), moved.x(), .001);
    }

    @Test
    void smallLiveStepsAndCoarsePlannerStepsTravelTheSameDistance() {

        var speed = 1_000d;
        var distance = 0d;
        for (int tick = 0; tick < 2_400; tick++) {
            distance += speed * AsteroidMotion.distanceFactor(speed, .05);
            speed *= AsteroidMotion.velocityFactor(speed, .05);
        }
        assertEquals(500, speed, 1e-8);
        assertEquals(1_000 * AsteroidMotion.distanceFactor(1_000, 120), distance, 1e-6);
        var fraction = .3;
        var hit = AsteroidMotion.timeAtFraction(1_000, 120, fraction);
        assertEquals(AsteroidMotion.distanceFactor(1_000, 120) * fraction, AsteroidMotion.distanceFactor(1_000, hit), 1e-10);
    }
}
