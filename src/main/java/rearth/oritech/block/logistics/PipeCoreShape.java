package rearth.oritech.block.logistics;

import com.google.common.base.Suppliers;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.logistics.PipeCore.DirectionState;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeBlockData;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCore.PipePart;
import rearth.oritech.block.logistics.PipeCoreBlockEntity.ExtractionFitting;
import rearth.oritech.block.logistics.PipeCoreBlockEntity.ModelPart;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

final class PipeCoreShape {

    // convert model dimensions to block-local coordinates for shapes and gizmos
    private static final double MACHINE_COLLAR_MARGIN = 1 / 32.0;
    private static final double EXTRACTION_SLEEVE_LENGTH = 3 / 16.0;
    private static final double MACHINE_INSERTION = 1 / 16.0;
    private static final double BRIDGE_STEP_LENGTH = 1 / 16.0;
    private static final double MACHINE_BEND_INSET = 2 / 16.0;
    private static final double MACHINE_MODEL_OFFSET = 1 / 1024.0;
    private static final double HIT_TOLERANCE = 1e-5;
    private static final PipeKind[] KINDS = PipeKind.values();
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final LoadingCache<List<ShapePart>, BlockShapes> SHAPE_CACHE = CacheBuilder.newBuilder()
        .maximumSize(512)
        .build(CacheLoader.from(PipeCoreShape::buildSnapshot));
    static final VoxelShape CENTER = Shapes.create(partBox(PipeKind.ITEM, new Vec3(0.5, 0.5, 0.5), null));
    static final BlockShapes EMPTY = new BlockShapes(() -> CENTER, Map.of(), List.of());

    private record ShapePart(PipeKind kind, PartPosition position, List<DirectionState> connections,
                             Map<Direction, PipeMachineRoute> routes, Set<Direction> extracting) {}

    static Supplier<BlockShapes> lazy(PipeBlockData parts) {
        // Capture geometry inputs while the layout is stable. A later shape query can run on another thread.
        var layout = new ArrayList<ShapePart>();
        for (var kind : KINDS) {
            for (var entry : parts.getByKind(kind).entrySet()) {
                var part = entry.getValue();
                var connections = new ArrayList<DirectionState>(DIRECTIONS.length);
                var extracting = EnumSet.noneOf(Direction.class);
                for (var direction : DIRECTIONS) {
                    connections.add(part.get(direction));
                    if (part.isExtracting(direction)) extracting.add(direction);
                }
                layout.add(new ShapePart(kind, entry.getKey(), List.copyOf(connections),
                    Map.copyOf(part.machineRoutes), Set.copyOf(extracting)));
            }
        }
        if (layout.isEmpty()) return () -> EMPTY;
        var key = List.copyOf(layout);
        return Suppliers.memoize(() -> SHAPE_CACHE.getUnchecked(key));
    }

    private static BlockShapes buildSnapshot(List<ShapePart> layout) {
        var parts = new PipeBlockData();
        for (var entry : layout) {
            var part = new PipePart();
            for (var direction : DIRECTIONS) {
                part.set(direction, entry.connections().get(direction.ordinal()));
            }
            part.machineRoutes = entry.routes();
            part.extractionPorts.addAll(entry.extracting());
            parts.getByKind(entry.kind()).put(entry.position(), part);
        }
        return build(parts);
    }

    static VoxelShape partShape(PipeKind kind, PartPosition position) {
        var surface = PartPosition.ToDirection(position);
        return Shapes.create(partBox(kind, partCenter(kind, surface), surface));
    }

    // keep the full collision shape, the kind outlines and the individual hit shapes from the same layout
    static BlockShapes build(PipeBlockData parts) {
        var outlines = new EnumMap<PipeKind, VoxelShape>(PipeKind.class);
        var partShapes = new ArrayList<PartHit>();

        // keep surface parts first at targeting ties, then use kind order
        for (var position : PartPosition.values()) {
            for (var kind : KINDS) {
                var part = parts.getByKind(kind).get(position);
                if (part == null) continue;

                var shape = buildPart(parts, kind, position, part);
                partShapes.add(new PartHit(kind, position, shape));
                outlines.merge(kind, shape, PipeCoreShape::union);
            }
        }

        // keep empty cores targetable, including older pipes saved without part data
        if (outlines.isEmpty()) return EMPTY;
        // Rendering and targeting only need the outlines and the individual parts.
        var collisionParts = List.copyOf(outlines.values());
        return new BlockShapes(Suppliers.memoize(() -> combine(collisionParts)), Map.copyOf(outlines), List.copyOf(partShapes));
    }

    private static VoxelShape combine(List<VoxelShape> shapes) {
        var combined = Shapes.empty();
        for (var shape : shapes) {
            combined = union(combined, shape);
        }
        // Collision checks can see interior grid cuts when the moving box already overlaps the shape.
        return combined.optimize();
    }

    private static VoxelShape union(VoxelShape first, VoxelShape second) {
        // Keep the occupied volume without rebuilding its boxes after each union.
        return Shapes.joinUnoptimized(first, second, BooleanOp.OR);
    }

    // give the model worker boxes it can reuse without reading a live block entity
    static List<ModelPart> buildModelLayout(PipeBlockData parts, BlockShapes shapes) {
        // snapshot the cuboids so matching layouts share a cache key by value
        var layout = new ArrayList<ModelPart>();
        for (var kind : KINDS) {
            if (!shapes.outlines().containsKey(kind)) continue;
            var model = modelShape(parts, shapes, kind, true);
            var extractingFittings = new ArrayList<ExtractionFitting>();
            var continuations = new ArrayList<AABB>();
            var supportFaces = EnumSet.noneOf(Direction.class);
            for (var entry : parts.getByKind(kind).entrySet()) {
                var surface = PartPosition.ToDirection(entry.getKey());
                if (surface != null) supportFaces.add(surface);
                var part = entry.getValue();
                for (var direction : Direction.values()) {
                    var state = part.get(direction);
                    if (state == DirectionState.CONNECTED_MACHINE && part.isExtracting(direction)) {
                        // draw the sleeve as its own box. the backing port still uses a normal arm behind its collar.
                        var fitting = direction == surface ? machineCollar(kind, surface)
                            : extractionMarker(parts, kind, entry.getKey(), direction, true);
                        extractingFittings.add(new ExtractionFitting(fitting.bounds(), direction, part.motorPorts.contains(direction)));
                    } else if (state == DirectionState.CONNECTED || state == DirectionState.CONNECTED_EDGE) {
                        addContinuation(continuations, kind, surface, direction, state);
                    }
                }
            }
            layout.add(new ModelPart(kind, List.copyOf(model.toAabbs()), List.copyOf(extractingFittings),
                List.copyOf(continuations), Set.copyOf(supportFaces)));
        }
        return List.copyOf(layout);
    }

    // a short piece of the matching arm is enough to continue the outline
    // use the resolved link so chunk workers do not need neighboring block entities
    private static void addContinuation(List<AABB> boxes, PipeKind kind, @Nullable Direction surface, Direction direction, DirectionState state) {
        if (state == DirectionState.CONNECTED) {
            var end = pointOnFace(partCenter(kind, surface), direction);
            boxes.add(pipeBox(kind, end, end.relative(direction, kind.width()), surface, direction.getAxis()));
        } else if (surface != null) {
            var nextSurface = direction.getOpposite();
            var nextArm = surface.getOpposite();
            var offset = Vec3.ZERO.relative(surface, 1).relative(direction, 1);
            var join = pointOnFace(partCenter(kind, nextSurface), nextArm);
            boxes.add(pipeBox(kind, join, join.relative(nextArm.getOpposite(), kind.width()), nextSurface, nextArm.getAxis()).move(offset));
            if (ownsOutsideElbow(nextSurface, nextArm)) {
                boxes.add(outsideElbow(kind, nextSurface, nextArm).move(offset));
            }
        }
    }

    static VoxelShape modelShape(PipeBlockData parts, BlockShapes shapes, PipeKind kind) {
        return modelShape(parts, shapes, kind, false);
    }

    // add visible details past the core to the shape used for rendering and outlines
    private static VoxelShape modelShape(PipeBlockData parts, BlockShapes shapes, PipeKind kind, boolean bakeModel) {
        var model = shapes.outlines().getOrDefault(kind, Shapes.empty());
        for (var hit : shapes.parts()) {
            if (hit.kind() == kind) model = union(model, modelExtensions(parts, hit, bakeModel));
        }
        return model;
    }

    // include details outside the collision shape when drawing the selected part
    static VoxelShape modelPartShape(PipeBlockData parts, PartHit hit) {
        return Shapes.or(hit.shape(), modelExtensions(parts, hit, false));
    }

    // add the arm ends outside this core without adding them to its collision box
    private static VoxelShape modelExtensions(PipeBlockData parts, PartHit hit, boolean bakeModel) {
        var surface = PartPosition.ToDirection(hit.position());

        var model = Shapes.empty();
        var part = parts.getByKind(hit.kind()).get(hit.position());
        for (var direction : Direction.values()) {
            var state = part.get(direction);
            if (state == DirectionState.CONNECTED_MACHINE) {
                model = union(model, machineExtension(parts, hit.kind(), hit.position(), surface, direction, part.isExtracting(direction), bakeModel));
            } else if (state == DirectionState.CONNECTED_EDGE && surface != null && ownsOutsideElbow(surface, direction)) {
                // the two ribbons swap axes at the corner
                // give the shared elbow to one of them
                model = union(model, Shapes.create(outsideElbow(hit.kind(), surface, direction)));
            }
        }

        return model;
    }

    private static boolean ownsOutsideElbow(Direction surface, Direction direction) {
        return direction.getAxis().ordinal() < surface.getAxis().ordinal();
    }

    private static AABB outsideElbow(PipeKind kind, Direction surface, Direction direction) {
        var start = pointOnFace(partCenter(kind, surface), direction);
        return pipeBox(kind, start, start.relative(direction, kind.surfaceThickness()), surface, direction.getAxis());
    }

    // cover the join into the machine so the pipe looks attached even when it bends to reach it
    private static VoxelShape machineExtension(PipeBlockData parts, PipeKind kind, PartPosition position, @Nullable Direction surface, Direction direction,
                                               boolean extracting, boolean bakeModel) {
        var reach = machineReach(parts.getByKind(kind).get(position), surface, direction);
        if (reach == 0) return Shapes.empty();

        // tuck the visible tip back from the contact plane the animation uses
        if (bakeModel) reach -= MACHINE_MODEL_OFFSET;
        var path = connectionPath(parts, kind, position, direction, DirectionState.CONNECTED_MACHINE);
        if (extracting && direction != surface) return extractionSleeve(kind, path, surface, direction, reach);

        var face = path.getLast();
        var start = face.relative(direction.getOpposite(), MACHINE_MODEL_OFFSET);
        var end = face.relative(direction, reach);
        var axis = direction.getAxis();
        var box = pipeBox(kind, start, end, surface, axis);
        // the mesh needs a tiny inset to avoid z-fighting
        // the outline keeps the arm's full profile across the join
        return Shapes.create(bakeModel ? insetMachineFaces(box, axis) : box);
    }

    static double machineReach(PipePart part, @Nullable Direction surface, Direction direction) {
        var route = part.machineRoutes.get(direction);
        return surface != null && direction != surface && route != null && route.stub() ? 0 : MACHINE_INSERTION;
    }

    private static AABB insetMachineFaces(AABB box, Direction.Axis axis) {
        var offset = new Vec3(-MACHINE_MODEL_OFFSET, -MACHINE_MODEL_OFFSET, -MACHINE_MODEL_OFFSET).with(axis, 0);
        return box.inflate(offset.x, offset.y, offset.z);
    }

    record BlockShapes(Supplier<VoxelShape> collision, Map<PipeKind, VoxelShape> outlines, List<PartHit> parts) {

        VoxelShape combined() {
            return collision.get();
        }

        // check the individual shapes so the nearest ribbon wins when several share a block
        @Nullable PartHit findHitPart(BlockPos pos, Vec3 start, Vec3 end) {
            PartHit closest = null;
            var closestDistance = Double.POSITIVE_INFINITY;
            for (var part : parts) {
                var hit = part.shape().clip(start, end, pos);
                if (hit == null) continue;

                var distance = hit.getLocation().distanceToSqr(start);
                if (distance < closestDistance) {
                    closest = part;
                    closestDistance = distance;
                }
            }
            return closest;
        }

        // match the existing block hit to the ribbon surface that was actually clicked
        @Nullable PartHit findHitPart(BlockHitResult hit, Vec3 localHit) {
            for (var part : parts) {
                if (hit.isInside() ? contains(part.shape(), localHit) : isOnFace(part.shape(), hit.getDirection(), localHit)) return part;
            }
            return null;
        }

        // tell placement when the exposed side was hit so the new part can use the center slot
        boolean isRibbonTop(Direction surface, Vec3 localHit) {
            var position = PartPosition.FromDirection(surface);
            for (var part : parts) {
                if (part.position() == position && isOnFace(part.shape(), surface.getOpposite(), localHit)) return true;
            }
            return false;
        }
    }

    record PartHit(PipeKind kind, PartPosition position, VoxelShape shape) {}

    private static boolean contains(VoxelShape shape, Vec3 point) {
        return shape.toAabbs().stream().anyMatch(box -> box.inflate(HIT_TOLERANCE).contains(point));
    }

    // allow a small rounding error when matching a hit to one of the shape box faces
    private static boolean isOnFace(VoxelShape shape, Direction face, Vec3 point) {
        var axis = face.getAxis();
        for (var box : shape.toAabbs()) {
            var side = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(axis) : box.min(axis);
            if (Math.abs(point.get(axis) - side) <= HIT_TOLERANCE && box.inflate(HIT_TOLERANCE).contains(point)) return true;
        }
        return false;
    }

    private static VoxelShape buildPart(PipeBlockData parts, PipeKind kind, PartPosition position, PipePart part) {
        var result = partShape(kind, position);
        for (var direction : Direction.values()) {
            result = union(result, connectionShape(parts, kind, position, direction, part.get(direction)));
        }
        return result;
    }

    // build the solid arm along its path, with extra room at joins and around extraction sleeves
    static VoxelShape connectionShape(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, DirectionState state) {
        var surface = PartPosition.ToDirection(position);
        if (direction == surface && state == DirectionState.CONNECTED_MACHINE) return machineCollar(kind, surface);

        var result = Shapes.empty();
        var path = connectionPath(parts, kind, position, direction, state);
        var part = parts.getByKind(kind).get(position);
        var machineBend = state == DirectionState.CONNECTED_MACHINE && surface != null
            && path.getFirst().get(surface.getAxis()) != path.getLast().get(surface.getAxis());
        for (int i = 1; i < path.size(); i++) {
            var start = path.get(i - 1);
            var end = path.get(i);
            if (state == DirectionState.CONNECTED_CORNER && i == path.size() - 1) {
                // extend past the two center lines so the arms fill the entire square at the corner
                end = pointOnFace(end, direction);
            }
            // a machine bend uses the ribbon's full thickness
            // only the short steps on a bridge are thinner
            var box = machineBend && i == path.size() - 2 ? machineRiser(kind, start, end, surface, direction)
                : connectionBox(kind, start, end, surface, direction);
            result = union(result, Shapes.create(box));
        }
        if (state == DirectionState.CONNECTED_MACHINE && part.isExtracting(direction)) {
            result = union(result, extractionSleeve(kind, path, surface, direction, 0));
        }
        return result;
    }

    // use the same shape as the visible fitting so a player can see which port a click will switch
    static VoxelShape extractionMarker(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction) {
        return extractionMarker(parts, kind, position, direction, false);
    }

    private static VoxelShape extractionMarker(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, boolean bakeModel) {
        var surface = PartPosition.ToDirection(position);
        var fitting = machineExtension(parts, kind, position, surface, direction, true, bakeModel);
        if (direction == surface) return Shapes.or(machineCollar(kind, surface), fitting);
        if (!fitting.isEmpty()) return fitting;

        // a port that stops short of the machine still has its sleeve inside this core
        var path = connectionPath(parts, kind, position, direction, DirectionState.CONNECTED_MACHINE);
        return extractionSleeve(kind, path, surface, direction, 0);
    }

    // fit a wider sleeve around the last section of the arm without covering its bridge
    private static VoxelShape extractionSleeve(PipeKind kind, List<Vec3> path, @Nullable Direction surface, Direction direction, double insertion) {
        var axis = direction.getAxis();
        var end = path.getLast();
        var legStart = path.get(path.size() - 2);
        // fit the sleeve on the last leg so it stays clear of any bridge that leads into it
        var length = Math.min(EXTRACTION_SLEEVE_LENGTH, Math.abs(end.get(axis) - legStart.get(axis)));
        var start = end.relative(direction.getOpposite(), length);
        // keep a single cross-section through the block boundary so the sleeve has no seam
        var margin = MACHINE_COLLAR_MARGIN;
        var padding = new Vec3(margin, margin, margin).with(axis, 0);
        var box = pipeBox(kind, start, end.relative(direction, insertion), surface, axis).inflate(padding.x, padding.y, padding.z);
        if (surface != null) {
            box = box.move(Vec3.ZERO.relative(surface.getOpposite(), margin));
            box = insetMachineFaces(box, axis).expandTowards(Vec3.ZERO.relative(surface, MACHINE_MODEL_OFFSET));
        }
        return Shapes.create(box);
    }

    private static VoxelShape machineCollar(PipeKind kind, Direction surface) {
        // the ribbon already touches the machine
        // a raised collar marks the hidden port
        var collar = partBox(kind, partCenter(kind, surface), surface).inflate(MACHINE_COLLAR_MARGIN)
            .move(Vec3.ZERO.relative(surface.getOpposite(), MACHINE_COLLAR_MARGIN));
        return Shapes.create(collar);
    }

    // mark the port when the wrench preview has no shape to highlight
    static VoxelShape portMarker(PipeKind kind, PartPosition position, Direction direction) {
        var surface = PartPosition.ToDirection(position);
        if (direction == surface) return machineCollar(kind, surface);

        var center = partCenter(kind, surface);
        var radius = surface != null && direction.getAxis() == surface.getAxis() ? kind.surfaceThickness() / 2 : kind.width() / 2;
        var start = center.relative(direction, radius);
        return Shapes.create(pipeBox(kind, start, start.relative(direction, BRIDGE_STEP_LENGTH), surface, direction.getAxis()));
    }

    // pick the arm by its shape, with a fallback on the ribbon body for hidden ports
    static @Nullable Direction findWrenchDirection(PipeBlockData parts, PartHit hit, Direction face, Vec3 localHit) {
        var kind = hit.kind();
        var position = hit.position();
        var part = parts.getByKind(kind).get(position);
        var surface = PartPosition.ToDirection(position);
        var onBody = contains(partShape(kind, position), localHit);
        var onCollar = surface != null && part.get(surface) == DirectionState.CONNECTED_MACHINE
            && isOnFace(machineCollar(kind, surface), face, localHit);

        if (!onBody && !onCollar) {
            for (var direction : Direction.values()) {
                if (isOnFace(connectionShape(parts, kind, position, direction, part.get(direction)), face, localHit)) return direction;
            }
        }

        if (surface != null && face == surface.getOpposite()) {
            // from the ribbon's exposed side, aim at an edge to reopen a lateral port
            // the middle selects the hidden backing port, while the surrounding area can reopen the center link
            var offset = localHit.subtract(partCenter(kind, surface)).with(surface.getAxis(), 0);
            var edge = Direction.getApproximateNearest(offset);
            var width = kind.width();
            var nearEdge = offset.lengthSqr() >= width * width / 16;
            if (nearEdge && edge.getAxis() != surface.getAxis() && part.isDisabled(edge)) return edge;
            if ((!nearEdge || !part.isDisabled(face)) && isWrenchable(part, surface)) return surface;
        }

        if (onCollar && !part.isDisabled(face)) return surface;
        return isWrenchable(part, face) ? face : null;
    }

    // only offer extraction on a machine arm that the player actually hit
    static @Nullable Direction findExtractionDirection(PipeBlockData parts, PartHit hit, BlockHitResult blockHit, Vec3 localHit) {
        var kind = hit.kind();
        if (!kind.supportsExtraction()) return null;

        var position = hit.position();
        var part = parts.getByKind(kind).get(position);
        for (var direction : Direction.values()) {
            if (part.get(direction) != DirectionState.CONNECTED_MACHINE) continue;
            var shape = connectionShape(parts, kind, position, direction, DirectionState.CONNECTED_MACHINE);
            if (blockHit.isInside() ? contains(shape, localHit) : isOnFace(shape, blockHit.getDirection(), localHit)) return direction;
        }
        return null;
    }

    private static boolean isWrenchable(PipePart part, Direction direction) {
        return part.isDisabled(direction) || part.get(direction) != DirectionState.NONE;
    }

    // give bridge steps enough overlap with the flat sections on either side
    private static AABB connectionBox(PipeKind kind, Vec3 start, Vec3 end, @Nullable Direction surface, Direction direction) {
        var axis = direction.getAxis();
        if (surface != null && start.get(axis) == end.get(axis)) {
            // extend the vertical step into the flat side so it clears the pipe below
            var normal = surface.getAxis();
            var rising = (end.get(normal) - start.get(normal)) * surface.getAxisDirection().getStep() < 0;
            if (rising) {
                start = start.relative(direction.getOpposite(), BRIDGE_STEP_LENGTH);
            } else {
                end = end.relative(direction, BRIDGE_STEP_LENGTH);
            }
        }

        return pipeBox(kind, start, end, surface, axis);
    }

    private static AABB machineRiser(PipeKind kind, Vec3 start, Vec3 end, Direction surface, Direction direction) {
        var axis = direction.getAxis();
        var padding = Vec3.ZERO.with(axis, kind.surfaceThickness() / 2);
        return pipeBox(kind, start, end, surface, axis).inflate(padding.x, padding.y, padding.z);
    }

    static List<Vec3> connectionPath(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, DirectionState state) {
        return connectionPath(parts, kind, position, direction, state, true);
    }

    static List<Vec3> movementPath(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, DirectionState state) {
        return connectionPath(parts, kind, position, direction, state, false);
    }

    // share the machine bends with movement, which can skip the cosmetic bridges
    private static List<Vec3> connectionPath(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, DirectionState state,
                                             boolean bridges) {
        if (state == DirectionState.NONE) return List.of();

        var surface = PartPosition.ToDirection(position);
        var center = partCenter(kind, surface);
        var end = connectionEnd(kind, center, surface, direction, state);
        if (end == null) return List.of();

        if (state == DirectionState.CONNECTED_MACHINE && surface != null && direction != surface) {
            var route = parts.getByKind(kind).get(position).machineRoutes.get(direction);
            if (route != null) {
                if (route.stub()) return List.of(center, center.relative(direction, kind.width() / 2 + BRIDGE_STEP_LENGTH));
                var normal = surface.getAxis();
                var height = route.coordinate(surface);
                if (height != center.get(normal)) {
                    // bend inside this core so the contact arm remains selectable from the pipe
                    var bend = end.relative(direction.getOpposite(), MACHINE_BEND_INSET);
                    var path = new ArrayList<>(bridges ? ribbonPath(parts, kind, position, direction, surface, center, bend) : List.of(center, bend));
                    path.add(bend.with(normal, height));
                    path.add(end.with(normal, height));
                    return path;
                }
            }
        }

        return bridges ? ribbonPath(parts, kind, position, direction, surface, center, end) : List.of(center, end);
    }

    // build one raised section across crossing lanes so the lower ribbons have room
    private static List<Vec3> ribbonPath(PipeBlockData parts, PipeKind kind, PartPosition position, Direction direction, @Nullable Direction surface,
                                         Vec3 center, Vec3 end) {
        var axis = direction.getAxis();
        // only surface arms heading toward lower lanes can cross them on a bridge
        if (surface == null || axis == surface.getAxis() || direction.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            return List.of(center, end);
        }

        var crossDirection = direction.getClockWise(surface.getAxis()).getAxis().getPositive();
        var bridgeMin = center.get(axis);
        var bridgeMax = end.get(axis);
        var bridgeHeight = 0.0;

        // collect all crossed lanes before adding the bridge points
        for (var lowerKind : KINDS) {
            if (lowerKind.laneCoordinate >= kind.laneCoordinate) continue;
            var lowerPart = parts.getByKind(lowerKind).get(position);
            if (lowerPart == null) continue;

            // these arms reach the block edge or an inside corner, beyond all of the lanes
            var lowerState = lowerPart.get(crossDirection);
            if (lowerState == DirectionState.NONE || lowerState == DirectionState.CONNECTED_INSIDE) continue;
            var lowerRoute = lowerPart.machineRoutes.get(crossDirection);
            if (lowerRoute != null && lowerRoute.stub()) continue;

            var lane = lowerKind.laneCoordinate / 16.0;
            // consecutive crossings share a deck high enough to clear the thickest ribbon
            var radius = lowerKind.width() / 2;
            bridgeMin = Math.min(bridgeMin, lane - radius);
            bridgeMax = Math.max(bridgeMax, lane + radius);
            bridgeHeight = Math.max(bridgeHeight, lowerKind.surfaceThickness());
        }

        if (bridgeMin >= bridgeMax) return List.of(center, end);

        var startPoint = center.with(axis, bridgeMax);
        var endPoint = center.with(axis, bridgeMin);
        var awayFromSupport = surface.getOpposite();
        return List.of(center, startPoint, startPoint.relative(awayFromSupport, bridgeHeight),
            endPoint.relative(awayFromSupport, bridgeHeight), endPoint, end);
    }

    static Vec3 partCenter(PipeKind kind, @Nullable Direction surface) {
        var lane = kind.laneCoordinate / 16.0;
        var center = new Vec3(lane, lane, lane);
        // adjoining faces share the lane along their common edge so the ends can meet
        // this uses world coordinates, so opposite walls look mirrored from the exposed side
        return surface == null ? center : center.with(surface.getAxis(), surfaceCoordinate(kind, surface));
    }

    static AABB partBox(PipeKind kind, Vec3 center, @Nullable Direction surface) {
        return pipeBox(kind, center, center, surface, null);
    }

    // keep the box thin against a support and stop its ends at the path points
    private static AABB pipeBox(PipeKind kind, Vec3 start, Vec3 end, @Nullable Direction surface, @Nullable Direction.Axis travelAxis) {
        var radius = kind.width() / 2;
        var padding = new Vec3(radius, radius, radius);
        if (surface != null) padding = padding.with(surface.getAxis(), kind.surfaceThickness() / 2);
        if (travelAxis != null) padding = padding.with(travelAxis, 0);
        return new AABB(start, end).inflate(padding.x, padding.y, padding.z);
    }

    // end each arm where it meets the next block or crosses the other ribbon in this core
    private static @Nullable Vec3 connectionEnd(PipeKind kind, Vec3 center, @Nullable Direction surface, Direction direction, DirectionState state) {
        return switch (state) {
            case NONE -> null;
            case CONNECTED, CONNECTED_EDGE, CONNECTED_MACHINE -> pointOnFace(center, direction);
            // the two surface arms meet where their center lines cross
            case CONNECTED_CORNER -> center.with(direction.getAxis(), surfaceCoordinate(kind, direction));
            // the center owns the arm between itself and a surface part
            case CONNECTED_INSIDE -> surface == null ? center.with(direction.getAxis(), surfaceCoordinate(kind, direction)) : null;
        };
    }

    static Vec3 pointOnFace(Vec3 point, Direction face) {
        return point.with(face.getAxis(), faceCoordinate(face));
    }

    private static double surfaceCoordinate(PipeKind kind, Direction surface) {
        return faceCoordinate(surface) - surface.getAxisDirection().getStep() * kind.surfaceThickness() / 2;
    }

    private static double faceCoordinate(Direction face) {
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
    }
}
