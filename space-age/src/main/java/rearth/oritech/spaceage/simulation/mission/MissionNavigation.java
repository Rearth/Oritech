package rearth.oritech.spaceage.simulation.mission;

import net.minecraft.server.MinecraftServer;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanBranch;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.flight.FlightMotion;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Compiles and plays one navigation card; arrival effects belong to MissionArrival.
 */
final class MissionNavigation {

    private MissionNavigation() {
    }

    static void tick(MinecraftServer server, MissionSavedData data, MissionState state, SpaceSimulation system, FlightPlanAction action, long tick) {

        tick(server, data, state, system, action, tick, 1);
    }

    static void tick(MinecraftServer server, MissionSavedData data, MissionState state, SpaceSimulation system, FlightPlanAction action, long tick, long elapsed) {

        var rendezvous = action.settings().docking();
        if (action.targetId().equals(rendezvous.host())) {
            var issue = RocketDocking.rendezvousIssue(data, state, rendezvous);
            if (!issue.isEmpty()) {
                state.status = "status.oritech_space_age." + issue;
                return;
            }
        }

        // Freeze the craft, the plan and the known objects when the transfer starts.
        if (state.transfer == null) {
            state.positionRevision++;
            state.resetAction();
            state.transfer = new ActiveTransfer(new MissionState.Telemetry(MissionState.copyRocket(state.rocket),
                    state.plan, state.position, tick, MissionState.STATUS_TRANSFER), system.knownObjects(state.knowledge),
                    RocketDocking.targetsForPlan(data, state));
            var p = state.position;
            state.position = p.placed(p.x(), p.y(), p.vx(), p.vy(), p.target(), p.orbit(), -1);
        }

        // Guidance is not saved, so it is compiled again after loading.
        if (state.transfer.path == null) {
            var frozenPlan = state.transfer.start.plan();
            var root = frozenPlan.root().withActions(List.of(action));
            var branches = new ArrayList<>(frozenPlan.branches());
            branches.removeIf(FlightPlanBranch::isRoot);
            branches.addFirst(root);
            state.transfer.path = RocketFlightPathCalculator.calculateFrom(state.transfer.start.rocket(), state.transfer.objects,
                    frozenPlan.withBranches(branches), state.transfer.start.position(), VacuumRecipe.all(server), state.transfer.stations);
        }

        var path = state.transfer.rootPath();
        if (path == null || path.samples().isEmpty()) {
            state.status = MissionState.STATUS_NO_FEASIBLE_TRANSFER;
            return;
        }

        var before = state.actionTicks() / 20.0;
        var after = Math.min(path.durationSeconds(), before + elapsed / 20d);
        var samples = path.samples();
        splitBoosters(data, state, before);

        // Play each path interval of this batch with its own resource rates.
        for (int index = Math.max(1, FlightMotion.endIndex(samples, before)); index < samples.size(); index++) {
            var previous = samples.get(index - 1);
            var next = samples.get(index);
            if (previous.timeSeconds() >= after) break;
            var duration = Math.max(0, Math.min(after, next.timeSeconds()) - Math.max(before, previous.timeSeconds()));
            if (duration <= 0) continue;

            var insufficient = state.rocket.getStaticSegments().entrySet().stream().anyMatch(entry -> {
                var rate = next.resourceRates().get(SegmentRef.of(entry.getValue()));
                var resources = state.rocket.getDynamicSegments().get(entry.getKey());
                return rate != null && (resources.fuel() + 1e-6 < rate.fuel() * duration
                        || resources.strangeMatter + 1e-6 < rate.strangeMatter() * duration
                        || resources.rf() + 1e-6 < rate.rf() * duration);
            });
            if (insufficient) {
                state.resetAction();
                state.status = MissionState.STATUS_REPLANNING;
                return;
            }

            state.rocket.getStaticSegments().forEach((id, segment) -> {
                var rate = next.resourceRates().get(SegmentRef.of(segment));
                if (rate != null) rate.apply(state.rocket.getDynamicSegments().get(id), duration);
            });

            var time = Math.min(after, next.timeSeconds());
            state.position = FlightMotion.position(samples, time, state.position);
            splitBoosters(data, state, time);
        }

        state.position = FlightMotion.position(samples, after, state.position);
        state.transfer.ticks += elapsed;
        state.status = MissionState.STATUS_IN_FLIGHT;
        MissionArrival.tick(server, data, state, system, action, path, after);
    }

    private static void splitBoosters(MissionSavedData data, MissionState state, double time) {

        for (var event : state.transfer.path.boosterEvents()) {
            if (!event.branchId().equals(state.plan.root().id()) || event.timeSeconds() > time) continue;
            var id = RocketLayout.segmentId(state.rocket, event.segment());
            if (id != null) {
                var child = MissionController.split(data, state, Set.of(id), event.id());
                var p = child.position;
                child.position = new MissionState.Position(p.x(), p.y(), p.vx(), p.vy(), p.target(), p.orbit(), p.slot(),
                        event.stage(), p.asteroid(), p.anchor(), p.headingX(), p.headingY());
            }
        }
    }
}
