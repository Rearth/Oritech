package rearth.oritech.spaceage.simulation.survey;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;

import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Saved asteroid discoveries and Earth survey reports.
 */
public final class SurveyKnowledge {

    public static final Codec<SurveyKnowledge> CODEC = RecordCodecBuilder.create(i -> i.group(
            Measurement.CODEC.listOf().fieldOf("measurements").forGetter(knowledge -> List.copyOf(knowledge.measurements.values())),
            EarthScan.Report.CODEC.listOf().optionalFieldOf("earth_reports", List.of()).forGetter(SurveyKnowledge::earthReports)
    ).apply(i, SurveyKnowledge::new));
    private static final int REPORT_LIMIT = 24;
    private final Map<UUID, Measurement> measurements = new HashMap<>();
    private final List<EarthScan.Report> earthReports = new ArrayList<>();

    public SurveyKnowledge() {
    }

    private SurveyKnowledge(List<Measurement> measurements, List<EarthScan.Report> reports) {

        measurements.forEach(m -> this.measurements.put(m.data.id(), m));
        earthReports.addAll(reports);
    }

    public SurveyKnowledge copy() {

        // The original craft keeps its reports. New craft only inherit the shared star chart.
        return new SurveyKnowledge(List.copyOf(measurements.values()), List.of());
    }

    public List<EarthScan.Report> earthReports() {

        return List.copyOf(earthReports);
    }

    public void addEarthReport(EarthScan.Report report) {

        earthReports.addFirst(report);
        if (earthReports.size() > REPORT_LIMIT) earthReports.removeLast();
    }

    public void addEarthReports(List<EarthScan.Report> reports) {

        for (var report : reports.reversed()) addEarthReport(report);
    }

    public List<EarthScan.Report> takeEarthReports() {

        var reports = earthReports();
        earthReports.clear();
        return reports;
    }

    public void forget(UUID target) {

        measurements.remove(target);
    }

    public void merge(SurveyKnowledge other) {

        other.measurements.forEach((id, measurement) -> measurements.merge(id, measurement, (a, b) -> a.tick >= b.tick ? a : b));
    }

    public void scan(List<SpaceSimulation.SpaceObjectData> truth, long tick, double x, double y, double range) {

        for (var target : truth) {
            if (target.type() != SpaceObjects.ObjectType.ASTEROID) continue;
            var distance = Math.hypot(target.x() - x, target.y() - y);
            if (distance > range) continue;
            measurements.put(target.id(), new Measurement(target, tick));
        }
    }

    /**
     * Reveal every asteroid represented by a survey region in one sweep.
     */
    public void scanRegion(List<SpaceSimulation.SpaceObjectData> truth, SpaceSimulation.SpaceObjectData region,
                           long tick, double x, double y, double range) {

        var distance = SurveyRules.surveyDistance(region, x, y);
        if (distance > range) return;
        for (var target : truth) {
            if (target.type() != SpaceObjects.ObjectType.ASTEROID
                    || !SurveyRules.contains(region, target.x(), target.y())) continue;
            measurements.put(target.id(), new Measurement(target, tick));
        }
    }

    public boolean precise(UUID target) {

        return measurements.containsKey(target);
    }

    public List<SpaceSimulation.SpaceObjectData> contacts() {

        return measurements.values().stream().map(this::contact).filter(Objects::nonNull).toList();
    }

    public SpaceSimulation.SpaceObjectData contact(SpaceSimulation.SpaceObjectData truth) {

        var measured = measurements.get(truth.id());
        if (measured == null) return null;
        var known = contact(measured);
        return known.withMotion(truth.x(), truth.y(), truth.velocityX(), truth.velocityY()).withTug(truth.tugId());
    }

    private SpaceSimulation.SpaceObjectData contact(Measurement measured) {

        var truth = measured.data;
        return new SpaceSimulation.SpaceObjectData(truth.id(), truth.type(), truth.x(), truth.y(),
                truth.velocityX(), truth.velocityY(), truth.radius(), truth.surfaceGravity(), truth.mass(),
                SpaceObjects.DetectionState.PRECISE, truth.name(), truth.materials(), truth.surveyHalfAngle(), truth.tugId(), truth.strange());
    }

    public SpaceSimulation.SpaceObjectData contact(UUID target) {

        var measurement = measurements.get(target);
        return measurement == null ? null : contact(measurement);
    }

    public record Measurement(SpaceSimulation.SpaceObjectData data, long tick) {

        public static final Codec<Measurement> CODEC = RecordCodecBuilder.create(i -> i.group(
                SpaceSimulation.SpaceObjectData.CODEC.fieldOf("data").forGetter(Measurement::data),
                Codec.LONG.fieldOf("tick").forGetter(Measurement::tick)
        ).apply(i, Measurement::new));
    }
}
