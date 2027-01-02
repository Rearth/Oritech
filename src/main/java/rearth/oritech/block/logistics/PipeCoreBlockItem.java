package rearth.oritech.block.logistics;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.logistics.PipeCore.PartPosition;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeNetworks.Node;

import java.util.Map;
import java.util.function.Consumer;

// this class is used to place items on either new blocks or update existing ones
public class PipeCoreBlockItem extends BlockItem {

    private final PipeKind kind;

    public PipeCoreBlockItem(Block block, PipeKind kind, Properties properties) {
        super(block, properties);
        this.kind = kind;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltip, flag);

        if (Minecraft.getInstance().hasControlDown()) {
            tooltip.accept(Component.translatable("tooltip.oritech.ribbon_pipe.placement").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            tooltip.accept(Component.translatable("tooltip.oritech.ribbon_pipe.sharing").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            var motorTip = kind.supportsExtraction() ? "tooltip.oritech.ribbon_pipe.motor" : "tooltip.oritech.ribbon_pipe.motor_compatibility";
            tooltip.accept(Component.translatable(motorTip).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        } else {
            tooltip.accept(Component.translatable("tooltip.oritech.item_extra_info").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        }
    }

    @Override
    public void registerBlocks(Map<Block, Item> map, Item item) {
        // keep the item pipe as the default for the shared block
        if (kind == PipeKind.ITEM) {
            super.registerBlocks(map, item);
        }
    }

    // placement rules:
    // using this part on an empty block places and initializes a new pipe core with a surface or center part
    // clicking a support face that borders an existing core adds a surface part to that core
    // clicking the exposed top face of a ribbon adds a center part to that core
    // extending a floating pipe into an existing core works if that kind's center slot is free

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var placementContext = new BlockPlaceContext(context);
        return place(placementContext, findPlacement(placementContext, context.getClickedPos()));
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        return place(context, findPlacement(context, null));
    }

    private record Placement(BlockPos pos, PartPosition part, @Nullable PipeCoreBlockEntity pipe) {}

    // run the normal placement checks for the outline without placing anything
    public @Nullable Node getPlacementTarget(Player player, InteractionHand hand, BlockHitResult hit) {
        var pos = hit.getBlockPos();
        // the block handles extraction before the held item can place a part
        if (player.level().getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe
            && PipeCoreBlock.canToggleExtraction(player, pos) && pipe.findExtractionTarget(hit) != null) return null;

        var placement = findPlacement(new BlockPlaceContext(player, hand, player.getItemInHand(hand), hit), pos);
        return placement == null ? null : new Node(placement.pos(), kind, placement.part());
    }

    // use the original hit to choose between adding to a core and placing a new one
    private @Nullable Placement findPlacement(BlockPlaceContext context, @Nullable BlockPos hitPos) {
        var level = context.getLevel();
        var player = context.getPlayer();
        if (context.getItemInHand().isEmpty() || !getBlock().isEnabled(level.enabledFeatures())) return null;
        if (hitPos != null && player != null && (player.isSpectator() || player.getCooldowns().isOnCooldown(context.getItemInHand())
            || !player.getAbilities().mayBuild && !context.getItemInHand().canPlaceOnBlockInAdventureMode(new BlockInWorld(level, hitPos, false)))) {
            return null;
        }

        // use the original hit for a ribbon top, before the normal placement context offsets it
        if (hitPos != null && level.getBlockEntity(hitPos) instanceof PipeCoreBlockEntity pipe) {
            var localHit = context.getClickLocation().subtract(Vec3.atLowerCornerOf(hitPos));
            if (pipe.isRibbonTop(context.getClickedFace().getOpposite(), localHit)) {
                return existingPartPlacement(context, hitPos, pipe, PartPosition.CENTER);
            }
        }

        var pos = context.getClickedPos();
        var part = getTargetPosition(context);
        if (level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe) {
            return existingPartPlacement(context, pos, pipe, part);
        }

        return canInteract(context, pos) && context.canPlace() && getPlacementState(context) != null
            ? new Placement(pos, part, null) : null;
    }

    // check permissions, the slot and the space around it before adding another ribbon
    private @Nullable Placement existingPartPlacement(BlockPlaceContext context, BlockPos pos, PipeCoreBlockEntity pipe, PartPosition part) {
        return !pipe.hasPart(kind, part) && canInteract(context, pos) && canPlacePart(context, pos, part)
            ? new Placement(pos, part, pipe) : null;
    }

    private boolean canInteract(BlockPlaceContext context, BlockPos pos) {
        var level = context.getLevel();
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
            && (context.getPlayer() == null || level.mayInteract(context.getPlayer(), pos));
    }

    // reuse vanilla placement for a new core and update the existing core directly for extra ribbons
    private InteractionResult place(BlockPlaceContext context, @Nullable Placement placement) {
        if (placement == null) return InteractionResult.FAIL;
        var pipe = placement.pipe();
        if (pipe == null) return super.place(context);

        var pos = placement.pos();
        var level = context.getLevel();
        var player = context.getPlayer();
        if (level instanceof ServerLevel serverLevel) {
            // filling a slot never changes the block state, so NeoForge cannot capture this placement on its own
            var snapshot = BlockSnapshot.create(serverLevel.dimension(), serverLevel, pos);
            if (EventHooks.onBlockPlace(player, snapshot, context.getClickedFace())
                || level.getBlockEntity(pos) != pipe || !pipe.addPart(kind, placement.part())) {
                return InteractionResult.FAIL;
            }

            var state = pipe.getBlockState();
            // the core's block state stays the same, so send the usual neighbor update explicitly
            serverLevel.updateNeighborsAt(pos, state.getBlock());
            PipeCoreBlock.refreshNearbyPipes(serverLevel, pos);

            var sound = state.getSoundType(level, pos, player);
            level.playSound(null, pos, getPlaceSound(state, level, pos, player), SoundSource.BLOCKS,
                (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
            level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, state));
            context.getItemInHand().consume(1, player);
        }

        return InteractionResult.SUCCESS_SERVER;
    }

    @Override
    protected boolean canPlace(BlockPlaceContext context, BlockState state) {
        var pos = context.getClickedPos();
        return (!mustSurvive() || state.canSurvive(context.getLevel(), pos))
            && canPlacePart(context, pos, getTargetPosition(context));
    }

    // vanilla handles placing the block and consuming the item for the first part
    @Override
    protected boolean placeBlock(BlockPlaceContext context, BlockState placementState) {
        var part = getTargetPosition(context);
        if (!super.placeBlock(context, placementState)) {
            return false;
        }

        var pos = context.getClickedPos();
        if (context.getLevel() instanceof ServerLevel level && level.getBlockEntity(pos) instanceof PipeCoreBlockEntity pipe
            && pipe.addPart(kind, part)) {
            // the placement update runs after NeoForge captures the first part
            if (!level.captureBlockSnapshots) {
                level.updateNeighborsAt(pos, placementState.getBlock());
            }

            // wait until placement can no longer be rolled back by the place event
            var server = level.getServer();
            server.schedule(server.wrapRunnable(() -> {
                if (level.hasChunkAt(pos) && level.getBlockEntity(pos) == pipe) {
                    PipeCoreBlock.refreshNearbyPipes(level, pos);
                }
            }));
        }

        return true;
    }

    // the item represents one ribbon; pick-block data from a shared core would replace that layout
    @Override
    protected boolean updateCustomBlockEntityTag(BlockPos pos, Level level, @Nullable Player player, ItemStack stack, BlockState state) {
        return false;
    }

    // check the space taken by this ribbon so a narrow part can fit where a full cube would not
    private boolean canPlacePart(UseOnContext context, BlockPos pos, PartPosition part) {
        return context.getLevel().isUnobstructed(null, PipeCoreShape.partShape(kind, part).move(pos));
    }

    private PartPosition getTargetPosition(BlockPlaceContext context) {
        // the backing block lies opposite the clicked face
        var level = context.getLevel();
        var face = context.getClickedFace();
        var supportDirection = face.getOpposite();
        var supportPos = context.getClickedPos().relative(supportDirection);
        return PipeCoreBlock.canSupportRibbon(level.getBlockState(supportPos), level, supportPos, face)
            ? PartPosition.FromDirection(supportDirection)
            : PartPosition.CENTER;
    }
}
