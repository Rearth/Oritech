package rearth.oritech.spaceage.block;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import rearth.oritech.api.transfer.fluid.InOutFluidStorage;
import rearth.oritech.api.transfer.fluid.SimpleFluidStorage;
import rearth.oritech.util.ContainerSlotAssignment;

import java.util.function.Consumer;

public final class FluidStorageGameTests {

    private FluidStorageGameTests() {
    }

    // a tank saved with a larger capacity must not come back overfull
    public static void load(GameTestHelper test) {

        var water = FluidResource.of(Fluids.WATER);
        var oldTank = new SimpleFluidStorage(16000, () -> {});
        var tank = new SimpleFluidStorage(8000, () -> {});
        for (int amount : new int[]{14700, 5000, 0}) {
            oldTank.set(0, amount == 0 ? FluidResource.EMPTY : water, amount);
            tank.deserialize(save(test, oldTank::serialize));
            test.assertTrue(tank.getAmount() == Math.min(amount, 8000), "Simple tank loads " + amount + " as " + tank.getAmount());
        }

        var slots = new ContainerSlotAssignment(0, 1, 1, 1);
        var oldTanks = new InOutFluidStorage(16000, () -> {}, slots);
        var tanks = new InOutFluidStorage(8000, () -> {}, slots);
        oldTanks.set(0, water, 14700);
        oldTanks.set(1, water, 5000);
        tanks.deserialize(save(test, oldTanks::serialize));
        test.assertTrue(tanks.getInStack().amount() == 8000 && tanks.getOutStack().amount() == 5000, "Each slot is limited on its own");
        test.succeed();
    }

    private static ValueInput save(GameTestHelper test, Consumer<ValueOutput> serializer) {

        var registries = test.getLevel().registryAccess();
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
        serializer.accept(output);
        return TagValueInput.create(ProblemReporter.DISCARDING, registries, output.buildResult());
    }
}
