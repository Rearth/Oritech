package rearth.oritech.spaceage.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator.Definitions;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Saves each network's system and assembler plans together so asteroid targets keep their IDs.
 */
public class SpaceSimulationSavedData extends SavedData {

    private static final Codec<Map<UUID, SpaceSimulation>> SYSTEMS = Codec.unboundedMap(UUIDUtil.STRING_CODEC, SpaceSimulation.CODEC);
    public static final Codec<SpaceSimulationSavedData> CODEC = RecordCodecBuilder.create(i -> i.group(
            SYSTEMS.fieldOf("systems").forGetter(data -> data.simulations),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Member.CODEC).fieldOf("members").forGetter(data -> data.members),
            Codec.INT.fieldOf("pending_drift").forGetter(data -> data.pendingDrift)
    ).apply(i, SpaceSimulationSavedData::new));
    private static final SavedDataType<SpaceSimulationSavedData> TYPE = new SavedDataType<>(
            OritechSpaceAge.id("space_simulations"), SpaceSimulationSavedData::new, CODEC, null);
    private final Map<UUID, Member> members = new HashMap<>();
    private final Map<UUID, SpaceSimulation> simulations = new HashMap<>();
    private List<SpaceSimulation.SpaceObjectData> resourceBodies = List.of();
    private Definitions generation = AsteroidGenerator.defaults();
    // Registry data is fixed while the server runs, so it is only read once.
    private boolean initialized;
    private long worldSeed;
    private int pendingDrift;
    public SpaceSimulationSavedData() {
    }

    private SpaceSimulationSavedData(Map<UUID, SpaceSimulation> simulations, Map<UUID, Member> members, int pendingDrift) {

        this.pendingDrift = pendingDrift;
        this.members.putAll(members);
        this.simulations.putAll(simulations);
        this.simulations.values().forEach(simulation -> simulation.fleetCategories.onChange(saved -> setDirty()));
    }

    public static SpaceSimulationSavedData get(MinecraftServer server) {

        var data = server.overworld().getDataStorage().computeIfAbsent(TYPE);
        if (!data.initialized) {
            data.resourceBodies = ResourceBodies.objects(server.registryAccess());
            data.generation = AsteroidGenerator.definitions(server.registryAccess());
            data.generation.validateBlocks();
            data.initialized = true;
            data.worldSeed = server.overworld().getSeed();
        }
        return data;
    }

    private static SpaceSimulationSavedData get(ServerPlayer player) {

        return get(player.level().getServer());
    }

    public static @Nullable UUID networkOf(ServerPlayer player) {

        return get(player).network(player.getUUID());
    }

    public static SpaceSimulation getForPlayer(ServerPlayer player) {

        var data = get(player);
        return data.getOrCreate(Objects.requireNonNull(data.network(player.getUUID())));
    }

    public static void updateFlightPlan(ServerPlayer player, GlobalPos assembler,
                                        SpaceSimulation.FlightPlan plan, ActiveRocketData rocket) {

        get(player).updateFlightPlan(Objects.requireNonNull(networkOf(player)), assembler, plan, rocket);
    }

    public @Nullable UUID network(UUID player) {

        var member = members.get(player);
        return member == null ? null : member.network();
    }

    public boolean exists(@Nullable UUID network) {

        return network != null && simulations.containsKey(network);
    }

    public List<String> names(UUID network) {

        return members.values().stream().filter(member -> member.network().equals(network))
                .map(Member::name).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public void refreshName(ServerPlayer player) {

        var id = network(player.getUUID());
        if (id != null) join(player.getUUID(), player.getGameProfile().name(), id);
    }

    // Only a deliberate machine interaction may create a membership.
    public UUID join(UUID player, String name, @Nullable UUID machine) {

        var id = network(player);
        if (id == null) id = exists(machine) ? machine : UUID.randomUUID();
        getOrCreate(id);
        var member = new Member(id, name);
        if (!member.equals(members.put(player, member))) setDirty();
        return id;
    }

    // Returns true only when the network was deleted.
    boolean removeMember(UUID player) {

        var member = members.remove(player);
        if (member == null) return false;
        setDirty();
        if (members.values().stream().anyMatch(other -> other.network().equals(member.network()))) return false;
        simulations.remove(member.network());
        return true;
    }

    public void leave(ServerPlayer player) {

        var id = network(player.getUUID());
        if (!removeMember(player.getUUID())) return;
        var server = player.level().getServer();
        var missions = MissionSavedData.get(server);
        var removed = missions.deleteCrafts(id, List.copyOf(missions.craft.keySet()));
        RocketSimulationController.discard(server, removed);
    }

    public SpaceSimulation getOrCreate(UUID network) {

        var simulation = simulations.get(network);
        if (simulation == null) {
            simulation = new SpaceSimulation(AsteroidGenerator.seed(worldSeed, network), generation);
            simulations.put(network, simulation);
            simulation.fleetCategories.onChange(saved -> setDirty());
            setDirty();
        }
        simulation.setResourceBodies(resourceBodies);
        return simulation;
    }

    public void tickAsteroids(ServerLevel level, Collection<MissionState> craft, int interval) {

        if (++pendingDrift >= interval) flushAsteroids(level, craft);
    }

    // Settle drift under the previous tug ownership before a connection or release.
    public void flushAsteroids(ServerLevel level, Collection<MissionState> craft) {

        if (pendingDrift == 0) return;
        Map<UUID, Set<UUID>> attached = craft.isEmpty() ? Map.of() : craft.stream().filter(state -> !state.ended).collect(Collectors.groupingBy(state -> state.owner,
                Collectors.mapping(state -> state.position.asteroid(), Collectors.toSet())));
        simulations.forEach((owner, system) -> system.tickAsteroids(level, attached.getOrDefault(owner, Set.of()), pendingDrift));
        pendingDrift = 0;
    }

    void updateFlightPlan(UUID network, GlobalPos assembler, SpaceSimulation.FlightPlan plan, ActiveRocketData rocket) {

        if (getOrCreate(network).updateFlightPlan(assembler, plan, rocket)) setDirty();
    }

    private record Member(UUID network, String name) {

        private static final Codec<Member> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Member::network),
                Codec.STRING.fieldOf("name").forGetter(Member::name)
        ).apply(i, Member::new));
    }
}
