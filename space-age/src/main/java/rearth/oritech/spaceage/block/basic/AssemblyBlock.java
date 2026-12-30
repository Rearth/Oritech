package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.base.block.PlacementPreview;

import java.util.ArrayList;
import java.util.List;

/**
 * Each cell stores its offset, so launches and landings can copy ordinary block states.
 */
public class AssemblyBlock extends Block implements PlacementPreview {

    public static final Footprint SINGLE = new Footprint(1, 1);
    public static final Footprint ION = new Footprint(1, 2);
    public static final Footprint LARGE_ENGINE = new Footprint(2, 2);
    public static final Footprint PROCESSOR = new Footprint(3, 4);

    public AssemblyBlock(Properties properties) {

        super(properties);
        if (footprint().part != null) registerDefaultState(defaultBlockState().setValue(footprint().part, 0));
    }

    public static boolean isOrigin(BlockState state) {

        return !(state.getBlock() instanceof AssemblyBlock block) || block.footprint().part == null
                || state.getValue(block.footprint().part) == 0;
    }

    // Called during block state definition, before subclass fields are initialized.
    protected Footprint footprint() {

        return SINGLE;
    }

    @Override
    public VoxelShape placementPreview() {

        return footprint().preview;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {

        // The thruster renderer draws the baked model once, with light from the whole assembly.
        if (this instanceof ThrusterBlockEntity.Provider && isOrigin(state)) return RenderShape.INVISIBLE;
        return super.getRenderShape(state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {

        if (footprint().part != null) builder.add(footprint().part);
    }

    public int cellCount() {

        return footprint().offsets.size();
    }

    public BlockPos origin(BlockPos pos, BlockState state) {

        var shape = footprint();
        return shape.part == null ? pos : pos.subtract(shape.offsets.get(state.getValue(shape.part)));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {

        if (footprint() == SINGLE) return defaultBlockState();
        var level = context.getLevel();
        var base = context.getClickedPos();
        for (var offset : footprint().offsets) {
            var pos = base.offset(offset);
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos).canBeReplaced(context)
                    || !level.isUnobstructed(defaultBlockState(), pos, CollisionContext.empty())) return null;
        }
        return defaultBlockState();
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {

        var shape = footprint();
        for (var i = 1; i < shape.offsets.size(); i++)
            level.setBlockAndUpdate(pos.offset(shape.offsets.get(i)), state.setValue(shape.part, i));
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {

        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        var shape = footprint();
        if (shape.part == null) return;
        // Only the initially broken cell drops loot. Removing the origin clears all its siblings.
        if (!isOrigin(state)) {
            var base = origin(pos, state);
            if (level.getBlockState(base) == state.setValue(shape.part, 0)) level.removeBlock(base, false);
            return;
        }
        for (var i = 1; i < shape.offsets.size(); i++) {
            var cell = pos.offset(shape.offsets.get(i));
            if (level.getBlockState(cell) == state.setValue(shape.part, i)) level.removeBlock(cell, false);
        }
    }

    public record Footprint(List<BlockPos> offsets, IntegerProperty part, VoxelShape preview) {

        private Footprint(int width, int height) {

            this(width, height, -(width - 1) / 2);
        }

        private Footprint(int width, int height, int start) {

            this(offsets(width, height, start), height == 1 ? null : IntegerProperty.create("part", 0, width * width * height - 1),
                    height == 1 ? Shapes.empty() : Shapes.box(start, 0, start, start + width, height, start + width));
        }

        private static List<BlockPos> offsets(int width, int height, int start) {

            var result = new ArrayList<BlockPos>();
            result.add(BlockPos.ZERO);
            for (var pos : BlockPos.betweenClosed(start, 0, start, start + width - 1, height - 1, start + width - 1))
                if (!pos.equals(BlockPos.ZERO)) result.add(pos.immutable());
            return List.copyOf(result);
        }
    }
}
