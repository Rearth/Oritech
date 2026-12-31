package rearth.oritech.spaceage.client.starmap;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import rearth.oritech.spaceage.simulation.SpaceGravity;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.AsteroidShape;
import rearth.oritech.spaceage.simulation.SpaceUnits;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Builds the map's object, route, and stage tooltips from immutable display data.
 */
final class StarMapTooltip {

    private StarMapTooltip() {
    }

    static List<Component> build(Separation separation, SpaceSimulation.SpaceObjectData object,
                                 RocketStarMapWidget.NavigationSelection selection,
                                 PathPoint pathPoint, SpaceSimulation.FlightPlan plan,
                                 Map<SpaceSimulation.SegmentRef, String> defaultSegmentNames,
                                 Map<UUID, Map<SpaceSimulation.SegmentRef, String>> branchSegmentNames,
                                 Function<UUID, SpaceSimulation.SpaceObjectData> objectById, Map<UUID, Component> craftNames) {

        if (separation != null) {
            var lines = new ArrayList<Component>();
            lines.add(Component.translatable("screen.oritech_space_age.separation_stage", separation.stage()).withStyle(ChatFormatting.BOLD));
            lines.add(Component.translatable("screen.oritech_space_age.separation_time", format(separation.timeSeconds())));
            separation.segments().forEach(segment -> lines.add(Component.literal("• " + segmentName(plan, defaultSegmentNames, segment))));
            return lines;
        }
        if (object != null) return objectTooltip(object, selection, craftNames);
        if (pathPoint == null) return List.of();

        var sample = pathPoint.sample();
        var segmentNames = branchSegmentNames.getOrDefault(pathPoint.branchId(), defaultSegmentNames);
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("screen.oritech_space_age.path_state", sample.stage(), pathPhaseName(sample.phase())).withStyle(ChatFormatting.BOLD));
        lines.add(Component.translatable("screen.oritech_space_age.path_speed", formatSpeed(pathPoint.speedMetersPerSecond())));

        for (var branch : plan.branches()) {
            if (!branch.id().equals(pathPoint.branchId())) continue;
            for (int i = 0; i < branch.actions().size(); i++) {
                var action = branch.actions().get(i);
                if (!action.id().equals(sample.actionId())) continue;
                var target = objectById.apply(sample.targetId());
                if (target != null) lines.add(Component.translatable("screen.oritech_space_age.path_action", i + 1,
                        RocketStarMapWidget.objectName(target)));
            }
        }

        lines.add(Component.translatable("screen.oritech_space_age.path_connected"));
        addSegmentNames(lines, sample.connectedSegments(), plan, segmentNames);

        if (!sample.attachedAsteroidId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) {
            var asteroid = objectById.apply(sample.attachedAsteroidId());
            if (asteroid != null) lines.add(Component.translatable("screen.oritech_space_age.path.attached_asteroid",
                    RocketStarMapWidget.objectName(asteroid)));
        }

        lines.add(Component.translatable("screen.oritech_space_age.path_firing"));
        if (sample.firingSegments().isEmpty()) lines.add(Component.translatable("screen.oritech_space_age.path_none"));
        else addSegmentNames(lines, sample.firingSegments(), plan, segmentNames);

        return lines;
    }

    private static List<Component> objectTooltip(SpaceSimulation.SpaceObjectData object,
                                                 RocketStarMapWidget.NavigationSelection selection,
                                                 Map<UUID, Component> craftNames) {

        var lines = new ArrayList<Component>();
        lines.add(RocketStarMapWidget.objectName(object).copy().withStyle(ChatFormatting.BOLD));

        if (object.strange()) {
            lines.add(Component.translatable("screen.oritech_space_age.object.mass", SpaceUnits.mass(object.mass() * 1_000)));
            lines.add(Component.translatable("screen.oritech_space_age.object.unknown_size"));
            lines.add(Component.translatable("screen.oritech_space_age.object.velocity", "???"));
            lines.add(Component.translatable("screen.oritech_space_age.object.materials").append(" ???"));
            return lines;
        }

        if (selection != null && selection.orbit() != SpaceSimulation.OrbitBand.SURFACE) {
            lines.add(Component.translatable("screen.oritech_space_age.orbit_selection", RocketStarMapWidget.orbitName(selection.orbit())));
        }

        if (selection != null && object.type() != SpaceObjects.ObjectType.ASTEROID && object.type() != SpaceObjects.ObjectType.SURVEY_REGION
                && object.type() != SpaceObjects.ObjectType.WAYPOINT) {
            var gravity = gravityAtOrbit(object, selection.orbit());
            var percentage = object.surfaceGravity() <= 0 ? 0 : gravity / object.surfaceGravity() * 100;
            lines.add(Component.translatable("screen.oritech_space_age.orbit_gravity", String.format(Locale.ROOT, "%.2f", gravity),
                    String.format(Locale.ROOT, "%.0f", percentage)));
        }

        lines.add(Component.translatable("screen.oritech_space_age.object.position", format(object.x()), format(object.y())));

        if (object.type() == SpaceObjects.ObjectType.ASTEROID) {
            if (AsteroidShape.volume(object.materials()) > 0) {
                var size = AsteroidShape.size(object.materials());
                lines.add(Component.translatable("screen.oritech_space_age.object.physical_size", size.width(), size.height(), size.depth()));
            }
        } else if (SurveyRules.beltSegment(object)) {
            lines.add(Component.translatable("screen.oritech_space_age.object.survey_strip",
                    format(Math.hypot(object.x(), object.y()) * object.surveyHalfAngle() * 2), format(object.radius() * 2)));
        } else lines.add(Component.translatable("screen.oritech_space_age.object.radius", format(object.radius())));

        if (object.type() == SpaceObjects.ObjectType.SURVEY_REGION) {
            lines.add(Component.translatable("screen.oritech_space_age.object.unsurveyed_help"));
        }

        if (object.type() == SpaceObjects.ObjectType.RESOURCE_BODY) {
            var definition = StarMapObjects.resourceBodyDefinition(object);
            if (definition != null)
                lines.add(StarMapObjects.resourceBodyText(object, "description", definition.description()));
            lines.add(Component.translatable("screen.oritech_space_age.object.infinite_deposit"));

            var totalWeight = object.materials().stream().mapToDouble(material -> material.amount()).sum();
            object.materials().forEach(material -> lines.add(Component.translatable(
                    "screen.oritech_space_age.object.resource_weight", BuiltInRegistries.BLOCK.getValue(material.block()).getName(),
                    String.format(Locale.ROOT, "%.0f", material.amount() / totalWeight * 100))));
        }

        if (object.type() == SpaceObjects.ObjectType.ASTEROID) {
            lines.add(Component.translatable("screen.oritech_space_age.object.mass", SpaceUnits.mass(object.mass() * 1_000)));
            var speed = Math.hypot(object.velocityX(), object.velocityY());
            if (!object.tugId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET))
                lines.add(Component.translatable("screen.oritech_space_age.object.tugged",
                        craftNames.getOrDefault(object.tugId(), Component.translatable("screen.oritech_space_age.object.craft"))));
            else
                lines.add(Component.translatable(speed > 0 ? "screen.oritech_space_age.object.drifting" : "screen.oritech_space_age.object.stationary"));

            if (speed > 0)
                lines.add(Component.translatable("screen.oritech_space_age.object.velocity", formatSpeed(speed)));

            lines.add(Component.translatable("screen.oritech_space_age.object.materials"));
            object.materials().forEach(material -> lines.add(material.amount() > 0
                    ? Component.translatable("screen.oritech_space_age.object.material_known",
                    BuiltInRegistries.BLOCK.getValue(material.block()).getName(), material.amount())
                    : Component.translatable("screen.oritech_space_age.object.material_unknown",
                    BuiltInRegistries.BLOCK.getValue(material.block()).getName())));
        }

        return lines;
    }

    private static void addSegmentNames(List<Component> lines, Set<SpaceSimulation.SegmentRef> segments,
                                        SpaceSimulation.FlightPlan plan, Map<SpaceSimulation.SegmentRef, String> defaults) {

        segments.stream().sorted(Comparator.comparingLong(ref -> ref.anchor().asLong()))
                .map(segment -> segmentName(plan, defaults, segment)).map(name -> Component.literal("• " + name)).forEach(lines::add);
    }

    private static String segmentName(SpaceSimulation.FlightPlan plan, Map<SpaceSimulation.SegmentRef, String> defaults,
                                      SpaceSimulation.SegmentRef segment) {

        var name = plan.configurationFor(segment).name();
        return name.isBlank() ? defaults.getOrDefault(segment, "Unknown segment") : name;
    }

    private static double gravityAtOrbit(SpaceSimulation.SpaceObjectData object, SpaceSimulation.OrbitBand orbit) {

        var distance = SurveyRules.orbitRadius(object, orbit);
        if (distance <= 0) return 0;
        return SpaceGravity.acceleration(object, distance);
    }

    private static Component pathPhaseName(RocketFlightPathCalculator.PathPhase phase) {

        return Component.translatable("screen.oritech_space_age.path." + phase.name().toLowerCase(Locale.ROOT));
    }

    private static String format(double value) {

        return String.format(Locale.ROOT, "%,.0f", value);
    }

    private static String formatSpeed(double value) {

        return String.format(Locale.ROOT, "%,.1f", value);
    }

    /**
     * Stage, shared-clock release time and boosters grouped at this marker.
     */
    record Separation(int stage, double timeSeconds, List<SpaceSimulation.SegmentRef> segments) {

    }

    /**
     * Original sample state and interpolated speed at the hovered point.
     */
    record PathPoint(UUID branchId, RocketFlightPathCalculator.PathSample sample, double speedMetersPerSecond) {

    }
}
