package rearth.oritech.block.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import rearth.oritech.Oritech;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeNetworks.Node;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.init.BlockContent;

import java.util.function.Consumer;

public final class PipeTransferGameTests {
    public static void register(IEventBus bus) {
        var functions = DeferredRegister.<Consumer<GameTestHelper>>create(Registries.TEST_FUNCTION, Oritech.MOD_ID);
        functions.register("ribbon_extraction", () -> PipeTransferGameTests::extraction);
        functions.register("ribbon_energy", () -> PipeTransferGameTests::energy);
        functions.register(bus);
        bus.addListener((RegisterGameTestsEvent event) -> {
            var environment = event.registerEnvironment(Oritech.id("ribbons"));
            for (var name : new String[]{"ribbon_extraction", "ribbon_energy"}) {
                var key = ResourceKey.create(Registries.TEST_FUNCTION, Oritech.id(name));
                event.registerTest(key.identifier(), new FunctionGameTestInstance(key,
                    new TestData<>(environment, Identifier.parse("minecraft:empty"), 300, 1, true)));
            }
        });
    }

    private static PipeCoreBlockEntity core(GameTestHelper test, BlockPos pos, PipeKind kind) {
        var level = test.getLevel();
        level.setBlockAndUpdate(pos, BlockContent.PIPE_CORE.get().defaultBlockState());
        var pipe = (PipeCoreBlockEntity) level.getBlockEntity(pos);
        pipe.addPart(kind, PartPosition.CENTER);
        return pipe;
    }

    // check the last item slot and a whole bucket of fluid on two ribbons sharing one core
    private static void extraction(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(pos.west(), Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), Blocks.BARREL.defaultBlockState());
        var source = (BarrelBlockEntity) level.getBlockEntity(pos.west());
        var target = (BarrelBlockEntity) level.getBlockEntity(pos.east());
        source.setItem(26, new ItemStack(Items.DIAMOND));
        var pipe = core(test, pos, PipeKind.ITEM);
        test.assertTrue(pipe.toggleExtraction(new Port(new Node(pos, PipeKind.ITEM, PartPosition.CENTER), Direction.WEST)), "Item source opens");

        level.setBlockAndUpdate(pos.north(), Blocks.LAVA_CAULDRON.defaultBlockState());
        level.setBlockAndUpdate(pos.south(), Blocks.CAULDRON.defaultBlockState());
        pipe.addPart(PipeKind.FLUID, PartPosition.CENTER);
        test.assertTrue(pipe.toggleExtraction(new Port(new Node(pos, PipeKind.FLUID, PartPosition.CENTER), Direction.NORTH)), "Fluid source opens");
        test.succeedWhen(() -> {
            test.assertTrue(source.isEmpty() && target.getItem(0).is(Items.DIAMOND), "Extracted from the last inventory window");
            test.assertTrue(level.getBlockState(pos.south()).is(Blocks.LAVA_CAULDRON)
                && level.getBlockState(pos.north()).is(Blocks.CAULDRON), "Moved exactly one bucket through the other ribbon");
        });
    }

    // check that energy is shared across receivers and that a split keeps stored energy with its input
    private static void energy(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 2, 1));
        var second = pos.east();
        for (var machine : new BlockPos[]{pos.west(), second.east(), pos.north(), second.north()}) {
            level.setBlockAndUpdate(machine, BlockContent.PORTABLE_ENERGY_STORAGE.get().defaultBlockState());
        }
        core(test, pos, PipeKind.ENERGY);
        core(test, second, PipeKind.ENERGY);
        var networks = PipeNetworks.get(level);
        networks.refreshNearby(level, pos);
        var input = level.getCapability(Capabilities.Energy.BLOCK, pos, Direction.WEST);
        var otherInput = level.getCapability(Capabilities.Energy.BLOCK, second, Direction.EAST);
        test.assertTrue(input != null && otherInput != null, "Both ribbons expose their machine face");
        try (var simulation = Transaction.openRoot()) {
            test.assertTrue(input.insert(100, simulation) == 100, "Simulated push accepted");
        }
        test.assertTrue(input.getAmountAsLong() == 0, "Rolled back pushes leave the buffer empty");
        try (var push = Transaction.openRoot()) {
            input.insert(80, push);
            otherInput.insert(20, push);
            push.commit();
        }
        PipeNetworks.tick(level);
        var firstReceiver = level.getCapability(Capabilities.Energy.BLOCK, pos.north(), Direction.SOUTH);
        var secondReceiver = level.getCapability(Capabilities.Energy.BLOCK, second.north(), Direction.SOUTH);
        test.assertTrue(firstReceiver.getAmountAsLong() == 50 && secondReceiver.getAmountAsLong() == 50,
            "Both ingress balances were shared across both receivers");
        test.assertTrue(input.getAmountAsLong() == 0 && otherInput.getAmountAsLong() == 0, "Debited both ingress buffers");

        try (var push = Transaction.openRoot()) {
            input.insert(30, push);
            push.commit();
        }
        var savedPipe = (PipeCoreBlockEntity) level.getBlockEntity(pos);
        var restored = (PipeCoreBlockEntity) BlockEntity.loadStatic(
            pos, savedPipe.getBlockState(), savedPipe.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
        var ingress = new Port(new Node(pos, PipeKind.ENERGY, PartPosition.CENTER), Direction.WEST);
        test.assertTrue(restored.energyBuffers.get(ingress).getAmountAsLong() == 30, "Buffered energy survives a save and reload");

        networks.toggleConnection(level, new Port(new Node(pos, PipeKind.ENERGY, PartPosition.CENTER), Direction.EAST));
        PipeNetworks.tick(level);
        test.assertTrue(firstReceiver.getAmountAsLong() == 80 && secondReceiver.getAmountAsLong() == 50,
            "A buffered push stays on its ribbon after a network split");
        test.succeed();
    }
}
