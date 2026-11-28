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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

// each extracting face tracks its own slot and retry time
final class PipeResourceExtractor {
    final Endpoint source;
    private final PipeTransferBackoff backoff;
    private final int period;
    private Component lastComponent;
    private List<Endpoint> targets = List.of();
    private int firstSlot;
    private long nextWindowTick;
    private int nextReceiver;

    // stagger the normal checks by port so extractors do not all wake up together
    PipeResourceExtractor(Endpoint source) {
        this.source = source;
        backoff = PipeTransfers.backoff(source.port.hashCode());
        period = source.items != null ? OritechConfig.itemPipeIntervalDuration.get() : OritechConfig.fluidPipeExtractIntervalDuration.get();
    }

    // give a large inventory time between slot batches and respect the idle retry delay
    boolean due(long time) {
        return time >= nextWindowTick && backoff.shouldAttempt(time, period);
    }

    // give this face one turn, but wait until the last slot batch before counting an empty attempt
    void transfer(ServerLevel level, Component component) {
        if (component != lastComponent) refreshTargets(component);

        boolean moved = false;
        if (!targets.isEmpty()) {
            if (source.items != null) {
                var inventory = source.items.getCapability();
                if (inventory != null) {
                    // keep checking slots that moved items and scan the whole inventory before backing off
                    int slots = inventory.size();
                    if (slots <= 16 || firstSlot >= slots) firstSlot = 0;
                    int end = slots <= 16 ? slots : firstSlot + Math.min(8, slots - firstSlot);
                    int amount = OritechConfig.itemPipeTransferAmount.get();
                    moved = move(level, component, inventory, firstSlot, end, amount, target -> target.items);

                    if (!moved && end < slots) {
                        firstSlot = end;
                        nextWindowTick = level.getGameTime() + period;
                        return;
                    }
                    if (!moved) firstSlot = 0;
                }
            } else {
                moved = moveFluid(level, component);
            }
        }

        backoff.recordAttempt(level.getGameTime(), period, moved);
    }

    // use the new receiver list after a pipe edit or a machine loads or unloads
    private void refreshTargets(Component component) {
        targets = component.receivers;
        if (source.items != null) {
            // try nearby destinations first
            // sort again only when the component changes
            var origin = source.port.node().pos();
            targets = targets.stream().sorted(Comparator.comparingInt(target -> target.machinePos.distManhattan(origin))).toList();
        }

        nextReceiver = 0;
        lastComponent = component;
    }

    // start with a different receiver next time so the first tank does not always fill first
    private boolean moveFluid(ServerLevel level, Component component) {
        var tanks = source.fluids.getCapability();
        if (tanks == null) return false;

        int amount = (int) (FluidType.BUCKET_VOLUME * OritechConfig.fluidPipeExtractAmountBuckets.get());
        // cauldrons transfer a whole bucket at a time
        if (level.getBlockState(source.machinePos).is(BlockTags.CAULDRONS)) amount = FluidType.BUCKET_VOLUME;

        boolean moved = move(level, component, tanks, 0, tanks.size(), amount, target -> target.fluids);
        nextReceiver = (nextReceiver + 1) % targets.size();
        return moved;
    }

    // use one transaction so a failed withdrawal cannot leave resources in the receivers
    private <T extends Resource> boolean move(ServerLevel level, Component component, ResourceHandler<T> sourceHandler,
                                              int first, int end, int amount, Function<Endpoint, BlockCapabilityCache<ResourceHandler<T>, Direction>> cache) {
        var visuals = component.hasViewer(level) ? new ArrayList<PipeTransferVisuals.Delivery>() : null;
        int budget = amount;
        boolean moved = false;
        try (var transaction = Transaction.openRoot()) {
            for (int slot = first; slot < end && budget > 0; slot++) {
                var resource = sourceHandler.getResource(slot);
                if (resource.isEmpty()) continue;

                // check how much we can pull before trying to insert it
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
                    // roll back every insert in this attempt if the source cannot supply the items or fluid
                    if (sourceHandler.extract(slot, resource, inserted, transaction) != inserted) return false;

                    available -= inserted;
                    if (visuals != null) visuals.add(new PipeTransferVisuals.Delivery(source.port, endpoint.port, resource, inserted));
                    // share the item limit across slots and apply the fluid limit to each tank
                    if (source.items != null) budget -= inserted;
                    moved = true;
                }
            }
            if (moved) transaction.commit();
        }

        // send the animation after the transfer commits
        if (visuals != null) visuals.forEach(delivery -> delivery.show(level, component, period));
        return moved;
    }
}
