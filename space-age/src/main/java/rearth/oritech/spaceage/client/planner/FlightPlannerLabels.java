package rearth.oritech.spaceage.client.planner;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules;
import rearth.oritech.spaceage.simulation.AsteroidShape;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanBranch;
import rearth.oritech.spaceage.simulation.SpaceUnits;
import rearth.oritech.spaceage.simulation.flight.ParachuteLanding;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.TerminalState;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.power.BeamAperture;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.power.SpacePowerHardware;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.util.TooltipHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Shared planner text and validation, kept apart from screen layout.
 */
final class FlightPlannerLabels {

    private FlightPlannerLabels() {
    }

    static boolean endsCraft(FlightPlanBranch branch, RocketFlightPathCalculator.FlightPath flight) {

        return !branch.actions().isEmpty() && branch.actions().getLast().type() == ActionType.EXPLODE
                || flight.paths().stream().anyMatch(path -> path.branchId().equals(branch.id()) && path.terminalState().destroysCraft());
    }

    static List<Component> beamPreview(SpaceSimulation.FlightPlanAction action, ActiveRocketData rocket,
                                       SpaceSimulation.FlightPlannerSnapshot snapshot, RocketFlightPathCalculator.FlightPath flight) {

        var sample = flight.paths().stream().flatMap(path -> path.samples().stream())
                .filter(point -> point.actionId().equals(action.id())).findFirst().orElse(null);
        if (sample == null) return List.of(Component.translatable("screen.oritech_space_age.beam.preview_unavailable"));
        var hardware = SpacePowerHardware.scan(rocket.getStaticSegments().values().stream()
                .filter(segment -> sample.connectedSegments().contains(SpaceSimulation.SegmentRef.of(segment))).toList());
        var result = new ArrayList<Component>();
        var generation = hardware.solar() * SolarPower.multiplier(sample.x(), sample.y());
        result.add(Component.translatable("screen.oritech_space_age.beam.solar_generation", TooltipHelper.getEnergyText((long) generation)));
        var ground = action.targetId().equals(SpaceObjects.EARTH_ID);
        var target = snapshot.stations().stream().filter(station -> station.id().equals(action.targetId())).findFirst().orElse(null);
        if (!ground && target == null) {
            result.add(Component.translatable("screen.oritech_space_age.beam.preview_unavailable"));
            return result;
        }
        var distance = ground ? SpaceObjects.earthAltitude(sample.x(), sample.y())
                : Math.hypot(sample.x() - target.position().x(), sample.y() - target.position().y());
        var efficiency = BeamAperture.idealEfficiency(distance, hardware.focus(), ground);
        result.add(Component.translatable("screen.oritech_space_age.beam.ideal_efficiency", String.format(Locale.ROOT, "%.1f", efficiency * 100)));
        result.add(Component.translatable("screen.oritech_space_age.beam.ideal_arrival", TooltipHelper.getEnergyText((long) (hardware.throughput() * efficiency))));
        if (ground) result.add(Component.translatable("screen.oritech_space_age.beam.radius",
                String.format(Locale.ROOT, "%.1f", BeamAperture.footprint(distance, hardware.focus(), ground))));
        return result;
    }

    static Component actionName(SpaceSimulation.ActionType type) {

        return Component.translatable("screen.oritech_space_age.action." + type.name().toLowerCase(Locale.ROOT));
    }

    static Component actionTooltip(SpaceSimulation.ActionType type) {

        return Component.translatable("screen.oritech_space_age.action.tooltip."
                + type.name().toLowerCase(Locale.ROOT));
    }

    static Component blockedTooltip(RocketFlightPathCalculator.TerminalState state) {

        return Component.translatable("screen.oritech_space_age.blocked." + state.name().toLowerCase(Locale.ROOT))
                .withStyle(terminalStyle(state));
    }

    static ChatFormatting terminalStyle(TerminalState state) {

        return state == TerminalState.DESTROYED ? ChatFormatting.GOLD : ChatFormatting.RED;
    }

    static List<Component> blockedTooltip(RocketFlightPathCalculator.FlightPath flight, UUID actionId,
                                    RocketFlightPathCalculator.TerminalState state) {

        var processing = flight.processingEstimates().stream().filter(estimate -> estimate.actionId().equals(actionId)).findFirst().orElse(null);
        if (processing != null && !processing.issue().isEmpty())
            return List.of(Component.translatable("status.oritech_space_age." + processing.issue()).withStyle(ChatFormatting.RED));
        return flight.paths().stream().filter(path -> path.actionMoments().stream().anyMatch(moment -> moment.actionId().equals(actionId)))
                .findFirst()
                .map(path -> blockedTooltip(path, state)).orElseGet(() -> List.of(blockedTooltip(state)));
    }

    static List<Component> blockedTooltip(RocketFlightPathCalculator.CraftPath path, RocketFlightPathCalculator.TerminalState state) {

        return path.failure().map(failure -> failure.lines().stream().<Component>map(line -> line.withStyle(terminalStyle(state))).toList())
                .orElseGet(() -> List.of(blockedTooltip(state)));
    }

    static RocketFlightPathCalculator.ScanEstimate scanEstimate(RocketFlightPathCalculator.FlightPath flight, UUID actionId) {

        return flight.scanEstimates().stream().filter(estimate -> estimate.actionId().equals(actionId)).findFirst().orElse(null);
    }

    static RocketFlightPathCalculator.StationKeepingEstimate stationKeepingEstimate(
            RocketFlightPathCalculator.FlightPath flight, UUID actionId) {

        return flight.stationKeepingEstimates().stream()
                .filter(estimate -> estimate.actionId().equals(actionId)).findFirst().orElse(null);
    }

    static Component stationKeepingDuration(RocketFlightPathCalculator.StationKeepingEstimate estimate) {

        if (estimate != null && estimate.resourceLimit() == RocketFlightPathCalculator.StationKeepingEnd.SUSTAINABLE)
            return Component.translatable("screen.oritech_space_age.power.sustainable");
        if (estimate == null || !Double.isFinite(estimate.enduranceSeconds()))
            return Component.translatable("screen.oritech_space_age.action.station_keeping_unavailable");
        return Component.translatable("screen.oritech_space_age.action.hold_endurance."
                        + estimate.resourceLimit().name().toLowerCase(Locale.ROOT),
                holdTime(estimate.enduranceSeconds()));
    }

    static Component stationKeepingEnd(RocketFlightPathCalculator.StationKeepingEstimate estimate) {

        if (estimate == null) return Component.empty();
        if (estimate.end() == RocketFlightPathCalculator.StationKeepingEnd.SUSTAINABLE)
            return Component.translatable("screen.oritech_space_age.action.hold_no_end");
        return Component.translatable("screen.oritech_space_age.action.hold_end",
                holdTime(estimate.durationSeconds()),
                Component.translatable("screen.oritech_space_age.action.station_keeping_end."
                        + estimate.end().name().toLowerCase(Locale.ROOT)));
    }

    private static Component holdTime(double seconds) {

        var unit = seconds < 60 ? "seconds" : seconds < 1200 ? "minutes" : "days";
        var value = seconds < 60 ? seconds : seconds < 1200 ? seconds / 60 : seconds / 1200;
        return Component.translatable("screen.oritech_space_age.action.hold_time." + unit, String.format(Locale.ROOT, "%.1f", value));
    }

    static Component stationKeepingMode(SpaceSimulation.FlightPlanAction action) {

        return action.addons().isEmpty() ? Component.translatable("screen.oritech_space_age.action.hold_indefinitely")
                : Component.translatable("screen.oritech_space_age.action.continue_condition", addonSummary(action.addons().getFirst()));
    }

    static List<Component> stationKeepingDetails(RocketFlightPathCalculator.StationKeepingEstimate estimate) {

        var lines = new ArrayList<Component>();
        lines.add(stationKeepingDuration(estimate));
        if (estimate == null) return lines;
        lines.add(Component.translatable("screen.oritech_space_age.action.hold_power",
                String.format(Locale.ROOT, "%.1f", estimate.solarRFPerTick()),
                String.format(Locale.ROOT, "%.1f", estimate.antennaRFPerTick()),
                String.format(Locale.ROOT, "%.1f", estimate.correctionRFPerTick())));
        lines.add(Component.translatable("screen.oritech_space_age.action.hold_fuel",
                String.format(Locale.ROOT, "%.3f", estimate.fuelPercentPerMinute())));
        if (estimate.strangeMatterPerMinute() > 0)
            lines.add(Component.translatable("screen.oritech_space_age.action.hold_exotic",
                    String.format(Locale.ROOT, "%.3f", estimate.strangeMatterPerMinute())));
        lines.add(stationKeepingEnd(estimate));
        return lines;
    }

    static Component stationKeepingContinuation(SpaceSimulation.FlightPlanAction action, boolean followed) {

        return Component.translatable(!action.addons().isEmpty() ? "screen.oritech_space_age.action.hold_condition_help"
                : followed ? "screen.oritech_space_age.action.hold_following_warning" : "screen.oritech_space_age.action.hold_forever_help");
    }

    static Component scanEnergyLabel(RocketFlightPathCalculator.ScanEstimate estimate) {

        return estimate == null || estimate.requiredRF() == 0
                ? Component.translatable("screen.oritech_space_age.scan.energy_unknown")
                : Component.translatable("screen.oritech_space_age.scan.energy_estimate",
                TooltipHelper.getEnergyText(estimate.requiredRF()));
    }

    static List<Component> scanEnergyTooltip(RocketFlightPathCalculator.ScanEstimate estimate) {

        var lines = new ArrayList<Component>();
        lines.add(scanEnergyLabel(estimate));
        if (estimate != null) {
            if (estimate.requiredRF() > 0)
                lines.add(Component.translatable("screen.oritech_space_age.scan.energy_exact",
                        String.format(Locale.ROOT, "%,d", estimate.requiredRF())));
            lines.add(Component.translatable("screen.oritech_space_age.scan.energy_available", String.format(Locale.ROOT, "%,d", estimate.availableRF())));
            lines.add(Component.translatable("screen.oritech_space_age.scan.scanners", estimate.scanners()));
        }
        lines.add(Component.translatable("screen.oritech_space_age.scan.energy_help"));
        return lines;
    }

    static Component actionVelocity(SpaceSimulation.FlightPlanAction action) {

        if (action.type() != SpaceSimulation.ActionType.NAVIGATE_TO) {
            return Component.translatable("screen.oritech_space_age.action.no_velocity");
        }
        return switch (action.velocityMode()) {
            case ZERO -> Component.translatable("screen.oritech_space_age.action.velocity_zero");
            case MAXIMUM -> Component.translatable("screen.oritech_space_age.action.velocity_maximum");
            case CUSTOM ->
                    Component.translatable("screen.oritech_space_age.action.velocity_custom", action.targetVelocity());
        };
    }

    static boolean isEarthSurface(SpaceSimulation.FlightPlanAction action) {

        return action != null && action.type() == SpaceSimulation.ActionType.NAVIGATE_TO
                && action.targetId().equals(SpaceObjects.EARTH_ID)
                && action.orbit() == SpaceSimulation.OrbitBand.SURFACE;
    }

    static Component addonTypeName(SpaceSimulation.ActionAddonType type) {

        if (type.isAltitude()) return Component.translatable("screen.oritech_space_age.action.condition.altitude");
        return Component.translatable("screen.oritech_space_age.action.condition." + type.name().toLowerCase(Locale.ROOT));
    }

    static Component addonUnit(SpaceSimulation.ActionAddonType type) {

        return Component.translatable("screen.oritech_space_age.action.condition_unit." + type.name().toLowerCase(Locale.ROOT));
    }

    static Component addonSummary(SpaceSimulation.ActionAddon addon) {

        return Component.translatable("screen.oritech_space_age.action.condition_summary."
                + addon.type().name().toLowerCase(Locale.ROOT), addon.value());
    }

    static List<Component> addonTooltip(SpaceSimulation.ActionAddonType type) {

        return List.of(Component.translatable("screen.oritech_space_age.action.abort_tooltip"),
                Component.translatable("screen.oritech_space_age.action.condition_tooltip."
                        + type.name().toLowerCase(Locale.ROOT)));
    }

    static String formatAddonValue(SpaceSimulation.ActionAddonType type, double value) {

        return switch (type) {
            case DISTANCE_FROM_TARGET, ALTITUDE_BELOW, ALTITUDE_ABOVE -> String.format(Locale.ROOT, "%.0f m", value);
            case TIME_BEFORE_ARRIVAL, DURATION -> String.format(Locale.ROOT, "%.0f s", value);
            case DESIRED_UNCERTAINTY -> String.format(Locale.ROOT, "±%.0f blocks", value);
            case LOW_RF, LOW_FUEL -> String.format(Locale.ROOT, "%.0f%%", value);
        };
    }

    static Integer parseSpeedLimit(String text) {

        var value = text.strip().toLowerCase(Locale.ROOT);
        if (value.equals("max") || value.equals("maximum")) return 0;
        if (value.endsWith("m/s")) value = value.substring(0, value.length() - 3).strip();
        try {
            var speed = Integer.parseInt(value);
            return speed > 0 && speed <= 100_000 ? speed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer parseInteger(String text) {

        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer parseArrivalVelocity(String text) {

        var value = text.strip().toLowerCase(Locale.ROOT);
        if (value.endsWith("m/s")) value = value.substring(0, value.length() - 3).strip();
        try {
            var speed = Integer.parseInt(value);
            return speed >= 0 && speed <= 100_000 ? speed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer parseAddonValue(SpaceSimulation.ActionAddonType type, String value) {

        try {
            var result = Integer.parseInt(value.strip());
            return (result > 0 || result == 0 && type.isAltitude()) && RocketFlightPlanRules.clampAddonValue(type, result) == result
                    ? result : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static List<Component> parachuteTooltip(ParachuteLanding.Result result) {

        if (result.parachutes() == 0) return List.of();
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("screen.oritech_space_age.parachute.stats", result.parachutes(),
                SpaceUnits.mass(result.mass())));
        lines.add(Component.translatable("screen.oritech_space_age.parachute.braking", String.format(Locale.ROOT, "%.1f", result.deltaVReduction())));
        return lines;
    }

    static List<Component> arrivalTooltip(AsteroidImpactRules.ImpactPrediction prediction, UUID targetId) {

        var lines = new ArrayList<Component>();
        var outcomeColor = switch (prediction.outcome()) {
            case SAFE_APPROACH -> ChatFormatting.GREEN;
            case ROCKET_DESTRUCTION -> ChatFormatting.RED;
            case ASTEROID_FRAGMENTATION, HEAVY_IMPACT -> ChatFormatting.GOLD;
        };
        lines.add(Component.translatable("screen.oritech_space_age.arrival_outcome."
                + prediction.outcome().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.BOLD, outcomeColor));
        lines.add(Component.translatable("screen.oritech_space_age.arrival_relative_speed",
                String.format(Locale.ROOT, "%,.0f", prediction.relativeSpeedMetersPerSecond())));
        if (prediction.outcome() != AsteroidImpactRules.ArrivalOutcome.SAFE_APPROACH) {
            lines.add(Component.translatable("screen.oritech_space_age.arrival_energy", SpaceUnits.energy(prediction.totalEnergyJoules())));
            if (prediction.explosiveEnergyJoules() > 0)
                lines.add(Component.translatable("screen.oritech_space_age.arrival_energy_split", SpaceUnits.energy(prediction.kineticEnergyJoules()),
                        SpaceUnits.energy(prediction.explosiveEnergyJoules())).withStyle(ChatFormatting.GRAY));
        }
        // Landing sites, craters and recovered blocks only exist in the Overworld.
        var earth = targetId.equals(SpaceObjects.EARTH_ID);
        if (earth) {
            lines.add(Component.translatable("screen.oritech_space_age.arrival_position", prediction.landingX(), prediction.landingZ()));
            if (prediction.craterRadiusBlocks() > 0)
                lines.add(Component.translatable("screen.oritech_space_age.arrival_crater", prediction.craterRadiusBlocks()));
        }
        if (prediction.fragmentCount() > 0) addFragments(lines, prediction);
        if (earth && prediction.strange()) lines.add(Component.literal("???"));
        else if (earth && !prediction.recoverableMaterials().isEmpty()) {
            lines.add(Component.translatable("screen.oritech_space_age.arrival_recoverable"));
            prediction.recoverableMaterials().forEach(material -> lines.add(Component.translatable(
                    "screen.oritech_space_age.object.material_known", BuiltInRegistries.BLOCK.getValue(material.block()).getName(),
                    String.format(Locale.ROOT, "%,d", material.amount())).withStyle(ChatFormatting.GRAY)));
        }
        return lines;
    }

    private static void addFragments(List<Component> lines, AsteroidImpactRules.ImpactPrediction prediction) {

        lines.add(Component.translatable("screen.oritech_space_age.arrival_fragments."
                + prediction.fragmentationMode().name().toLowerCase(Locale.ROOT), prediction.fragmentCount()));
        for (int index = 0; index < prediction.fragments().size(); index++) {
            var fragment = prediction.fragments().get(index);
            var size = AsteroidShape.size(fragment.materials());
            var mass = SpaceUnits.mass(fragment.mass() * 1_000);
            // Partially surveyed asteroids have no known block counts to size chunks from.
            lines.add((size.width() == 0 ? Component.translatable("screen.oritech_space_age.arrival_fragment_unsized", index + 1, mass)
                    : Component.translatable("screen.oritech_space_age.arrival_fragment", index + 1, mass,
                    size.width(), size.height(), size.depth())).withStyle(ChatFormatting.GRAY));
        }
        // Resource bodies never shrink and report no remaining mass.
        if (prediction.remainingTargetMass() > 0) {
            var chipped = prediction.fragments().stream().mapToDouble(AsteroidImpactRules.AsteroidFragment::mass).sum();
            var share = prediction.remainingTargetMass() / (prediction.remainingTargetMass() + chipped) * 100;
            lines.add(Component.translatable("screen.oritech_space_age.arrival_remaining_asteroid",
                    SpaceUnits.mass(prediction.remainingTargetMass() * 1_000), String.format(Locale.ROOT, "%.0f", share)));
        }
    }

    static List<Component> releasedAsteroidTooltip(RocketFlightPathCalculator.AsteroidPath path) {

        if (path.earthImpact() == null) {
            return List.of(Component.translatable("screen.oritech_space_age.released_asteroid_miss"),
                    Component.translatable("screen.oritech_space_age.action.predicted_uncertainty",
                            path.landingUncertaintyBlocks()));
        }
        var lines = new ArrayList<>(arrivalTooltip(path.earthImpact(), SpaceObjects.EARTH_ID));
        lines.add(Component.translatable("screen.oritech_space_age.action.predicted_uncertainty", path.landingUncertaintyBlocks()));
        return lines;
    }
}
