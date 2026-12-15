package rearth.oritech.spaceage.block.basic;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class RocketEngineBlock extends AssemblyBlock {

    private final Type type;

    public RocketEngineBlock(Type type, Properties properties) {

        super(properties);
        this.type = type;
    }

    public Type getType() {

        return type;
    }

    // Relative to the block center. Larger or directional engines can override these three values.
    public Vec3 exhaustOffset(BlockState state) {

        return new Vec3(0, -.5, 0);
    }

    public Vec3 exhaustDirection(BlockState state) {

        return new Vec3(0, -1, 0);
    }

    public float exhaustScale(BlockState state) {

        return 1;
    }

    public enum Type {
        BASIC,
        ION
    }

    public static final class Ion extends RocketEngineBlock implements ThrusterBlockEntity.Provider {

        public Ion(Properties properties) {

            super(Type.ION, properties);
        }

        @Override
        protected Footprint footprint() {

            return ION;
        }
    }

    public static final class Elite extends RocketEngineBlock implements ThrusterBlockEntity.Provider {

        public Elite(Properties properties) {

            super(Type.BASIC, properties);
        }

        @Override
        protected Footprint footprint() {

            return LARGE_ENGINE;
        }

        @Override
        public Vec3 exhaustOffset(BlockState state) {

            return new Vec3(.5, -.5, .5);
        }

        @Override
        public float exhaustScale(BlockState state) {

            return 2;
        }
    }

    // The prototype has the same exterior as an elite engine but no propulsion hardware yet.
    public static final class Exotic extends AssemblyBlock implements ThrusterBlockEntity.Provider {

        public Exotic(Properties properties) {

            super(properties);
        }

        @Override
        protected Footprint footprint() {

            return LARGE_ENGINE;
        }
    }
}
