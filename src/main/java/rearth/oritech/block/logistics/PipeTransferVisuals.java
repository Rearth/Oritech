package rearth.oritech.block.logistics;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.resource.Resource;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.logistics.PipeNetworks.Node;
import rearth.oritech.block.logistics.PipeNetworks.Port;
import rearth.oritech.block.logistics.payload.PipeMovementPayload;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

// build paths for the animation after transfers finish
final class PipeTransferVisuals {
    private static final int MAX_CACHED_ROUTES = 128;
    private static final int VIEW_DISTANCE = 64;

    record Pair(Port from, Port to) {}
    record Route(List<Vec3> points, AABB bounds) {}
    record Delivery(Port from, Port to, @Nullable Resource resource, int amount) {
        // reuse a known path and send it only to players near enough to see the movement
        void show(ServerLevel level, PipeTransfers.Component component, int period) {
            var key = new Pair(from, to);
            var routes = component.routes;
            // routes live with the component and are reused until topology or machine geometry changes
            var route = routes.get(key);
            if (route == null) {
                route = findRoute(level, from, to);
                if (routes.size() >= MAX_CACHED_ROUTES) routes.pollFirstEntry();
                routes.put(key, route);
            }
            if (route.points().isEmpty()) return;

            PipeMovementPayload packet = null;
            for (var player : level.players()) {
                if (route.bounds().distanceToSqr(player.position()) > VIEW_DISTANCE * VIEW_DISTANCE) continue;
                if (packet == null) {
                    var item = resource instanceof ItemResource stack ? stack.toStack() : ItemStack.EMPTY;
                    var fluid = resource instanceof FluidResource stack ? stack.toStack(amount) : FluidStack.EMPTY;
                    packet = new PipeMovementPayload(route.points(), item, fluid, amount, period, level.getGameTime());
                }
                PacketDistributor.sendToPlayer(player, packet);
            }
        }
    }

    // turn the links between ribbons into the bends needed by the animation
    private static Route findRoute(ServerLevel level, Port from, Port to) {
        var networks = PipeNetworks.get(level);
        var previous = new HashMap<Node, Node>();
        var queue = new ArrayDeque<Node>();
        previous.put(from.node(), from.node());
        queue.add(from.node());

        // the breadth-first walk picks the route with the fewest ribbon connections
        while (!queue.isEmpty() && !previous.containsKey(to.node())) {
            var node = queue.removeFirst();
            for (var neighbor : networks.getConnections(node)) {
                if (previous.putIfAbsent(neighbor, node) == null) queue.addLast(neighbor);
            }
        }

        var points = new ArrayList<Vec3>();
        if (previous.containsKey(to.node())) {
            // follow the search back from the receiver, then reverse the path
            arm(level, networks, to, points, true);
            var node = to.node();
            while (!node.equals(from.node())) {
                var parent = previous.get(node);
                edgeArm(level, networks, node, parent, points, false);
                edgeArm(level, networks, parent, node, points, true);
                node = parent;
            }
            arm(level, networks, from, points, false);
            Collections.reverse(points);
        }

        var bounds = new AABB(from.node().pos());
        for (var point : points) bounds = bounds.minmax(new AABB(point, point));
        // skip animations whose paths are too long for the packet
        return new Route(points.size() >= 2 && points.size() <= PipeMovementPayload.MAX_POINTS ? List.copyOf(points) : List.of(), bounds);
    }

    // find which side of this ribbon leads to the next node, including around a corner
    private static void edgeArm(ServerLevel level, PipeNetworks networks, Node node, Node other, List<Vec3> points, boolean reverse) {
        for (var side : Direction.values()) {
            if (other.equals(PipeNetworks.connectionTarget(node, side, networks.getDirection(node, side)))) {
                arm(level, networks, new Port(node, side), points, reverse);
                return;
            }
        }
    }

    // add the points in walking order so they join the previous arm at the right end
    private static void arm(ServerLevel level, PipeNetworks networks, Port port, List<Vec3> points, boolean reverse) {
        var node = port.node();
        var pipe = PipeCoreBlock.getLoadedPipe(level, node.pos());
        var origin = Vec3.atLowerCornerOf(node.pos());
        // use the ribbon center as a fallback without loading the chunk
        if (pipe == null || !pipe.hasPart(node.kind(), node.position())) {
            append(points, origin.add(PipeCoreShape.partCenter(node.kind(), PipeCore.PartPosition.ToDirection(node.position()))));
            return;
        }
        var direction = port.direction();
        var state = networks.getDirection(node, direction);
        // movement skips the small bridge hops used by the block model
        var path = pipe.connectionPath(node.kind(), node.position(), direction, state, false);
        for (var point : reverse ? path.reversed() : path) append(points, origin.add(point));
    }

    // drop repeated and collinear points to keep packets and render paths short
    private static void append(List<Vec3> points, Vec3 next) {
        if (!points.isEmpty() && points.getLast().equals(next)) return;
        // keep just the ends of a straight run
        if (points.size() >= 2) {
            var last = points.getLast();
            var incoming = last.subtract(points.get(points.size() - 2));
            var outgoing = next.subtract(last);
            if (incoming.dot(outgoing) > 0 && incoming.cross(outgoing).lengthSqr() == 0) points.removeLast();
        }
        points.add(next);
    }
}
