package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.HardwareRef;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Persisted machine state. Inputs belong to source cells, never to an inventory.
 */
public final class RocketControllerState {

    public static final Codec<RocketControllerState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(c -> c.name),
            Job.CODEC.listOf().optionalFieldOf("jobs", List.of()).forGetter(RocketControllerState::currentJobs),
            Codec.DOUBLE.optionalFieldOf("work_fraction", 0d).forGetter(RocketControllerState::currentWorkFraction)
    ).apply(i, (name, jobs, fraction) -> {
        var state = new RocketControllerState(name);
        state.jobs.addAll(jobs);
        state.workFraction = fraction;
        return state;
    }));
    public final List<Job> jobs = new ArrayList<>();
    public String name;
    public double workFraction;
    public SpacePowerService.Account powerClock;
    public HardwareRef powerRef;

    public RocketControllerState() {

        this("");
    }

    public RocketControllerState(String name) {

        this.name = name;
    }

    public void reassignOperator(UUID previous, UUID next) {

        jobs.replaceAll(job -> job.operator().equals(previous)
                ? new Job(job.recipe(), job.source(), job.first(), job.second(), job.result(), job.duration(), job.rfPerTick(), job.elapsed(), next)
                : job);
    }

    // One power account per machine. Its next event is the earliest completion in the batch.
    public Job nextJob() {

        return jobs.isEmpty() ? null : jobs.getFirst();
    }

    public void addJob(Job job) {

        var index = 0;
        while (index < jobs.size() && jobs.get(index).remaining() <= job.remaining()) index++;
        jobs.add(index, job);
    }

    public RocketControllerState copy() {

        var copy = new RocketControllerState(name);
        copy.jobs.addAll(currentJobs());
        copy.workFraction = currentWorkFraction();
        return copy;
    }

    private List<Job> currentJobs() {

        var first = nextJob();
        if (powerClock == null || first == null) return jobs;
        var ticks = powerClock.jobSnapshot(powerRef, first).elapsed() - first.elapsed();
        return jobs.stream().map(job -> job.progressed(ticks)).toList();
    }

    private double currentWorkFraction() {

        return powerClock == null ? workFraction : powerClock.jobFraction(powerRef, nextJob());
    }

    public record Pair(UUID rocket, HardwareRef controller, BlockPos left,
                       BlockPos right) {

        public static final Codec<Pair> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("rocket").forGetter(Pair::rocket), HardwareRef.CODEC.fieldOf("controller").forGetter(Pair::controller),
                BlockPos.CODEC.fieldOf("left").forGetter(Pair::left), BlockPos.CODEC.fieldOf("right").forGetter(Pair::right)
        ).apply(i, Pair::new));
    }

    public record Job(Identifier recipe, Pair source, BlockState first, BlockState second, BlockState result,
                      int duration, int rfPerTick, int elapsed, UUID operator) {

        public static final Codec<Job> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("recipe").forGetter(Job::recipe), Pair.CODEC.fieldOf("source").forGetter(Job::source),
                BlockState.CODEC.fieldOf("first").forGetter(Job::first), BlockState.CODEC.fieldOf("second").forGetter(Job::second),
                BlockState.CODEC.fieldOf("result").forGetter(Job::result), Codec.INT.fieldOf("duration").forGetter(Job::duration),
                Codec.INT.fieldOf("rf_per_tick").forGetter(Job::rfPerTick), Codec.INT.fieldOf("elapsed").forGetter(Job::elapsed),
                UUIDUtil.STRING_CODEC.fieldOf("operator").forGetter(Job::operator)
        ).apply(i, Job::new));

        public int remaining() {

            return duration - elapsed;
        }

        public Job progressed(int ticks) {

            return new Job(recipe, source, first, second, result, duration, rfPerTick, elapsed + ticks, operator);
        }
    }
}
