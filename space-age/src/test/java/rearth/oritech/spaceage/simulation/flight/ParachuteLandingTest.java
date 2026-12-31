package rearth.oritech.spaceage.simulation.flight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ArrivalVelocityMode;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.PathPhase;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.TerminalState;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParachuteLandingTest {

    @Test
    void parachutesOnlyWorkForSoftEarthSurfaceArrivals() {

        var action = FlightPlanAction.create(ActionType.NAVIGATE_TO).withTarget(SpaceObjects.EARTH_ID).withOrbit(OrbitBand.SURFACE);
        assertTrue(ParachuteLanding.eligible(action));
        assertTrue(ParachuteLanding.eligible(action.withVelocity(ArrivalVelocityMode.CUSTOM, 12)));
        assertFalse(ParachuteLanding.eligible(action.withVelocity(ArrivalVelocityMode.CUSTOM, 13)));
        assertFalse(ParachuteLanding.eligible(action.withVelocity(ArrivalVelocityMode.MAXIMUM, 0)));
        assertFalse(ParachuteLanding.eligible(action.withOrbit(OrbitBand.LOW)));
        assertFalse(ParachuteLanding.eligible(action.withTarget(UUID.randomUUID())));
    }

    private static ActiveRocketData capsule(int parachutes) {

        var id = UUID.randomUUID();
        var blocks = new HashSet<StaticRocketSegment.BlockData>();
        blocks.add(new StaticRocketSegment.BlockData(BlockPos.ZERO, Blocks.IRON_BLOCK.defaultBlockState()));
        for (int i = 1; i <= parachutes; i++)
            blocks.add(new StaticRocketSegment.BlockData(BlockPos.ZERO.above(i), SpaceAgeBlocks.PARACHUTE.get().defaultBlockState()));
        return new ActiveRocketData(Map.of(id, new StaticRocketSegment(id, blocks, Map.of(), 8, 0)),
                Map.of(id, new DynamicRocketSegment(0, 0, 0, Set.of())));
    }

    @Test
    void enoughParachutesLandACapsuleWithoutEngines() {

        var action = FlightPlanAction.create(ActionType.NAVIGATE_TO).withTarget(SpaceObjects.EARTH_ID).withOrbit(OrbitBand.SURFACE);
        var empty = FlightPlan.empty();
        for (var fall : new double[][]{{9_900, 0}, {9_900, 300}, {30_000, 0}}) {
            for (var arrival : new int[]{0, 10}) {
                var landing = action.withVelocity(ArrivalVelocityMode.CUSTOM, arrival);
                var plan = empty.withBranches(List.of(empty.root().withActions(List.of(landing))));
                var start = new MissionState.Position(SpaceObjects.EARTH_X + SpaceObjects.EARTH_RADIUS + fall[0], 0, -fall[1], 0,
                        SpaceObjects.EARTH_ID, OrbitBand.LOW, -1, 1, FlightPlanAction.NO_TARGET, new SegmentRef(BlockPos.ZERO));
                var name = "altitude=" + fall[0] + " speed=" + fall[1] + " arrival=" + arrival;
                var path = RocketFlightPathCalculator.calculateFrom(capsule(4), SpaceSimulation.GRAVITY_BODIES, plan, start).paths().getFirst();
                assertEquals(TerminalState.READY, path.terminalState(), name);
                assertEquals(arrival, path.samples().getLast().speedMetersPerSecond(), .05, name);
                assertTrue(path.samples().stream().filter(sample -> sample.phase() == PathPhase.PARACHUTE)
                        .allMatch(sample -> SpaceObjects.earthAltitude(sample.x(), sample.y()) <= SpaceBalance.ATMOSPHERE_HEIGHT), name);

                var overloaded = RocketFlightPathCalculator.calculateFrom(capsule(1), SpaceSimulation.GRAVITY_BODIES, plan, start).paths().getFirst();
                assertEquals(TerminalState.NO_FEASIBLE_TRANSFER, overloaded.terminalState(), name);
                assertEquals("parachute_landing", overloaded.failure().orElseThrow().reason(), name);
            }
        }
    }
}
