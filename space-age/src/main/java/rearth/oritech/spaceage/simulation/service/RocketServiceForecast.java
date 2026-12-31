package rearth.oritech.spaceage.simulation.service;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathState.Context;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathState.Craft;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathState.Segment;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Runs service cards on copied rocket state, including physical recipe cells and resource pools.
 */
public final class RocketServiceForecast {

    private RocketServiceForecast() {
    }

    /**
     * Runs all recipes of a processing card, including the RF and position keeping they need.
     */
    public static boolean process(FlightPlanAction action, Craft craft, Context context) {

        // Machines are either on this craft or on the station it is docked to.
        var settings = action.settings().processing();
        var target = settings.host().equals(FlightPlanAction.NO_TARGET) ? craft
                : settings.host().equals(craft.dockedHost) ? context.stationCraft.get(settings.host()) : null;
        if (target == null || settings.modules().isEmpty()) return processIssue(action, context, "module_missing");
        if (!VacuumProcessing.zeroG(craft.x, craft.y, context.objects.values()))
            return processIssue(action, context, "requires_zero_g");

        var visitor = snapshot(craft);
        var machines = target == craft ? visitor : snapshot(target);
        var pass = RocketProcessingService.passStorage(visitor).pass;

        // Own machines can also use the cargo of the station.
        var partner = context.stationCraft.get(craft.dockedHost);
        var freight = target == craft && partner != null ? snapshot(partner) : null;
        Function<UUID, ActiveRocketData> sources = id -> id.equals(visitor.getRocketId()) ? visitor
                : id.equals(machines.getRocketId()) ? machines
                : freight != null && id.equals(freight.getRocketId()) ? freight : null;

        // Everything runs on snapshots until the card ends.
        Runnable commit = () -> {
            apply(craft, visitor);
            if (target != craft) apply(target, machines);
            if (freight != null) apply(partner, freight);
        };

        // Continue a pass that is already running, otherwise pick the work now.
        var pending = pass != null && pass.action().equals(action.id()) ? new ArrayList<>(pass.pending())
                : new ArrayList<>(PhysicalCrafting.candidates(visitor, machines, freight, settings, context.recipes));
        var existing = machines.getDynamicSegments().values().stream().flatMap(r -> r.crafters.values().stream())
                .anyMatch(m -> m.nextJob() != null && m.nextJob().operator().equals(craft.craftId));
        if (pending.isEmpty() && !existing) return processIssue(action, context, "no_valid_input_pair");

        var assignments = new ArrayList<RocketFlightPathCalculator.WorkAssignment>();
        var skipped = new ArrayList<String>();
        long totalRF = 0;
        var elapsed = 0;
        var products = new LinkedHashSet<Identifier>();
        var timedOut = false;

        // Jump to the next machine completion instead of simulating every recipe tick.
        while (!pending.isEmpty() || settings.modules().stream().anyMatch(ref -> {
            var m = RocketProcessingService.controller(machines, ref);
            return m != null && m.nextJob() != null && m.nextJob().operator().equals(craft.craftId);
        })) {
            var startIssue = "";

            // Hand waiting pairs to idle machines.
            for (var ref : settings.modules()) {
                var machine = RocketProcessingService.controller(machines, ref);
                if (machine == null) return processIssue(action, context, "module_missing");
                if (machine.nextJob() != null) continue;

                for (var pair : PhysicalCrafting.assignments(machines, ref, pending)) {
                    var source = sources.apply(pair.rocket());
                    if (source == null) return processIssue(action, context, "module_missing");

                    var issue = PhysicalCrafting.start(machines, ref, source, pair, context.recipes, craft.craftId);
                    if (issue.isEmpty()) {
                        assignments.add(new RocketFlightPathCalculator.WorkAssignment(ref, pair));
                    } else {
                        startIssue = issue;
                        skipped.add(issue + " (" + pair.controller().position().toShortString() + ")");
                    }
                    if (!issue.equals("module_busy")) pending.remove(pair);
                }
            }

            var jobs = settings.modules().stream().map(ref -> RocketProcessingService.controller(machines, ref))
                    .filter(m -> m.nextJob() != null && m.nextJob().operator().equals(craft.craftId)).toList();
            if (jobs.isEmpty()) return processIssue(action, context, startIssue.isEmpty() ? "module_busy" : startIssue);

            // Skip ahead to the first finished job, unless the timeout or an empty battery comes earlier.
            var ticks = jobs.stream().mapToInt(m -> m.nextJob().remaining()).min().orElse(0);
            if (action.service().timeoutTicks() > 0) ticks = Math.min(ticks, action.service().timeoutTicks() - elapsed);
            var rate = jobs.stream().mapToLong(m -> m.nextJob().rfPerTick()).sum();
            var available = machines.getDynamicSegments().values().stream().mapToLong(r -> r.availableRF).sum();
            var solar = Math.hypot(target.velocityX, target.velocityY) <= .001 ? SolarPower.output(target) : 0;
            if (rate > solar) ticks = (int) Math.min(ticks, Math.max(1, available / (rate - solar)));

            if (ticks <= 0) {
                if (action.service().timeoutTicks() > 0) {
                    elapsed = action.service().timeoutTicks();
                    timedOut = true;
                    break;
                }

                commit.run();
                craft.blockedState = RocketFlightPathCalculator.TerminalState.NOT_ENOUGH_SERVICE_RF;
                return processIssue(action, context, "processing_no_power");
            }

            if (solar > 0) {
                // Forecast a continuous supply over this work interval; clamp surplus after the jobs spend it.
                var battery = machines.getDynamicSegments().values().iterator().next();
                battery.setResources(battery.fuel(), battery.rf() + solar * ticks);
            }

            var progressed = false;
            for (var ref : settings.modules()) {
                var machine = RocketProcessingService.controller(machines, ref);
                var job = machine.nextJob();
                if (job == null || !job.operator().equals(craft.craftId)) continue;

                var batch = List.copyOf(machine.jobs);
                var worked = PhysicalCrafting.work(machines, ref, sources, ticks);
                totalRF += (long) worked * job.rfPerTick();
                progressed |= worked > 0;

                for (var work : batch) {
                    if (work.elapsed() + worked >= work.duration())
                        products.add(BuiltInRegistries.ITEM.getKey(work.result().getBlock().asItem()));
                }
            }

            // The machines ran out of power.
            if (!progressed) {
                if (action.service().timeoutTicks() > 0) {
                    elapsed = action.service().timeoutTicks();
                    timedOut = true;
                    break;
                }

                commit.run();
                craft.blockedState = RocketFlightPathCalculator.TerminalState.NOT_ENOUGH_SERVICE_RF;
                return processIssue(action, context, "processing_no_power");
            }

            // Drop the solar power that didn't fit into the batteries.
            for (var battery : machines.getDynamicSegments().values())
                battery.setResources(battery.fuel(), Math.min(battery.rf(), battery.rfCapacity));

            elapsed += ticks;
            if (action.service().timeoutTicks() > 0 && elapsed >= action.service().timeoutTicks()) {
                timedOut = true;
                break;
            }
        }
        commit.run();

        // The craft keeps drifting or has to hold its position in the meantime.
        if (!VacuumProcessing.zeroGForDuration(craft.x, craft.y, craft.velocityX, craft.velocityY, elapsed, context.objects.values()))
            return processIssue(action, context, "requires_zero_g");
        if (!upkeep(craft, context, elapsed)) return processIssue(action, context, "station_keeping_exhausted");

        context.processingEstimates.add(new RocketFlightPathCalculator.ProcessingEstimate(action.id(), List.copyOf(products), elapsed, totalRF,
                (long) target.segments.values().stream().mapToDouble(seg -> seg.rf()).sum(),
                timedOut ? "processing_timed_out" : "", target != craft, assignments, skipped));

        craft.x += craft.velocityX * elapsed / 20;
        craft.y += craft.velocityY * elapsed / 20;
        craft.time += elapsed / 20.0;

        craft.addSample(RocketFlightPathCalculator.PathPhase.COAST, craft.currentTarget, action.id());
        return true;
    }

    private static ActiveRocketData snapshot(Craft craft) {

        // Keep launch topology as the baseline; the copy owns all mutable layouts and jobs.
        var structures = new HashMap<UUID, StaticRocketSegment>();
        var resources = new HashMap<UUID, DynamicRocketSegment>();
        craft.segments.values().forEach(segment -> {
            var r = segment.physical.copy();
            structures.put(segment.structure.segmentId(), segment.structure);
            resources.put(segment.structure.segmentId(), r);
        });
        return new ActiveRocketData(craft.craftId, structures, resources, null);
    }

    private static void apply(Craft craft, ActiveRocketData rocket) {

        // Products change mass and explosives as well as resources for the following navigation card.
        craft.segments.replaceAll((ref, segment) -> {
            var id = RocketLayout.segmentId(rocket, ref);
            var r = rocket.getDynamicSegments().get(id);
            return new Segment(segment.structure, r);
        });
    }

    private static boolean processIssue(FlightPlanAction action, Context context, String issue) {

        context.processingEstimates.add(new RocketFlightPathCalculator.ProcessingEstimate(action.id(), List.of(), 0, 0, 0, issue,
                !action.settings().processing().host().equals(FlightPlanAction.NO_TARGET)));
        return false;
    }

    /**
     * Docks to the frozen target of the card, if it hasn't moved and the port is still free.
     */
    public static boolean dock(FlightPlanAction action, Craft craft, Context context) {

        var docking = action.settings().docking();
        var target = context.stations.get(docking.host());
        if (target == null || target.id().equals(craft.craftId) || !craft.dockedHost.equals(FlightPlanAction.NO_TARGET)
                || target.revision() != docking.revision() || !target.ports().contains(docking.hostPort())
                || context.claimedPorts.getOrDefault(docking.host(), Set.of()).contains(docking.hostPort())
                || !craft.segments.containsKey(docking.localPort().segment())
                || Math.hypot(target.position().x() - docking.x(), target.position().y() - docking.y()) > .001)
            return false;

        // Docking only attaches ports; a preceding Navigate To owns the approach and its fuel cost.
        if (!craft.currentTarget.equals(target.id())
                || !RocketDocking.atRendezvous(craft.x, craft.y, craft.velocityX, craft.velocityY, docking))
            return false;

        var host = context.stationCraft.get(target.id());

        // A depleted station still holds its coordinate and can receive a rescue supply.
        StationServiceRules.forecast(host, Math.max(0, craft.time - host.time) * 20);
        host.time = craft.time;

        craft.x = docking.x();
        craft.y = docking.y();
        craft.dockedHost = target.id();
        craft.dockedHostPort = docking.hostPort();
        craft.occupiedPortSegments.add(docking.localPort().segment());
        context.claimedPorts.computeIfAbsent(docking.host(), ignored -> new HashSet<>()).add(docking.hostPort());

        exchange(action, craft, host);
        return true;
    }

    /**
     * Leaves the current host, after moving the selected cargo.
     */
    public static boolean undock(FlightPlanAction action, Craft craft, Context context) {

        if (craft.dockedHost.equals(FlightPlanAction.NO_TARGET)) return false;

        var host = context.stationCraft.get(craft.dockedHost);
        if (host == null) return false;

        // Inputs of running recipes can't leave.
        if (host.segments.values().stream().flatMap(seg -> seg.physical.crafters.values().stream()).flatMap(m -> m.jobs.stream())
                .anyMatch(job -> job.source().rocket().equals(craft.craftId)))
            return false;

        exchange(action, craft, host);

        var claimed = context.claimedPorts.get(craft.dockedHost);
        if (claimed != null) claimed.remove(craft.dockedHostPort);

        craft.dockedHost = FlightPlanAction.NO_TARGET;
        craft.dockedHostPort = RocketServiceSettings.HardwareRef.NONE;
        craft.occupiedPortSegments.clear();
        return true;
    }

    private static void exchange(FlightPlanAction action, Craft craft, Craft host) {

        var visitor = snapshot(craft);
        var station = snapshot(host);
        RocketCargoTransfer.exchange(visitor, station, action.settings().exchange());
        apply(craft, visitor);
        apply(host, station);
    }

    /**
     * Spends the resources for the time spent working. Docked craft are held in place by their host.
     */
    private static boolean upkeep(Craft craft, Context context, double ticks) {

        if (ticks <= 0) return true;

        if (!craft.dockedHost.equals(FlightPlanAction.NO_TARGET)) {
            var host = context.stationCraft.get(craft.dockedHost);
            if (host == null || !StationServiceRules.forecast(host, ticks, host.mass() + craft.mass(), false))
                return false;

            craft.segments.values().forEach(s -> s.spendRF(StationServiceRules.antennaRF(s.hardware, ticks)));
            host.time += ticks / 20;
            return true;
        }

        if (Math.hypot(craft.velocityX, craft.velocityY) <= .001)
            return StationServiceRules.forecast(craft, ticks, craft.mass(), false);

        // Drifting craft only power their antennas.
        craft.segments.values().forEach(s -> s.spendRF(StationServiceRules.antennaRF(s.hardware, ticks)));
        return true;
    }
}
