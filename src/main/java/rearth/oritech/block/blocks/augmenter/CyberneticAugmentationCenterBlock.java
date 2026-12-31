package rearth.oritech.block.blocks.augmenter;

import rearth.oritech.util.CollisionShapes;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipProvider;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.OritechClient;
import rearth.oritech.block.entity.augmenter.CyberneticAugmentationCenterEntity;
import rearth.oritech.client.ui.CyberneticAugmentationCenterScreenHandler;
import rearth.oritech.util.Geometry;
import rearth.oritech.util.TooltipHelper;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static rearth.oritech.block.base.block.MultiblockMachine.ASSEMBLED;


public class CyberneticAugmentationCenterBlock extends HorizontalDirectionalBlock implements EntityBlock, TooltipProvider {

    private static final long TELEPORT_GRACE_TICKS = 20L;
    private static final long CONTACT_COOLDOWN_TICKS = 15L;

    private final VoxelShape[] HITBOXES = computeShapes();
    // Keyed by UUID instead of Player so dead, logged-out, or unloaded players are never retained in memory
    private static final Map<UUID, Long> LAST_CONTACT = new HashMap<>();
    // Maps player UUID to arrival gameTime to skip auto-opening the menu right after portal teleportation
    private static final Map<UUID, Long> LAST_TELEPORTED = new HashMap<>();

    public static void recordPortalTeleport(Player player, long gameTime) {
        LAST_TELEPORTED.values().removeIf(t -> gameTime - t < 0 || gameTime - t >= TELEPORT_GRACE_TICKS);
        LAST_TELEPORTED.put(player.getUUID(), gameTime);
    }

    public static void clearPlayerState(UUID playerId) {
        LAST_CONTACT.remove(playerId);
        LAST_TELEPORTED.remove(playerId);
    }

    public static void clearAllPlayerStates() {
        LAST_CONTACT.clear();
        LAST_TELEPORTED.clear();
    }

    public CyberneticAugmentationCenterBlock(Properties settings) {
        super(settings);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(ASSEMBLED, false));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var shape = CollisionShapes.getShape(state, level, pos);
        if (shape != null) return shape;


        if (!state.getValue(ASSEMBLED)) {
            return super.getShape(state, level, pos, context);
        }

        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return HITBOXES[facing.ordinal()];
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING, ASSEMBLED);
    }

    private VoxelShape[] computeShapes() {

        var result = new VoxelShape[6];

        for (var facing : BlockStateProperties.HORIZONTAL_FACING.getPossibleValues()) {

            result[facing.ordinal()] = Shapes.or(
                    Geometry.rotateVoxelShape(Shapes.box(0, 0, 0, 1, 2 / 16f, 1), facing, AttachFace.FLOOR),
                    Geometry.rotateVoxelShape(Shapes.box(0, 3 / 16f, 14 / 16f, 1f, 1f, 1f), facing, AttachFace.FLOOR)
            );
        }

        return result;

    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return Objects.requireNonNull(super.getStateForPlacement(ctx)).setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return null;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effectApplier, boolean isPrecise) {

        if (level.isClientSide() || !state.getValue(ASSEMBLED)) return;

        if (!(entity instanceof Player player)) return;

        var playerId = player.getUUID();
        var time = level.getGameTime();

        var teleportTime = LAST_TELEPORTED.get(playerId);
        if (teleportTime != null) {
            var age = time - teleportTime;
            if (age >= 0 && age < TELEPORT_GRACE_TICKS) {
                return;
            }
            LAST_TELEPORTED.remove(playerId);
        }

        var centerPos = pos.getBottomCenter().add(0, 0.2, 0);

        var dist = entity.position().distanceTo(centerPos);

        if (dist < 0.45) {
            // Prune expired contact timestamps so stale UUIDs do not accumulate if a player disconnects or is fake
            LAST_CONTACT.values().removeIf(t -> time - t < 0 || time - t > CONTACT_COOLDOWN_TICKS);

            var previousContact = LAST_CONTACT.put(playerId, time);
            var ageWithoutContact = previousContact == null ? Long.MAX_VALUE : time - previousContact;

            if (ageWithoutContact < 0 || ageWithoutContact > CONTACT_COOLDOWN_TICKS) {
                var locked = lockPlayer(player, centerPos, state);
                if (locked) {
                    var blockEntity = (CyberneticAugmentationCenterEntity) level.getBlockEntity(pos);
                    blockEntity.loadAvailableStations(player);
                    blockEntity.loadResearchesFromPlayer(player);

                    player.openMenu((MenuProvider) level.getBlockEntity(pos), pos);
                }
            }
        }
    }

    private boolean lockPlayer(Player player, Vec3 lockPos, BlockState state) {

        var maxVelocity = Math.max(Math.max(Math.abs(player.getDeltaMovement().x), Math.abs(player.getDeltaMovement().y)), Math.abs(player.getDeltaMovement().z));

        if (maxVelocity < 0.01 || player.containerMenu instanceof CyberneticAugmentationCenterScreenHandler) return false;

        player.level().playSound(null, player.blockPosition(), SoundEvents.AXE_STRIP, SoundSource.BLOCKS);

        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        var rotation = switch (facing) {
            case NORTH -> 180;
            case WEST -> 90;
            case EAST -> -90;
            default -> 0;
        };
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo((ServerLevel) player.level(), lockPos.x, lockPos.y, lockPos.z, Set.of(), rotation, 0, true);

        var dist = player.position().distanceTo(lockPos);

        return dist < 0.1;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {

        if (level.isClientSide())
            return InteractionResult.SUCCESS;

        var entity = level.getBlockEntity(pos);
        if (!(entity instanceof CyberneticAugmentationCenterEntity modifierEntity)) {
            return InteractionResult.SUCCESS;
        }

        var wasAssembled = state.getValue(ASSEMBLED);

        if (!wasAssembled) {
            var corePlaced = modifierEntity.tryPlaceNextCore(player);
            if (corePlaced) return InteractionResult.SUCCESS;
        }

        var isAssembled = modifierEntity.initMultiblock(state);

        // first time created
        if (isAssembled && !wasAssembled) {
            modifierEntity.triggerSetupAnimation();
            return InteractionResult.SUCCESS;
        }

        if (!isAssembled) {
            player.sendSystemMessage(Component.translatable("message.oritech.machine.missing_core"));
            return InteractionResult.SUCCESS;
        }

        var blockEntity = (CyberneticAugmentationCenterEntity) level.getBlockEntity(pos);
        blockEntity.loadAvailableStations(player);

        player.openMenu((MenuProvider) level.getBlockEntity(pos), pos);

        return InteractionResult.SUCCESS;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {

        if (!level.isClientSide()) {

            var entity = level.getBlockEntity(pos);

            if (entity instanceof CyberneticAugmentationCenterEntity storageBlock) {
                storageBlock.onControllerBroken();
                var stacks = storageBlock.inventory.getStacks();
                for (var heldStack : stacks) {
                    if (!heldStack.isEmpty()) {
                        var itemEntity = new ItemEntity(level, pos.getX(), pos.getY(), pos.getZ(), heldStack);
                        level.addFreshEntity(itemEntity);
                    }
                }

                storageBlock.inventory.getStacks().clear();
                storageBlock.setChanged();
            }
        }

        return super.playerWillDestroy(level, pos, state, player);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CyberneticAugmentationCenterEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (world1, pos, state1, blockEntity) -> {
            if (blockEntity instanceof BlockEntityTicker ticker)
                ticker.tick(world1, pos, state1, blockEntity);
        };
    }

    @Override
    public void addToTooltip(Item.TooltipContext tooltipContext, Consumer<Component> consumer, TooltipFlag tooltipFlag, DataComponentGetter dataComponentGetter) {
        var hotkey = OritechClient.AUGMENT_SELECTOR.getKey().getDisplayName();
        consumer.accept(Component.translatable("tooltip.oritech.augmenter.1").withStyle(ChatFormatting.GRAY));

        if (hotkey.tryCollapseToString() != null)
            consumer.accept(Component.translatable("tooltip.oritech.augmenter.2", hotkey.tryCollapseToString()).withStyle(ChatFormatting.GRAY));
        TooltipHelper.addMachineTooltip(consumer, this, this);
    }
}
