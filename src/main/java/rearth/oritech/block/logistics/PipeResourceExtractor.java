package rearth.oritech.block.logistics;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.resource.Resource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import rearth.oritech.block.entity.pipes.PipeTransferBackoff;
import rearth.oritech.block.logistics.PipeTransfers.Component;
import rearth.oritech.block.logistics.PipeTransfers.Endpoint;
import rearth.oritech.config.OritechConfig;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

// Each extracting face owns its scan cursor and retry timer, even when several faces share a ribbon.
final class PipeResourceExtractor {
    final Endpoint source;
    private final PipeTransferBackoff backoff;
    private final int period;
    private Component lastComponent;
    private List<Endpoint> targets = List.of();
    private int firstSlot;
    private long nextWindowTick;
    private int nextReceiver;

    PipeResourceExtractor(Endpoint source) {
        this.source = source;
        backoff = PipeTransfers.backoff(source.port.hashCode());
        period = source.items != null ? OritechConfig.itemPipeIntervalDuration.get() : OritechConfig.fluidPipeExtractIntervalDuration.get();
    }

    boolean due(long time) {
        return time >= nextWindowTick && backoff.shouldAttempt(time, period);
    }

    void transfer(ServerLevel level, Component component) {
        if (component != lastComponent) {
            targets = component.receivers;
            if (source.items != null) {
                targets = targets.stream().sorted(Comparator.comparingInt(target -> target.machinePos.distManhattan(source.port.node().pos()))).toList();
            }
            nextReceiver = 0;
            lastComponent = component;
        }

        boolean moved = false;
        if (!targets.isEmpty()) {
            if (source.items != null) {
                var inventory = source.items.getCapability();
                if (inventory != null) {
                    // Stay on productive windows. Give a large inventory a full sweep before backing off.
                    int slots = inventory.size();
                    if (slots <= 16 || firstSlot >= slots) firstSlot = 0;
                    int end = slots <= 16 ? slots : firstSlot + Math.min(8, slots - firstSlot);
                    moved = move(inventory, firstSlot, end, OritechConfig.itemPipeTransferAmount.get(), target -> target.items);
                    if (!moved && end < slots) {
                        firstSlot = end;
                        nextWindowTick = level.getGameTime() + period;
                        return;
                    }
                    if (!moved) firstSlot = 0;
                }
            } else {
                var tanks = source.fluids.getCapability();
                if (tanks != null) {
                    var amount = (int) (FluidType.BUCKET_VOLUME * OritechConfig.fluidPipeExtractAmountBuckets.get());
                    if (level.getBlockState(source.machinePos).is(BlockTags.CAULDRONS)) amount = FluidType.BUCKET_VOLUME;
                    moved = move(tanks, 0, tanks.size(), amount, target -> target.fluids);
                    nextReceiver = (nextReceiver + 1) % targets.size();
                }
            }
        }
        backoff.recordAttempt(level.getGameTime(), period, moved);
    }

    private <T extends Resource> boolean move(ResourceHandler<T> sourceHandler, int first, int end, int amount,
                                              Function<Endpoint, BlockCapabilityCache<ResourceHandler<T>, Direction>> cache) {
        int budget = amount;
        boolean moved = false;
        try (var transaction = Transaction.openRoot()) {
            for (int slot = first; slot < end && budget > 0; slot++) {
                var resource = sourceHandler.getResource(slot);
                if (resource.isEmpty()) continue;
                int available;
                try (var simulation = Transaction.open(transaction)) {
                    available = sourceHandler.extract(slot, resource, budget, simulation);
                }
                for (int i = 0; i < targets.size() && available > 0; i++) {
                    var endpoint = targets.get((nextReceiver + i) % targets.size());
                    if (endpoint.machinePos.equals(source.machinePos)) continue;
                    var target = cache.apply(endpoint).getCapability();
                    if (target == null) continue;
                    int inserted = target.insert(resource, available, transaction);
                    if (inserted == 0) continue;
                    if (sourceHandler.extract(slot, resource, inserted, transaction) != inserted) return false;
                    available -= inserted;
                    // Existing item pipes share a budget across slots. Fluid pipes limit each tank.
                    if (source.items != null) budget -= inserted;
                    moved = true;
                }
            }
            if (moved) transaction.commit();
        }
        return moved;
    }
}
