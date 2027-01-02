package rearth.oritech.spaceage.simulation.service;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketControllerState.Job;
import rearth.oritech.spaceage.simulation.rocket.RocketControllerState;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.HardwareRef;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.Processing;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.SourceScope;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Pair discovery and ownership are shared by live services and isolated forecasts.
 */
public final class PhysicalCrafting {

    public static final int INDUSTRIAL_RF = 12_000;

    private PhysicalCrafting() {
    }

    public static List<RocketControllerState.Pair> candidates(ActiveRocketData requester, ActiveRocketData machineRocket, Processing settings,
                                                              Collection<RecipeHolder<VacuumRecipe>> recipes) {

        return candidates(requester, machineRocket, null, settings, recipes);
    }

    public static List<RocketControllerState.Pair> candidates(ActiveRocketData requester, ActiveRocketData machineRocket, ActiveRocketData partner, Processing settings,
                                                              Collection<RecipeHolder<VacuumRecipe>> recipes) {

        var result = new ArrayList<RocketControllerState.Pair>();
        // Local work faces have priority over freight, even for a remote station crafter.
        for (var machine : settings.modules()) {
            if (RocketProcessingService.controller(machineRocket, machine) != null)
                add(result, machineRocket, RocketLayout.pair(machineRocket, machine), recipes);
        }

        // Requester is first for remote service; for local service it is also the machine rocket.
        if (settings.scope() != SourceScope.MACHINE) {
            for (var cargo : RocketLayout.controllers(requester, false))
                add(result, requester, RocketLayout.pair(requester, cargo), recipes);
        }
        if (settings.scope() == SourceScope.MACHINE || requester != machineRocket && settings.scope() != SourceScope.REQUESTER) {
            for (var cargo : RocketLayout.controllers(machineRocket, false))
                add(result, machineRocket, RocketLayout.pair(machineRocket, cargo), recipes);
        }
        if (requester == machineRocket && partner != null && settings.scope() == SourceScope.BOTH) {
            for (var cargo : RocketLayout.controllers(partner, false))
                add(result, partner, RocketLayout.pair(partner, cargo), recipes);
        }

        return List.copyOf(result);
    }

    private static void add(List<RocketControllerState.Pair> result, ActiveRocketData rocket, RocketControllerState.Pair pair, Collection<RecipeHolder<VacuumRecipe>> recipes) {

        if (RocketLayout.busy(rocket, pair) || !match(rocket, pair, recipes).valid()) return;
        if (result.stream().anyMatch(p -> overlap(p, pair))) return;
        result.add(pair);
    }

    public static boolean overlap(RocketControllerState.Pair a, RocketControllerState.Pair b) {

        return a.rocket().equals(b.rocket()) && a.controller().segment().equals(b.controller().segment())
                && (a.left().equals(b.left()) || a.left().equals(b.right()) || a.right().equals(b.left()) || a.right().equals(b.right()));
    }

    public static boolean canUse(ActiveRocketData machines, HardwareRef machine, RocketControllerState.Pair pair) {

        // Other selected crafters keep their own work faces; cargo is the shared source.
        return !pair.rocket().equals(machines.getRocketId())
                || !VacuumCrafterBlock.isCrafter(RocketLayout.state(machines, pair.controller().segment(), pair.controller().position()))
                || pair.controller().equals(machine);
    }

    public static VacuumProcessing.Match match(ActiveRocketData source, RocketControllerState.Pair pair, Collection<RecipeHolder<VacuumRecipe>> recipes) {

        return VacuumProcessing.match(RocketLayout.state(source, pair.controller().segment(), pair.left()),
                RocketLayout.state(source, pair.controller().segment(), pair.right()), recipes);
    }

    public static int industrialTicks(int basicTicks) {

        // Basic recipes take 125% of their original time, industrial recipes take 50%.
        return (int) Math.ceil(basicTicks * .4);
    }

    private static boolean industrial(ActiveRocketData machines, HardwareRef ref) {

        return RocketLayout.state(machines, ref.segment(), ref.position()).getBlock() instanceof VacuumCrafterBlock.Industrial;
    }

    public static List<RocketControllerState.Pair> assignments(ActiveRocketData machines, HardwareRef ref,
                                                               List<RocketControllerState.Pair> pending) {

        var work = pending.stream().filter(pair -> canUse(machines, ref, pair));
        if (industrial(machines, ref)) return work.toList();
        return pending.stream().filter(pair -> pair.rocket().equals(machines.getRocketId()) && pair.controller().equals(ref))
                .findFirst().or(work::findFirst).stream().toList();
    }

    public static String start(ActiveRocketData machines, HardwareRef machine, ActiveRocketData source, RocketControllerState.Pair pair,
                               Collection<RecipeHolder<VacuumRecipe>> recipes, UUID operator) {

        var controller = RocketProcessingService.controller(machines, machine);
        if (controller == null) return "module_missing";
        var parallel = industrial(machines, machine);
        if (!controller.jobs.isEmpty() && (!parallel || !controller.nextJob().operator().equals(operator)))
            return "module_busy";
        if (RocketLayout.busy(source, pair)) return "module_busy";
        var match = match(source, pair, recipes);
        if (!match.valid()) return match.issue();
        if (!passive(match.recipe().resultState())) return "invalid_cargo_block";
        var first = RocketLayout.state(source, pair.controller().segment(), pair.left());
        var second = RocketLayout.state(source, pair.controller().segment(), pair.right());
        if (!passive(first) || !passive(second)) return "invalid_cargo_block";
        // Keep the inputs for cancellation and mass accounting while their physical cells are empty.
        var resources = source.getDynamicSegments().get(RocketLayout.segmentId(source, pair.controller().segment()));
        resources.reserved.put(pair.left(), first);
        resources.reserved.put(pair.right(), second);
        RocketLayout.setPair(source, pair, Blocks.AIR.defaultBlockState(), Blocks.AIR.defaultBlockState());
        var recipe = match.recipe();
        if (controller.jobs.isEmpty()) controller.workFraction = 0;
        controller.addJob(new Job(match.id(), pair, first, second, recipe.resultState(),
                parallel ? industrialTicks(recipe.ticks()) : recipe.ticks(), parallel ? INDUSTRIAL_RF : recipe.rfPerTick(), 0, operator));
        return "";
    }

    public static boolean passive(BlockState state) {

        // Block entity data is not carried yet, so cargo with contents lands empty. Only rocket hardware is excluded.
        if (state.is(SpaceAgeBlocks.STELLAR_CORE) || state.is(SpaceAgeBlocks.STELLAR_GEMS)
                || state.is(SpaceAgeBlocks.ASTRAL_FIBRE) || state.is(SpaceAgeBlocks.MOON_DUST_BLOCK)
                || state.is(SpaceAgeBlocks.LUNAR_REGOLITH) || state.is(SpaceAgeBlocks.VOID_REGOLITH)
                || state.is(SpaceAgeBlocks.CRYSTAL_GLASS) || state.getBlock() instanceof AstralAddonBlock) return true;
        return !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("oritech_space_age");
    }

    public static void finish(RocketControllerState machine, Job job, ActiveRocketData source, boolean cancel) {

        machine.jobs.remove(job);
        if (machine.jobs.isEmpty()) machine.workFraction = 0;
        if (source == null) return;
        var id = RocketLayout.segmentId(source, job.source().controller().segment());
        if (id != null) {
            RocketLayout.setPair(source, job.source(), cancel ? job.first() : job.result(), cancel ? job.second() : job.result());
            var reserved = source.getDynamicSegments().get(id).reserved;
            reserved.remove(job.source().left());
            reserved.remove(job.source().right());
        }
    }

    public static void advance(RocketControllerState machine, int ticks, Function<UUID, ActiveRocketData> sources) {

        machine.jobs.replaceAll(job -> job.progressed(ticks));
        while (!machine.jobs.isEmpty()) {
            var job = machine.nextJob();
            if (job.elapsed() < job.duration()) break;
            finish(machine, job, sources.apply(job.source().rocket()), false);
        }
    }

    public static boolean spendRF(ActiveRocketData machines, HardwareRef machine, long amount) {

        if (machines.getDynamicSegments().values().stream().mapToLong(r -> (long) r.rf()).sum() < amount) return false;

        // Drain the machine's segment first, then the rest in stable order for matching forecasts.
        var local = RocketProcessingService.resources(machines, machine);
        var taken = Math.min((long) local.rf(), amount);
        local.spendRF(taken);
        amount -= taken;
        for (var entry : machines.getDynamicSegments().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            taken = Math.min((long) entry.getValue().rf(), amount);
            entry.getValue().spendRF(taken);
            amount -= taken;
        }
        return true;
    }

    public static int work(ActiveRocketData machines, HardwareRef ref, Function<UUID, ActiveRocketData> sources, int ticks) {

        var machine = RocketProcessingService.controller(machines, ref);
        var job = machine.nextJob();
        var available = machines.getDynamicSegments().values().stream().mapToLong(r -> (long) r.rf()).sum();
        var remaining = job.remaining();
        var affordable = job.rfPerTick() == 0 ? remaining : available / job.rfPerTick();
        var performed = (int) Math.min(Math.min(ticks, remaining), affordable);
        if (performed == 0) return 0;
        spendRF(machines, ref, (long) performed * job.rfPerTick());
        advance(machine, performed, sources);
        return performed;
    }
}
