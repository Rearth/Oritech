package rearth.oritech.spaceage.block.vacuum_crafter;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class VacuumCrafterBlock extends BlockPairController {

    public VacuumCrafterBlock(Properties properties) {

        super(properties);
    }

    public static boolean isCrafter(BlockState state) {

        return state.getBlock() instanceof VacuumCrafterBlock && isOrigin(state);
    }

    public static final class Industrial extends VacuumCrafterBlock {

        public Industrial(Properties properties) {

            super(properties);
        }

        @Override
        protected Footprint footprint() {

            return PROCESSOR;
        }

        @Override
        public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {

            return isOrigin(state) ? new IndustrialProcessorBlockEntity(pos, state) : null;
        }
    }
}
