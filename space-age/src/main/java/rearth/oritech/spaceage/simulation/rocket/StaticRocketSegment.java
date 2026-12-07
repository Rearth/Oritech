package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock.Part;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// everything is in local space relative to the origin of the entire rocket
// this data does not change during the flight of a rocket segment
public record StaticRocketSegment(UUID segmentId, Set<BlockData> blocks, Map<UUID, Set<CouplingData>> originalCouplings,
                                  long staticWeight, int engineCount, long initialRF, long initialFuel,
                                  double payloadEnergyJoules, BlockPos planAnchor) {

    private static final Codec<Set<BlockData>> BLOCKS_CODEC = BlockData.CODEC.listOf()
            .xmap(Set::copyOf, List::copyOf);
    private static final Codec<Set<CouplingData>> COUPLINGS_CODEC = CouplingData.CODEC.listOf()
            .xmap(Set::copyOf, List::copyOf);
    private static final Codec<Map<UUID, Set<CouplingData>>> COUPLING_MAP_CODEC =
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, COUPLINGS_CODEC);
    public static final Codec<StaticRocketSegment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.STRING_CODEC.fieldOf("segment_id").forGetter(StaticRocketSegment::segmentId),
            BLOCKS_CODEC.fieldOf("blocks").forGetter(StaticRocketSegment::blocks),
            COUPLING_MAP_CODEC.fieldOf("original_couplings").forGetter(StaticRocketSegment::originalCouplings),
            Codec.LONG.fieldOf("static_weight").forGetter(StaticRocketSegment::staticWeight),
            Codec.INT.fieldOf("engine_count").forGetter(StaticRocketSegment::engineCount),
            Codec.LONG.optionalFieldOf("initial_rf", 0L).forGetter(StaticRocketSegment::initialRF),
            Codec.LONG.optionalFieldOf("initial_fuel", 0L).forGetter(StaticRocketSegment::initialFuel),
            Codec.DOUBLE.fieldOf("payload_energy").forGetter(StaticRocketSegment::payloadEnergyJoules),
            BlockPos.CODEC.optionalFieldOf("plan_anchor").forGetter(segment -> Optional.of(segment.planAnchor()))
    ).apply(instance, (id, blocks, couplings, weight, engines, rf, fuel, energy, anchor) ->
            new StaticRocketSegment(id, blocks, couplings, weight, engines, rf, fuel, energy, anchor.orElseGet(() -> blockAnchor(blocks)))));

    public StaticRocketSegment(UUID id, Set<BlockData> blocks, Map<UUID, Set<CouplingData>> couplings, long weight, int engines,
                               long rf, long fuel, double energy) {

        this(id, blocks, couplings, weight, engines, rf, fuel, energy, blockAnchor(blocks));
    }

    public StaticRocketSegment(UUID id, Set<BlockData> blocks, Map<UUID, Set<CouplingData>> couplings, long weight, int engines, long rf, long fuel) {

        this(id, blocks, couplings, weight, engines, rf, fuel, 0);
    }

    public StaticRocketSegment(UUID id, Set<BlockData> blocks, Map<UUID, Set<CouplingData>> couplings, long weight, int engines) {

        this(id, blocks, couplings, weight, engines, 0, 0);
    }

    public StaticRocketSegment {

        blocks = Set.copyOf(blocks);

        var copiedCouplings = new HashMap<UUID, Set<CouplingData>>();
        originalCouplings.forEach((connectedSegment, couplings) -> copiedCouplings.put(connectedSegment, Set.copyOf(couplings)));
        originalCouplings = Map.copyOf(copiedCouplings);
    }

    private static BlockPos blockAnchor(Set<BlockData> blocks) {

        return blocks.stream().map(BlockData::relativePos).min(Comparator.comparingInt((BlockPos pos) -> pos.getY())
                .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ)).orElse(BlockPos.ZERO);
    }

    /**
     * The segment's side of its first connection stays fixed when ordinary blocks are edited.
     */
    public static BlockPos couplingAnchor(Map<UUID, Set<CouplingData>> couplings) {

        return couplings.values().stream().flatMap(Set::stream)
                .map(coupling -> coupling.relativePos().offset(coupling.relativePos().subtract(coupling.oppositeSide())))
                .min(Comparator.comparingInt((BlockPos pos) -> pos.getY()).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ))
                .orElse(BlockPos.ZERO);
    }

    public Set<UUID> getConnectedSegments() {

        return originalCouplings.keySet();
    }

    public Set<CouplingData> getCouplingsToSegment(UUID targetSegmentId) {

        return originalCouplings.get(targetSegmentId);
    }

    public record BlockData(BlockPos relativePos, BlockState state) {

        public static final Codec<BlockData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("position").forGetter(BlockData::relativePos),
                BlockState.CODEC.fieldOf("state").forGetter(BlockData::state)
        ).apply(instance, BlockData::new));
    }

    public record CouplingData(BlockPos relativePos, BlockPos oppositeSide, BlockState state) {

        private static final Codec<CouplingData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("position").forGetter(CouplingData::relativePos),
                BlockPos.CODEC.fieldOf("opposite_position").forGetter(CouplingData::oppositeSide),
                BlockState.CODEC.fieldOf("state").forGetter(CouplingData::state)
        ).apply(instance, CouplingData::new));

        public CouplingData(BlockPos relativePos, BlockPos oppositeSide) {

            this(relativePos, oppositeSide, SpaceAgeBlocks.ROCKET_COUPLING.get().defaultBlockState());
        }

        public BlockState flightState(boolean connected) {

            var facing = state.getValue(BlockStateProperties.FACING);
            var otherSide = Direction.getNearest(oppositeSide.subtract(relativePos), facing.getOpposite());
            // Older craft may have a coupling whose default facing differs from the scanned connection.
            if (facing.getAxis() != otherSide.getAxis()) facing = otherSide.getAxis().getPositive();
            // Facing points toward the north model plate. Keep the plate opposite the other segment.
            var ownSide = otherSide.getOpposite();
            var part = connected ? Part.FULL : (facing == ownSide ? Part.NORTH : Part.SOUTH);
            return state.setValue(BlockStateProperties.FACING, facing).setValue(RocketCouplingBlock.PART, part);
        }
    }
}
