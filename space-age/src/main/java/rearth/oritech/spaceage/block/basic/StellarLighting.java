package rearth.oritech.spaceage.block.basic;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.SpaceAgeConfig;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The server scans surfaces. Both light engines read the same per-chunk snapshots.
 * These sources contribute real block light without placing blocks. Vanilla random ticks
 * therefore handle crop growth and melting snow layers and ice just as they do near a lamp.
 */
public final class StellarLighting {

    private static final int CHUNKS_PER_TICK = 4;
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, OritechSpaceAge.MOD_ID);
    // Vanilla saves propagated light. Keep the positions to recheck even if a core disappears while this chunk is unloaded.
    private static final Supplier<AttachmentType<long[]>> SOURCES = ATTACHMENTS.register("stellar_light_sources",
            () -> AttachmentType.builder(() -> new long[0])
                    .serialize(Codec.LONG_STREAM.xmap(stream -> stream.toArray(), Arrays::stream).fieldOf("positions")).build());

    private final Set<BlockPos> cores = new HashSet<>();
    // Chunks can stop ticking and become unavailable to getChunkNow long before they actually unload.
    private final Long2ObjectOpenHashMap<LevelChunk> loaded = new Long2ObjectOpenHashMap<>();
    // Batch edits by chunk, then queue each affected chunk once. Insertion order keeps busy areas from starving older work.
    private final Set<ChunkPos> changed = new HashSet<>();
    private final LinkedHashSet<ChunkPos> pending = new LinkedHashSet<>();
    // Light workers may still read the previous snapshot. Replace whole maps and never mutate one after publishing it.
    private final Map<Long, Long2ByteMap> emitters = new ConcurrentHashMap<>();
    private int radius;

    public static StellarLighting get(Level level) {

        return ((Access) level).oritechSpaceAge$stellarLighting();
    }

    public static void register(IEventBus modBus) {

        ATTACHMENTS.register(modBus);

        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel level) get(level).tick(level);
        });

        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
            if (!(event.getLevel() instanceof ServerLevel level)) return;
            var lighting = get(level);
            var chunk = event.getChunk();
            lighting.loaded.put(chunk.getPos().pack(), chunk);
            var saved = chunk.getExistingDataOrNull(SOURCES);
            if (saved != null) {
                // Zero keeps old positions available for cleanup without relighting them before the first scan.
                // Clients joining mid-scan receive the same markers so they can clear saved light too.
                var stale = new Long2ByteOpenHashMap();
                for (long source : saved) stale.put(source, (byte) 0);
                lighting.emitters.put(chunk.getPos().pack(), stale);
                lighting.pending.add(chunk.getPos());
            }
            if (!lighting.cores.isEmpty()) lighting.changed.add(chunk.getPos());
        });

        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            var lighting = get(event.getChunk().getLevel());
            var pos = event.getChunk().getPos();
            lighting.loaded.remove(pos.pack());
            lighting.emitters.remove(pos.pack());
            if (!lighting.cores.isEmpty()) lighting.changed.add(pos);
        });

        NeoForge.EVENT_BUS.addListener((ChunkWatchEvent.Sent event) -> {
            var sources = get(event.getLevel()).emitters.get(event.getPos().pack());
            if (sources != null) PacketDistributor.sendToPlayer(event.getPlayer(), new Update(event.getPos(), sources));
        });
    }

    public static void registerNetwork(PayloadRegistrar registrar) {

        registrar.playToClient(Update.TYPE, Update.CODEC, (update, context) -> {
            var level = context.player().level();
            get(level).apply(level, update.chunk(), update.sources());
        });
    }

    private static boolean surface(BlockState state) {

        return opaque(state) || state.is(BlockTags.GROWS_CROPS);
    }

    private static boolean opaque(BlockState state) {

        return state.getLightDampening() >= 15;
    }

    public int emission(BlockPos pos) {

        if (emitters.isEmpty()) return 0;
        var chunk = emitters.get(ChunkPos.pack(pos));
        return chunk == null ? 0 : chunk.get(pos.asLong());
    }

    void add(BlockPos core) {

        if (cores.add(core)) queue(core, radius);
    }

    void remove(BlockPos core) {

        if (cores.remove(core)) queue(core, radius);
    }

    public void blockChanged(BlockPos pos, BlockState before, BlockState after) {

        if (radius > 0 && !cores.isEmpty() && (surface(before) != surface(after) || opaque(before) != opaque(after)))
            changed.add(ChunkPos.containing(pos));
    }

    private void queue(BlockPos core, int range) {

        if (range > 0) ChunkPos.rangeClosed(ChunkPos.containing(core), (range + 15) / 16).forEach(pending::add);
    }

    private void tick(ServerLevel level) {

        if (cores.isEmpty() && pending.isEmpty() && changed.isEmpty()) return;
        int configured = SpaceAgeConfig.STELLAR_CORE_LIGHT_RADIUS.get();
        if (radius != configured) {
            // A smaller radius still needs a final pass over the old outer chunks to remove their sources.
            for (var core : cores) queue(core, Math.max(radius, configured));
            radius = configured;
        }

        if (pending.isEmpty() && changed.isEmpty()) return;
        int reach = (radius + 15) / 16;
        for (var pos : changed) {
            for (var core : cores) {
                var origin = ChunkPos.containing(core);
                if (origin.getChessboardDistance(pos) > reach) continue;
                // A shadow can extend from the edited chunk away from the core. Clip each axis independently.
                // If the chunks share a row or column, rays can travel either way along that axis.
                var min = new ChunkPos(pos.x() > origin.x() ? pos.x() : origin.x() - reach,
                        pos.z() > origin.z() ? pos.z() : origin.z() - reach);
                var max = new ChunkPos(pos.x() < origin.x() ? pos.x() : origin.x() + reach,
                        pos.z() < origin.z() ? pos.z() : origin.z() + reach);
                ChunkPos.rangeClosed(min, max).forEach(pending::add);
            }
        }
        changed.clear();

        for (int i = 0; i < CHUNKS_PER_TICK && !pending.isEmpty(); i++) {
            var pos = pending.removeFirst();
            var chunk = loaded.get(pos.pack());
            if (chunk != null) rebuild(level, chunk);
        }
    }

    private void rebuild(ServerLevel level, LevelChunk chunk) {

        var pos = chunk.getPos();
        var next = new Long2ByteOpenHashMap();
        // Rebuild from all nearby cores so removing one preserves any sources its neighbors still illuminate.
        for (var core : cores) {
            if (radius > 0 && pos.getChessboardDistance(ChunkPos.containing(core)) <= (radius + 15) / 16)
                scan(level, chunk, core, next);
        }

        if (!apply(level, pos, next)) return;
        if (next.isEmpty()) chunk.removeData(SOURCES);
        else chunk.setData(SOURCES, next.keySet().toLongArray());
        // Nearby clients propagate block light locally. Vanilla only sends light deltas at the tracking border.
        PacketDistributor.sendToPlayersTrackingChunk(level, pos, new Update(pos, next));
    }

    private boolean apply(Level level, ChunkPos pos, Long2ByteMap next) {

        var previous = emitters.get(pos.pack());
        if (previous == null ? next.isEmpty() : next.equals(previous)) return false;
        // Publish first so light checks see removed sources as dark, even across chunk borders.
        if (next.isEmpty()) emitters.remove(pos.pack());
        else emitters.put(pos.pack(), next);
        var engine = level.getLightEngine();
        if (previous != null) {
            for (long source : previous.keySet()) {
                if (!next.containsKey(source)) engine.checkBlock(BlockPos.of(source));
            }
        }
        for (long source : next.keySet()) {
            if (previous == null || previous.get(source) != next.get(source)) engine.checkBlock(BlockPos.of(source));
        }
        return true;
    }

    private void scan(ServerLevel level, LevelChunk chunk, BlockPos core, Long2ByteMap next) {

        // Two-block spacing gives every vertex on a flat surface the same four light samples.
        var pos = chunk.getPos();
        var cursor = new BlockPos.MutableBlockPos();
        // A surface just outside the radius can support a light one block inside it.
        int bottom = Math.max(level.getMinY(), core.getY() - radius - 1);
        int top = Math.min(level.getMaxY(), core.getY() + radius + 1);
        int startX = pos.getMinBlockX() + (core.getX() & 1);
        int startZ = pos.getMinBlockZ() + (core.getZ() & 1);
        for (int x = startX; x <= pos.getMaxBlockX(); x += 2) {
            for (int z = startZ; z <= pos.getMaxBlockZ(); z += 2)
                scanLine(chunk, core, next, cursor.set(x, bottom, z), Direction.UP, top - bottom);
        }
        for (int y = bottom + ((core.getY() - bottom) & 1); y <= top; y += 2) {
            for (int x = startX; x <= pos.getMaxBlockX(); x += 2)
                scanLine(chunk, core, next, cursor.set(x, y, pos.getMinBlockZ()), Direction.SOUTH, 15);
            for (int z = startZ; z <= pos.getMaxBlockZ(); z += 2)
                scanLine(chunk, core, next, cursor.set(pos.getMinBlockX(), y, z), Direction.EAST, 15);
        }
    }

    private void scanLine(LevelChunk chunk, BlockPos core, Long2ByteMap next,
                          BlockPos.MutableBlockPos cursor, Direction direction, int steps) {

        boolean previous = surface(chunk.getBlockState(cursor));
        for (int i = 0; i < steps; i++) {
            boolean solid = surface(chunk.getBlockState(cursor.move(direction)));
            if (previous != solid) {
                // Use the exposed side of either transition, so one pass finds both floors and ceilings.
                var exposed = solid ? cursor.relative(direction.getOpposite()) : cursor;
                illuminate(core, exposed, next);
            }
            previous = solid;
        }
    }

    private void illuminate(BlockPos core, BlockPos pos, Long2ByteMap next) {

        double distanceSquared = core.distSqr(pos);
        if (distanceSquared > radius * radius || distanceSquared == 0) return;
        // Distance steps create visible rings. Every visible source emits 15, so overlapping
        // cores can skip this ray once one has lit the position. Vanilla handles the edge fade.
        if (next.containsKey(pos.asLong())) return;
        // Stop at missing chunks instead of loading terrain for a ray. Chunk load events retry affected shadows.
        boolean visible = BlockGetter.traverseBlocks(core.getCenter(), pos.getCenter(), loaded, (chunks, step) -> {
            var chunk = chunks.get(ChunkPos.pack(step));
            return chunk == null || opaque(chunk.getBlockState(step)) ? Boolean.FALSE : null;
        }, chunks -> true);
        if (visible) next.put(pos.asLong(), (byte) 15);
    }

    public interface Access {

        StellarLighting oritechSpaceAge$stellarLighting();
    }

    private record Update(ChunkPos chunk, Long2ByteMap sources) implements CustomPacketPayload {

        private static final Type<Update> TYPE = new Type<>(OritechSpaceAge.id("stellar_lights"));
        private static final StreamCodec<ByteBuf, Update> CODEC = StreamCodec.composite(
                ChunkPos.STREAM_CODEC, Update::chunk,
                ByteBufCodecs.map(Long2ByteOpenHashMap::new, ByteBufCodecs.LONG, ByteBufCodecs.BYTE), Update::sources,
                Update::new);

        @Override
        public Type<Update> type() {

            return TYPE;
        }
    }
}
