package rearth.oritech.spaceage.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsteroidImpactRulesTest {

    private static void assertAsteroidOwnerAfterSplit(ActiveRocketData rocket,
                                                      List<SpaceSimulation.SpaceObjectData> objects,
                                                      SpaceSimulation.FlightPlanAction arrive,
                                                      SpaceSimulation.FlightPlanAction connect,
                                                      SpaceSimulation.SegmentRef retained,
                                                      SpaceSimulation.SegmentRef detached,
                                                      boolean parentKeepsAsteroid) {

        var split = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.DECOUPLE)
                .withSegments(List.of(retained, detached));
        var base = SpaceSimulation.FlightPlan.empty();
        var root = base.root().withActions(List.of(arrive, connect, split));
        var child = new SpaceSimulation.FlightPlanBranch(UUID.randomUUID(), split.id(), List.of());
        var result = RocketFlightPathCalculator.calculate(rocket, objects,
                base.withBranches(List.of(root, child)));
        var parentPath = result.paths().stream().filter(path -> path.branchId().equals(root.id())).findFirst().orElseThrow();
        var childPath = result.paths().stream().filter(path -> path.branchId().equals(child.id())).findFirst().orElseThrow();
        UUID asteroidId = connect.targetId();
        assertEquals(parentKeepsAsteroid, parentPath.actionMoments().getLast().attachedAsteroidId().equals(asteroidId));
        assertEquals(!parentKeepsAsteroid, childPath.samples().getFirst().attachedAsteroidId().equals(asteroidId));
    }

    @Test
    void earlyImpactorsChipMassiveDepositsAndConserveMaterials() {

        // Random asteroids can occasionally split into two equal chips.
        var simulation = new SpaceSimulation(1, AsteroidGenerator.defaults());
        var target = simulation.truth().stream().filter(object -> object.type() == SpaceObjects.ObjectType.ASTEROID)
                .findFirst().orElseThrow();
        var action = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(target.id()).withOrbit(SpaceSimulation.OrbitBand.SURFACE);
        var chipped = AsteroidImpactRules.predictArrival(20_000, target, 300, null, action);
        var boosted = AsteroidImpactRules.predictArrival(20_000, target, 300, null, action,
                64 * SpaceBalance.TNT_ENERGY_JOULES);
        // Nuclear payloads dig past the cheap surface chips, and a few break an ordinary asteroid.
        var nuclear = AsteroidImpactRules.predictArrival(20_000, target, 300, null, action, SpaceBalance.MANHATTAN_ENERGY_JOULES);
        assertTrue(nuclear.remainingTargetMass() < target.mass() * .6);
        var stronger = AsteroidImpactRules.predictArrival(20_000, target, 300, null, action, SpaceBalance.MANHATTAN_ENERGY_JOULES * 1.1);
        assertTrue(stronger.remainingTargetMass() < nuclear.remainingTargetMass());
        assertEquals(nuclear.fragmentCount(), stronger.fragmentCount());
        assertEquals(AsteroidImpactRules.FragmentationMode.CHIPPING, chipped.fragmentationMode());
        assertEquals(300, chipped.fragments().stream().mapToDouble(AsteroidImpactRules.AsteroidFragment::mass).sum(), 10);
        assertTrue(boosted.remainingTargetMass() < chipped.remainingTargetMass());
        assertTrue(chipped.remainingTargetMass() > target.mass() * 0.99);
        assertTrue(chipped.fragments().stream().map(AsteroidImpactRules.AsteroidFragment::mass).distinct().count() > 1);

        var originalMass = simulation.truth().stream().mapToDouble(SpaceSimulation.SpaceObjectData::mass).sum();
        var originalBlocks = simulation.truth().stream().flatMap(object -> object.materials().stream())
                .mapToInt(SpaceObjects.AsteroidMaterial::amount).sum();
        simulation.applyAsteroidImpact(target.id(), chipped);
        assertEquals(originalMass, simulation.truth().stream().mapToDouble(SpaceSimulation.SpaceObjectData::mass).sum(), 0.1);
        assertEquals(originalBlocks, simulation.truth().stream().flatMap(object -> object.materials().stream())
                .mapToInt(SpaceObjects.AsteroidMaterial::amount).sum());

        var breakup = AsteroidImpactRules.predictArrival(20_000, target, 300, null, action,
                target.mass() * SpaceBalance.KILOGRAMS_PER_ASTEROID_MASS * 180_000);
        assertEquals(AsteroidImpactRules.FragmentationMode.CATASTROPHIC, breakup.fragmentationMode());
        assertEquals(0, breakup.remainingTargetMass());
        var safe = AsteroidImpactRules.predictArrival(1_000_000_000, target, 12, null, action, 1e15);
        assertEquals(AsteroidImpactRules.ArrivalOutcome.SAFE_APPROACH, safe.outcome());
    }

    @Test
    void predictsSafeLandingsFragmentsAndRecoverableBlocks() {

        var materials = List.of(
                new SpaceObjects.AsteroidMaterial(Identifier.parse("minecraft:stone"), 80),
                new SpaceObjects.AsteroidMaterial(Identifier.parse("minecraft:iron_ore"), 20));
        var asteroid = new SpaceSimulation.SpaceObjectData(UUID.randomUUID(), SpaceObjects.ObjectType.ASTEROID,
                100_000, 0, 5, 0, 2_000, 0.01f, 20,
                SpaceObjects.DetectionState.PRECISE, "Test Asteroid", materials);
        var earth = new SpaceSimulation.SpaceObjectData(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
                0, 0, 0, 0, 60_000, 9.81f, 0,
                SpaceObjects.DetectionState.PRECISE, "", List.of());
        var action = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(SpaceObjects.EARTH_ID).withOrbit(SpaceSimulation.OrbitBand.SURFACE)
                .withLanding(100, 200, 7, -4);

        var safe = AsteroidImpactRules.predictArrival(20_000, earth, 2, asteroid, action);
        assertEquals(AsteroidImpactRules.ArrivalOutcome.SAFE_APPROACH, safe.outcome());
        assertEquals(107, safe.landingX());
        assertEquals(196, safe.landingZ());
        assertEquals(materials, safe.recoverableMaterials());

        var impact = AsteroidImpactRules.predictArrival(20_000, earth, 300, asteroid, action);
        assertEquals(AsteroidImpactRules.ArrivalOutcome.HEAVY_IMPACT, impact.outcome());
        assertTrue(impact.craterRadiusBlocks() > 0);
        assertTrue(impact.recoverableMaterials().stream().mapToInt(SpaceObjects.AsteroidMaterial::amount).sum() < 100);

        var chipped = AsteroidImpactRules.predictArrival(20_000, asteroid, 300, null, action);
        assertEquals(AsteroidImpactRules.ArrivalOutcome.ASTEROID_FRAGMENTATION, chipped.outcome());
        assertEquals(AsteroidImpactRules.FragmentationMode.CHIPPING, chipped.fragmentationMode());
        assertTrue(chipped.fragmentCount() >= 2 && chipped.fragmentCount() <= 4);
        assertTrue(chipped.remainingTargetMass() > asteroid.mass() * 0.4f);

        var breakup = AsteroidImpactRules.predictArrival(20_000, asteroid, 3_000, null, action);
        assertEquals(AsteroidImpactRules.FragmentationMode.CATASTROPHIC, breakup.fragmentationMode());
        assertTrue(breakup.fragmentCount() >= 4 && breakup.fragmentCount() <= 8);
        assertEquals(0, breakup.remainingTargetMass());
        assertTrue(breakup.fragments().stream().map(AsteroidImpactRules.AsteroidFragment::mass).distinct().count() > 2,
                "catastrophic chunks vary in size");
        assertEquals(asteroid.mass(), breakup.fragments().stream()
                .mapToDouble(AsteroidImpactRules.AsteroidFragment::mass).sum(), 0.001);
        assertEquals(100, breakup.fragments().stream().flatMap(fragment -> fragment.materials().stream())
                .mapToInt(SpaceObjects.AsteroidMaterial::amount).sum());
    }

    @Test
    void attachedAsteroidMassReducesAvailableAcceleration() {

        var segmentId = UUID.randomUUID();
        var segment = new StaticRocketSegment(segmentId,
                Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())),
                Map.of(), 25, 1);
        var rocket = new ActiveRocketData(Map.of(segmentId, segment),
                Map.of(segmentId, new DynamicRocketSegment(100_000, 0, 0, Set.of())));
        var segmentRef = SpaceSimulation.SegmentRef.of(segment);
        var asteroidId = UUID.randomUUID();
        var objects = List.of(
                new SpaceSimulation.SpaceObjectData(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
                        0, 0, 0, 0, 60_000, 9.81f, 0,
                        SpaceObjects.DetectionState.PRECISE, "", List.of()),
                new SpaceSimulation.SpaceObjectData(asteroidId, SpaceObjects.ObjectType.ASTEROID,
                        150_000, 0, 0, 0, 2_000, 0.01f, 100,
                        SpaceObjects.DetectionState.PRECISE, "Payload", List.of()));
        var arrive = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE);
        var connect = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.CONNECT_ASTEROID)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE)
                .withSegments(List.of(segmentRef));
        var returnToEarth = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(SpaceObjects.EARTH_ID).withOrbit(SpaceSimulation.OrbitBand.LOW);
        var base = SpaceSimulation.FlightPlan.empty();
        var attachedPlan = base.withBranches(List.of(base.root().withActions(List.of(arrive, connect, returnToEarth))));
        var attached = RocketFlightPathCalculator.calculate(rocket, objects, attachedPlan).paths().getFirst();

        assertTrue(attached.samples().stream().anyMatch(sample -> sample.attachedAsteroidId().equals(asteroidId)));
        assertTrue(attached.remainingDeltaV() < RocketFlightPathCalculator.calculate(rocket, objects,
                        base.withBranches(List.of(base.root().withActions(List.of(arrive, returnToEarth)))))
                .paths().getFirst().remainingDeltaV());
    }

    @Test
    void releasedAsteroidStopsAtEarthAndConnectsOnlyAtTheSurface() {

        var segmentId = UUID.randomUUID();
        var segment = new StaticRocketSegment(segmentId,
                Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())),
                Map.of(), 25, 1);
        var rocket = new ActiveRocketData(Map.of(segmentId, segment),
                Map.of(segmentId, new DynamicRocketSegment(100_000, 0, 0, Set.of())));
        var segmentRef = SpaceSimulation.SegmentRef.of(segment);
        var asteroidId = UUID.randomUUID();
        var earth = new SpaceSimulation.SpaceObjectData(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
                0, 0, 0, 0, 60_000, 9.81f, 0,
                SpaceObjects.DetectionState.PRECISE, "", List.of());
        var asteroid = new SpaceSimulation.SpaceObjectData(asteroidId, SpaceObjects.ObjectType.ASTEROID,
                -500_000, 0, 0, 0, 2_000, 0.01f, 100,
                SpaceObjects.DetectionState.PRECISE, "Payload", List.of());
        var arrive = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE);
        var connect = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.CONNECT_ASTEROID)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE)
                .withSegments(List.of(segmentRef));
        var returnToEarth = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(SpaceObjects.EARTH_ID).withOrbit(SpaceSimulation.OrbitBand.SURFACE)
                .withLanding(1000, 0, 0, 0)
                .withVelocity(SpaceSimulation.ArrivalVelocityMode.MAXIMUM, 0)
                .withAddons(List.of(new SpaceSimulation.ActionAddon(UUID.randomUUID(),
                        SpaceSimulation.ActionAddonType.DISTANCE_FROM_TARGET, 150_000)));
        var release = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.DECOUPLE)
                .withTarget(asteroidId).withSegments(List.of(segmentRef));
        var base = SpaceSimulation.FlightPlan.empty();
        var plan = base.withBranches(List.of(base.root().withActions(List.of(
                arrive, connect, returnToEarth, release))));

        var result = RocketFlightPathCalculator.calculate(rocket, List.of(earth, asteroid), plan);
        var moments = result.paths().getFirst().actionMoments();
        assertEquals(SpaceSimulation.FlightPlanAction.NO_TARGET, moments.get(0).attachedAsteroidId());
        assertEquals(asteroidId, moments.get(1).attachedAsteroidId());
        assertTrue(moments.stream().allMatch(RocketFlightPathCalculator.ActionMoment::completed));
        assertEquals(1, result.asteroidPaths().size());
        var asteroidPath = result.asteroidPaths().getFirst();
        assertNotNull(asteroidPath.earthImpact(), "the released asteroid should intersect Earth");
        var last = asteroidPath.samples().getLast();
        assertEquals(earth.radius(), Math.hypot(last.x() - earth.xAt(last.timeSeconds()),
                        last.y() - earth.yAt(last.timeSeconds())), 0.01,
                "the projected path should end on Earth's surface");

        var dynamicPlan = base.withBranches(List.of(base.root().withActions(List.of(
                arrive.withTarget(SpaceSimulation.FlightPlanAction.CLOSEST_ASTEROID).withAsteroidTarget(new AsteroidTarget(true, 2_000, 2_000)),
                connect.withTarget(SpaceSimulation.FlightPlanAction.CLOSEST_ASTEROID), returnToEarth,
                release.withTarget(SpaceSimulation.FlightPlanAction.CLOSEST_ASTEROID)))));
        var dynamicResult = RocketFlightPathCalculator.calculate(rocket, List.of(earth, asteroid), dynamicPlan);
        assertTrue(dynamicResult.paths().getFirst().actionMoments().stream().allMatch(RocketFlightPathCalculator.ActionMoment::completed));
        assertEquals(asteroidId, dynamicResult.asteroidPaths().getFirst().asteroidId());

        var tight = base.withBranches(List.of(base.root().withActions(List.of(arrive.withOrbit(SpaceSimulation.OrbitBand.TIGHT), connect))));
        assertEquals(RocketFlightPathCalculator.TerminalState.UNSAFE_ASTEROID_APPROACH,
                RocketFlightPathCalculator.calculate(rocket, List.of(earth, asteroid), tight).paths().getFirst().terminalState());

        // Without any Earth landing card, the asteroid lands on the side it approaches from.
        var drop = AsteroidImpactRules.landingAt(0, 60_000);
        assertEquals(Math.PI / 2, SpaceBalance.surfaceAngle(drop.landingX(), drop.landingZ()), 1e-9);

        var flyby = arrive.withOrbit(SpaceSimulation.OrbitBand.TIGHT).withVelocity(SpaceSimulation.ArrivalVelocityMode.MAXIMUM, 0);
        var invalidPlan = base.withBranches(List.of(base.root().withActions(List.of(flyby, connect))));
        var invalidPath = RocketFlightPathCalculator.calculate(rocket, List.of(earth, asteroid), invalidPlan)
                .paths().getFirst();
        assertEquals(RocketFlightPathCalculator.TerminalState.UNSAFE_ASTEROID_APPROACH, invalidPath.terminalState());
        assertFalse(invalidPath.actionMoments().getLast().completed(), "a maximum-speed asteroid flyby must not attach the asteroid");
        assertEquals(SpaceSimulation.FlightPlanAction.NO_TARGET,
                invalidPath.actionMoments().getLast().attachedAsteroidId());
    }

    @Test
    void anchoredAsteroidFollowsItsSegmentWhenTheRocketSplits() {

        var anchorId = UUID.randomUUID();
        var coreId = UUID.randomUUID();
        var anchor = new StaticRocketSegment(anchorId,
                Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())),
                Map.of(coreId, Set.of()), 25, 1);
        var core = new StaticRocketSegment(coreId,
                Set.of(new StaticRocketSegment.BlockData(new BlockPos(2, 0, 0), SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())),
                Map.of(anchorId, Set.of()), 25, 1);
        var rocket = new ActiveRocketData(Map.of(anchorId, anchor, coreId, core), Map.of(
                anchorId, new DynamicRocketSegment(100_000, 0, 0, Set.of(coreId)),
                coreId, new DynamicRocketSegment(100_000, 0, 0, Set.of(anchorId))));
        var anchorRef = SpaceSimulation.SegmentRef.of(anchor);
        var coreRef = SpaceSimulation.SegmentRef.of(core);
        var asteroidId = UUID.randomUUID();
        var earth = new SpaceSimulation.SpaceObjectData(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
                0, 0, 60_000, 9.81f, SpaceObjects.DetectionState.PRECISE);
        var asteroid = new SpaceSimulation.SpaceObjectData(asteroidId, SpaceObjects.ObjectType.ASTEROID,
                300_000, 0, 2_000, 0.01f, SpaceObjects.DetectionState.PRECISE);
        var arrive = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE);
        var connect = SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.CONNECT_ASTEROID)
                .withTarget(asteroidId).withOrbit(SpaceSimulation.OrbitBand.SURFACE)
                .withSegments(List.of(anchorRef));

        assertAsteroidOwnerAfterSplit(rocket, List.of(earth, asteroid), arrive, connect,
                coreRef, anchorRef, false);
        assertAsteroidOwnerAfterSplit(rocket, List.of(earth, asteroid), arrive, connect,
                anchorRef, coreRef, true);
    }
}
