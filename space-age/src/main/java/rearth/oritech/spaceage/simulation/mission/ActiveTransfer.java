package rearth.oritech.spaceage.simulation.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentConfiguration;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.CraftPath;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.FlightPath;
import rearth.oritech.spaceage.simulation.mission.MissionState.Telemetry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A transfer's frozen inputs and clock survive reloads; compiled guidance is rebuilt lazily.
 */
public final class ActiveTransfer {

    static final Codec<ActiveTransfer> CODEC = RecordCodecBuilder.create(i -> i.group(
            Telemetry.CODEC.fieldOf("start").forGetter(t -> t.start),
            SpaceObjectData.CODEC.listOf().fieldOf("objects").forGetter(t -> t.objects),
            DockingTarget.CODEC.listOf().fieldOf("stations").forGetter(t -> t.stations),
            Codec.LONG.fieldOf("ticks").forGetter(t -> t.ticks),
            BlockPos.CODEC.optionalFieldOf("landing").forGetter(t -> Optional.ofNullable(t.landing))
    ).apply(i, ActiveTransfer::new));
    final Telemetry start;
    final List<SpaceObjectData> objects;
    final List<DockingTarget> stations;
    public FlightPath path;
    long ticks;
    BlockPos landing;
    private FlightPlan forecastPlan;
    private MissionForecast.Navigation forecast = MissionForecast.Navigation.EMPTY;

    ActiveTransfer(Telemetry start, List<SpaceObjectData> objects, List<DockingTarget> stations) {

        this(start, objects, stations, 0, Optional.empty());
    }

    private ActiveTransfer(Telemetry start, List<SpaceObjectData> objects, List<DockingTarget> stations,
                           long ticks, Optional<BlockPos> landing) {

        this.start = start;
        this.objects = List.copyOf(objects);
        this.stations = List.copyOf(stations);
        this.ticks = ticks;
        this.landing = landing.orElse(null);
    }

    CraftPath rootPath() {

        if (path == null) return null;
        var id = start.plan().root().id();
        for (var craft : path.paths())
            if (craft.branchId().equals(id)) return craft;
        return null;
    }

    // Stop a movement batch at the next physical event on this branch.
    long nextStepDelay(long interval) {

        var root = rootPath();
        if (root == null) return interval;
        var arrival = (long) Math.ceil(root.durationSeconds() * SpaceBalance.TICKS_PER_SECOND - 1e-7) - ticks;
        if (arrival > 0) interval = Math.min(interval, arrival);
        var action = start.plan().currentAction();
        if (action.targetId().equals(SpaceObjects.EARTH_ID) && action.orbit() == OrbitBand.SURFACE) {
            var reentry = arrival - SpaceBalance.REENTRY_SECONDS * SpaceBalance.TICKS_PER_SECOND;
            if (reentry > 0) interval = Math.min(interval, reentry);
        }
        for (var event : path.boosterEvents()) {
            if (!event.branchId().equals(root.branchId())) continue;
            var remaining = (long) Math.ceil(event.timeSeconds() * SpaceBalance.TICKS_PER_SECOND) - ticks;
            if (remaining > 0) interval = Math.min(interval, remaining);
        }
        return interval;
    }

    MissionForecast.Navigation forecast(FlightPlan plan, Collection<RecipeHolder<VacuumRecipe>> recipes) {

        if (!plan.equals(forecastPlan)) {
            // Detached stages still existed at the transfer start and must retain their original firing rules.
            var configurations = new ArrayList<>(plan.segmentConfigurations());
            var configured = configurations.stream().map(SegmentConfiguration::segment).collect(Collectors.toSet());
            start.plan().segmentConfigurations().stream().filter(c -> !configured.contains(c.segment())).forEach(configurations::add);
            var flight = RocketFlightPathCalculator.calculateFrom(start.rocket(), objects, plan.withSegmentConfigurations(configurations), start.position(), recipes, stations);
            forecast = MissionForecast.Navigation.forClient(flight);
            forecastPlan = plan;
        }
        return forecast;
    }
}
