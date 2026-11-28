package rearth.oritech.block.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.energy.LimitingEnergyHandler;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.config.OritechConfig;

import java.util.HashSet;
import java.util.List;

final class PipeEnergyBuffer extends SimpleEnergyHandler {
    private final PipeCoreBlockEntity pipe;
    final Port port;
    final EnergyHandler input = new LimitingEnergyHandler(this, Integer.MAX_VALUE, 0);

    PipeEnergyBuffer(PipeCoreBlockEntity pipe, Port port) {
        super((int) Math.min(Integer.MAX_VALUE, OritechConfig.energyPipeTransferRate.get()), Integer.MAX_VALUE);
        this.pipe = pipe;
        this.port = port;
    }

    @Override
    public int insert(int amount, TransactionContext transaction) {
        // A machine may still hold a handler from before a wrench edit or a block entity replacement.
        var part = pipe.getPart(port.node().kind(), port.node().position());
        if (pipe.isRemoved() || pipe.energyBuffers.get(port) != this || part == null
            || part.get(port.direction()) != PipeCore.DirectionState.CONNECTED_MACHINE) return 0;
        return super.insert(amount, transaction);
    }

    @Override
    protected void onEnergyChanged(int previousAmount) {
        // A transaction may finish after its ribbon was removed or its saved data replaced.
        if (pipe.getLevel() instanceof ServerLevel level && !pipe.isRemoved() && pipe.energyBuffers.get(port) == this) {
            // Mark the chunk dirty without sending shape updates on every push.
            level.blockEntityChanged(pipe.getBlockPos());
            PipeNetworks.get(level).transfers.bufferChanged(this);
        }
    }

    static boolean distribute(PipeTransfers.Component component, List<PipeEnergyBuffer> buffers) {
        long available = 0;
        var sources = new HashSet<BlockPos>();
        for (var buffer : buffers) {
            available += buffer.getAmountAsInt();
            sources.add(buffer.port.node().pos().relative(buffer.port.direction()));
        }

        // A battery may also accept energy. Don't immediately send its own push back to it.
        var receivers = component.receivers.stream().filter(target -> !sources.contains(target.machinePos)).toList();
        if (receivers.isEmpty()) return false;
        var remaining = available;
        var start = component.energyCursor % receivers.size();
        component.energyCursor = (start + 1) % receivers.size();
        try (var transaction = Transaction.openRoot()) {
            for (int i = 0; i < receivers.size() && remaining > 0; i++) {
                var receiver = receivers.get((start + i) % receivers.size());
                var handler = receiver.energy.getCapability();
                if (handler == null) continue;
                // Rejected energy is available to later receivers. Rotate who gets first pick next tick.
                var share = Math.ceilDiv(remaining, receivers.size() - i);
                remaining -= handler.insert((int) Math.min(share, Integer.MAX_VALUE), transaction);
            }

            var moved = available - remaining;
            if (moved == 0) return false;
            for (var buffer : buffers) {
                moved -= buffer.extract((int) Math.min(moved, Integer.MAX_VALUE), transaction);
                if (moved == 0) break;
            }
            if (moved != 0) return false;
            transaction.commit();
            return true;
        }
    }
}
