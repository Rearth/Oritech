package rearth.oritech.block.entity.interaction;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Tuple;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.Oritech;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.block.base.entity.MultiblockFrameInteractionEntity;
import rearth.oritech.block.entity.addons.HeartOfTheMachineAddonEntity;
import rearth.oritech.client.init.ModScreens;
import rearth.oritech.client.ui.OritechScreenHandler;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.datamap.DataMapContent;
import rearth.oritech.util.PaintableBlock;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.client.init.ParticleContent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

public class DestroyerBlockEntity extends MultiblockFrameInteractionEntity {

    @SyncField(SyncType.GUI_OPEN)
    public boolean hasCropFilterAddon;
    @SyncField(SyncType.GUI_OPEN)
    public boolean hasSilkTouchAddon;
    @SyncField(SyncType.GUI_OPEN)
    public int yieldAddons = 0;
    @SyncField({SyncType.GUI_OPEN, SyncType.SPARSE_TICK})
    public int range = 1;

    @SyncField(SyncType.GUI_OPEN)
    public boolean removeFluids = true;
    @SyncField(SyncType.GUI_OPEN)
    public boolean harvestWholeCrop = true;

    // non-persistent
    @SyncField
    public BlockPos quarryTarget = BlockPos.ZERO;

    public float targetHardness = 1f;
    private ServerPlayer destroyerPlayerEntity = null;

    public DestroyerBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.DESTROYER.get(), pos, state);
    }

    @Override
    public void gatherAddonStats(List<AddonBlock> addons) {
        range = 1;
        yieldAddons = 0;
        hasSilkTouchAddon = false;
        hasCropFilterAddon = false;
        super.gatherAddonStats(addons);
    }

    @Override
    public void getAdditionalStatFromAddon(AddonBlock addonBlock) {
        if (addonBlock.state().getBlock().equals(BlockContent.CROP_FILTER_ADDON.get()) || addonBlock.addonEntity() instanceof HeartOfTheMachineAddonEntity combi && combi.hasCropFilter())
            hasCropFilterAddon = true;

        if (addonBlock.state().getBlock().equals(BlockContent.QUARRY_ADDON.get()))
            range *= 8;

        if (addonBlock.addonEntity() instanceof HeartOfTheMachineAddonEntity combi && combi.getQuarryCount() > 0) {
            for (int i = 0; i < combi.getQuarryCount(); i++) {
                range *= 8;
            }
        }

        if (addonBlock.state().getBlock().equals(BlockContent.MACHINE_YIELD_ADDON.get()))
            yieldAddons++;

        if (addonBlock.addonEntity() instanceof HeartOfTheMachineAddonEntity combi && combi.getYieldCount() > 0) {
            yieldAddons += combi.getYieldCount();
        }

        if (addonBlock.state().getBlock().equals(BlockContent.MACHINE_SILK_TOUCH_ADDON.get()) || addonBlock.addonEntity() instanceof HeartOfTheMachineAddonEntity combi && combi.hasSilk())
            hasSilkTouchAddon = true;


        super.getAdditionalStatFromAddon(addonBlock);

        yieldAddons = Math.min(yieldAddons, 3);
    }

    @Override
    public void resetAddons() {
        super.resetAddons();
        hasCropFilterAddon = false;
        hasSilkTouchAddon = false;
        range = 1;
        yieldAddons = 0;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("cropAddon", hasCropFilterAddon);
        output.putBoolean("silkTouchAddon", hasSilkTouchAddon);
        output.putInt("range", range);
        output.putInt("yield", yieldAddons);
        output.putBoolean("removeFluids", removeFluids);
        output.putBoolean("harvestWholeCrop", harvestWholeCrop);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        hasCropFilterAddon = input.getBooleanOr("cropAddon", false);
        hasSilkTouchAddon = input.getBooleanOr("silkTouchAddon", false);
        range = input.getIntOr("range", 1);
        yieldAddons = input.getIntOr("yield", 0);
        removeFluids = input.getBooleanOr("removeFluids", true);
        harvestWholeCrop = input.getBooleanOr("harvestWholeCrop", true);
    }

    @Override
    protected boolean hasWorkAvailable(BlockPos toolPosition) {
        return range > 1 ? hasQuarryTarget(toolPosition) : canDestroyTarget(toolPosition.below());
    }

    private boolean canDestroyTarget(BlockPos targetPosition) {
        var targetState = level.getBlockState(targetPosition);
        if (targetState.isAir()) return false;
        if (!removeFluids && targetState.getBlock() instanceof LiquidBlock) return false;
        if (!hasCropFilterAddon) return true;

        var targetBlock = targetState.getBlock();
        var crop = targetBlock.builtInRegistryHolder().getData(DataMapContent.DESTROYER_CROP_HEIGHT);
        if (crop == null) return !isImmatureCrop(targetState, level, targetPosition);

        var requiredState = crop.state();
        if (requiredState.isPresent() && !requiredState.get().matches(targetState)) return false;

        for (var offset = 1; offset < crop.height(); offset++) {
            if (!level.getBlockState(targetPosition.below(offset)).is(targetBlock)) return false;
        }
        return true;
    }

    private Player getDestroyerPlayerEntity() {
        if (destroyerPlayerEntity == null && level instanceof ServerLevel serverLevel) {
            destroyerPlayerEntity = new FakePlayer(serverLevel, new GameProfile(UUID.randomUUID(), "oritech_destroyer"));
        }

        return destroyerPlayerEntity;
    }

    private boolean hasQuarryTarget(BlockPos toolPosition) {
        return getQuarryDownwardState(toolPosition) != null;
    }

    public static boolean isImmatureCrop(BlockState targetState, LevelReader reader, BlockPos targetPos) {
        var targetBlock = targetState.getBlock();
        return (targetBlock instanceof BonemealableBlock cropBlock && cropBlock.isValidBonemealTarget(reader, targetPos, targetState))
                // some crops arent bonemealable but still growing
                || (targetBlock instanceof NetherWartBlock && targetState.getValue(NetherWartBlock.AGE) < NetherWartBlock.MAX_AGE)
                || (targetBlock instanceof TorchflowerCropBlock && targetState.getValue(TorchflowerCropBlock.AGE) < TorchflowerCropBlock.MAX_AGE);
    }

    private Tuple<BlockPos, BlockState> getQuarryDownwardState(BlockPos toolPosition) {
        for (var i = 1; i <= range; i++) {
            var checkPos = toolPosition.below(i);
            var targetState = level.getBlockState(checkPos);

            if (targetState.getBlock() instanceof LiquidBlock) {
                if (removeFluids) {
                    level.setBlock(checkPos, Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                continue;
            }

            if (!targetState.isAir()) {  // pass through both air and liquid
                quarryTarget = checkPos;
                targetHardness = Math.clamp(targetState.getDestroySpeed(level, checkPos), 0, 100);
                return new Tuple<>(checkPos, targetState);
            }
        }

        quarryTarget = BlockPos.ZERO;
        return null;
    }

    @Override
    public void finishBlockWork(BlockPos processed) {

        BlockPos targetPosition;
        if (range > 1) {
            if (quarryTarget == BlockPos.ZERO && !hasQuarryTarget(processed)) return;
            targetPosition = quarryTarget;
        } else {
            targetPosition = processed.below();
            if (!canDestroyTarget(targetPosition)) return;
        }
        var targetState = level.getBlockState(targetPosition);

        // remove fluids
        if (targetState.getBlock() instanceof LiquidBlock) {
            if (removeFluids) {
                level.setBlock(targetPosition, Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            return;
        }

        var targetBlock = targetState.getBlock();
        if (targetState.isAir() || targetBlock.defaultDestroyTime() < 0) return;

        var bottom = targetPosition;
        if (harvestWholeCrop && range == 1 && hasCropFilterAddon
                && targetBlock.builtInRegistryHolder().getData(DataMapContent.DESTROYER_CROP_HEIGHT) != null) {
            while (level.getBlockState(bottom.below()).is(targetBlock)) {
                bottom = bottom.below();
            }
        }

        try (var transaction = Transaction.openRoot()) {
            for (var pos = bottom; pos.getY() <= targetPosition.getY(); pos = pos.above()) {
                for (var stack : getDrops(pos, level.getBlockState(pos))) {
                    if (stack.isEmpty()) continue;
                    if (inventory.insert(ItemResource.of(stack), stack.getCount(), transaction) != stack.getCount())
                        return;
                }
            }
            transaction.commit();
        }

        if (bottom.equals(targetPosition)) {
            targetBlock.playerWillDestroy(level, targetPosition, targetState, getDestroyerPlayerEntity());
            level.playSound(null, targetPosition, targetState.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1f, 1f);
            level.destroyBlock(targetPosition, false);
            if (removeFluids && !level.getFluidState(targetPosition).isEmpty()) {
                level.setBlock(targetPosition, Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        } else {
            harvestCrop(bottom, targetPosition);
        }
        super.finishBlockWork(processed);
    }

    private List<ItemStack> getDrops(BlockPos pos, BlockState state) {
        var targetEntity = level.getBlockEntity(pos);
        List<ItemStack> dropped;
        if (hasSilkTouchAddon) {
            dropped = getSilkTouchDrops(state, (ServerLevel) level, pos, targetEntity, getDestroyerPlayerEntity());
        } else if (yieldAddons > 0) {
            dropped = getLootDrops(state, (ServerLevel) level, pos, targetEntity, yieldAddons, getDestroyerPlayerEntity());
        } else {
            dropped = Block.getDrops(state, (ServerLevel) level, pos, targetEntity);
        }

        // Try shears for blocks such as seagrass, cobwebs and vines.
        return dropped.isEmpty()
                ? Block.getDrops(state, (ServerLevel) level, pos, targetEntity, null, new ItemStack(Items.SHEARS))
                : dropped;
    }

    private void harvestCrop(BlockPos bottom, BlockPos top) {
        // Remove the column before notifying neighbors so the upper blocks cannot break and drop their loot again.
        var previousStates = new LinkedHashMap<BlockPos, BlockState>();
        for (var pos = bottom; pos.getY() <= top.getY(); pos = pos.above()) {
            var state = level.getBlockState(pos);
            var replacement = removeFluids ? Blocks.AIR.defaultBlockState() : state.getFluidState().createLegacyBlock();
            if (level.setBlock(pos, replacement, Block.UPDATE_KNOWN_SHAPE)) {
                previousStates.put(pos, state);
            }
        }
        previousStates.forEach((pos, state) -> {
            level.markAndNotifyBlock(pos, level.getChunkAt(pos), state, level.getBlockState(pos), Block.UPDATE_ALL, Block.UPDATE_LIMIT);
            level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
            level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1f, 1f);
            level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(state));
        });
    }

    private static @Nullable DestroyerBlockEntity getMenuDestroyer(BlockPos position, IPayloadContext context) {
        var player = context.player();
        if (player.containerMenu instanceof OritechScreenHandler menu && menu.blockPos.equals(position)
                && menu.stillValid(player) && menu.blockEntity instanceof DestroyerBlockEntity destroyer) {
            return destroyer;
        }
        return null;
    }

    public static void receiveFluidRemovalPacket(FluidRemovalPacket packet, IPayloadContext context) {
        var destroyer = getMenuDestroyer(packet.position(), context);
        if (destroyer == null) return;
        destroyer.removeFluids = packet.removeFluids();
        destroyer.setChanged();
        destroyer.sendUpdate(SyncType.GUI_OPEN);
    }

    public static void receiveCropHarvestPacket(CropHarvestPacket packet, IPayloadContext context) {
        var destroyer = getMenuDestroyer(packet.position(), context);
        if (destroyer == null) return;
        destroyer.harvestWholeCrop = packet.harvestWholeCrop();
        destroyer.setChanged();
        destroyer.sendUpdate(SyncType.GUI_OPEN);
    }

    public record FluidRemovalPacket(BlockPos position, boolean removeFluids) implements CustomPacketPayload {

        public static final Type<FluidRemovalPacket> PACKET_ID = new Type<>(Oritech.id("destroyer_remove_fluids"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return PACKET_ID;
        }
    }

    public record CropHarvestPacket(BlockPos position, boolean harvestWholeCrop) implements CustomPacketPayload {

        public static final Type<CropHarvestPacket> PACKET_ID = new Type<>(Oritech.id("destroyer_crop_harvest"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return PACKET_ID;
        }
    }

    public static List<ItemStack> getLootDrops(BlockState state, ServerLevel level, BlockPos pos, @Nullable BlockEntity blockEntity, int yieldAddons, @Nullable Player entity) {

        var sampleTool = new ItemStack(Items.NETHERITE_PICKAXE);
        sampleTool.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        var fortuneEntry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE);
        sampleTool.enchant(fortuneEntry, Math.min(yieldAddons, 3));

        var builder = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.TOOL, sampleTool)
                .withOptionalParameter(LootContextParams.BLOCK_ENTITY, blockEntity);
        if (entity != null)
            builder.withOptionalParameter(LootContextParams.THIS_ENTITY, entity);
        return state.getDrops(builder);
    }

    public static List<ItemStack> getSilkTouchDrops(BlockState state, ServerLevel level, BlockPos pos, @Nullable BlockEntity blockEntity, @Nullable Player entity) {
        var sampleTool = new ItemStack(Items.NETHERITE_PICKAXE);
        sampleTool.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        var silkTouchEntry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        sampleTool.enchant(silkTouchEntry, 1);

        var builder = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.TOOL, sampleTool)
                .withOptionalParameter(LootContextParams.BLOCK_ENTITY, blockEntity);
        if (entity != null)
            builder.withOptionalParameter(LootContextParams.THIS_ENTITY, entity);
        return state.getDrops(builder);
    }

    @Override
    protected void doProgress(boolean moving) {
        super.doProgress(moving);

        if (moving)
            return;

        if (range > 1) {
            if (quarryTarget == BlockPos.ZERO && !hasQuarryTarget(getCurrentTarget())) return;
            if (level instanceof ServerLevel sl)
                ParticleContent.sendParticles(sl, ParticleTypes.SOUL_FIRE_FLAME, quarryTarget.getX() + 0.5, quarryTarget.getY() + 1.0, quarryTarget.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0);
        } else {
            var bp = getCurrentTarget().below();
            if (canDestroyTarget(bp) && level instanceof ServerLevel sl)
                ParticleContent.sendParticles(sl, ParticleTypes.SOUL_FIRE_FLAME, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, 1, 0.2, 0.2, 0.2, 0);
        }
    }

    @Override
    public List<Tuple<Component, Component>> getExtraExtensionLabels() {
        if (range == 1 && yieldAddons == 0 && !hasSilkTouchAddon) return super.getExtraExtensionLabels();
        if (hasSilkTouchAddon) {
            return List.of(new Tuple<>(
                            Component.translatable("title.oritech.machine.addon_range", range),
                            Component.translatable("tooltip.oritech.block_destroyer.addon_range")),
                    new Tuple<>(Component.translatable("enchantment.minecraft.silk_touch"),
                            Component.translatable("tooltip.oritech.machine.addon_silk_touch")));
        }
        return List.of(new Tuple<>(Component.translatable("title.oritech.machine.addon_range", range), Component.translatable("tooltip.oritech.block_destroyer.addon_range")), new Tuple<>(Component.translatable("title.oritech.machine.addon_fortune", yieldAddons), Component.translatable("tooltip.oritech.machine.addon_fortune")));
    }

    @Override
    public BlockState getMachineHead() {
        return BlockContent.BLOCK_DESTROYER_HEAD.get().defaultBlockState().setValue(PaintableBlock.COLOR, getBlockState().getValue(PaintableBlock.COLOR));
    }

    @Override
    public List<GuiSlot> getGuiSlots() {
        return List.of(
                new GuiSlot(0, 117, 20, true),
                new GuiSlot(1, 117, 38, true),
                new GuiSlot(2, 135, 20, true),
                new GuiSlot(3, 135, 38, true));
    }

    @Override
    public int getInventorySize() {
        return 4;
    }

    @Override
    public List<Vec3i> getAddonSlots() {
        return List.of(
                new Vec3i(0, 0, -2),
                new Vec3i(-1, 0, -1),
                new Vec3i(0, 0, 2),
                new Vec3i(-1, 0, 1)
        );
    }

    @Override
    public float getMoveTime() {
        var quarrySpeedBonus = range > 1 ? 0.15f : 1f;
        return OritechConfig.destroyerConfig.moveDuration.get() * this.getSpeedMultiplier() * quarrySpeedBonus;
    }

    @Override
    public float getWorkTime() {
        var quarrySpeedBonus = range > 1 ? 0.15f : 1f;
        return (float) (OritechConfig.destroyerConfig.workDuration.get() * this.getSpeedMultiplier() * Math.pow(targetHardness, OritechConfig.blockBreakHardnessExponentialFactor.get()) * quarrySpeedBonus);
    }

    @Override
    public float getSpeedMultiplier() {
        var quarrySpeedFactor = range > 1 ? 0.125f : 1f; // quarry has 8 times the speed (and even more increased block break speed) but at 4 times the RF cost
        return super.getSpeedMultiplier() * quarrySpeedFactor;
    }

    @Override
    public int getMoveEnergyUsage() {
        var quarryCostBonus = range > 1 ? 4 : 1;
        return OritechConfig.destroyerConfig.moveEnergyUsage.get() * quarryCostBonus;
    }

    @Override
    public int getOperationEnergyUsage() {
        var quarryCostBonus = range > 1 ? 32 : 1;
        return OritechConfig.destroyerConfig.workEnergyUsage.get() * quarryCostBonus;
    }

    @Override
    public MenuType<?> getScreenHandlerType() {
        return ModScreens.DESTROYER_SCREEN.get();
    }

    @Override
    public List<Vec3i> getCorePositions() {
        return List.of(
                new Vec3i(0, 0, -1),
                new Vec3i(0, 0, 1)
        );
    }
}
