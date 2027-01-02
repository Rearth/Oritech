package rearth.oritech.block.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.CommonHooks;
import org.jspecify.annotations.Nullable;
import rearth.oritech.Oritech;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.SoundContent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class PipeCoreBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final Identifier PARTS_DROP = Oritech.id("ribbon_parts");
    public static final Identifier MOTORS_DROP = Oritech.id("ribbon_motors");

    // spans the lanes of all three kinds, leaving out the two model units at each block edge
    private static final VoxelShape SUPPORT_AREA = Block.box(2, 2, 2, 14, 14, 14);

    public PipeCoreBlock(BlockBehaviour.Properties settings) {
        super(settings.dynamicShape().pushReaction(PushReaction.DESTROY));
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.WATERLOGGED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,
            context.getLevel().getFluidState(context.getClickedPos()).is(Fluids.WATER));
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction side, BlockPos neighbor, BlockState neighborState, RandomSource random) {
        if (state.getValue(BlockStateProperties.WATERLOGGED)) {
            ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }

        // shape-only updates can also take away a backing face
        if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe
            && pipe.hasSurfacePart(side) && !canSupportRibbon(neighborState, level, neighbor, side.getOpposite())) {
            PipeNetworks.get(serverLevel).queueRefresh(pos);
        }
        return super.updateShape(state, level, ticks, pos, side, neighbor, neighborState, random);
    }

    // placement and support checks must agree, or a ribbon would drop right after it is placed
    // the face only needs to back the lanes, so machines that stop just short of a full block still count
    static boolean canSupportRibbon(BlockState support, BlockGetter level, BlockPos pos, Direction face) {
        return support.isFaceSturdy(level, pos, face)
            || !Shapes.joinIsNotEmpty(support.getBlockSupportShape(level, pos).getFaceShape(face), SUPPORT_AREA, BooleanOp.ONLY_SECOND);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe ? pipe.getPipeShape() : PipeCoreShape.CENTER;
    }

    // share the click rules with the client so it only shows an extraction hint when a click can use it
    public static boolean canToggleExtraction(Player player, BlockPos pos) {
        if (player.isSpectator() || player.isHolding(ItemContent.WRENCH.asItem()) || player.isHolding(ItemContent.MOTOR.asItem())) return false;

        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        return !player.isSecondaryUseActive() || (main.isEmpty() && off.isEmpty())
            || (main.doesSneakBypassUse(player.level(), pos, player) && off.doesSneakBypassUse(player.level(), pos, player));
    }

    // a motor click upgrades an active extractor without falling through to the mode toggle
    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                         InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(ItemContent.MOTOR)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (!(level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe)) return InteractionResult.PASS;

        var target = pipe.findExtractionTarget(hit);
        if (target == null || !target.extracting() || target.motorized()) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS_SERVER;
        if (!pipe.installMotor(target.port())) return InteractionResult.PASS;

        stack.consume(1, player);
        level.playSound(null, pos, SoundContent.SHORT_SERVO.value(), SoundSource.BLOCKS, 0.9f, 1.0f);
        return InteractionResult.SUCCESS_SERVER;
    }

    // handle clicks on the local machine port before normal item use can place a ribbon
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!canToggleExtraction(player, pos) || !(level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe)) return InteractionResult.PASS;

        var target = pipe.findExtractionTarget(hit);
        if (target == null) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS_SERVER;
        if (!pipe.toggleExtraction(target.port())) return InteractionResult.PASS;

        level.playSound(null, pos, SoundEvents.BAMBOO_WOOD_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.9f, 1.2f);
        return InteractionResult.SUCCESS_SERVER;
    }

    // recheck the arms when a neighboring block changes
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston);

        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) {
            pipe.updateConnections();
        }
    }

    // the shared block can only tell which items to drop by looking at its layout
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof PipeCoreBlockEntity pipe) {
            params.withDynamicDrop(PARTS_DROP, pipe::collectDrops);
            params.withDynamicDrop(MOTORS_DROP, pipe::collectMotorDrops);
        }
        return super.getDrops(state, params);
    }

    // the item depends on the ribbon under the crosshair because all three kinds share this block
    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean includeData, Player player) {
        if (level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) {
            var part = targetedPart(player, pipe);
            if (part != null) return new ItemStack(part.kind().item());
            for (var kind : PipeCore.PipeKind.values()) {
                if (pipe.hasKind(kind)) return new ItemStack(kind.item());
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, @Nullable Player player, ItemStack toolStack, boolean willHarvest, FluidState fluid) {
        // let vanilla remove the block and handle harvesting when the last part breaks
        if (!(level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) || !pipe.hasMultipleParts()) {
            return super.onDestroyedByPlayer(state, level, pos, player, toolStack, willHarvest, fluid);
        }

        // the server chooses the part and syncs the remaining core to the client
        if (level instanceof ServerLevel serverLevel && player != null) {
            var part = targetedPart(player, pipe);
            if (part != null) {
                int motors = pipe.removePart(part.kind(), part.position());
                if (willHarvest && !player.preventsBlockDrops()) {
                    dropMinedPart(serverLevel, pos, state, pipe, player, toolStack, new ItemStack(part.kind().item()), motors);
                }
                serverLevel.updateNeighborsAt(pos, this);
                refreshNearbyPipes(serverLevel, pos);
            }
        }

        // returning false keeps the block and skips the full-block destroy and harvest callbacks
        return false;
    }

    private static PipeCoreShape.@Nullable PartHit targetedPart(Player player, PipeCoreBlockEntity pipe) {
        var start = player.getEyePosition();
        var end = start.add(player.getViewVector(1).scale(player.blockInteractionRange()));
        var hit = player.level().clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pipe.getBlockPos())
            ? pipe.findHitPart(start, end) : null;
    }

    // send the usual drop event because vanilla only calls playerDestroy when the whole block is gone
    private void dropMinedPart(ServerLevel level, BlockPos pos, BlockState state, PipeCoreBlockEntity pipe,
                               Player player, ItemStack tool, ItemStack stack, int motors) {
        player.awardStat(Stats.BLOCK_MINED.get(this));
        player.causeFoodExhaustion(0.005F);
        var drops = new ArrayList<ItemEntity>();
        if (level.getGameRules().get(GameRules.BLOCK_DROPS) && !level.restoringBlockSnapshots) {
            drops.add(createDrop(level, pos, stack));
            if (motors > 0) drops.add(createDrop(level, pos, new ItemStack(ItemContent.MOTOR.get(), motors)));
        }
        CommonHooks.handleBlockDrops(level, pos, state, pipe, drops, player, tool);
    }

    private static ItemEntity createDrop(ServerLevel level, BlockPos pos, ItemStack stack) {
        var center = Vec3.atCenterOf(pos);
        var drop = new ItemEntity(level, center.x, center.y, center.z, stack);
        drop.setDefaultPickUpDelay();
        return drop;
    }

    static void refreshNearbyPipes(ServerLevel level, BlockPos pos) {
        PipeNetworks.get(level).refreshNearby(level, pos);
    }

    public static @Nullable PipeCoreBlockEntity getLoadedPipe(ServerLevel level, BlockPos pos) {
        var chunk = getLoadedChunk(level, pos);
        return chunk != null && chunk.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe ? pipe : null;
    }

    // read the chunk only if it is already available so a pipe check never loads new terrain
    static @Nullable LevelChunk getLoadedChunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    static void forEachNearbyPipePosition(BlockPos pos, Consumer<BlockPos> action) {
        // straight connections reach face neighbors and outside wraps reach edge neighbors
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (Math.abs(x) + Math.abs(y) + Math.abs(z) > 2) continue;

                    action.accept(pos.offset(x, y, z));
                }
            }
        }
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos blockPos, BlockState blockState) {
        return new PipeCoreBlockEntity(blockPos, blockState);
    }
}
