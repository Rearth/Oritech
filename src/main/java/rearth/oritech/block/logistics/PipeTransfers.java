package rearth.oritech.block.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// keep transfer state for the open machine ports in this level
final class PipeTransfers {
    private final PipeNetworks networks;

    // let each ribbon look up its network without walking all the connections again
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

        // cache the capability on the machine side of the shared face for as long as this port stays open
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
        final LinkedHashMap<PipeTransferVisuals.Pair, PipeTransferVisuals.Route> routes = new LinkedHashMap<>(16, 0.75f, true);
        final AABB bounds;
        int energyCursor;

        // keep the receivers and a rough viewing area together so busy pipes can reuse both
        Component(Node origin, Set<Node> members, List<Endpoint> receivers) {
            this.members = members;
            this.receivers = receivers;
            var box = new AABB(origin.pos());
            for (var member : members) box = box.minmax(new AABB(member.pos()));
            bounds = box;
        }

        // skip animation work when no player is near this network
        boolean hasViewer(ServerLevel level) {
            for (var player : level.players()) {
                if (bounds.distanceToSqr(player.position()) <= 65 * 65) return true;
            }
            return false;
        }
    }

    // drop every lookup for the old component because a changed link can split it in two
    void invalidate(Node node) {
        var old = components.get(node);
        if (old != null) old.members.forEach(components::remove);
    }

    void invalidateRoutes(BlockPos pos) {
        // machine contact geometry can change without changing the graph edges
        for (var kind : PipeKind.values()) {
            for (var slot : PartPosition.values()) {
                var component = components.get(new Node(pos, kind, slot));
                if (component != null) component.routes.clear();
            }
        }
    }

    private record MachineFace(BlockPos pos, Direction side) {}

    // collect the receivers once per network and rebuild the list when its ports change
    private Component component(Node node) {
        var existing = components.get(node);
        if (existing != null) return existing;

        // walk saved intermediate ribbons, but only loaded pipe entities register machine endpoints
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

        // skip any machine face already used for extraction, even if more ribbons connect to it
        receivers.keySet().removeAll(extractingFaces);
        var result = new Component(node, members, List.copyOf(receivers.values()));
        for (var member : members) components.put(member, result);
        return result;
    }

    void sync(PipeCoreBlockEntity pipe) {
        updatePorts((ServerLevel) pipe.getLevel(), pipe.getBlockPos(), pipe);
    }

    void unload(BlockPos pos) {
        updatePorts(null, pos, null);
    }

    // keep transfer work tied to loaded ports and drop their cached handlers when they close or unload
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
                        var extractor = extractors.get(port);
                        var motorized = part.motorPorts.contains(side);
                        if (extractor == null || extractor.motorized != motorized) {
                            // start a fresh schedule for the motor without invalidating the component
                            extractors.put(port, new PipeResourceExtractor(endpoints.get(port), motorized));
                            extractorSnapshot = null;
                            if (extractor == null) invalidate(node);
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

    // only keep energy buffers on the tick list while they have something to send
    void bufferChanged(PipeEnergyBuffer buffer) {
        if (buffer.getAmountAsInt() > 0) charged.put(buffer.port, buffer);
        else charged.remove(buffer.port);
    }

    // check the extractors that are due, then handle energy pushed into the network by machines
    void tick(ServerLevel level) {
        var time = level.getGameTime();
        // machine callbacks can remove extractors during a transfer
        // reuse the snapshot until membership changes
        if (extractorSnapshot == null) extractorSnapshot = List.copyOf(extractors.values());
        for (var extractor : extractorSnapshot) {
            var port = extractor.source.port;
            if (extractor.due(time) && extractors.get(port) == extractor) extractor.transfer(level, component(port.node()));
        }

        distributeEnergy(level, time);
    }

    // give each network one pass over its receivers, even when many machines push into it
    private void distributeEnergy(ServerLevel level, long time) {
        if (charged.isEmpty()) return;

        // group the pending pushes before committing any transfer
        // commits can update the charged map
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
            var moved = PipeEnergyBuffer.distribute(level, component, buffers);
            component.energyBackoff.recordAttempt(time, 1, moved);
        }
    }
}
