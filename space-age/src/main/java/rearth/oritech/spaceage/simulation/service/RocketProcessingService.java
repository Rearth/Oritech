package rearth.oritech.spaceage.simulation.service;

import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlock;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.CraftPass;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketControllerState;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.HardwareRef;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Actions schedule finite passes; jobs advance once globally, even after a program edit.
 */
public final class RocketProcessingService {

    private RocketProcessingService() {
    }

    public static List<HardwareRef> modules(ActiveRocketData rocket) {

        return rocket.processingModules();
    }

    public static DynamicRocketSegment resources(ActiveRocketData rocket, HardwareRef ref) {

        return rocket.getDynamicSegments().get(RocketLayout.segmentId(rocket, ref.segment()));
    }

    public static RocketControllerState controller(ActiveRocketData rocket, HardwareRef ref) {

        if (!VacuumCrafterBlock.isCrafter(RocketLayout.state(rocket, ref.segment(), ref.position())))
            return null;
        var resources = resources(rocket, ref);
        return resources == null ? null : resources.crafters.get(ref.position());
    }

    /**
     * The segment holding the current pass, which has to be the same one every time.
     */
    public static DynamicRocketSegment passStorage(ActiveRocketData rocket) {

        return rocket.getDynamicSegments().entrySet().stream().min(Map.Entry.comparingByKey()).orElseThrow().getValue();
    }

    /**
     * Runs the processing card of one craft: start waiting recipes on idle machines, and finish once all are done.
     * The jobs themselves are advanced elsewhere.
     */
    public static void process(MissionSavedData data, MissionState state, SpaceSimulation system, FlightPlanAction action, Collection<RecipeHolder<VacuumRecipe>> recipes) {

        state.advanceAction();
        if (action.service().timeoutTicks() > 0 && state.actionTicks() > action.service().timeoutTicks()) {
            state.complete();
            state.status = "status.oritech_space_age.processing_timed_out";
            return;
        }

        var settings = action.settings().processing();
        var target = settings.host().equals(FlightPlanAction.NO_TARGET) ? state : RocketDocking.serviceHost(data, state, settings.host());
        if (target == null || settings.modules().isEmpty()
                || settings.modules().stream().anyMatch(ref -> controller(target.rocket, ref) == null)) {
            state.status = "status.oritech_space_age.module_missing";
            return;
        }

        if (!VacuumProcessing.zeroG(state.position.x(), state.position.y(), SpaceSimulation.GRAVITY_BODIES)) {
            state.status = MissionState.STATUS_REQUIRES_ZERO_G;
            return;
        }

        // Undocked craft pay for their position while they work.
        var link = RocketDocking.visitorLink(data, state.rocket.getRocketId());
        if (Math.hypot(state.position.vx(), state.position.vy()) <= .001 && link == null
                && (state.actionTicks() - 1) % SpaceBalance.STATION_KEEPING_INTERVAL_TICKS == 0
                && !StationServiceRules.upkeep(state, RocketDocking.mass(data, state), SpaceBalance.STATION_KEEPING_INTERVAL_TICKS)) {
            state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
            return;
        }

        // Pick the work once. Products of this pass are never used as new inputs.
        var storage = passStorage(state.rocket);
        if (storage.pass == null || !storage.pass.action().equals(action.id())) {
            var partner = link == null ? null : data.craft.get(link.host());
            var pairs = PhysicalCrafting.candidates(state.rocket, target.rocket, partner == null ? null : partner.rocket, settings, recipes);
            var running = (int) target.rocket.getDynamicSegments().values().stream().flatMap(r -> r.crafters.values().stream())
                    .flatMap(c -> c.jobs.stream()).filter(job -> job.operator().equals(state.rocket.getRocketId())).count();
            if (pairs.isEmpty() && running == 0) {
                state.status = "status.oritech_space_age.no_valid_input_pair";
                return;
            }

            storage.pass = new CraftPass(action.id(), pairs, pairs.size() + running);
        }

        // Hand waiting pairs to idle machines.
        var pass = storage.pass;
        var issue = "processing";
        for (var ref : settings.modules()) {
            var machine = controller(target.rocket, ref);
            if (machine.nextJob() != null) {
                issue = machine.nextJob().operator().equals(state.rocket.getRocketId()) ? "processing" : "module_busy";
                continue;
            }

            for (var pair : PhysicalCrafting.assignments(target.rocket, ref, pass.pending())) {
                var source = data.craft.get(pair.rocket());
                if (source == null || source.ended) {
                    pass.pending().remove(pair);
                    continue;
                }

                issue = PhysicalCrafting.start(target.rocket, ref, source.rocket, pair, recipes, state.rocket.getRocketId());
                if (issue.isEmpty()) data.power.changed();
                if (!issue.equals("module_busy")) pass.pending().remove(pair);
            }
        }
        state.serviceProgress = pass.total() - pass.pending().size();

        // Stop when the machine rocket cannot even power one tick of its cheapest job.
        var running = false;
        long required = Long.MAX_VALUE;
        for (var resources : target.rocket.getDynamicSegments().values()) {
            for (var machine : resources.crafters.values()) {
                var job = machine.nextJob();
                if (job == null || !job.operator().equals(state.rocket.getRocketId())) continue;
                running = true;
                if (job.rfPerTick() > 0) required = Math.min(required, job.rfPerTick());
            }
        }
        if (required != Long.MAX_VALUE) {
            var rf = target.rocket.getDynamicSegments().values().stream().mapToDouble(DynamicRocketSegment::rf).sum();
            var nextSolar = SolarPower.stationary(target) ? SolarPower.output(target) : 0;
            if (rf + nextSolar + target.powerReport.incoming() < required) {
                state.complete();
                state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
                return;
            }
        }

        state.status = "status.oritech_space_age." + (issue.isEmpty() ? "processing" : issue);
        if (pass.pending().isEmpty() && !running) {
            storage.pass = null;
            state.complete();
        } else if (action.service().timeoutTicks() > 0 && state.actionTicks() >= action.service().timeoutTicks()) {
            state.complete();
            state.status = "status.oritech_space_age.processing_timed_out";
        }
    }

    /**
     * Whether one of the selected machines is still working for this craft.
     */
    public static boolean waitingForJob(MissionSavedData data, MissionState state) {

        var settings = state.action().settings().processing();
        var target = settings.host().equals(FlightPlanAction.NO_TARGET) ? state : RocketDocking.serviceHost(data, state, settings.host());

        if (target == null || !SolarPower.stationary(target)) return false;
        return settings.modules().stream().map(ref -> controller(target.rocket, ref))
                .anyMatch(machine -> machine != null && machine.nextJob() != null
                        && machine.nextJob().operator().equals(state.rocket.getRocketId()));
    }

    /**
     * Advances the jobs of a craft that isn't parked, and therefore isn't part of the power network.
     */
    public static void workWhileMoving(MissionSavedData data, MissionState host, int elapsed) {

        if (modules(host.rocket).isEmpty() || !VacuumProcessing.zeroGForDuration(host.position.x(), host.position.y(),
                host.position.vx(), host.position.vy(), elapsed, SpaceSimulation.GRAVITY_BODIES)) return;

        for (var ref : modules(host.rocket)) {
            var machine = controller(host.rocket, ref);
            if (machine == null || machine.nextJob() == null) continue;

            var remaining = elapsed;
            while (remaining > 0 && machine.nextJob() != null) {
                var worked = PhysicalCrafting.work(host.rocket, ref, id -> data.craft.get(id).rocket, remaining);
                if (worked == 0) {
                    host.status = "status.oritech_space_age.processing_no_power";
                    break;
                }
                remaining -= worked;
            }
        }
    }

    // Reservations can become orphaned on load or loss of a participant.
    public static void validateJobs(MissionSavedData data) {

        for (var host : data.craft.values()) {
            for (var ref : modules(host.rocket)) {
                var machine = controller(host.rocket, ref);
                if (machine == null) continue;

                for (var job : List.copyOf(machine.jobs)) {
                    var source = data.craft.get(job.source().rocket());
                    if (source == null || source.ended) {
                        PhysicalCrafting.finish(machine, job, null, true);
                        continue;
                    }

                    if (host.ended || source != host && data.dockingLinks.stream().noneMatch(l ->
                            l.host().equals(host.rocket.getRocketId()) && l.visitor().equals(source.rocket.getRocketId())
                                    || l.visitor().equals(host.rocket.getRocketId()) && l.host().equals(source.rocket.getRocketId())))
                        PhysicalCrafting.finish(machine, job, source.rocket, true);
                }
            }
        }

        // A destroyed/removed machine cannot leave surviving freight locked forever.
        var jobs = data.craft.values().stream().flatMap(m -> m.rocket.getDynamicSegments().values().stream())
                .flatMap(r -> r.crafters.values().stream()).flatMap(c -> c.jobs.stream()).toList();
        for (var state : data.craft.values()) {
            if (state.ended) continue;
            for (var entry : state.rocket.getDynamicSegments().entrySet()) {
                var resources = entry.getValue();
                var orphaned = resources.reserved.keySet().stream().filter(pos -> jobs.stream().noneMatch(job ->
                        job.source().rocket().equals(state.rocket.getRocketId())
                                && entry.getKey().equals(RocketLayout.segmentId(state.rocket, job.source().controller().segment()))
                                && (pos.equals(job.source().left()) || pos.equals(job.source().right())))).toList();
                orphaned.forEach(pos -> resources.layout.put(pos, resources.reserved.remove(pos)));
            }
        }
    }

    /**
     * Whether this craft shares a running job with another one.
     */
    public static boolean remoteBusy(MissionSavedData data, UUID visitor) {

        return data.craft.values().stream().anyMatch(host -> host.rocket.getDynamicSegments().values().stream()
                .flatMap(r -> r.crafters.values().stream()).flatMap(c -> c.jobs.stream())
                .anyMatch(job -> !job.source().rocket().equals(host.rocket.getRocketId())
                        && (host.rocket.getRocketId().equals(visitor) || job.source().rocket().equals(visitor))));
    }

    public static void cancel(MissionSavedData data, UUID requester) {

        cancelJobs(data, Set.of(requester));

        var state = data.craft.get(requester);
        if (state != null) {
            data.schedule.wake(requester);
            passStorage(state.rocket).pass = null;
            if (state.action() != null && state.action().type() == ActionType.PROCESS) state.complete();
        }
    }

    public static void cancelJobs(MissionSavedData data, Set<UUID> requesters) {

        data.power.changed();

        // Either participant may cancel remote work. Restore inputs on their source, not on the machine.
        for (var host : data.craft.values()) {
            for (var resources : host.rocket.getDynamicSegments().values()) {
                for (var machine : resources.crafters.values()) {
                    for (var job : List.copyOf(machine.jobs)) {
                        if (!requesters.contains(job.operator()) && !requesters.contains(job.source().rocket())
                                && !requesters.contains(host.rocket.getRocketId()))
                            continue;

                        data.schedule.wake(job.operator());
                        var source = data.craft.get(job.source().rocket());
                        PhysicalCrafting.finish(machine, job, source == null || source.ended ? null : source.rocket, true);
                    }
                }
            }
        }

        data.setDirty();
    }
}
