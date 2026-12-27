package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.service.RocketCargoTransfer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// this data may change during flight and is specific to a single rocket segment
public class DynamicRocketSegment {

    private static final Codec<Set<UUID>> CONNECTIONS_CODEC = UUIDUtil.STRING_CODEC.listOf()
            .xmap(Set::copyOf, List::copyOf);
    private static final Codec<Map<BlockPos, RocketControllerState>> CRAFTING_CODEC = CargoEntry.CODEC.listOf().xmap(
            entries -> entries.stream().collect(Collectors.toMap(CargoEntry::pos, CargoEntry::cargo)),
            map -> map.entrySet().stream().map(e -> new CargoEntry(e.getKey(), e.getValue())).toList());
    private static final Codec<Map<BlockPos, BlockState>> LAYOUT_CODEC =
            StaticRocketSegment.BlockData.CODEC.listOf().xmap(
                    blocks -> blocks.stream().collect(Collectors.toMap(StaticRocketSegment.BlockData::relativePos, StaticRocketSegment.BlockData::state)),
                    map -> map.entrySet().stream().map(e -> new StaticRocketSegment.BlockData(e.getKey(), e.getValue())).toList());
    private static final Codec<Map<BlockPos, CubeSatData>> PAYLOADS_CODEC = PayloadEntry.CODEC.listOf().xmap(
            entries -> entries.stream().collect(Collectors.toMap(PayloadEntry::pos, PayloadEntry::cube)),
            map -> map.entrySet().stream().map(e -> new PayloadEntry(e.getKey(), e.getValue())).toList());
    public static final Codec<DynamicRocketSegment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.fieldOf("fuel_burn_ticks").forGetter(segment -> segment.availableFuelBurnTimeTicks),
            Codec.LONG.fieldOf("available_rf").forGetter(segment -> (long) segment.rf()),
            Codec.DOUBLE.fieldOf("fuel_weight").forGetter(segment -> segment.currentFuelWeight),
            CONNECTIONS_CODEC.fieldOf("connected_segments").forGetter(DynamicRocketSegment::getConnectedSegments),
            CRAFTING_CODEC.fieldOf("crafters").forGetter(segment -> segment.crafters),
            Codec.LONG.fieldOf("fuel_capacity").forGetter(segment -> segment.fuelCapacity),
            Codec.LONG.fieldOf("rf_capacity").forGetter(segment -> segment.rfCapacity),
            LAYOUT_CODEC.fieldOf("layout").forGetter(segment -> segment.layout),
            LAYOUT_CODEC.fieldOf("reserved").forGetter(segment -> segment.reserved),
            CraftPass.CODEC.optionalFieldOf("craft_pass").forGetter(segment -> Optional.ofNullable(segment.pass)),
            RocketCargoTransfer.Result.CODEC.optionalFieldOf("exchange_report").forGetter(segment -> Optional.ofNullable(segment.lastExchange)),
            Codec.DOUBLE.optionalFieldOf("fuel_fraction", 0.0).forGetter(segment -> segment.fuelFraction),
            Codec.DOUBLE.optionalFieldOf("rf_fraction", 0.0).forGetter(segment -> segment.rf() - (long) segment.rf()),
            PAYLOADS_CODEC.optionalFieldOf("payloads", Map.of()).forGetter(segment -> segment.payloads),
            Codec.DOUBLE.optionalFieldOf("strange_matter", 0d).forGetter(segment -> segment.strangeMatter),
            Codec.LONG.optionalFieldOf("initial_strange_matter", 0L).forGetter(segment -> segment.initialStrangeMatter)
    ).apply(instance, DynamicRocketSegment::new));
    // Only changed cells are stored here; unchanged cells come from the launch structure.
    public final Map<BlockPos, BlockState> layout = new HashMap<>();
    // Inputs remain owned by these cells while a recipe runs, even when the layout shows air.
    public final Map<BlockPos, BlockState> reserved = new HashMap<>();
    // Cargo controllers share names with crafters, but never own a processing job.
    public final Map<BlockPos, RocketControllerState> crafters = new HashMap<>();
    // Folded cube-sats carried at these cells until they are deployed.
    public final Map<BlockPos, CubeSatData> payloads = new HashMap<>();
    // if a segment is connected, all couplings to it are still coupled/connected, and vice versa
    private final Set<UUID> connectedSegments = new HashSet<>();
    public CraftPass pass;
    public RocketCargoTransfer.Result lastExchange;
    public long fuelCapacity;
    public long rfCapacity;
    public long availableFuelBurnTimeTicks;
    public long availableRF;
    public double currentFuelWeight;
    public double strangeMatter;
    public long initialStrangeMatter;
    public SpacePowerService.Account powerAccount;
    private double fuelFraction;
    private double rfFraction;

    public DynamicRocketSegment(long fuel, long rf, double mass, Set<UUID> connections, Map<BlockPos, RocketControllerState> crafters,
                                long fuelCapacity, long rfCapacity, Map<BlockPos, BlockState> layout,
                                Map<BlockPos, BlockState> reserved, Optional<CraftPass> pass, Optional<RocketCargoTransfer.Result> lastExchange,
                                double fuelFraction, double rfFraction, Map<BlockPos, CubeSatData> payloads,
                                double strangeMatter, long initialStrangeMatter) {

        this(fuel, rf, mass, connections, crafters, fuelCapacity, rfCapacity);
        this.strangeMatter = strangeMatter;
        this.initialStrangeMatter = initialStrangeMatter;
        this.layout.putAll(layout);
        this.payloads.putAll(payloads);
        this.reserved.putAll(reserved);
        this.pass = pass.map(CraftPass::copy).orElse(null);
        this.lastExchange = lastExchange.orElse(null);
        this.fuelFraction = fuelFraction;
        this.rfFraction = rfFraction;
    }

    public DynamicRocketSegment(long fuel, long rf, double mass, Set<UUID> connections, Map<BlockPos, RocketControllerState> crafters, long fuelCapacity, long rfCapacity) {

        this(fuel, rf, mass, connections, crafters);
        this.fuelCapacity = fuelCapacity;
        this.rfCapacity = rfCapacity;
    }

    public DynamicRocketSegment(long fuel, long rf, double mass, Set<UUID> connections, Map<BlockPos, RocketControllerState> crafters) {

        this(fuel, rf, mass, connections);
        crafters.forEach((pos, cargo) -> this.crafters.put(pos.immutable(), cargo.copy()));
    }

    public DynamicRocketSegment(long availableFuelBurnTimeTicks, long availableRF, double currentFuelWeight,
                                Set<UUID> connectedSegments) {

        this.availableFuelBurnTimeTicks = availableFuelBurnTimeTicks;
        this.fuelCapacity = availableFuelBurnTimeTicks;
        this.rfCapacity = availableRF;
        this.availableRF = availableRF;
        this.currentFuelWeight = currentFuelWeight;
        this.connectedSegments.addAll(connectedSegments);
    }

    public DynamicRocketSegment copy() {

        // Forecasts and detached craft must not share mutable passes, controllers or cell maps.
        return new DynamicRocketSegment(availableFuelBurnTimeTicks, (long) rf(), currentFuelWeight, connectedSegments, crafters,
                fuelCapacity, rfCapacity, layout, reserved, Optional.ofNullable(pass), Optional.ofNullable(lastExchange), fuelFraction, rf() - (long) rf(),
                payloads, strangeMatter, initialStrangeMatter);
    }

    public DynamicRocketSegment copyResources() {

        // Transfer trials need local resource pools, not layouts, payloads or processing jobs.
        var copy = new DynamicRocketSegment(0, 0, currentFuelWeight, Set.of());
        copy.strangeMatter = strangeMatter;
        copy.initialStrangeMatter = initialStrangeMatter;
        copy.fuelCapacity = fuelCapacity;
        copy.rfCapacity = rfCapacity;
        copy.setResources(fuel(), rf());
        return copy;
    }

    /**
     * Mixed fuels use the same remaining fraction for mass and chemical blast energy.
     */
    public void consumeFuel(double ticks) {

        var previous = fuel();
        var remaining = Math.max(0, previous - ticks);
        availableFuelBurnTimeTicks = (long) remaining;
        fuelFraction = remaining - availableFuelBurnTimeTicks;
        if (previous > 0) currentFuelWeight *= remaining / previous;
    }

    public void loadStrangeMatter(long amount) {

        initialStrangeMatter = amount;
        strangeMatter = amount;
    }

    public void consumeStrangeMatter(double amount) {

        strangeMatter = Math.max(0, strangeMatter - amount);
    }

    public double totalFuelWeight() {

        // Strange matter is measured in mB and has a density of 1.8 kg/L.
        return currentFuelWeight + strangeMatter * 0.0018;
    }

    public void spendRF(double amount) {

        if (amount <= 0) return;
        if (powerAccount != null) powerAccount.changed();
        materializeRF(Math.max(0, rf() - amount));
    }

    public double receiveRF(double amount) {

        if (amount <= 0) return 0;
        var accepted = Math.min(Math.max(0, amount), Math.max(0, rfCapacity - rf()));
        setResources(fuel(), rf() + accepted);
        return accepted;
    }

    public double fuel() {

        return availableFuelBurnTimeTicks + fuelFraction;
    }

    public double rf() {

        return powerAccount == null ? availableRF + rfFraction : powerAccount.rf(this);
    }

    public void setResources(double fuel, double rf) {

        if (powerAccount != null) powerAccount.changed();
        availableFuelBurnTimeTicks = (long) fuel;
        fuelFraction = fuel - availableFuelBurnTimeTicks;
        materializeRF(rf);
    }

    public double rfFraction() {

        return rfFraction;
    }

    public void materializeRF(double rf) {

        availableRF = (long) rf;
        rfFraction = rf - availableRF;
    }

    public Set<UUID> getConnectedSegments() {

        return connectedSegments;
    }

    public void removeConnection(UUID segmentId) {

        connectedSegments.remove(segmentId);
    }

    public record PayloadEntry(BlockPos pos, CubeSatData cube) {

        public static final Codec<PayloadEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("position").forGetter(PayloadEntry::pos),
                CubeSatData.CODEC.fieldOf("cube").forGetter(PayloadEntry::cube)
        ).apply(i, PayloadEntry::new));
    }

    public record CargoEntry(BlockPos pos, RocketControllerState cargo) {

        public static final Codec<CargoEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("position").forGetter(CargoEntry::pos),
                RocketControllerState.CODEC.fieldOf("cargo").forGetter(CargoEntry::cargo)
        ).apply(i, CargoEntry::new));
    }
}
