package rearth.oritech.block.logistics;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.model.data.ModelData;
import net.neoforged.neoforge.model.data.ModelProperty;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.transfer.energy.EnergyProvider;
import rearth.oritech.block.logistics.PipeCore.DirectionState;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeBlockData;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCore.PipePart;
import rearth.oritech.block.logistics.PipeNetworks.Node;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.ItemContent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

public class PipeCoreBlockEntity extends BlockEntity implements EnergyProvider {

    public static final ModelProperty<List<ModelPart>> MODEL_LAYOUT = new ModelProperty<>();
    private static final Codec<List<Direction>> EXTRACTION_PORTS_CODEC = Direction.CODEC.listOf();

    public record ExtractionFitting(AABB bounds, Direction port, boolean motorized) {}

    public record ModelPart(PipeKind kind, List<AABB> boxes, List<ExtractionFitting> extractingFittings, List<AABB> continuations,
                            Set<Direction> supportFaces) {}

    // the parts are the local layout
    // rebuild its cached geometry after any change to a part or port
    private final PipeBlockData parts = new PipeBlockData();

    private PipeCoreShape.BlockShapes pipeShapes = PipeCoreShape.EMPTY;

    // only energy needs local storage
    // keep one balance per ingress so a split leaves it on the right ribbon
    final Map<Port, PipeEnergyBuffer> energyBuffers = new HashMap<>();
    private boolean registerTransfers = true;

    public PipeCoreBlockEntity(BlockPos worldPosition, BlockState blockState) {
        super(BlockEntitiesContent.PIPE_CORE.get(), worldPosition, blockState);
    }

    // give the machine on this side a buffer on the ribbon it feeds
    @Override
    public @Nullable EnergyHandler getEnergyLookup(@Nullable Direction side) {
        if (side == null || !(level instanceof ServerLevel)) return null;

        for (var entry : parts.getByKind(PipeKind.ENERGY).entrySet()) {
            if (entry.getValue().get(side) != DirectionState.CONNECTED_MACHINE) continue;
            var port = new Port(new Node(worldPosition, PipeKind.ENERGY, entry.getKey()), side);
            return energyBuffers.computeIfAbsent(port, key -> new PipeEnergyBuffer(this, key)).input;
        }
        return null;
    }

    // let the block choose between removing one ribbon and letting vanilla break the whole core
    boolean hasMultipleParts() {
        return partCount() > 1;
    }

    private int partCount() {
        var count = 0;
        for (var kind : PipeKind.values()) {
            count += parts.getByKind(kind).size();
        }
        return count;
    }

    boolean hasKind(PipeKind kind) {
        return !parts.getByKind(kind).isEmpty();
    }

    boolean hasSurfacePart(Direction side) {
        var position = PartPosition.FromDirection(side);
        for (var kind : PipeKind.values()) {
            if (hasPart(kind, position)) return true;
        }
        return false;
    }

    void collectDrops(Consumer<ItemStack> output) {
        for (var kind : PipeKind.values()) {
            var count = parts.getByKind(kind).size();
            if (count > 0) output.accept(new ItemStack(kind.item(), count));
        }
    }

    void collectMotorDrops(Consumer<ItemStack> output) {
        int motors = 0;
        for (var kind : PipeKind.values()) {
            for (var part : parts.getByKind(kind).values()) motors += part.motorPorts.size();
        }
        outputMotorDrops(motors, output);
    }

    // a core can hold more motors than fit in one item stack
    private static void outputMotorDrops(int motors, Consumer<ItemStack> output) {
        while (motors > 0) {
            var stack = new ItemStack(ItemContent.MOTOR.get(), motors);
            stack.limitSize(stack.getMaxStackSize());
            motors -= stack.getCount();
            output.accept(stack);
        }
    }

    @Nullable PipeCoreShape.PartHit findHitPart(Vec3 start, Vec3 end) {
        return pipeShapes.findHitPart(worldPosition, start, end);
    }

    boolean hasPart(PipeKind kind, PartPosition position) {
        return getPart(kind, position) != null;
    }

    @Nullable PipePart getPart(PipeKind kind, PartPosition position) {
        return parts.getByKind(kind).get(position);
    }

    boolean isRibbonTop(Direction surface, Vec3 localHit) {
        return pipeShapes.isRibbonTop(surface, localHit);
    }

    // give the overlay a marker for the body even if this ribbon has no connected arms
    public @Nullable AABB debugPartBounds(PipeKind kind, PartPosition position) {
        if (!hasPart(kind, position)) return null;

        var surface = PartPosition.ToDirection(position);
        return PipeCoreShape.partBox(kind, PipeCoreShape.partCenter(kind, surface), surface);
    }

    public DirectionState getConnectionState(PipeKind kind, PartPosition position, Direction direction) {
        var part = getPart(kind, position);
        return part == null ? DirectionState.NONE : part.get(direction);
    }

    // the debug overlay follows the model, including its bridge hops
    public List<Vec3> debugConnectionPath(PipeKind kind, PartPosition position, Direction direction) {
        return connectionPath(kind, position, direction, getConnectionState(kind, position, direction), true);
    }

    // extend model paths across joins so the overlay and moving resources can reach the next section
    List<Vec3> connectionPath(PipeKind kind, PartPosition position, Direction direction, DirectionState state, boolean bridges) {
        var path = bridges ? PipeCoreShape.connectionPath(parts, kind, position, direction, state)
            : PipeCoreShape.movementPath(parts, kind, position, direction, state);
        if (state == DirectionState.CONNECTED_MACHINE) {
            var part = getPart(kind, position);
            var reach = PipeCoreShape.machineReach(part, PartPosition.ToDirection(position), direction);
            if (reach > 0) {
                var extended = new ArrayList<>(path);
                extended.add(path.getLast().relative(direction, reach));
                return extended;
            }
        }

        if (state != DirectionState.CONNECTED_EDGE) return path;

        // extend the outside corner until it meets the other ribbon's center line
        var axis = direction.getAxis();
        var targetCenter = PipeCoreShape.partCenter(kind, direction.getOpposite());
        var end = path.getLast().with(axis, targetCenter.get(axis) + direction.getAxisDirection().getStep());
        var extended = new ArrayList<>(path);
        extended.set(extended.size() - 1, end);
        return extended;
    }

    // refresh the arms and shapes as soon as a new slot is filled
    boolean addPart(PipeKind kind, PartPosition position) {
        if (parts.getByKind(kind).putIfAbsent(position, new PipePart()) != null) {
            return false;
        }

        updateConnections(true);
        return true;
    }

    // discard energy stored on the removed ribbon so a later part cannot inherit it
    int removePart(PipeKind kind, PartPosition position) {
        var removed = detachPart(kind, position);
        if (removed == null) return 0;
        updateConnections(true);
        return removed.motorPorts.size();
    }

    private @Nullable PipePart detachPart(PipeKind kind, PartPosition position) {
        var part = parts.getByKind(kind).remove(position);
        if (part != null && kind == PipeKind.ENERGY) energyBuffers.keySet().removeIf(port -> port.node().position() == position);
        return part;
    }

    // check the backing faces after the world edit has finished, including edits across chunk borders
    void refresh(ServerLevel level, PipeNetworks networks) {
        // an explosion can hit the support and this core in either order
        // wait for the refresh so the explosion gets to handle its own drops first
        var unsupported = EnumSet.noneOf(PartPosition.class);
        for (var side : Direction.values()) {
            if (!hasSurfacePart(side)) continue;
            var support = worldPosition.relative(side);
            var chunk = PipeCoreBlock.getLoadedChunk(level, support);
            if (chunk != null && !chunk.getBlockState(support).isFaceSturdy(level, support, side.getOpposite())) {
                unsupported.add(PartPosition.FromDirection(side));
            }
        }

        int remaining = partCount();
        for (var position : unsupported) {
            for (var kind : PipeKind.values()) {
                if (hasPart(kind, position)) remaining--;
            }
        }
        if (remaining == 0) {
            // let vanilla drop the saved layout and release any water when the core is gone
            level.destroyBlock(worldPosition, true);
            return;
        }

        int motors = 0;
        for (var kind : PipeKind.values()) {
            int removed = 0;
            for (var position : unsupported) {
                var part = detachPart(kind, position);
                if (part == null) continue;
                removed++;
                motors += part.motorPorts.size();
            }
            if (removed > 0) Block.popResource(level, worldPosition, new ItemStack(kind.item(), removed));
        }
        outputMotorDrops(motors, stack -> Block.popResource(level, worldPosition, stack));
        networks.updatePipe(level, this, !unsupported.isEmpty());
    }

    // register this core with the saved network when it becomes available for transfers
    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            PipeNetworks.get(serverLevel).onPipeLoad(this);
        }
    }

    // stop using the live ports on unload and remove saved links only when the block is gone
    @Override
    public void setRemoved() {
        super.setRemoved();
        if (!(level instanceof ServerLevel serverLevel)) return;

        registerTransfers = true;
        PipeNetworks.get(serverLevel).transfers.unload(worldPosition);

        // a replacement already changed the block state
        // during a chunk unload the core is still present
        var chunk = PipeCoreBlock.getLoadedChunk(serverLevel, worldPosition);
        if (chunk == null || chunk.getBlockState(worldPosition).is(getBlockState().getBlock())) return;

        PipeNetworks.get(serverLevel).removePipe(worldPosition);
    }

    public VoxelShape getPipeShape() {
        return pipeShapes.combined();
    }

    public boolean hasPipeParts() {
        return !pipeShapes.outlines().isEmpty();
    }

    // return the selected ribbon and the rest of its kind so the outline can draw them differently
    public @Nullable HitOutline findHitOutline(Vec3 start, Vec3 end) {
        var part = findHitPart(start, end);
        return part == null ? null : outlineFor(part.kind(), PipeCoreShape.modelPartShape(parts, part));
    }

    public record HitOutline(VoxelShape kindShape, VoxelShape partShape) {}

    public HitOutline outlineFor(PipeKind kind, VoxelShape selection) {
        return new HitOutline(modelShape(kind), selection);
    }

    public record WrenchTarget(Port port, boolean reenable) {}

    // use the hit on the ribbon to pick a port, even when a closed arm is hidden
    public @Nullable WrenchTarget findWrenchTarget(BlockHitResult hit) {
        if (!worldPosition.equals(hit.getBlockPos())) return null;

        var localHit = hit.getLocation().subtract(Vec3.atLowerCornerOf(worldPosition));
        var partHit = pipeShapes.findHitPart(hit, localHit);
        if (partHit == null) return null;

        var direction = PipeCoreShape.findWrenchDirection(parts, partHit, hit.getDirection(), localHit);
        if (direction == null) return null;

        var kind = partHit.kind();
        var position = partHit.position();
        return new WrenchTarget(new Port(new Node(worldPosition, kind, position), direction), getPart(kind, position).isDisabled(direction));
    }

    // resolve the hit on the server before changing either end of the link
    public boolean toggleConnection(BlockHitResult hit) {
        if (!(level instanceof ServerLevel serverLevel)) return false;

        var target = findWrenchTarget(hit);
        if (target == null) return false;

        return PipeNetworks.get(serverLevel).toggleConnection(serverLevel, target.port());
    }

    public record ExtractionTarget(Port port, boolean extracting, boolean motorized, VoxelShape shape) {}

    // pick the machine arm and its marker so the preview and click agree
    public @Nullable ExtractionTarget findExtractionTarget(BlockHitResult hit) {
        if (!worldPosition.equals(hit.getBlockPos())) return null;

        var localHit = hit.getLocation().subtract(Vec3.atLowerCornerOf(worldPosition));
        var partHit = pipeShapes.findHitPart(hit, localHit);
        if (partHit == null) return null;

        var direction = PipeCoreShape.findExtractionDirection(parts, partHit, hit, localHit);
        if (direction == null) return null;

        var kind = partHit.kind();
        var position = partHit.position();
        var port = new Port(new Node(worldPosition, kind, position), direction);
        var part = getPart(kind, position);
        return new ExtractionTarget(port, part.isExtracting(direction), part.motorPorts.contains(direction),
            PipeCoreShape.extractionMarker(parts, kind, position, direction));
    }

    // turning extraction off returns the motor from this port
    boolean toggleExtraction(Port port) {
        var node = port.node();
        if (!(level instanceof ServerLevel serverLevel) || !worldPosition.equals(node.pos()) || !node.kind().supportsExtraction()) return false;

        var part = getPart(node.kind(), node.position());
        var direction = port.direction();
        if (part == null || part.get(direction) != DirectionState.CONNECTED_MACHINE) return false;

        if (!part.extractionPorts.add(direction)) {
            part.extractionPorts.remove(direction);
            if (part.motorPorts.remove(direction)) Block.popResource(serverLevel, worldPosition, new ItemStack(ItemContent.MOTOR.get()));
        }
        PipeNetworks.get(serverLevel).transfers.sync(this);
        onPartsChanged();
        return true;
    }

    // update the transfer schedule and the visible sleeve as soon as the motor is installed
    boolean installMotor(Port port) {
        var node = port.node();
        if (!(level instanceof ServerLevel serverLevel) || !worldPosition.equals(node.pos()) || !node.kind().supportsExtraction()) return false;

        var part = getPart(node.kind(), node.position());
        var direction = port.direction();
        if (part == null || !part.isExtracting(direction) || !part.motorPorts.add(direction)) return false;

        PipeNetworks.get(serverLevel).transfers.sync(this);
        onPartsChanged();
        return true;
    }

    VoxelShape modelShape(PipeKind kind) {
        return PipeCoreShape.modelShape(parts, pipeShapes, kind);
    }

    // rebuild the local shapes and send the new layout to clients that are watching this block
    private void onPartsChanged() {
        pipeShapes = PipeCoreShape.build(parts);
        setChanged();

        // the client needs the same parts and connections for block targeting
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    // store the local layout and any energy still waiting at its inputs
    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        var storedParts = output.child("parts");

        for (var kind : PipeKind.values()) {
            var kindParts = parts.getByKind(kind);
            if (kindParts.isEmpty()) continue;

            var storedKind = storedParts.child(kind.name());
            for (var entry : kindParts.entrySet()) {
                var storedPart = storedKind.child(entry.getKey().name());
                if (!entry.getValue().closedPorts.isEmpty()) {
                    storedPart.store("closed_ports", PipePart.CLOSED_PORTS_CODEC, entry.getValue().closedPorts);
                }
                if (!entry.getValue().machineRoutes.isEmpty()) {
                    storedPart.store("machine_routes", PipeMachineRoute.ROUTES_CODEC, entry.getValue().machineRoutes);
                }
                if (!entry.getValue().extractionPorts.isEmpty()) {
                    storedPart.store("extraction_ports", EXTRACTION_PORTS_CODEC, List.copyOf(entry.getValue().extractionPorts));
                }
                if (!entry.getValue().motorPorts.isEmpty()) {
                    storedPart.store("motor_ports", EXTRACTION_PORTS_CODEC, List.copyOf(entry.getValue().motorPorts));
                }
                for (var direction : Direction.values()) {
                    if (kind == PipeKind.ENERGY) {
                        var buffer = energyBuffers.get(new Port(new Node(worldPosition, kind, entry.getKey()), direction));
                        if (buffer != null && buffer.getAmountAsInt() > 0) buffer.serialize(storedPart.child("buffer_" + direction.getName()));
                    }
                    var connection = entry.getValue().get(direction);
                    if (connection != PipeCore.DirectionState.NONE) {
                        storedPart.store(direction.getName(), PipeCore.DirectionState.CODEC, connection);
                    }
                }
            }
        }
    }

    // rebuild the layout from disk or a client update and let the server recheck the live ports
    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        registerTransfers = true;
        energyBuffers.clear();
        var storedParts = input.childOrEmpty("parts");

        for (var kind : PipeKind.values()) {
            var kindParts = parts.getByKind(kind);
            kindParts.clear();

            // read parts from older saves as item pipes
            var storedKind = kind == PipeKind.ITEM ? storedParts.child(kind.name()).orElse(storedParts) : storedParts.childOrEmpty(kind.name());
            for (var position : PartPosition.values()) {
                storedKind.child(position.name()).ifPresent(storedPart -> {
                    var part = new PipePart();
                    part.closedPorts = storedPart.read("closed_ports", PipePart.CLOSED_PORTS_CODEC)
                        .map(Map::copyOf).orElseGet(() -> PipePart.readLegacyClosedPorts(storedPart.getIntOr("disabled_directions", 0)));
                    part.machineRoutes = storedPart.read("machine_routes", PipeMachineRoute.ROUTES_CODEC).map(Map::copyOf).orElse(Map.of());
                    if (kind.supportsExtraction()) {
                        storedPart.read("extraction_ports", EXTRACTION_PORTS_CODEC).ifPresent(part.extractionPorts::addAll);
                        storedPart.read("motor_ports", EXTRACTION_PORTS_CODEC).ifPresent(part.motorPorts::addAll);
                        part.motorPorts.retainAll(part.extractionPorts);
                    }
                    for (var direction : Direction.values()) {
                        if (kind == PipeKind.ENERGY) storedPart.child("buffer_" + direction.getName()).ifPresent(saved -> {
                            var port = new Port(new Node(worldPosition, kind, position), direction);
                            var buffer = new PipeEnergyBuffer(this, port);
                            buffer.deserialize(saved);
                            energyBuffers.put(port, buffer);
                        });
                        part.set(direction, storedPart.read(direction.getName(), PipeCore.DirectionState.CODEC).orElse(PipeCore.DirectionState.NONE));
                    }
                    kindParts.put(position, part);
                });
            }
        }

        pipeShapes = PipeCoreShape.build(parts);

        // a part update can arrive without changing the block state
        // refresh after reading its data
        if (level != null && level.isClientSide()) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        if (level instanceof ServerLevel) level.invalidateCapabilities(worldPosition);

        // commands can replace the parts of a core that is already loaded
        if (level instanceof ServerLevel serverLevel) {
            PipeNetworks.get(serverLevel).queueRefresh(worldPosition);
        }
    }

    // a structure moves the backing faces and port settings along with the blocks around them
    @Override
    public void applyStructureRotation(Mirror mirror, Rotation rotation) {
        if (mirror == Mirror.NONE && rotation == Rotation.NONE) return;

        for (var kind : PipeKind.values()) {
            var layout = parts.getByKind(kind);
            if (layout.isEmpty()) continue;

            var original = new EnumMap<>(layout);
            layout.clear();
            original.forEach((position, part) -> {
                // the old connections described the source location, so rebuild them in the new world
                var rotatedPart = new PipePart();
                var closedPorts = new EnumMap<Direction, DirectionState>(Direction.class);
                part.closedPorts.forEach((side, state) -> closedPorts.put(rotation.rotate(mirror.mirror(side)), state));
                rotatedPart.closedPorts = Map.copyOf(closedPorts);
                for (var side : part.extractionPorts) rotatedPart.extractionPorts.add(rotation.rotate(mirror.mirror(side)));
                for (var side : part.motorPorts) rotatedPart.motorPorts.add(rotation.rotate(mirror.mirror(side)));
                layout.put(transformPosition(position, mirror, rotation), rotatedPart);
            });
        }

        var previousBuffers = new ArrayList<>(energyBuffers.values());
        energyBuffers.clear();
        for (var previous : previousBuffers) {
            var position = transformPosition(previous.port.node().position(), mirror, rotation);
            var port = new Port(new Node(worldPosition, PipeKind.ENERGY, position), rotation.rotate(mirror.mirror(previous.port.direction())));
            var buffer = new PipeEnergyBuffer(this, port);
            buffer.set(previous.getAmountAsInt());
            energyBuffers.put(port, buffer);
        }
        pipeShapes = PipeCoreShape.build(parts);
    }

    private static PartPosition transformPosition(PartPosition position, Mirror mirror, Rotation rotation) {
        var surface = PartPosition.ToDirection(position);
        return surface == null ? PartPosition.CENTER : PartPosition.FromDirection(rotation.rotate(mirror.mirror(surface)));
    }

    @Override
    public ModelData getModelData() {
        if (!hasPipeParts()) return ModelData.EMPTY;

        // chunk builders use a snapshot instead of reading the live block entity
        return ModelData.of(MODEL_LAYOUT, PipeCoreShape.buildModelLayout(parts, pipeShapes));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public void updateConnections() {
        updateConnections(false);
    }

    // let the server resolve the links and let the client rebuild shapes from its synced layout
    private void updateConnections(boolean partsChanged) {
        if (level instanceof ServerLevel serverLevel) {
            PipeNetworks.get(serverLevel).updatePipe(serverLevel, this, partsChanged);
        } else if (partsChanged) {
            onPartsChanged();
        }
    }

    // keep the live geometry in sync with the saved directions, including arms into unloaded chunks
    void applyConnections(PipeNetworks networks, boolean changed) {
        for (var kind : PipeKind.values()) {
            for (var partEntry : parts.getByKind(kind).entrySet()) {
                var node = new Node(worldPosition, kind, partEntry.getKey());
                var part = partEntry.getValue();
                var closedPorts = networks.getClosedPorts(node);
                if (!part.closedPorts.equals(closedPorts)) {
                    part.closedPorts = closedPorts;
                    changed = true;
                }

                var machineRoutes = networks.getMachineRoutes(node);
                if (!part.machineRoutes.equals(machineRoutes)) {
                    part.machineRoutes = machineRoutes;
                    changed = true;
                }
                for (var direction : Direction.values()) {
                    var state = networks.getDirection(node, direction);
                    if (part.get(direction) != state) {
                        part.set(direction, state);
                        changed = true;
                    }
                }
            }
        }

        if (changed || registerTransfers) {
            networks.transfers.sync(this);
            registerTransfers = false;
        }

        if (changed) {
            level.invalidateCapabilities(worldPosition);
            onPartsChanged();
        }
    }

}
