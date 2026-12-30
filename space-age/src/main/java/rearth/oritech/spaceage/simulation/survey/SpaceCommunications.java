package rearth.oritech.spaceage.simulation.survey;

import net.minecraft.core.GlobalPos;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketHardware;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Commands and data share the same Earth coverage, extended by constellation milestones.
 * Stations and relays report changes. The coverage is cached per network, individual links are computed on demand.
 */
public final class SpaceCommunications {

    private final Map<GlobalPos, Node> stations = new HashMap<>();
    private final Map<UUID, Node> relays = new HashMap<>();
    private final Map<UUID, NetworkStatus> coverage = new HashMap<>();
    private long revision;

    // Only drifting craft pay here. Guidance and stationary accounts already include radio draw.
    public static void consume(MissionState craft, long ticks) {

        if (SpacePowerService.account(craft.rocket) != null || SolarPower.stationary(craft)
                || craft.action() != null && craft.action().type() == SpaceSimulation.ActionType.NAVIGATE_TO) return;
        var installed = craft.rocket.hardware().values().stream().mapToInt(RocketHardware::antennas).sum();
        if (installed == 0) return;
        var stored = craft.rocket.getDynamicSegments().values().stream().mapToDouble(DynamicRocketSegment::rf).sum();
        var units = Math.min(installed * ticks, (long) (stored / SpaceBalance.ANTENNA_RF));
        if (units > 0) SolarPower.spend(craft.rocket, units * SpaceBalance.ANTENNA_RF);
    }

    public static int poweredAntennas(MissionState craft) {

        var account = SpacePowerService.account(craft.rocket);
        if (account != null) return account.poweredAntennas();
        if (craft.stationaryAntennas() >= 0 && SolarPower.stationary(craft)) return craft.stationaryAntennas();
        var installed = craft.rocket.hardware().values().stream().mapToInt(RocketHardware::antennas).sum();
        var stored = craft.rocket.getDynamicSegments().values().stream().mapToDouble(DynamicRocketSegment::rf).sum();
        return (int) Math.min(installed, stored / SpaceBalance.ANTENNA_RF);
    }

    private static int coverage(UUID owner, SpaceSimulation.OrbitBand orbit, List<Node> nodes) {

        var slots = SpaceBalance.slots(orbit);
        return (int) nodes.stream().filter(n -> n.owner.equals(owner) && !n.ground && n.antennas > 0
                && n.orbit == orbit && n.slot >= 0 && n.slot < slots).map(Node::slot).distinct().count();
    }

    public static NetworkStatus network(UUID owner, List<Node> nodes) {

        var ground = nodes.stream().filter(n -> n.owner.equals(owner) && n.ground).mapToInt(Node::antennas).sum();
        var low = coverage(owner, SpaceSimulation.OrbitBand.LOW, nodes);
        var high = coverage(owner, SpaceSimulation.OrbitBand.HIGH, nodes);
        var lowComplete = low == SpaceBalance.slots(SpaceSimulation.OrbitBand.LOW);
        var highComplete = lowComplete && high == SpaceBalance.slots(SpaceSimulation.OrbitBand.HIGH);
        return new NetworkStatus(ground, low, high,
                ground == 0 ? 0 : highComplete ? -1 : lowComplete ? SpaceBalance.LOW_COMMAND_ALTITUDE : SpaceBalance.GROUND_COMMAND_ALTITUDE);
    }

    static Connection connection(int antennas, double altitude, NetworkStatus network) {

        var connected = antennas > 0 && network.groundAntennas > 0
                && (network.coverageAltitude < 0 || altitude <= network.coverageAltitude + 0.01);
        var reason = network.groundAntennas == 0 ? "communication.oritech_space_age.no_ground"
                : antennas == 0 ? "communication.oritech_space_age.no_craft_antenna"
                  : !connected ? "communication.oritech_space_age.outside_coverage"
                    : "communication.oritech_space_age.connected";
        return new Connection(connected, network.coverageAltitude, altitude, reason);
    }

    static boolean isRelay(MissionState craft) {

        var action = craft.action();
        return action != null && action.type() == SpaceSimulation.ActionType.MAINTAIN_POSITION
                && craft.position.target().equals(SpaceObjects.EARTH_ID)
                && SpaceBalance.hasSlots(craft.position.orbit()) && craft.position.slot() >= 0;
    }

    public long revision() {

        return revision;
    }

    private void invalidate(UUID owner) {

        coverage.remove(owner);
        revision++;
    }

    public void station(GlobalPos pos, UUID owner, int antennas) {

        var old = stations.get(pos);
        if (old != null && old.owner.equals(owner) && old.antennas == antennas) return;
        if (old != null) invalidate(old.owner);
        if (owner == null || antennas == 0) {
            stations.remove(pos);
            return;
        }
        stations.put(pos, new Node(UUID.nameUUIDFromBytes(pos.toString().getBytes(StandardCharsets.UTF_8)), owner,
                SpaceObjects.EARTH_SURFACE_X, 0, antennas, SpaceSimulation.OrbitBand.SURFACE, -1, true));
        invalidate(owner);
    }

    public void relay(MissionState state, int antennas) {

        var id = state.rocket.getRocketId();
        if (antennas <= 0 || state.ended || !isRelay(state)) {
            if (relays.remove(id) != null) invalidate(state.owner);
            return;
        }
        var p = state.position;
        var relay = new Node(id, state.owner, p.x(), p.y(), antennas, p.orbit(), p.slot(), false);
        if (!relay.equals(relays.put(id, relay))) invalidate(state.owner);
    }

    public List<Node> nodes(UUID owner) {

        var result = new ArrayList<Node>();
        for (var node : stations.values()) if (node.owner.equals(owner)) result.add(node);
        for (var node : relays.values()) if (node.owner.equals(owner)) result.add(node);
        return List.copyOf(result);
    }

    public NetworkStatus network(UUID owner) {

        return coverage.computeIfAbsent(owner, id -> network(id, nodes(id)));
    }

    public Connection connection(MissionState craft) {

        var position = craft.displayPosition();
        return connection(craft.ended ? 0 : poweredAntennas(craft),
                SpaceObjects.earthAltitude(position.x(), position.y()), network(craft.owner));
    }

    public record Node(UUID id, UUID owner, double x, double y, int antennas, SpaceSimulation.OrbitBand orbit,
                       int slot, boolean ground) {

    }

    public record NetworkStatus(int groundAntennas, int lowSlots, int highSlots, double coverageAltitude) {

        public boolean lowComplete() {

            return lowSlots == SpaceBalance.slots(SpaceSimulation.OrbitBand.LOW);
        }

        public boolean highComplete() {

            return lowComplete() && highSlots == SpaceBalance.slots(SpaceSimulation.OrbitBand.HIGH);
        }
    }

    public record Connection(boolean connected, double coverageAltitude, double altitude,
                             String reason) {

    }
}
