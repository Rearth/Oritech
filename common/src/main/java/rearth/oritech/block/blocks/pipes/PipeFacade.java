package rearth.oritech.block.blocks.pipes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;

import java.util.List;

public record PipeFacade(BlockState material, ItemStack consumedItem) {

    // NeoForge installs Create's copycat rules when available.
    public static Rules rules = new Rules();

    // Sneaking normally bypasses block use even when only the offhand is occupied.
    public static boolean allowOffhandRemoval(Player player, InteractionHand hand, Level level, BlockPos pos) {
        return hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()
          && !player.getOffhandItem().isEmpty() && player.mayBuild() && !player.isSpectator()
          && rules.canRemove(player, hand, player.getMainHandItem())
          && level.getBlockState(pos).getBlock() instanceof FramedPipe
          && level.getBlockEntity(pos) instanceof PipeFacadeBlockEntity pipe && pipe.getFacade() != null;
    }

    public static ItemInteractionResult use(PipeFacadeBlockEntity pipe, ItemStack stack, Level level, BlockPos pos,
                                            Player player, InteractionHand hand, Direction face) {
        var facade = pipe.getFacade();
        if (facade != null && rules.canRemove(player, hand, stack)) {
            if (!level.isClientSide) {
                pipe.setFacade(null);
                if (!player.isCreative())
                    player.getInventory().placeItemBackInInventory(facade.consumedItem().copy());
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 1, 1);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        if (!(stack.getItem() instanceof BlockItem item))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;

        var material = rules.getMaterial(item, stack, level, pos, face);
        if (material == null || !rules.canRender(material))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;

        if (facade != null) {
            if (!facade.material().is(material.getBlock()))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            var rotated = rules.cycle(facade.material());
            if (rotated == facade.material())
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (!level.isClientSide) {
                pipe.setFacade(new PipeFacade(rotated, facade.consumedItem()));
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, .75f, .95f);
            }
        } else if (!level.isClientSide) {
            var consumed = player.isCreative() ? ItemStack.EMPTY : stack.split(1);
            pipe.setFacade(new PipeFacade(material, consumed));
            level.playSound(null, pos, material.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1, .75f);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class Rules {
        private static final List<Property<?>> CYCLE_PROPERTIES = List.of(
          BlockStateProperties.FACING, BlockStateProperties.AXIS, BlockStateProperties.HORIZONTAL_AXIS, BlockStateProperties.LIT);

        public boolean canRemove(Player player, InteractionHand hand, ItemStack stack) {
            return hand == InteractionHand.MAIN_HAND && stack.isEmpty() && player.isShiftKeyDown();
        }

        public boolean canRender(BlockState state) {
            return state.getRenderShape() == RenderShape.MODEL && !(state.getBlock() instanceof FramedPipe);
        }

        public @Nullable BlockState getMaterial(BlockItem item, ItemStack stack, Level level, BlockPos pos, Direction face) {
            var material = item.getBlock().defaultBlockState();
            if (material.hasBlockEntity() || !Block.isShapeFullBlock(material.getShape(level, pos))
                  || material.getCollisionShape(level, pos).isEmpty())
                return null;

            var axis = face.getAxis();
            material = material.trySetValue(BlockStateProperties.FACING, face).trySetValue(BlockStateProperties.AXIS, axis);
            if (axis.isHorizontal()) {
                material = material.trySetValue(BlockStateProperties.HORIZONTAL_FACING, face)
                  .trySetValue(BlockStateProperties.HORIZONTAL_AXIS, axis);
            }
            return material;
        }

        public BlockState cycle(BlockState material) {
            if (material.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                var facing = material.getValue(BlockStateProperties.HORIZONTAL_FACING);
                return material.setValue(BlockStateProperties.HORIZONTAL_FACING, facing.getClockWise());
            }
            for (var property : CYCLE_PROPERTIES) {
                if (material.hasProperty(property)) return material.cycle(property);
            }
            return material;
        }
    }
}
