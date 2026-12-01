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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class PipeEnergyBuffer extends SimpleEnergyHandler {
    private static final int ENERGY_VISUAL_INTERVAL = 4;

    private final PipeCoreBlockEntity pipe;
    final Port port;
    final EnergyHandler input = new LimitingEnergyHandler(this, Integer.MAX_VALUE, 0);

    PipeEnergyBuffer(PipeCoreBlockEntity pipe, Port port) {
        super((int) Math.min(Integer.MAX_VALUE, OritechConfig.energyPipeTransferRate.get()), Integer.MAX_VALUE);
        this.pipe = pipe;
        this.port = port;
    }

    // check that this input still belongs to the pipe before accepting a push through a cached handler
    @Override
    public int insert(int amount, TransactionContext transaction) {
        // a machine may still hold a handler from before a wrench edit or a block entity replacement
        var part = pipe.getPart(port.node().kind(), port.node().position());
        if (pipe.isRemoved() || pipe.energyBuffers.get(port) != this || part == null
            || part.get(port.direction()) != PipeCore.DirectionState.CONNECTED_MACHINE) return 0;
        return super.insert(amount, transaction);
    }

    // save changes to the input balance and update the list of buffers that have energy to send
    @Override
    protected void onEnergyChanged(int previousAmount) {
        // a transaction may finish after its ribbon was removed or its saved data replaced
        if (pipe.getLevel() instanceof ServerLevel level && !pipe.isRemoved() && pipe.energyBuffers.get(port) == this) {
            // mark the chunk dirty without sending shape updates on every push
            level.blockEntityChanged(pipe.getBlockPos());
            PipeNetworks.get(level).transfers.bufferChanged(this);
        }
    }

    // share the buffered energy across the receivers and keep the exact input for each beam
    static boolean distribute(ServerLevel level, PipeTransfers.Component component, List<PipeEnergyBuffer> buffers) {
        long available = 0;
        var sources = new HashSet<BlockPos>();
        for (var buffer : buffers) {
            available += buffer.getAmountAsInt();
            sources.add(buffer.port.node().pos().relative(buffer.port.direction()));
        }

        // a battery may also accept energy
        // don't immediately send its own push back to it
        var receivers = component.receivers.stream().filter(target -> !sources.contains(target.machinePos)).toList();
        if (receivers.isEmpty()) return false;

        var remaining = available;
        var start = component.energyCursor % receivers.size();
        component.energyCursor = (start + 1) % receivers.size();

        // The client holds beams between updates; sample visuals without slowing energy transfer.
        var visuals = level.getGameTime() % ENERGY_VISUAL_INTERVAL == 0 && component.hasViewer(level)
            ? new ArrayList<PipeTransferVisuals.Delivery>() : null;
        int sourceIndex = 0;
        try (var transaction = Transaction.openRoot()) {
            for (int i = 0; i < receivers.size() && remaining > 0; i++) {
                var receiver = receivers.get((start + i) % receivers.size());
                var handler = receiver.energy.getCapability();
                if (handler == null) continue;

                // rejected energy is available to later receivers
                // rotate who gets first pick next tick
                var share = Math.ceilDiv(remaining, receivers.size() - i);
                int accepted = handler.insert((int) Math.min(share, Integer.MAX_VALUE), transaction);
                remaining -= accepted;

                // take energy from the inputs in order so each beam can start at the input it used
                while (accepted > 0) {
                    if (sourceIndex == buffers.size()) return false;
                    var buffer = buffers.get(sourceIndex);
                    int debit = buffer.extract(accepted, transaction);
                    if (buffer.getAmountAsInt() == 0) sourceIndex++;
                    else if (debit == 0) return false;
                    if (debit > 0 && visuals != null) visuals.add(new PipeTransferVisuals.Delivery(buffer.port, receiver.port, null, debit));
                    accepted -= debit;
                }
            }

            if (remaining == available) return false;
            transaction.commit();
        }

        if (visuals != null) visuals.forEach(delivery -> delivery.show(level, component, ENERGY_VISUAL_INTERVAL));
        return true;
    }
}
