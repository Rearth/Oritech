package rearth.oritech.spaceage.client.rocket;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.client.ui.render.PreviewEffect;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock.Type;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.flight.FlightMotion;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.CraftPath;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.PathPhase;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketFlight;
import rearth.oritech.spaceage.simulation.rocket.RocketPerformanceCalculator;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Shared nozzle placement and full-power/coast decisions for world and mission-control effects.
 */
public final class RocketThrusters {

    private static final Identifier CHEMICAL = OritechSpaceAge.id("textures/effect/thruster_chemical_strip.png");
    private static final Identifier EXOTIC = OritechSpaceAge.id("textures/effect/thruster_exotic_strip.png");
    private static final Identifier ION = OritechSpaceAge.id("textures/effect/thruster_ion_strip.png");

    // Blocks above the landing site where the streak is gone, and the distance over which it fades before that.
    private static final double STREAK_END_HEIGHT = 100;
    private static final double STREAK_FADE_BLOCKS = 100;
    // Slightly above the streak's end, so the canopy opens through the last flames.
    private static final double PARACHUTE_HEIGHT = 130;

    private RocketThrusters() {
    }

    public static List<Nozzle> nozzles(ActiveRocketData rocket) {

        var result = new ArrayList<Nozzle>();
        var hardware = rocket.hardware();
        for (var segment : rocket.getStaticSegments().values()) {
            var resources = rocket.getDynamicSegments().get(segment.segmentId());
            var engines = hardware.get(segment.segmentId());
            for (var block : segment.blocks()) {
                if (!(block.state().getBlock() instanceof RocketEngineBlock engine) || !RocketEngineBlock.isOrigin(block.state()))
                    continue;
                var seconds = switch (engine.getType()) {
                    case ION -> engines.ionSeconds(resources);
                    case EXOTIC -> engines.exoticSeconds(resources);
                    default -> engines.chemicalSeconds(resources);
                };
                var origin = Vec3.atLowerCornerOf(block.relativePos()).add(engine.exhaustOffset(block.state()));
                result.add(new Nozzle(SegmentRef.of(segment), block.relativePos(), origin,
                        engine.exhaustDirection(block.state()).normalize(), engine.exhaustScale(block.state()), engine.getType(), seconds));
            }
        }
        return List.copyOf(result);
    }

    public static boolean visible(RocketFlight flight, double time) {

        return flight != null && time >= flight.launchTick() && !flight.isInSpace(time)
                && (flight.impactTick() < 0 || time < flight.impactTick())
                && (flight.takeoffCollisionTick() < 0 || time < flight.takeoffCollisionTick());
    }

    public static boolean crashing(RocketFlight flight, double time) {

        return flight.reentryTick() >= 0 && time >= flight.reentryTick() && flight.impactSpeedMetersPerSecond() > 12;
    }

    public static boolean parachuteOpen(RocketFlight flight, double time) {

        return flight.reentryTick() >= 0 && time >= flight.reentryTick() && !crashing(flight, time)
                && RocketSimulationController.getRocketPosition(flight, time).y - flight.impactPosition().getY() <= PARACHUTE_HEIGHT;
    }

    /**
     * Plasma strength from 0 to 1. Controlled landings cool off shortly before touchdown, crashes burn until impact.
     */
    public static double reentryHeat(RocketFlight flight, double time) {

        if (flight.reentryTick() < 0 || time < flight.reentryTick() || time >= flight.impactTick()) return 0;
        var duration = Math.max(1, flight.impactTick() - flight.reentryTick());
        var height = Math.max(1, flight.orbitPosition().getY() - flight.impactPosition().getY());
        var fallen = RocketSimulationController.descentProgress((time - flight.reentryTick()) / duration,
                height, duration / 20.0, flight.impactSpeedMetersPerSecond());
        var fadeIn = Math.min(1, (time - flight.reentryTick()) / 8);
        return fadeIn * (crashing(flight, time) ? 1 - .5 * fallen : Math.clamp((height * (1 - fallen) - STREAK_END_HEIGHT) / STREAK_FADE_BLOCKS, 0, 1));
    }

    public static boolean firing(Nozzle nozzle, RocketFlight flight, double time) {

        if (!visible(flight, time) || crashing(flight, time) || nozzle.burnSeconds() <= 0) return false;
        // Physical descent is a compressed presentation of the final braking leg.
        if (flight.reentryTick() >= 0 && time >= flight.reentryTick()) return true;
        return (time - flight.launchTick()) / 20 < nozzle.burnSeconds();
    }

    public static Set<SegmentRef> firingSegments(MissionState.Telemetry telemetry, List<CraftPath> paths, double elapsedTicks) {

        if (!telemetry.status().equals(MissionState.STATUS_IN_FLIGHT) && !telemetry.status().equals(MissionState.STATUS_TRANSFER))
            return Set.of();
        var path = paths.stream().filter(candidate -> candidate.branchId().equals(telemetry.plan().root().id())).findFirst().orElse(null);
        if (path == null || path.samples().isEmpty()) return Set.of();
        var time = (telemetry.actionTicks() + elapsedTicks) / 20;
        if (time >= path.durationSeconds()) return Set.of();
        var sample = path.samples().get(FlightMotion.endIndex(path.samples(), time));
        return sample.phase() == PathPhase.COAST || sample.phase() == PathPhase.PARACHUTE ? Set.of() : sample.firingSegments();
    }

    public static boolean correctionBurn(MissionState.Telemetry telemetry, double elapsedTicks) {

        if (!telemetry.status().equals(MissionState.STATUS_MAINTAINING_POSITION) || telemetry.power().solar() > 0)
            return false;
        var performance = RocketPerformanceCalculator.calculate(telemetry.rocket());
        var duty = SpaceBalance.stationKeepingBurnSecondsPerSecond(performance.thrustNewtons(), performance.wetMassKilograms());
        // The simulation accounts for sparse full-power corrections as an average rate.
        return (telemetry.actionTicks() + elapsedTicks) % 100 < duty * 100;
    }

    public static PreviewEffect effect(Nozzle nozzle, double time) {

        var ion = nozzle.type() == Type.ION;
        var offset = Math.floorMod(nozzle.block().asLong(), 41);
        if (nozzle.type() == Type.EXOTIC) {
            var pulse = (float) Math.sin((time + offset) * Math.PI / 4);
            return new PreviewEffect(EXOTIC, nozzle.origin(), nozzle.direction(),
                    nozzle.scale() * (.94f - .12f * pulse), nozzle.scale() * (4.4f + .5f * pulse),
                    Math.floorMod((int) time + offset, 8), 8);
        }
        var phase = time * 2.7 + offset;
        var flicker = (float) (1 + .07 * Math.sin(phase));
        return new PreviewEffect(ion ? ION : CHEMICAL, nozzle.origin(), nozzle.direction(),
                nozzle.scale() * (ion ? .65f : 1.1f) * flicker,
                nozzle.scale() * (ion ? 2.8f : 3.6f) * flicker, Math.floorMod((int) phase, 4), 4);
    }

    public record Nozzle(SegmentRef segment, BlockPos block, Vec3 origin, Vec3 direction, float scale, Type type,
                         double burnSeconds) {
    }
}
