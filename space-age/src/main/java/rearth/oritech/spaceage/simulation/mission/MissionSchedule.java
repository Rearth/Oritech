package rearth.oritech.spaceage.simulation.mission;

import net.minecraft.server.MinecraftServer;
import rearth.oritech.spaceage.simulation.SpaceAgeAdvancements;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionAddon;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionAddonType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.service.StationServiceRules;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * One pending wake-up per craft. Active craft run every few ticks, parked craft sleep until their next deadline or
 * a change notification. A sleeping craft with no deadline occupies no entry at all.
 * The queue is rebuilt from the saved missions on load.
 */
public final class MissionSchedule {

    static final int INTERVAL = 5;
    private static final int UPKEEP = SpaceBalance.STATION_KEEPING_INTERVAL_TICKS;
    final MissionSavedData data;
    private final TreeMap<Long, Set<MissionState>> queue = new TreeMap<>();
    // Parked craft with a pending upload. Only a coverage change can help them.
    private final Set<MissionState> waitingForLink = new HashSet<>();
    private final Set<MissionState> tugs = new HashSet<>();
    // Increases whenever a craft is added or removed, so clients know when they need the full fleet again.
    public long rosterRevision;
    long now;
    private long coverageRevision;
    private boolean started;
    private boolean orbitsChanged = true;

    MissionSchedule(MissionSavedData data) {

        this.data = data;
    }

    void register(MissionState state) {

        if (!started || state.ended) return;
        rosterRevision++;
        state.schedule = this;
        state.lastStep = now - state.savedMotion;
        state.savedMotion = 0;
        if (!state.position.asteroid().equals(FlightPlanAction.NO_TARGET)) tugs.add(state);
        if (SolarPower.stationary(state)) data.power.changed();
        if (state.position.slot() >= 0) orbitsChanged = true;
        enqueue(state, now + 1);
    }

    private void unschedule(MissionState state) {

        var bucket = queue.get(state.nextStep);
        if (bucket != null) {
            bucket.remove(state);
            if (bucket.isEmpty()) queue.remove(state.nextStep);
        }
        state.nextStep = Long.MAX_VALUE;
    }

    // Only ever moves the wake-up forward. Each run plans the next one from scratch.
    private void enqueue(MissionState state, long tick) {

        if (state.schedule != this || state.ended || state.nextStep <= tick) return;
        unschedule(state);
        state.nextStep = tick;
        queue.computeIfAbsent(tick, ignored -> new LinkedHashSet<>()).add(state);
    }

    public void wake(UUID id) {

        var state = data.craft.get(id);
        if (state != null) enqueue(state, Math.max(now, state.lastStep + 1));
    }

    // The program of this craft was edited.
    public void changed(MissionState state) {

        data.power.changed();
        data.communications.relay(state, state.poweredAntennas);
        wake(state.rocket.getRocketId());
    }

    public void remove(MissionState state) {

        unschedule(state);
        rosterRevision++;
        state.schedule = null;
        state.timingService = false;
        tugs.remove(state);
        waitingForLink.remove(state);
        data.communications.relay(state, 0);
        RocketDocking.disconnect(data, state.rocket.getRocketId());
        data.power.changed();
    }

    // Called at power boundaries, including brownouts and the end of a processing job.
    public void powerSolved(MissionState state, int antennas, double stored, double net, double epoch) {

        data.communications.relay(state, antennas);
        var action = state.action();
        if (state.poweredAntennas != antennas) {
            state.poweredAntennas = antennas;
            wake(state.rocket.getRocketId());
        }
        if (action == null) return;
        if (action.type().stationKeeping())
            for (var addon : action.addons())
                if (addon.type() == ActionAddonType.LOW_RF) scheduleRF(state, addon, stored, net, epoch);
    }

    private void scheduleRF(MissionState state, ActionAddon addon, double stored, double net, double epoch) {

        var initial = state.rocket.getStaticSegments().values().stream().mapToDouble(s -> s.initialRF()).sum();
        if (initial <= 0) return;
        var remaining = stored - initial * addon.value() / 100;
        if (remaining <= 0) wake(state.rocket.getRocketId());
        else if (net < 0) enqueue(state, Math.max(state.lastStep + 1, (long) Math.ceil(epoch + remaining / -net)));
    }

    public void tick(MinecraftServer server, SpaceSimulationSavedData systems, long tick) {

        if (!started) {
            started = true;
            now = tick - 1;
            RocketDocking.synchronize(data);
            RocketProcessingService.validateJobs(data);
            data.craft.values().forEach(this::register);
        }
        now = tick;

        // Settle drift and power first, both can wake craft for this tick.
        if (server != null) systems.tickAsteroids(server.overworld(), tugs, INTERVAL);
        data.power.tick(server, data, now);
        if (coverageRevision != data.communications.revision()) {
            coverageRevision = data.communications.revision();
            for (var state : waitingForLink) enqueue(state, now);
        }

        while (!queue.isEmpty() && queue.firstKey() <= now) {
            var due = queue.pollFirstEntry().getValue();
            for (var state : due) {
                state.nextStep = Long.MAX_VALUE;
                if (state.ended || state.schedule != this) continue;
                // Another event (for example a lost Sun orbit) may already have advanced the card.
                if (state.lastStep == now) enqueue(state, now + 1);
                else run(server, systems, state);
            }
        }

        // Apply everything the missions changed, so the new rates start with this tick.
        data.power.update(server, data, now);
        if (orbitsChanged) {
            SpaceAgeAdvancements.recordCompletedOrbits(data, systems);
            orbitsChanged = false;
        }
    }

    public void beforeCommand(MinecraftServer server, MissionState state) {

        if (state.schedule != this || state.lastStep >= now || state.nextStep == Long.MAX_VALUE || SolarPower.stationary(state))
            return;
        // Settle motion and fuel under the old program before accepting an edit.
        if (state.transfer == null && state.action() != null && state.position.vx() == 0 && state.position.vy() == 0)
            return;
        unschedule(state);
        run(server, SpaceSimulationSavedData.get(server), state);
        data.power.update(server, data, now);
    }

    private void run(MinecraftServer server, SpaceSimulationSavedData systems, MissionState state) {

        waitingForLink.remove(state);
        var system = systems.getOrCreate(state.owner);
        var elapsed = now - state.lastStep;
        var action = state.action();
        var position = state.position;

        // Free drift must be settled before an asteroid changes hands.
        if (server != null && action != null && (action.type() == ActionType.CONNECT_ASTEROID
                || tugs.contains(state) && (action.type() == ActionType.DECOUPLE || action.type() == ActionType.EXPLODE)))
            systems.flushAsteroids(server.overworld(), tugs);

        // Parked craft pay for antennas and jobs through their power account instead.
        var stationary = SolarPower.stationary(state);
        state.beginStep(now);
        if (!stationary) {
            SpaceCommunications.consume(state, elapsed);
            RocketProcessingService.workWhileMoving(data, state, (int) elapsed);
        }

        var before = state.actionTicks();
        MissionController.step(server, data, state, system, now, elapsed);
        if (state.ended) {
            remove(state);
            RocketProcessingService.validateJobs(data);
            return;
        }

        // Tell the other systems what this step changed.
        var p = state.position;
        if (!p.asteroid().equals(FlightPlanAction.NO_TARGET)) {
            tugs.add(state);
            system.moveAttached(p.asteroid(), p.x(), p.y(), p.vx(), p.vy(), state.rocket.getRocketId());
        } else tugs.remove(state);
        if (position.slot() != p.slot()) orbitsChanged = true;
        var transitioned = action != state.action();
        if (stationary != SolarPower.stationary(state) || stationary && (transitioned || !position.equals(p))) {
            data.communications.relay(state, 0);
            data.power.changed();
        }

        // The next card starts on the following tick.
        if (transitioned) {
            enqueue(state, now + 1);
            return;
        }
        state.timingService = state.transfer == null && state.actionTicks() > before;
        scheduleNext(state, action);
    }

    private void scheduleNext(MissionState state, FlightPlanAction action) {

        var stationary = SolarPower.stationary(state);
        if (action != null && action.type().stationKeeping()) {
            scheduleStationKeeping(state, action, stationary);
            return;
        }
        if (action == null || action.type() != ActionType.PROCESS) scheduleHostUpkeep(state);
        if (state.navigationBlocked()) return;
        if (action == null) {
            if (!stationary && (state.position.vx() != 0 || state.position.vy() != 0
                    || SpaceCommunications.poweredAntennas(state) > 0)) enqueue(state, now + INTERVAL);
            return;
        }

        // Cards which only wait for an event need at most their timeout.
        var elapsed = state.actionTicks();
        if (state.timingService && action.service().timeoutTicks() > 0)
            enqueue(state, now + Math.max(1, action.service().timeoutTicks() - elapsed));
        if (stationary && action.type() == ActionType.TRANSMIT_INFORMATION) {
            waitingForLink.add(state);
            return;
        }
        if (stationary && state.timingService && action.type() == ActionType.PROCESS) {
            // Processing pays upkeep at the start of each interval, even while it polls for a busy module.
            if (RocketDocking.visitorLink(data, state.rocket.getRocketId()) == null && SolarPower.output(state) <= 0)
                enqueue(state, now + UPKEEP - (elapsed - 1) % UPKEEP);
            // Power events wake the operator on completion.
            if (RocketProcessingService.waitingForJob(data, state)) return;
        }

        // Everything else is active work.
        if (state.status.equals(MissionState.STATUS_DESCENDING) || state.status.equals(MissionState.STATUS_EARTH_SCAN_QUEUED))
            enqueue(state, now + 1);
        else enqueue(state, now + (state.transfer == null ? INTERVAL : state.transfer.nextStepDelay(INTERVAL)));
    }

    private void scheduleHostUpkeep(MissionState state) {

        if (data.dockingLinks.isEmpty()) return;
        var id = state.rocket.getRocketId();
        if (data.dockingLinks.stream().noneMatch(link -> link.host().equals(id)) || SolarPower.output(state) > 0)
            return;
        if (now % UPKEEP == 0 && !StationServiceRules.upkeep(state, RocketDocking.mass(data, state), UPKEEP))
            state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
        enqueue(state, now + UPKEEP - now % UPKEEP);
    }

    private void scheduleStationKeeping(MissionState state, FlightPlanAction action, boolean stationary) {

        if (!stationary) enqueue(state, now + INTERVAL);
        if (!state.timingService) return;
        var elapsed = state.actionTicks();
        for (var addon : action.addons()) {
            if (addon.type() == ActionAddonType.LOW_RF) {
                var stored = state.rocket.getDynamicSegments().values().stream().mapToDouble(s -> s.rf()).sum();
                scheduleRF(state, addon, stored, state.powerReport.net(), now);
            }
            // Duration is checked before paying for the next tick.
            if (addon.type() == ActionAddonType.DURATION)
                enqueue(state, now + Math.max(1, addon.value() * (long) SpaceBalance.TICKS_PER_SECOND - elapsed + 1));
        }
        if (!stationary || SolarPower.output(state) <= 0) {
            // Check fuel immediately after each discrete correction.
            enqueue(state, now + (elapsed % UPKEEP == 0 ? 1 : UPKEEP - elapsed % UPKEEP));
        }
    }
}
