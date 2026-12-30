package rearth.oritech.spaceage.simulation.power;

import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Slots describe stationary destinations, rather than propagated physical orbits.
 */
final class SunOrbitRules {

    private SunOrbitRules() {
    }

    static void validate(MissionSavedData data) {

        var occupied = new HashMap<UUID, Set<Integer>>();
        for (var state : data.craft.values().stream().sorted(Comparator.comparing(s -> s.rocket.getRocketId())).toList()) {
            if (state.ended || !state.position.target().equals(SpaceSimulation.SUN_ID)
                    || state.action() != null && state.action().type() == ActionType.NAVIGATE_TO) continue;
            if (SolarPower.output(state) <= 0) {
                release(data, state, MissionState.STATUS_SOLAR_LOST);
                continue;
            }
            // Solar power is still required for pass-through craft, but they never enter the slot roster.
            if (state.position.slot() < 0 || RocketDocking.visitorLink(data, state.rocket.getRocketId()) != null)
                continue;
            var used = occupied.computeIfAbsent(state.owner, ignored -> new HashSet<>());
            var slot = SpaceBalance.freeSlot(state.position.slot(), used);
            if (slot != state.position.slot()) {
                if (slot >= SpaceBalance.slots(SpaceSimulation.SUN_ID, OrbitBand.SOLAR)) {
                    release(data, state, MissionState.STATUS_ORBIT_FULL);
                    continue;
                }
                var angle = Math.PI + slot * Math.PI * 2 / SpaceBalance.slots(SpaceSimulation.SUN_ID, OrbitBand.SOLAR);
                state.position = state.position.placed(Math.cos(angle) * SpaceBalance.SOLAR_MIN_DISTANCE, Math.sin(angle) * SpaceBalance.SOLAR_MIN_DISTANCE,
                        0, 0, SpaceSimulation.SUN_ID, OrbitBand.SOLAR, slot);
            }
            used.add(slot);
        }
    }

    private static void release(MissionSavedData data, MissionState state, String reason) {

        var p = state.position;
        state.position = p.placed(p.x(), p.y(), 0, 0, FlightPlanAction.NO_TARGET, OrbitBand.TIGHT, -1);
        if (state.action() != null) state.complete();
        state.status = reason;

        data.schedule.wake(state.rocket.getRocketId());
        RocketDocking.disconnect(data, state.rocket.getRocketId());
    }
}
