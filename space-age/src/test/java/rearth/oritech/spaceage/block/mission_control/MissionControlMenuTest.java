package rearth.oritech.spaceage.block.mission_control;

import net.minecraft.core.BlockPos;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications.NetworkStatus;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.MissionForecast;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MissionControlMenuTest {

    private final ActiveRocketData rocket = new ActiveRocketData(Map.of(), Map.of());
    private final MissionControlMenu menu = new MissionControlMenu(1, null, BlockPos.ZERO);
    private final FlightPlanAction first = FlightPlanAction.create(ActionType.MAINTAIN_POSITION);
    private final FlightPlanAction second = FlightPlanAction.create(ActionType.EXPLODE);
    private final FlightPlan plan = FlightPlan.empty();

    private FlightPlan program(FlightPlanAction... actions) {

        return plan.withBranches(List.of(plan.root().withActions(List.of(actions))));
    }

    private void receive(FlightPlan program, boolean connected, FlightPlanAction... completed) {

        menu.updateMission(new MissionState.Telemetry(rocket, program, MissionState.Position.surface(), 0,
                MissionState.STATUS_READY, List.of(completed), 0), connected);
    }

    @Test
    void firstEmptyFleetSnapshotCreatesTheMapWithoutPoweredAntennas() {

        var earth = new SpaceObjectData(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
                SpaceObjects.EARTH_X, 0, SpaceObjects.EARTH_RADIUS, 9.81F, SpaceObjects.DetectionState.PRECISE);
        var payload = new MissionNetworking.FleetPayload(List.of(), UUID.randomUUID(), List.of(earth),
                0, 1, new NetworkStatus(0, 0, 0, 0), List.of(), List.of());
        menu.receiveFleet(payload, 0);
        assertEquals(1, menu.fleetRevision, "Initial system data must rebuild the screen even when fleet/network counts stay zero");
        assertEquals(List.of(earth), menu.fleetSnapshot.objects());
        assertEquals(payload.system(), menu.fleetSnapshot.simulationId());
        menu.receiveFleet(payload, 20);
        assertEquals(1, menu.fleetRevision, "Unchanged polls do not repeatedly rebuild the map");
        menu.receiveFleet(new MissionNetworking.FleetPayload(List.of(), UUID.randomUUID(), List.of(earth),
                0, 1, payload.network(), List.of(), List.of()), 40);
        assertEquals(2, menu.fleetRevision, "A different world/simulation also rebuilds the map");
    }

    @Test
    void incrementalPollKeepsSleepingEntriesAndFullSnapshotRemovesThem() {

        var system = UUID.randomUUID();
        var telemetry = new MissionState.Telemetry(rocket, plan, MissionState.Position.surface(), 0, MissionState.STATUS_READY);
        var link = new SpaceCommunications.Connection(false, 0, 0, "");
        var sleeper = new MissionNetworking.FleetEntry(UUID.randomUUID(), telemetry, false, true, link, MissionForecast.Navigation.EMPTY);
        var active = new MissionNetworking.FleetEntry(UUID.randomUUID(), telemetry, false, false, link, MissionForecast.Navigation.EMPTY);
        menu.receiveFleet(new MissionNetworking.FleetPayload(List.of(sleeper, active), system, List.of(),
                0, 1, menu.network, List.of(), List.of()), 0);
        var update = new MissionNetworking.FleetEntry(active.id(), telemetry, false, true, link, MissionForecast.Navigation.EMPTY);
        menu.receiveFleet(new MissionNetworking.FleetPayload(List.of(update), system, List.of(),
                20, 1, menu.network, List.of(), List.of(), true), 20);
        assertEquals(List.of(sleeper, update), menu.fleet);
        menu.receiveFleet(new MissionNetworking.FleetPayload(List.of(update), system, List.of(),
                40, 1, menu.network, List.of(), List.of()), 40);
        assertEquals(List.of(update), menu.fleet);
    }

    @Test
    void uneditedDraftFollowsTelemetryWithoutCreatingUnsentChanges() {

        receive(program(first, second), true);
        receive(program(second).withName("Updated by server"), true, first);
        assertEquals(menu.acceptedPlan, menu.getDraftFlightPlan());
        assertFalse(menu.hasMissionChanges(menu.getDraftFlightPlan()));
        assertFalse(menu.isDraftFlightPlanDirty());
    }

    @Test
    void disconnectedEditsBelongToTheMenuAndSurviveMissionProgress() {

        receive(program(first, second), true);
        menu.setDraftFlightPlan(program(first, second).withName("My draft"));
        receive(program(second), false, first);
        assertEquals(menu.acceptedPlan, menu.displayedPlan());
        assertEquals("My draft", menu.getDraftFlightPlan().name());
        assertEquals(List.of(second), menu.getDraftFlightPlan().root().actions());
        receive(program(second), true, first);
        assertEquals(menu.getDraftFlightPlan(), menu.displayedPlan());
        assertTrue(menu.hasMissionChanges(menu.displayedPlan()));
    }

    @Test
    void popupCommitCannotRestoreAnAlreadyCompletedCard() {

        receive(program(first, second), true);
        var editing = program(first, second).withName("Popup edit");
        receive(program(second), true, first);
        menu.setDraftFlightPlan(editing);
        assertEquals(List.of(second), menu.getDraftFlightPlan().root().actions());
        assertEquals("Popup edit", menu.getDraftFlightPlan().name());
    }
}
