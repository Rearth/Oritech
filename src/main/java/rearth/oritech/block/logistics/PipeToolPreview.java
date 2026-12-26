package rearth.oritech.block.logistics;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.Oritech;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeBlockData;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCore.PipePart;
import rearth.oritech.block.logistics.PipeNetworks.Node;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.block.logistics.PipeNetworks.TopologyChange;
import rearth.oritech.init.ItemContent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class PipeToolPreview {

    private static final int MAX_BOXES = 1024;
    private static final Map<ServerPlayer, Integer> LAST_REQUEST_TICK = new WeakHashMap<>();

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, PipeToolPreview::handleRequest);
        registrar.playToClient(Outline.TYPE, Outline.CODEC);
    }

    public record Request(int id, InteractionHand hand, BlockHitResult hit) implements CustomPacketPayload {
        private static final Type<Request> TYPE = new Type<>(Oritech.id("pipe_preview_request"));
        private static final StreamCodec<FriendlyByteBuf, BlockHitResult> HIT_CODEC =
            StreamCodec.of(FriendlyByteBuf::writeBlockHitResult, FriendlyByteBuf::readBlockHitResult);
        private static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Request::id,
            InteractionHand.STREAM_CODEC, Request::hand,
            HIT_CODEC, Request::hit,
            Request::new);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Outline(int id, BlockPos origin, boolean reopen, List<AABB> boxes) implements CustomPacketPayload {
        public static final Type<Outline> TYPE = new Type<>(Oritech.id("pipe_preview_outline"));
        private static final StreamCodec<ByteBuf, AABB> BOX_CODEC = StreamCodec.of((buffer, box) -> {
            buffer.writeFloat((float) box.minX);
            buffer.writeFloat((float) box.minY);
            buffer.writeFloat((float) box.minZ);
            buffer.writeFloat((float) box.maxX);
            buffer.writeFloat((float) box.maxY);
            buffer.writeFloat((float) box.maxZ);
        }, buffer -> new AABB(buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
            buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
        private static final StreamCodec<ByteBuf, Outline> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Outline::id,
            BlockPos.STREAM_CODEC, Outline::origin,
            ByteBufCodecs.BOOL, Outline::reopen,
            BOX_CODEC.apply(ByteBufCodecs.list(MAX_BOXES)), Outline::boxes,
            Outline::new);

        private Outline(int id, BlockPos origin, boolean reopen, VoxelShape shape) {
            this(id, origin, reopen, shape.toAabbs());
        }

        @Override
        public Type<Outline> type() {
            return TYPE;
        }
    }

    // check the player can use the target before asking the server to work out the preview
    private static void handleRequest(Request request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) return;

        var level = player.level();
        var hit = request.hit();
        var pos = hit.getBlockPos();
        var offset = hit.getLocation().subtract(Vec3.atCenterOf(pos));
        if (!player.isWithinBlockInteractionRange(pos, 1) || hit.isWorldBorderHit()
            || !(Math.abs(offset.x) < 1.0000001 && Math.abs(offset.y) < 1.0000001 && Math.abs(offset.z) < 1.0000001)
            || PipeCoreBlock.getLoadedChunk(level, pos) == null || !level.mayInteract(player, pos)) return;

        // a preview can resolve several neighbors
        // limit repeated requests from the same player in one tick
        var tick = level.getServer().getTickCount();
        var lastTick = LAST_REQUEST_TICK.put(player, tick);
        if (lastTick != null && lastTick == tick) return;

        var stack = player.getItemInHand(request.hand());
        var outline = new Outline(request.id(), pos, false, List.of());
        if (stack.getItem() instanceof PipeCoreBlockItem item
            && PipeCoreBlock.getLoadedChunk(level, pos.relative(hit.getDirection())) != null
            && PipeCoreBlock.getLoadedChunk(level, pos.relative(hit.getDirection().getOpposite())) != null) {
            var node = item.getPlacementTarget(player, request.hand(), hit);
            if (node != null) outline = new Outline(request.id(), node.pos(), false, previewPlacement(level, node));
        } else if (stack.is(ItemContent.WRENCH)) {
            var pipe = PipeCoreBlock.getLoadedPipe(level, pos);
            var target = pipe == null ? null : pipe.findWrenchTarget(hit);
            var networks = PipeNetworks.getExisting(level);
            if (target != null && networks != null) {
                var preview = previewWrench(networks, level, target.port());
                if (preview != null) outline = new Outline(request.id(), pos, preview.reopen(), preview.shape());
            }
        }

        if (outline.boxes().size() > MAX_BOXES) outline = new Outline(request.id(), pos, false, List.of());
        PacketDistributor.sendToPlayer(player, outline);
    }

    // show the new part and any nearby arms it would add before the player places it
    private static VoxelShape previewPlacement(ServerLevel level, Node added) {
        var networks = PipeNetworks.forPreview(level);
        var geometry = previewGeometry(networks, level, added, new TopologyChange(added, null), true);
        return Shapes.or(geometry, PipeCoreShape.partShape(added.kind(), added.position()));
    }

    // show the changed arms, or mark the port itself if there is no outline difference
    private static @Nullable WrenchPreview previewWrench(PipeNetworks networks, ServerLevel level, Port port) {
        var change = networks.getPortChange(port);
        if (change == null) return null;

        var node = port.node();
        var shape = previewGeometry(networks, level, node, new TopologyChange(null, change), change.reopen());
        if (shape.isEmpty()) shape = PipeCoreShape.portMarker(node.kind(), node.position(), port.direction());
        return new WrenchPreview(change.reopen(), shape);
    }

    private record WrenchPreview(boolean reopen, VoxelShape shape) {}

    // compare the nearby shapes before and after an edit to find what the preview should highlight
    private static VoxelShape previewGeometry(PipeNetworks networks, ServerLevel level, Node origin, TopologyChange change, boolean adding) {
        var positions = new ArrayList<BlockPos>();
        PipeCoreBlock.forEachNearbyPipePosition(origin.pos(), positions::add);

        var before = Shapes.empty();
        var after = Shapes.empty();
        for (var pos : positions) {
            var pipe = PipeCoreBlock.getLoadedPipe(level, pos);
            if (pipe == null && !(change.added() != null && change.added().pos().equals(pos))) continue;

            // try the new ports on a copy of the layout so the real pipes stay as they are
            var preview = new PipeBlockData();
            var changed = false;
            for (var kind : PipeKind.values()) {
                for (var slot : PartPosition.values()) {
                    var existing = pipe == null ? null : pipe.getPart(kind, slot);
                    var node = new Node(pos, kind, slot);
                    if (existing == null && !node.equals(change.added())) continue;

                    var part = existing;
                    if (kind == origin.kind()) {
                        part = new PipePart();
                        if (existing == null) changed = true;
                        else part.extractionPorts.addAll(existing.extractionPorts);
                        var resolved = networks.resolvePorts(level, node, change);
                        part.machineRoutes = resolved.machineRoutes();
                        resolved.directions().forEach(part::set);
                        if (existing != null) {
                            changed |= !existing.machineRoutes.equals(part.machineRoutes);
                            for (var direction : Direction.values()) changed |= existing.get(direction) != part.get(direction);
                        }
                    }
                    preview.getByKind(kind).put(slot, part);
                }
            }

            var offset = pos.subtract(origin.pos());
            var oldShape = pipe == null ? Shapes.empty() : pipe.modelShape(origin.kind());
            var newShape = changed ? PipeCoreShape.modelShape(preview, PipeCoreShape.build(preview), origin.kind()) : oldShape;
            before = Shapes.or(before, oldShape.move(offset));
            after = Shapes.or(after, newShape.move(offset));
        }

        // highlight only the volume that would appear or disappear
        return adding ? Shapes.join(after, before, BooleanOp.ONLY_FIRST) : Shapes.join(before, after, BooleanOp.ONLY_FIRST);
    }
}
