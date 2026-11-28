package rearth.oritech.block.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import rearth.oritech.block.entity.pipes.PipeTransferBackoff;
import rearth.oritech.block.logistics.PipeCore.DirectionState;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeNetworks.Node;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.config.OritechConfig;

import java.util.*;

// Transient state for one level. Only open machine ports need capability caches or transfer work.
final class PipeTransfers {
    private final PipeNetworks networks;
    private final Map<Node, Component> components = new HashMap<>();
    private final Map<Port, Endpoint> endpoints = new HashMap<>();
    private final Map<Port, PipeResourceExtractor> extractors = new HashMap<>();
    private List<PipeResourceExtractor> extractorSnapshot = List.of();
    private final Map<Port, PipeEnergyBuffer> charged = new HashMap<>();

    PipeTransfers(PipeNetworks networks) {
        this.networks = networks;
    }

    static PipeTransferBackoff backoff(int offset) {
        return new PipeTransferBackoff(OritechConfig.pipeIdleThresholdTicks.get(), OritechConfig.pipeMaxIdleIntervalTicks.get(), offset);
    }

    static final class Endpoint {
        final Port port;
        final BlockPos machinePos;
        final BlockCapabilityCache<ResourceHandler<ItemResource>, Direction> items;
        final BlockCapabilityCache<ResourceHandler<FluidResource>, Direction> fluids;
        final BlockCapabilityCache<EnergyHandler, Direction> energy;

        Endpoint(ServerLevel level, Port port) {
            this.port = port;
            machinePos = port.node().pos().relative(port.direction());
            var side = port.direction().getOpposite();
            var kind = port.node().kind();
            items = kind == PipeKind.ITEM ? BlockCapabilityCache.create(Capabilities.Item.BLOCK, level, machinePos, side) : null;
            fluids = kind == PipeKind.FLUID ? BlockCapabilityCache.create(Capabilities.Fluid.BLOCK, level, machinePos, side) : null;
            energy = kind == PipeKind.ENERGY ? BlockCapabilityCache.create(Capabilities.Energy.BLOCK, level, machinePos, side) : null;
        }

    }

    static final class Component {
        final Set<Node> members;
        final List<Endpoint> receivers;
        final PipeTransferBackoff energyBackoff = backoff(0);
        int energyCursor;

        Component(Set<Node> members, List<Endpoint> receivers) {
            this.members = members;
            this.receivers = receivers;
        }
    }

    void invalidate(Node node) {
        var old = components.get(node);
        if (old != null) old.members.forEach(components::remove);
    }

    private record MachineFace(BlockPos pos, Direction side) {}

    private Component component(Node node) {
        var existing = components.get(node);
        if (existing != null) return existing;

        // Walk saved intermediate ribbons, but only loaded pipe entities register machine endpoints.
        var members = networks.getNetwork(node);
        var receivers = new LinkedHashMap<MachineFace, Endpoint>();
        var extractingFaces = new HashSet<MachineFace>();
        for (var member : members) {
            for (var direction : Direction.values()) {
                var port = new Port(member, direction);
                var endpoint = endpoints.get(port);
                if (endpoint == null) continue;
                var face = new MachineFace(endpoint.machinePos, direction.getOpposite());
                if (extractors.containsKey(port)) extractingFaces.add(face);
                else receivers.putIfAbsent(face, endpoint);
            }
        }
        // Several ribbons can meet one machine face. A face being drained is source-only.
        receivers.keySet().removeAll(extractingFaces);
        var result = new Component(members, List.copyOf(receivers.values()));
        for (var member : members) components.put(member, result);
        return result;
    }

    void sync(PipeCoreBlockEntity pipe) {
        updatePorts((ServerLevel) pipe.getLevel(), pipe.getBlockPos(), pipe);
    }

    void unload(BlockPos pos) {
        updatePorts(null, pos, null);
    }

    private void updatePorts(ServerLevel level, BlockPos pos, PipeCoreBlockEntity pipe) {
        for (var kind : PipeKind.values()) {
            for (var slot : PartPosition.values()) {
                var node = new Node(pos, kind, slot);
                var part = pipe == null ? null : pipe.getPart(kind, slot);
                for (var side : Direction.values()) {
                    var port = new Port(node, side);
                    var open = part != null && part.get(side) == DirectionState.CONNECTED_MACHINE;
                    if (open && !endpoints.containsKey(port)) {
                        endpoints.put(port, new Endpoint(level, port));
                        invalidate(node);
                    } else if (!open && endpoints.remove(port) != null) invalidate(node);

                    if (open && part.isExtracting(side)) {
                        if (!extractors.containsKey(port)) {
                            extractors.put(port, new PipeResourceExtractor(endpoints.get(port)));
                            extractorSnapshot = null;
                            invalidate(node);
                        }
                    } else if (extractors.remove(port) != null) {
                        extractorSnapshot = null;
                        invalidate(node);
                    }

                    if (kind == PipeKind.ENERGY) {
                        var buffer = pipe == null ? null : pipe.energyBuffers.get(port);
                        if (buffer != null && buffer.getAmountAsInt() > 0) charged.put(port, buffer);
                        else charged.remove(port);
                    }
                }
            }
        }
    }

    void bufferChanged(PipeEnergyBuffer buffer) {
        if (buffer.getAmountAsInt() > 0) charged.put(buffer.port, buffer);
        else charged.remove(buffer.port);
    }

    void tick(ServerLevel level) {
        var time = level.getGameTime();
        // Machine callbacks can remove extractors during a transfer. Reuse the snapshot until membership changes.
        if (extractorSnapshot == null) extractorSnapshot = List.copyOf(extractors.values());
        for (var extractor : extractorSnapshot) {
            var port = extractor.source.port;
            if (extractor.due(time) && extractors.get(port) == extractor) extractor.transfer(level, component(port.node()));
        }

        if (charged.isEmpty()) return;
        var batches = new HashMap<Component, List<PipeEnergyBuffer>>();
        for (var buffer : charged.values()) {
            var component = component(buffer.port.node());
            if (component.energyBackoff.shouldAttempt(time, 1)) {
                batches.computeIfAbsent(component, ignored -> new ArrayList<>()).add(buffer);
            }
        }
        for (var entry : batches.entrySet()) {
            var component = entry.getKey();
            var buffers = entry.getValue();
            if (components.get(buffers.getFirst().port.node()) != component) continue;
            var moved = PipeEnergyBuffer.distribute(component, buffers);
            component.energyBackoff.recordAttempt(time, 1, moved);
        }
    }
}
