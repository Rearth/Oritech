package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.SpaceAgeConfig;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.power.SpacePowerHardware;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.HardwareRef;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// a rocket consists of one or more segments. Splitting creates another ActiveRocketData containing one connected
// component of this segment graph. Docked craft keep separate ownership.
public class ActiveRocketData {

    private static final Codec<Map<UUID, StaticRocketSegment>> STATIC_SEGMENTS_CODEC =
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, StaticRocketSegment.CODEC);
    private static final Codec<Map<UUID, DynamicRocketSegment>> DYNAMIC_SEGMENTS_CODEC =
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, DynamicRocketSegment.CODEC);

    public static final Codec<ActiveRocketData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.STRING_CODEC.fieldOf("rocket_id").forGetter(ActiveRocketData::getRocketId),
            STATIC_SEGMENTS_CODEC.fieldOf("static_segments").forGetter(ActiveRocketData::getOriginalSegments),
            DYNAMIC_SEGMENTS_CODEC.fieldOf("dynamic_segments").forGetter(ActiveRocketData::getDynamicSegments),
            BlockPos.CODEC.optionalFieldOf("launch_position", BlockPos.ZERO).forGetter(ActiveRocketData::getLaunchPosition),
            RocketFlight.CODEC.optionalFieldOf("flight").forGetter(rocket -> Optional.ofNullable(rocket.flight)),
            BlockPos.CODEC.optionalFieldOf("launch_pad_center").forGetter(rocket -> Optional.ofNullable(rocket.launchPadCenter)),
            SpacecraftModel.CODEC.optionalFieldOf("spacecraft_model", SpacecraftModel.AUTO).forGetter(ActiveRocketData::modelChoice)
    ).apply(instance, (rocketId, staticSegments, dynamicSegments, launch, flight, pad, model) -> {
        var rocket = new ActiveRocketData(rocketId, staticSegments, dynamicSegments, flight.orElse(null));
        rocket.setLaunchPosition(launch);
        rocket.setModelChoice(model);
        pad.ifPresent(rocket::setLaunchPadCenter);
        return rocket;
    }));

    private final UUID rocketId;
    private final Map<UUID, StaticRocketSegment> staticSegments = new HashMap<>();
    private final Map<UUID, DynamicRocketSegment> dynamicSegments = new HashMap<>();
    private RocketFlight flight;
    private SpacecraftModel modelChoice = SpacecraftModel.AUTO;
    private SpacePowerHardware powerHardware;
    private Map<UUID, Map<BlockPos, BlockState>> powerLayouts = Map.of();
    private int apertureArmLimit;
    private Object solarData;
    private Object apertureData;
    private Map<UUID, RocketHardware> hardware = Map.of();
    private List<HardwareRef> processingModules = List.of();
    private List<HardwareRef> couplingPorts = List.of();
    private BlockPos launchPosition = BlockPos.ZERO;
    private BlockPos launchPadCenter;

    public ActiveRocketData(Map<UUID, StaticRocketSegment> staticSegments, Map<UUID, DynamicRocketSegment> dynamicSegments) {

        this(UUID.randomUUID(), staticSegments, dynamicSegments, null);
    }

    public ActiveRocketData(UUID rocketId, Map<UUID, StaticRocketSegment> staticSegments,
                            Map<UUID, DynamicRocketSegment> dynamicSegments, RocketFlight flight) {

        if (!staticSegments.keySet().equals(dynamicSegments.keySet())) {
            throw new IllegalArgumentException("Static and dynamic rocket segments must have matching IDs");
        }

        this.rocketId = rocketId;
        this.staticSegments.putAll(staticSegments);
        this.dynamicSegments.putAll(dynamicSegments);
        this.flight = flight;
    }

    public SpacePowerHardware powerHardware() {

        var registry = BuiltInRegistries.BLOCK;
        var solar = registry.getDataMap(SpaceAgeDataMaps.SPACE_SOLAR_GENERATORS);
        var apertures = registry.getDataMap(SpaceAgeDataMaps.BEAM_APERTURE_MATERIALS);
        if (powerHardware == null || apertureArmLimit != SpaceAgeConfig.apertureArmLimit() || solarData != solar || apertureData != apertures
                || dynamicSegments.entrySet().stream().anyMatch(e -> !e.getValue().layout.equals(powerLayouts.get(e.getKey())))) {
            var structures = getStaticSegments();
            powerHardware = SpacePowerHardware.scan(structures.values().stream().toList());
            var hardware = new HashMap<UUID, RocketHardware>();
            structures.forEach((id, segment) -> hardware.put(id, RocketHardware.of(segment)));
            this.hardware = Map.copyOf(hardware);
            processingModules = RocketLayout.controllers(this, true);
            couplingPorts = RocketDocking.scanPorts(this);
            var layouts = new HashMap<UUID, Map<BlockPos, BlockState>>();
            dynamicSegments.forEach((id, segment) -> layouts.put(id, Map.copyOf(segment.layout)));
            powerLayouts = layouts;
            solarData = solar;
            apertureData = apertures;
            apertureArmLimit = SpaceAgeConfig.apertureArmLimit();
        }
        return powerHardware;
    }

    public Map<UUID, RocketHardware> hardware() {

        powerHardware();
        return hardware;
    }

    public List<HardwareRef> processingModules() {

        powerHardware();
        return processingModules;
    }

    public List<HardwareRef> couplingPorts() {

        powerHardware();
        return couplingPorts;
    }

    public Map<BlockPos, BlockState> couplingStates() {

        var states = new HashMap<BlockPos, BlockState>();
        staticSegments.forEach((id, segment) -> {
            var connected = dynamicSegments.get(id).getConnectedSegments();
            segment.originalCouplings().forEach((other, links) -> {
                for (var link : links) {
                    // Two segments can still share this cell if another connection holds them together.
                    states.merge(link.relativePos(), link.flightState(connected.contains(other)),
                            (first, second) -> first == second ? first : first.setValue(RocketCouplingBlock.PART, RocketCouplingBlock.Part.FULL));
                }
            });
        });
        return states;
    }

    public BlockPos getLaunchPosition() {

        return launchPosition;
    }

    public void setLaunchPosition(BlockPos position) {

        launchPosition = position.immutable();
    }

    public BlockPos getLaunchPadCenter() {

        return launchPadCenter == null ? launchPosition.offset(RocketRecovery.footprintCenter(this)) : launchPadCenter;
    }

    public void setLaunchPadCenter(BlockPos position) {

        launchPadCenter = position.immutable();
    }

    public SpacecraftModel modelChoice() {

        return modelChoice;
    }

    public void setModelChoice(SpacecraftModel choice) {

        modelChoice = choice;
    }

    public SpacecraftModel spacecraftModel() {

        return modelChoice == SpacecraftModel.AUTO ? modelChoice.resolve(powerHardware().solar() > 0) : modelChoice;
    }

    public void copyLaunchFrom(ActiveRocketData original) {

        setLaunchPosition(original.getLaunchPosition());
        setLaunchPadCenter(original.getLaunchPadCenter());
        setModelChoice(original.modelChoice());
    }

    public UUID getRocketId() {

        return rocketId;
    }

    public Map<UUID, StaticRocketSegment> getStaticSegments() {

        if (dynamicSegments.values().stream().allMatch(segment -> segment.layout.isEmpty()))
            return getOriginalSegments();
        var current = new HashMap<UUID, StaticRocketSegment>();
        staticSegments.forEach((id, segment) -> current.put(id, RocketLayout.current(segment, dynamicSegments.get(id))));
        return Collections.unmodifiableMap(current);
    }

    public Map<UUID, StaticRocketSegment> getOriginalSegments() {

        return Collections.unmodifiableMap(staticSegments);
    }

    public Map<UUID, DynamicRocketSegment> getDynamicSegments() {

        return Collections.unmodifiableMap(dynamicSegments);
    }

    public RocketFlight getFlight() {

        return flight;
    }

    public void setFlight(RocketFlight flight) {

        this.flight = flight;
    }
}
