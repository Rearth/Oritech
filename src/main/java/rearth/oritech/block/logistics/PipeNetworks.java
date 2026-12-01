package rearth.oritech.block.logistics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.ICapabilityInvalidationListener;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.Oritech;
import rearth.oritech.block.blocks.pipes.AbstractPipeBlock;
import rearth.oritech.block.logistics.PipeCore.DirectionState;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCore.PipePart;
import rearth.oritech.init.BlockContent;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// pipe topology stays in the dimension's saved data when chunks unload
public final class PipeNetworks extends SavedData {

    private static final int SAVE_VERSION = 1;
    private static final PipeKind[] KINDS = PipeKind.values();
    private static final PartPosition[] POSITIONS = PartPosition.values();
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Codec<PipeNetworks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.intRange(SAVE_VERSION, SAVE_VERSION).fieldOf("version").forGetter(networks -> SAVE_VERSION),
        StoredPart.CODEC.listOf().fieldOf("parts").forGetter(PipeNetworks::storedParts)
    ).apply(instance, (version, parts) -> new PipeNetworks(parts)));
    private static final SavedDataType<PipeNetworks> TYPE = new SavedDataType<>(Oritech.id("ribbon_pipe_networks"), PipeNetworks::new, CODEC);

    // remember every pipe part, even an isolated one, and where each arm points
    // two parts belong to the same network when their arms point back at each other
    private final Map<Node, Connections> parts = new HashMap<>();
    // group pipe locations by chunk so loading a chunk doesn't require searching the whole dimension
    private final Map<ChunkPos, Set<BlockPos>> positionsByChunk = new HashMap<>();
    // collect changed block positions so nearby pipes can be checked together at the end of the tick
    private final Set<BlockPos> pendingRefresh = new HashSet<>();
    // remember newly loaded chunks until their block entities are ready to compare with the saved pipes
    private final Set<ChunkPos> pendingChunks = new HashSet<>();
    // keep these listeners alive because NeoForge holds weak references
    // share one across all pipes probing a block
    private final Map<BlockPos, ICapabilityInvalidationListener> machineListeners = new HashMap<>();

    final PipeTransfers transfers = new PipeTransfers(this);

    private PipeNetworks() {}

    private PipeNetworks(List<StoredPart> savedParts) {
        for (var part : savedParts) {
            parts.put(part.node(), Connections.of(part.node(), part.directions(), part.closedPorts(), part.machineRoutes()));
            indexPosition(part.node().pos());
        }
    }

    public static PipeNetworks get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public static @Nullable PipeNetworks getExisting(ServerLevel level) {
        return level.getDataStorage().get(TYPE);
    }

    // placement can preview the very first ribbon without creating saved data for the level
    static PipeNetworks forPreview(ServerLevel level) {
        var networks = getExisting(level);
        return networks == null ? new PipeNetworks() : networks;
    }

    // each kind and mounting position is its own graph node, even when several share a block
    public record Node(BlockPos pos, PipeKind kind, PartPosition position) {
        private static final Codec<Node> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(Node::pos),
            PipeKind.CODEC.fieldOf("kind").forGetter(Node::kind),
            PartPosition.CODEC.fieldOf("slot").forGetter(Node::position)
        ).apply(instance, Node::new));

        public Node {
            pos = pos.immutable();
        }
    }

    // the direction points out of the ribbon toward its neighbor or machine face
    public record Port(Node node, Direction direction) {}

    private record StoredPart(Node node, Map<Direction, DirectionState> directions, Map<Direction, DirectionState> closedPorts,
                              Map<Direction, PipeMachineRoute> machineRoutes) {
        private static final Codec<StoredPart> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Node.CODEC.fieldOf("part").forGetter(StoredPart::node),
            Codec.unboundedMap(Direction.CODEC, DirectionState.CODEC).fieldOf("directions").forGetter(StoredPart::directions),
            PipePart.CLOSED_PORTS_CODEC.optionalFieldOf("closed_ports", Map.of()).forGetter(StoredPart::closedPorts),
            PipeMachineRoute.ROUTES_CODEC.optionalFieldOf("machine_routes", Map.of()).forGetter(StoredPart::machineRoutes),
            Codec.INT.optionalFieldOf("disabled_directions", 0).forGetter(part -> 0)
        ).apply(instance, (node, directions, closedPorts, machineRoutes, legacyMask) -> new StoredPart(node, directions,
            closedPorts.isEmpty() ? PipePart.readLegacyClosedPorts(legacyMask) : closedPorts, machineRoutes)));
    }

    private record Connections(Map<Direction, DirectionState> directions, Set<Node> targets, Map<Direction, DirectionState> closedPorts,
                               Map<Direction, PipeMachineRoute> machineRoutes) {
        private static final Connections EMPTY = new Connections(Map.of(), Set.of(), Map.of(), Map.of());

        // store the neighboring nodes once so a network search does not have to decode the arms again
        private static Connections of(Node node, Map<Direction, DirectionState> directions, Map<Direction, DirectionState> closedPorts,
                                      Map<Direction, PipeMachineRoute> machineRoutes) {
            if (directions.isEmpty()) return EMPTY.withClosedPorts(closedPorts);
            var targets = new HashSet<Node>();
            directions.forEach((direction, state) -> {
                var target = connectionTarget(node, direction, state);
                if (target != null) targets.add(target);
            });
            return new Connections(Map.copyOf(directions), Set.copyOf(targets), Map.copyOf(closedPorts), Map.copyOf(machineRoutes));
        }

        private Connections withClosedPorts(Map<Direction, DirectionState> ports) {
            return closedPorts.equals(ports) ? this : new Connections(directions, targets, Map.copyOf(ports), machineRoutes);
        }
    }

    // save the arms and port settings so routes can still use parts in unloaded chunks
    private List<StoredPart> storedParts() {
        return parts.entrySet().stream().map(entry -> {
            var connections = entry.getValue();
            return new StoredPart(entry.getKey(), connections.directions(), connections.closedPorts(), connections.machineRoutes());
        }).toList();
    }

    // count a link only when both arms agree, which matters while nearby pipes are being updated
    public Set<Node> getConnections(Node node) {
        var connections = new HashSet<Node>();
        for (var target : parts.getOrDefault(node, Connections.EMPTY).targets()) {
            if (hasReturnConnection(node, target)) connections.add(target);
        }
        return Collections.unmodifiableSet(connections);
    }

    // walk the current component on demand, including its saved parts in unloaded chunks
    public Set<Node> getNetwork(Node start) {
        if (!parts.containsKey(start)) return Set.of();

        var visited = new HashSet<Node>();
        var pending = new ArrayDeque<Node>();
        visited.add(start);
        pending.add(start);

        while (!pending.isEmpty()) {
            var node = pending.removeFirst();
            for (var target : parts.get(node).targets()) {
                if (hasReturnConnection(node, target) && visited.add(target)) pending.addLast(target);
            }
        }
        return Collections.unmodifiableSet(visited);
    }

    private boolean hasReturnConnection(Node source, Node target) {
        return parts.getOrDefault(target, Connections.EMPTY).targets().contains(source);
    }

    DirectionState getDirection(Node node, Direction direction) {
        return parts.getOrDefault(node, Connections.EMPTY).directions().getOrDefault(direction, DirectionState.NONE);
    }

    Map<Direction, DirectionState> getClosedPorts(Node node) {
        return parts.getOrDefault(node, Connections.EMPTY).closedPorts();
    }

    Map<Direction, PipeMachineRoute> getMachineRoutes(Node node) {
        return parts.getOrDefault(node, Connections.EMPTY).machineRoutes();
    }

    // limit the debug overlay to loaded chunks even when the network continues past them
    public Set<Node> getLoadedNodes(ServerLevel level) {
        var nodes = new HashSet<Node>();
        positionsByChunk.forEach((chunk, positions) -> {
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) return;
            for (var pos : positions) {
                for (var kind : KINDS) {
                    for (var slot : POSITIONS) {
                        var node = new Node(pos, kind, slot);
                        if (parts.containsKey(node)) nodes.add(node);
                    }
                }
            }
        });
        return nodes;
    }

    // apply the edited core now so its shape is ready while neighbors wait for the refresh
    void updatePipe(ServerLevel level, PipeCoreBlockEntity pipe, boolean partsChanged) {
        var pos = pipe.getBlockPos();
        if (indexParts(pos, pipe)) queueRefresh(pos);
        resolvePipe(level, pos);
        pipe.applyConnections(this, partsChanged);
    }

    // reconcile the saved entries with this core and drop cached transfer state for any removed parts
    private boolean indexParts(BlockPos pos, @Nullable PipeCoreBlockEntity pipe) {
        if (pipe != null) machineListeners.remove(pos);

        var changed = false;
        var hasParts = false;
        for (var kind : KINDS) {
            for (var slot : POSITIONS) {
                var node = new Node(pos, kind, slot);
                var part = pipe == null ? null : pipe.getPart(kind, slot);
                if (part != null) {
                    hasParts = true;
                    // once indexed, the dimension owns the port settings so an unloaded endpoint can be edited
                    changed |= parts.putIfAbsent(node, Connections.EMPTY.withClosedPorts(part.closedPorts)) == null;
                } else if (parts.remove(node) != null) {
                    transfers.invalidate(node);
                    changed = true;
                }
            }
        }

        if (changed) {
            transfers.invalidateRoutes(pos);
            if (hasParts) {
                indexPosition(pos);
            } else {
                var chunk = ChunkPos.containing(pos);
                var positions = positionsByChunk.get(chunk);
                if (positions != null && positions.remove(pos) && positions.isEmpty()) positionsByChunk.remove(chunk);
                for (var direction : DIRECTIONS) {
                    var target = pos.relative(direction);
                    if (!hasAdjacentPipe(target)) machineListeners.remove(target);
                }
            }
            setDirty();
        }
        return changed;
    }

    private void indexPosition(BlockPos pos) {
        positionsByChunk.computeIfAbsent(ChunkPos.containing(pos), chunk -> new HashSet<>()).add(pos);
    }

    void removePipe(BlockPos pos) {
        if (indexParts(pos, null)) queueRefresh(pos);
    }

    private boolean hasIndexedPipe(BlockPos pos) {
        return positionsByChunk.getOrDefault(ChunkPos.containing(pos), Set.of()).contains(pos);
    }

    // recheck the arms and keep the cached component until a link actually changes
    private void resolvePipe(ServerLevel level, BlockPos pos) {
        if (!hasIndexedPipe(pos)) return;

        for (var kind : KINDS) {
            for (var slot : POSITIONS) {
                var node = new Node(pos, kind, slot);
                var previous = parts.get(node);
                if (previous == null) continue;

                var resolved = resolvePorts(level, node, TopologyChange.NONE);
                if (!previous.directions().equals(resolved.directions()) || !previous.machineRoutes().equals(resolved.machineRoutes())) {
                    transfers.invalidateRoutes(pos);
                    var updated = Connections.of(node, resolved.directions(), getClosedPorts(node), resolved.machineRoutes());
                    if (!previous.directions().equals(updated.directions())) {
                        transfers.invalidate(node);
                        // a new link can join another network even if its own arms stayed the same
                        for (var target : updated.targets()) {
                            if (!previous.targets().contains(target)) transfers.invalidate(target);
                        }
                    }
                    parts.put(node, updated);
                    setDirty();
                }
            }
        }
    }

    record ResolvedPorts(Map<Direction, DirectionState> directions, Map<Direction, PipeMachineRoute> machineRoutes) {}

    // use the same connection rules for a real edit and a tool preview
    ResolvedPorts resolvePorts(ServerLevel level, Node node, TopologyChange change) {
        var directions = new EnumMap<Direction, DirectionState>(Direction.class);
        var machineRoutes = new EnumMap<Direction, PipeMachineRoute>(Direction.class);
        var surface = PartPosition.ToDirection(node.position());
        for (var direction : DIRECTIONS) {
            var port = new Port(node, direction);
            var state = autoDirection(level, port, change);
            if (change == TopologyChange.NONE) mirrorClosedPort(level, port, state);
            if (state == DirectionState.NONE || !isOpen(port, state, change)) continue;

            directions.put(direction, state);
            if (state == DirectionState.CONNECTED_MACHINE && surface != null && direction != surface) {
                var route = resolveMachineRoute(level, port, surface);
                if (route != null) machineRoutes.put(direction, route);
            }
        }
        return new ResolvedPorts(directions, machineRoutes);
    }

    // find where a side arm meets the machine shape and keep the saved bend if the machine is unloaded
    private @Nullable PipeMachineRoute resolveMachineRoute(ServerLevel level, Port port, Direction surface) {
        var target = port.node().pos().relative(port.direction());
        var chunk = PipeCoreBlock.getLoadedChunk(level, target);
        if (chunk == null) return getMachineRoutes(port.node()).get(port.direction());

        var state = chunk.getBlockState(target);
        var shape = state.getCollisionShape(level, target);
        if (shape.isEmpty()) shape = state.getShape(level, target);
        return PipeMachineRoute.find(port.node().kind(), surface, port.direction(), shape);
    }

    // find the far arm so a wrench can close or reopen both ends of a link
    private static @Nullable Port linkedPort(Port source, DirectionState state) {
        var target = connectionTarget(source.node(), source.direction(), state);
        if (target == null) return null;

        // at corners, the far arm points along the source ribbon's normal instead of back along the same axis
        var targetDirection = switch (state) {
            case CONNECTED_CORNER -> PartPosition.ToDirection(source.node().position());
            case CONNECTED_EDGE -> PartPosition.ToDirection(source.node().position()).getOpposite();
            default -> source.direction().getOpposite();
        };
        return targetDirection == null ? null : new Port(target, targetDirection);
    }

    private @Nullable DirectionState closedState(Port port) {
        return getClosedPorts(port.node()).get(port.direction());
    }

    // start from the last known route so a closed or unloaded arm can still be checked
    private DirectionState autoDirection(ServerLevel level, Port port, TopologyChange change) {
        var node = port.node();
        var direction = port.direction();
        var previous = getDirection(node, direction);
        var closed = change.closedState(port, closedState(port));
        if (previous == DirectionState.NONE && closed != null) previous = closed;
        return resolveConnection(level, node, direction, previous, change);
    }

    // honor a closed setting from either end of the connection
    private boolean isOpen(Port port, DirectionState state, TopologyChange change) {
        if (change.closedState(port, closedState(port)) != null) return false;
        var target = linkedPort(port, state);
        return target == null || change.closedState(target, closedState(target)) == null;
    }

    // restore the matching closed end when an older save only recorded one side
    private void mirrorClosedPort(ServerLevel level, Port source, DirectionState state) {
        var closed = closedState(source);
        if (closed == null || state == DirectionState.NONE) return;
        // older saves record only a closed direction
        // the first valid route supplies the matching endpoint
        if (closed == DirectionState.NONE) setClosedPort(source, state);
        else if (closed != state) return;

        var target = linkedPort(source, state);
        if (target != null && parts.containsKey(target.node()) && closedState(target) == null
            && source.equals(linkedPort(target, autoDirection(level, target, TopologyChange.NONE)))) {
            setClosedPort(target, state);
        }
    }

    // record the wrench setting so it still applies when either end unloads
    private void setClosedPort(Port port, @Nullable DirectionState state) {
        var previous = parts.get(port.node());
        if (previous == null || previous.closedPorts().get(port.direction()) == state) return;

        var ports = new EnumMap<Direction, DirectionState>(Direction.class);
        ports.putAll(previous.closedPorts());
        if (state == null) ports.remove(port.direction());
        else ports.put(port.direction(), state);
        parts.put(port.node(), previous.withClosedPorts(ports));
        queueRefresh(port.node().pos());
        setDirty();
    }

    record PortChange(Port source, @Nullable Port target, DirectionState route, boolean reopen) {}

    // find the existing route, including closed arms that no longer show up as graph links
    @Nullable PortChange getPortChange(Port source) {
        var closed = closedState(source);
        var state = closed != null ? closed : getDirection(source.node(), source.direction());
        if (state == DirectionState.NONE && closed == null) return null;

        var target = linkedPort(source, state);
        if (target != null) {
            var returnState = closed != null ? closedState(target) : getDirection(target.node(), target.direction());
            if (returnState == null || !source.equals(linkedPort(target, returnState))) target = null;
        }
        return new PortChange(source, target, state, closed != null);
    }

    // apply one wrench action to both matching ends and refresh the affected pipes
    boolean toggleConnection(ServerLevel level, Port source) {
        var change = getPortChange(source);
        if (change == null) return false;

        var state = change.reopen() ? null : change.route();
        setClosedPort(source, state);
        if (change.target() != null) setClosedPort(change.target(), state);
        refreshNearby(level, source.node().pos());
        return true;
    }

    record TopologyChange(@Nullable Node added, @Nullable PortChange ports) {
        private static final TopologyChange NONE = new TopologyChange(null, null);

        // let previews override the saved setting while they check a proposed edit
        private @Nullable DirectionState closedState(Port port, @Nullable DirectionState previous) {
            if (ports != null && (port.equals(ports.source()) || port.equals(ports.target()))) {
                return ports.reopen() ? null : ports.route();
            }
            return previous;
        }
    }

    // use a fixed order for this arm so a straight run takes priority over an outside wrap
    private DirectionState resolveConnection(ServerLevel level, Node node, Direction direction, DirectionState previous, TopologyChange change) {
        var surface = PartPosition.ToDirection(node.position());
        var neighbor = node.pos().relative(direction);
        // a surface ribbon can attach to its support
        // the opposite arm can only reach the center slot
        if (direction == surface) return resolveMachine(level, node.kind(), neighbor, direction, previous, change);

        if (surface != null && direction == surface.getOpposite()) {
            return hasPartAt(level, node.pos(), node.kind(), PartPosition.CENTER, change) ? DirectionState.CONNECTED_INSIDE : DirectionState.NONE;
        }

        // prefer connections inside this core, then straight arms to a matching slot in the next block
        if (hasPartAt(level, node.pos(), node.kind(), PartPosition.FromDirection(direction), change)) {
            return surface == null ? DirectionState.CONNECTED_INSIDE : DirectionState.CONNECTED_CORNER;
        }

        if (hasPartAt(level, neighbor, node.kind(), node.position(), change)) return DirectionState.CONNECTED;

        // an outside wrap follows the same support block and needs room in the straight path
        if (surface != null && hasPartAt(level, neighbor.relative(surface), node.kind(), PartPosition.FromDirection(direction.getOpposite()), change)) {
            // a wrap can cross a third chunk
            // keep its last verified choice until the obstruction can be checked
            var chunk = PipeCoreBlock.getLoadedChunk(level, neighbor);
            if (chunk == null && previous == DirectionState.CONNECTED_EDGE) return previous;
            if (chunk != null && (change.added() != null && change.added().pos().equals(neighbor)
                || !chunk.getBlockState(neighbor).isCollisionShapeFullBlock(level, neighbor))) {
                return DirectionState.CONNECTED_EDGE;
            }
        }

        return resolveMachine(level, node.kind(), neighbor, direction, previous, change);
    }

    // check the facing capability and watch for machines that change it without a block update
    private DirectionState resolveMachine(ServerLevel level, PipeKind kind, BlockPos target, Direction direction, DirectionState previous, TopologyChange change) {
        if (level.isOutsideBuildHeight(target)) return DirectionState.NONE;
        if (change.added() != null && change.added().pos().equals(target)) return DirectionState.NONE;
        var chunk = PipeCoreBlock.getLoadedChunk(level, target);
        // keep the last known port for rendering across chunk borders
        // check it again when the target loads
        if (chunk == null) return previous == DirectionState.CONNECTED_MACHINE ? previous : DirectionState.NONE;

        var state = chunk.getBlockState(target);
        if (state.is(BlockContent.PIPE_CORE.get()) || state.getBlock() instanceof AbstractPipeBlock) return DirectionState.NONE;

        // also watch empty faces so a machine can expose a new port without replacing its block
        if (change == TopologyChange.NONE) machineListeners.computeIfAbsent(target, pos -> {
            var listener = new ICapabilityInvalidationListener() {
                @Override
                public boolean onInvalidate() {
                    if (machineListeners.get(pos) != this) return false;
                    queueRefresh(pos);
                    return true;
                }
            };
            level.registerCapabilityListener(pos, listener);
            return listener;
        });

        var face = direction.getOpposite();
        var capability = switch (kind) {
            case ITEM -> Capabilities.Item.BLOCK;
            case FLUID -> Capabilities.Fluid.BLOCK;
            case ENERGY -> Capabilities.Energy.BLOCK;
        };
        return level.getCapability(capability, target, state, null, face) != null
            ? DirectionState.CONNECTED_MACHINE : DirectionState.NONE;
    }

    // check the proposed part first, then use saved data when the chunk cannot be read
    private boolean hasPartAt(ServerLevel level, BlockPos pos, PipeKind kind, PartPosition slot, TopologyChange change) {
        var added = change.added();
        if (added != null && added.kind() == kind && added.position() == slot && added.pos().equals(pos)) return true;
        var chunk = PipeCoreBlock.getLoadedChunk(level, pos);
        if (chunk == null) return parts.containsKey(new Node(pos, kind, slot));
        return chunk.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe && pipe.hasPart(kind, slot);
    }

    // translate the arm shape into the exact block and slot on the other side
    public static @Nullable Node connectionTarget(Node node, Direction direction, DirectionState state) {
        var pos = node.pos();
        var kind = node.kind();
        var position = node.position();
        return switch (state) {
            case CONNECTED -> new Node(pos.relative(direction), kind, position);
            case CONNECTED_INSIDE -> new Node(pos, kind,
                position == PartPosition.CENTER ? PartPosition.FromDirection(direction) : PartPosition.CENTER);
            case CONNECTED_CORNER -> new Node(pos, kind, PartPosition.FromDirection(direction));
            case CONNECTED_EDGE -> {
                var surface = PartPosition.ToDirection(position);
                yield surface == null ? null : new Node(pos.relative(direction).relative(surface),
                    kind, PartPosition.FromDirection(direction.getOpposite()));
            }
            case NONE, CONNECTED_MACHINE -> null;
        };
    }

    void queueRefresh(BlockPos pos) {
        pendingRefresh.add(pos.immutable());
    }

    // check nearby arms right away when a player needs the updated layout
    void refreshNearby(ServerLevel level, BlockPos pos) {
        PipeCoreBlock.forEachNearbyPipePosition(pos, target -> refreshAt(level, target));
        pendingRefresh.remove(pos);
    }

    // update the live core if it is loaded and keep working from the saved arms if it is unloaded
    private void refreshAt(ServerLevel level, BlockPos pos) {
        var chunk = PipeCoreBlock.getLoadedChunk(level, pos);
        if (chunk == null) {
            resolvePipe(level, pos);
        } else if (chunk.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) {
            pipe.refresh(level, this);
        } else if (hasIndexedPipe(pos)) {
            removePipe(pos);
        }
    }

    // a neighbor notification can reach the graph even when both saved wrap endpoints are offline
    public static void onNeighborNotify(ServerLevel level, BlockPos pos) {
        var networks = getExisting(level);
        if (networks == null || networks.positionsByChunk.isEmpty()) return;

        if (networks.hasIndexedPipe(pos) || networks.hasAdjacentPipe(pos)) {
            networks.queueRefresh(pos);
        }
    }

    private boolean hasAdjacentPipe(BlockPos pos) {
        for (var direction : DIRECTIONS) {
            if (hasIndexedPipe(pos.relative(direction))) return true;
        }
        return false;
    }

    // queue a later check so a new chunk can reconnect to the saved network when it is ready
    public static void onChunkLoad(ServerLevel level, ChunkAccess chunk) {
        var networks = getExisting(level);
        if (networks == null) {
            if (chunk.getBlockEntitiesPos().stream().noneMatch(pos -> chunk.getBlockState(pos).is(BlockContent.PIPE_CORE.get()))) return;
            networks = get(level);
        }
        // the event fires before the chunk is fully available
        // reconcile at the end of the level tick
        networks.pendingChunks.add(chunk.getPos());
    }

    void onPipeLoad(PipeCoreBlockEntity pipe) {
        // a pipe can also be installed into a chunk that is already loaded
        if (!pendingChunks.contains(ChunkPos.containing(pipe.getBlockPos()))) reconcilePipe(pipe);
    }

    // settle pending edits before any transfers use the graph
    public static void tick(ServerLevel level) {
        var networks = getExisting(level);
        if (networks == null) return;
        if (!networks.pendingChunks.isEmpty() || !networks.pendingRefresh.isEmpty()) networks.refreshPending(level);
        networks.transfers.tick(level);
    }

    // combine chunk and neighbor updates so each affected pipe only needs one refresh pass
    private void refreshPending(ServerLevel level) {
        var chunks = Set.copyOf(pendingChunks);
        pendingChunks.clear();
        for (var pos : chunks) {
            var chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
            if (chunk != null) reconcileChunk(chunk);
        }

        var nearby = new HashSet<BlockPos>();
        for (var pos : chunks) {
            collectChunkConnections(pos, nearby);
        }
        for (var pos : pendingRefresh) {
            PipeCoreBlock.forEachNearbyPipePosition(pos, nearby::add);
        }
        pendingRefresh.clear();

        for (var pos : nearby) refreshAt(level, pos);
    }

    private void reconcileChunk(LevelChunk chunk) {
        // check both sets to discover old pipes and drop stale records after a rollback or an external edit
        var positions = new HashSet<>(positionsByChunk.getOrDefault(chunk.getPos(), Set.of()));
        positions.addAll(chunk.getBlockEntitiesPos());
        for (var pos : positions) {
            if (chunk.getBlockState(pos).is(BlockContent.PIPE_CORE.get()) && chunk.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) {
                reconcilePipe(pipe);
            } else if (hasIndexedPipe(pos)) {
                removePipe(pos);
            }
        }
    }

    // register a loaded pipe with the network even when its saved arms have not changed
    private void reconcilePipe(PipeCoreBlockEntity pipe) {
        var pos = pipe.getBlockPos();
        if (indexParts(pos, pipe) || !pipe.hasPipeParts()) queueRefresh(pos);
        else pipe.applyConnections(this, false);
    }

    // recheck pipes near the chunk because a new block can also block an outside corner
    private void collectChunkConnections(ChunkPos chunk, Set<BlockPos> affected) {
        // check interior machine ports and both sides of the border when their blocks become available
        // the arriving chunk can also contain only the obstruction for a wrap
        ChunkPos.rangeClosed(chunk, 1).forEach(neighbor -> {
            for (var pos : positionsByChunk.getOrDefault(neighbor, Set.of())) {
                int x = pos.getX();
                int z = pos.getZ();
                if (x < chunk.getMinBlockX() - 1 || x > chunk.getMaxBlockX() + 1
                    || z < chunk.getMinBlockZ() - 1 || z > chunk.getMaxBlockZ() + 1) continue;

                affected.add(pos);
            }
        });
    }

}
