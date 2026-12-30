package rearth.oritech.spaceage.simulation.power;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.SpaceAgeConfig;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureBlockEntity;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Physical delivery and heating run once per world tick, never once per creative simulation step.
 */
public final class SurfaceBeamData extends SavedData {

    public static final Codec<SurfaceBeamData> CODEC = Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).xmap(SurfaceBeamData::new,
            data -> {
                var result = new HashMap<String, Double>();
                data.heat.forEach((chunk, value) -> result.put(Long.toString(chunk), value));
                return result;
            });
    private static final SavedDataType<SurfaceBeamData> TYPE = new SavedDataType<>(OritechSpaceAge.id("surface_beam_heat"),
            () -> new SurfaceBeamData(Map.of()), CODEC, null);
    // Loaded receivers by chunk, and the ones each active footprint can reach.
    private final Map<Long, Map<BlockPos, BeamApertureBlockEntity>> receivers = new HashMap<>();
    private final Map<Footprint, List<BeamApertureBlockEntity>> candidates = new HashMap<>();
    private final Map<Long, Double> heat = new HashMap<>();
    private final Map<BlockPos, Double> receivedThisTick = new HashMap<>();

    private SurfaceBeamData(Map<String, Double> saved) {

        saved.forEach((key, value) -> heat.put(Long.parseLong(key), value));
    }

    public static SurfaceBeamData get(ServerLevel level) {

        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public static boolean loaded(ServerLevel level, int x, int z, double radius) {

        if (radius > 512) return false;
        for (int cx = (int) Math.floor((x + .5 - radius) / 16); cx < (int) Math.ceil((x + .5 + radius) / 16); cx++)
            for (int cz = (int) Math.floor((z + .5 - radius) / 16); cz < (int) Math.ceil((z + .5 + radius) / 16); cz++)
                if (!level.hasChunk(cx, cz)) return false;
        return true;
    }

    static BlockState heatedState(BlockState state, double temperature) {

        if (temperature >= 25) {
            var melted = state.getBlock().builtInRegistryHolder().getData(SpaceAgeDataMaps.BEAM_MELTING);
            if (melted != null) return melted;
        }
        if (temperature < 5) return null;
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS)) return Blocks.AIR.defaultBlockState();
        if (temperature >= 10 || state.is(Blocks.GRASS_BLOCK))
            return state.getBlock().builtInRegistryHolder().getData(SpaceAgeDataMaps.BEAM_SCORCHING);
        return null;
    }

    public void register(BeamApertureBlockEntity receiver) {

        var pos = receiver.getBlockPos();
        candidates.clear();
        receivers.computeIfAbsent(ChunkPos.pack(pos), ignored -> new HashMap<>()).put(pos, receiver);
    }

    public void unregister(BeamApertureBlockEntity receiver) {

        var pos = receiver.getBlockPos();
        var chunk = receivers.get(ChunkPos.pack(pos));
        if (chunk == null) return;
        candidates.clear();
        chunk.remove(pos, receiver);
        if (chunk.isEmpty()) receivers.remove(ChunkPos.pack(pos));
    }

    private List<BeamApertureBlockEntity> nearby(Footprint beam) {

        // A controller outside the beam can still have plating under it. Preserve claim order across chunks.
        var reach = (int) Math.ceil(beam.radius) + SpaceAgeConfig.apertureArmLimit();
        var result = new TreeMap<BlockPos, BeamApertureBlockEntity>();
        for (int cx = (beam.x - reach) >> 4; cx <= (beam.x + reach) >> 4; cx++) {
            for (int cz = (beam.z - reach) >> 4; cz <= (beam.z + reach) >> 4; cz++) {
                var chunk = receivers.get(ChunkPos.pack(cx, cz));
                if (chunk != null) result.putAll(chunk);
            }
        }
        return List.copyOf(result.values());
    }

    public double temperature(BlockPos pos) {

        return heat.getOrDefault(ChunkPos.pack(pos), 0d);
    }

    public BeamReception deliver(ServerLevel level, int x, int z, double radius, double incident) {

        if (!loaded(level, x, z, radius)) return BeamReception.EMPTY;

        // Mark the edge of the footprint once per second.
        if (incident > 0 && level.getGameTime() % 20 == 0) {
            for (int part = 0; part < 16; part++) {
                var along = (part % 4 + .5) / 4 * 2 - 1;
                var side = part / 4;
                var px = (int) Math.floor(x + .5 + radius * (side == 0 ? -1 : side == 2 ? 1 : along));
                var pz = (int) Math.floor(z + .5 + radius * (side == 1 ? -1 : side == 3 ? 1 : along));
                var surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(px, 0, pz));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, px + .5, surface.getY() + .2, pz + .5, 1, 0, 0, 0, 0);
            }
        }

        // Share the beam between all receivers below it. Overlapping arrays count only once.
        var claimed = new HashSet<BlockPos>();
        var columns = new HashSet<Long>();
        var reception = BeamReception.EMPTY;
        for (var receiver : candidates.computeIfAbsent(new Footprint(x, z, radius), this::nearby)) {
            var pos = receiver.getBlockPos();
            if (receiver.isRemoved() || !level.hasChunkAt(pos)
                    || receiver.getBlockState().getValue(BlockStateProperties.FACING) != Direction.UP) continue;
            var array = receiver.array();
            if (!array.valid() || array.cells().stream().anyMatch(claimed::contains)) continue;
            claimed.addAll(array.cells());

            var area = array.cells().stream().filter(cell -> columns.add(BlockPos.asLong(cell.getX(), 0, cell.getZ())))
                    .mapToDouble(cell -> BeamAperture.cellArea(cell.getX() - x, cell.getZ() - z, radius)).sum();
            var intercepted = Math.min(Math.max(0, incident - reception.collected()), incident * BeamAperture.collectionFraction(area, radius));
            var available = Math.max(0, array.throughput() - receivedThisTick.getOrDefault(pos, 0d));
            var stored = receiver.receive(Math.min(intercepted, available));
            receivedThisTick.merge(pos, stored, Double::sum);
            var detail = BeamReception.limited(incident, intercepted, available, stored, radius);
            if (area > 0) receiver.recordBeam(detail);
            // Incident is shared by all arrays: count the footprint once, not once per receiver.
            reception = reception.plus(new BeamReception(0, detail.collected(), detail.capacityLoss(), detail.storageLoss(), stored, radius));
        }

        var result = new BeamReception(incident, reception.collected(), reception.capacityLoss(), reception.storageLoss(), reception.accepted(), radius);
        var overflow = Math.max(0, incident - reception.accepted());
        if (overflow <= 0) return result;

        // Everything the receivers could not take heats the ground instead.
        var heating = overflow / Math.max(1, BeamAperture.footprintArea(radius)) / 100_000;
        for (int cx = (int) Math.floor((x + .5 - radius) / 16); cx < (int) Math.ceil((x + .5 + radius) / 16); cx++)
            for (int cz = (int) Math.floor((z + .5 - radius) / 16); cz < (int) Math.ceil((z + .5 + radius) / 16); cz++)
                heat.merge(ChunkPos.pack(cx, cz), heating, Double::sum);
        setDirty();
        return result;
    }

    public void tick(ServerLevel level) {

        receivedThisTick.clear();
        // Drop footprints left behind by retargeted beams.
        if (level.getGameTime() % 200 == 0) candidates.clear();
        if (heat.isEmpty()) return;

        heat.entrySet().removeIf(entry -> {
            var cooled = entry.getValue() - .002;
            if (cooled <= 0) return true;
            entry.setValue(cooled);
            return false;
        });
        setDirty();
        if (heat.isEmpty() || level.getGameTime() % 20 != 0) return;

        // Work through the heated chunks in turns, up to eight per second.
        var effects = 0;
        var keys = heat.keySet().stream().sorted().toList();
        var offset = (int) (level.getGameTime() / 20 * 8 % keys.size());
        for (int index = 0; index < keys.size() && effects < 8; index++) {
            var key = keys.get((index + offset) % keys.size());
            var chunk = ChunkPos.unpack(key);
            var temperature = heat.get(key);
            if (temperature < 1 || !level.hasChunk(chunk.x(), chunk.z())) continue;
            effects++;

            var x = chunk.getMinBlockX() + level.getRandom().nextInt(16);
            var z = chunk.getMinBlockZ() + level.getRandom().nextInt(16);
            var pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z)).below();
            level.sendParticles(ParticleTypes.SMOKE, x + .5, pos.getY() + 1.1, z + .5, 2, .2, .1, .2, .01);

            if (temperature < 5) continue;
            for (var entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(chunk.getMinBlockX(), pos.getY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX() + 1, level.getMaxY(), chunk.getMaxBlockZ() + 1)))
                if (level.canSeeSky(entity.blockPosition()))
                    entity.hurtServer(level, level.damageSources().onFire(), 2);

            var result = heatedState(level.getBlockState(pos), temperature);
            if (result != null) level.setBlockAndUpdate(pos, result);
        }
    }

    private record Footprint(int x, int z, double radius) {
    }
}
