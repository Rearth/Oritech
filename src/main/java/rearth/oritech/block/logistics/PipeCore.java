package rearth.oritech.block.logistics;

import com.mojang.serialization.Codec;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.init.ItemContent;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

public class PipeCore {

    // each resource kind has its own layout inside the core
    public static class PipeBlockData {
        private final Map<PartPosition, PipePart> itemParts = new EnumMap<>(PartPosition.class);
        private final Map<PartPosition, PipePart> fluidParts = new EnumMap<>(PartPosition.class);
        private final Map<PartPosition, PipePart> energyParts = new EnumMap<>(PartPosition.class);

        public Map<PartPosition, PipePart> getByKind(PipeKind kind) {
            return switch (kind) {
                case ITEM -> itemParts;
                case FLUID -> fluidParts;
                case ENERGY -> energyParts;
            };
        }

    }

    public enum PipeKind implements StringRepresentable {
        // leave one model unit between parallel ribbons and two at the block edges
        ENERGY(3.5, 3, 2), ITEM(8, 4, 4), FLUID(12.5, 3, 3);

        static final Codec<PipeKind> CODEC = StringRepresentable.fromEnum(PipeKind::values);

        // lane center and profile dimensions in model units
        final double laneCoordinate;
        final int width;
        final int surfaceThickness;

        PipeKind(double laneCoordinate, int width, int surfaceThickness) {
            this.laneCoordinate = laneCoordinate;
            this.width = width;
            this.surfaceThickness = surfaceThickness;
        }

        public double width() {
            return width / 16.0;
        }

        public double surfaceThickness() {
            return surfaceThickness / 16.0;
        }

        boolean supportsExtraction() {
            return this == ITEM || this == FLUID;
        }

        Item item() {
            return switch (this) {
                case ITEM -> ItemContent.PIPE_PLACER.get();
                case FLUID -> ItemContent.FLUID_PIPE_PLACER.get();
                case ENERGY -> ItemContent.ENERGY_PIPE_PLACER.get();
            };
        }

        @Override
        public String getSerializedName() {
            return name();
        }
    }

    // each ribbon has one arm state per world direction
    public enum DirectionState implements StringRepresentable {
        NONE,
        CONNECTED, // straight to the corresponding slot in the neighboring block
        CONNECTED_EDGE, // wraps around an outside corner of the support block
        CONNECTED_INSIDE, // connects a surface slot to the center of this core
        CONNECTED_CORNER, // turns between two perpendicular surfaces inside this core
        CONNECTED_MACHINE; // ends at the neighboring block's capability on the face toward the pipe

        public static final Codec<DirectionState> CODEC = StringRepresentable.fromEnum(DirectionState::values);

        @Override
        public String getSerializedName() {
            return name();
        }
    }

    // surface slots are named for the direction from the core toward the support
    public enum PartPosition implements StringRepresentable {
        NORTH, EAST, SOUTH, WEST, UP, DOWN, CENTER;

        static final Codec<PartPosition> CODEC = StringRepresentable.fromEnum(PartPosition::values);

        @Override
        public String getSerializedName() {
            return name();
        }

        // the center has no support direction
        static PartPosition FromDirection(@Nullable Direction direction) {
            return switch (direction) {
                case NORTH -> NORTH;
                case EAST -> EAST;
                case SOUTH -> SOUTH;
                case WEST -> WEST;
                case UP -> UP;
                case DOWN -> DOWN;
                case null -> CENTER;
            };
        }

        @Nullable
        static Direction ToDirection(PartPosition position) {
            return switch (position) {
                case NORTH -> Direction.NORTH;
                case EAST -> Direction.EAST;
                case SOUTH -> Direction.SOUTH;
                case WEST -> Direction.WEST;
                case UP -> Direction.UP;
                case DOWN -> Direction.DOWN;
                case CENTER -> null;
            };
        }

    }

    public static class PipePart {

        // these world-space directions contain the connection states after applying wrench settings
        DirectionState NORTH = DirectionState.NONE;
        DirectionState EAST = DirectionState.NONE;
        DirectionState SOUTH = DirectionState.NONE;
        DirectionState WEST = DirectionState.NONE;
        DirectionState UP = DirectionState.NONE;
        DirectionState DOWN = DirectionState.NONE;

        static final Codec<Map<Direction, DirectionState>> CLOSED_PORTS_CODEC = Codec.unboundedMap(Direction.CODEC, DirectionState.CODEC);

        // remember which route a closed port had so it can be reopened from either endpoint
        Map<Direction, DirectionState> closedPorts = Map.of();

        // machine contact geometry is resolved on the server and shared with the client model
        Map<Direction, PipeMachineRoute> machineRoutes = Map.of();

        // keep the setting when a wrench closes the port so reopening restores its mode
        final EnumSet<Direction> extractionPorts = EnumSet.noneOf(Direction.class);
        final EnumSet<Direction> motorPorts = EnumSet.noneOf(Direction.class);

        DirectionState get(Direction direction) {
            return switch (direction) {
                case NORTH -> NORTH;
                case EAST -> EAST;
                case SOUTH -> SOUTH;
                case WEST -> WEST;
                case UP -> UP;
                case DOWN -> DOWN;
            };
        }

        void set(Direction direction, DirectionState state) {
            switch (direction) {
                case NORTH -> NORTH = state;
                case EAST -> EAST = state;
                case SOUTH -> SOUTH = state;
                case WEST -> WEST = state;
                case UP -> UP = state;
                case DOWN -> DOWN = state;
            }
        }

        boolean isDisabled(Direction direction) {
            return closedPorts.containsKey(direction);
        }

        boolean isExtracting(Direction direction) {
            return get(direction) == DirectionState.CONNECTED_MACHINE && extractionPorts.contains(direction);
        }

        // turn old face flags into closed ports before the network finds their matching ends
        static Map<Direction, DirectionState> readLegacyClosedPorts(int mask) {
            if (mask == 0) return Map.of();
            var ports = new EnumMap<Direction, DirectionState>(Direction.class);
            for (var direction : Direction.values()) {
                if ((mask & (1 << direction.get3DDataValue())) != 0) ports.put(direction, DirectionState.NONE);
            }
            return Map.copyOf(ports);
        }
    }
}
