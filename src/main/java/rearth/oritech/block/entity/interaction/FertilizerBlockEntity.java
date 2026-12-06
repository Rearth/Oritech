package rearth.oritech.block.entity.interaction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.api.transfer.fluid.FluidProvider;
import rearth.oritech.api.transfer.fluid.SimpleFluidStorage;
import rearth.oritech.block.base.entity.ItemEnergyFrameInteractionBlockEntity;
import rearth.oritech.client.init.ModScreens;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockContent;
import rearth.oritech.util.PaintableBlock;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.TagContent;
import rearth.oritech.client.init.ParticleContent;

import java.util.List;

public class FertilizerBlockEntity extends ItemEnergyFrameInteractionBlockEntity implements FluidProvider {

    public static final long FLUID_USAGE = (long) (OritechConfig.fertilizerConfig.liquidPerBlockUsage.get() * FluidType.BUCKET_VOLUME);   // per block, tick usage is this divided by work time
    private static final int SCAN_DEPTH = 3;

    @SyncField(SyncType.GUI_TICK)
    private final SimpleFluidStorage fluidStorage = new SimpleFluidStorage(4 * FluidType.BUCKET_VOLUME, this::setChanged) {

        @Override
        public int insert(FluidResource resource, int amount, TransactionContext transaction) {
            if (resource.is(FluidContent.STILL_MINERAL_SLURRY.get()) || resource.is(Fluids.WATER))
                return super.insert(resource, amount, transaction);

            return 0;
        }
    };

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        fluidStorage.serialize(output);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        fluidStorage.deserialize(input);
    }

    @Override
    public List<GuiSlot> getGuiSlots() {
        return List.of(
                new GuiSlot(0, 56, 38));
    }

    public FertilizerBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.FERTILIZER.get(), pos, state);
    }

    private long getWaterUsagePerTick() {
        return (long) (FLUID_USAGE / getWorkTime());
    }

    private boolean hasEnoughWater() {
        return fluidStorage.getAmount() >= getWaterUsagePerTick();
    }

    @Override
    protected boolean canProgress() {
        return hasEnoughWater() && super.canProgress();
    }

    @Override
    protected boolean hasWorkAvailable(BlockPos toolPosition) {
        return findTarget(toolPosition) != null;
    }

    private @Nullable BlockPos findTarget(BlockPos toolPosition) {
        for (var depth = 1; depth <= SCAN_DEPTH; depth++) {
            var targetPosition = toolPosition.below(depth);
            var targetState = level.getBlockState(targetPosition);
            if (isDryFarmland(targetState) || (targetState.getBlock() instanceof BonemealableBlock fertilizable
                    && fertilizable.isValidBonemealTarget(level, targetPosition, targetState))) {
                return targetPosition;
            } else if (!targetState.isAir()) break; // dont scan through other blocks
        }
        return null;
    }

    private static boolean isDryFarmland(BlockState state) {
        return state.is(Blocks.FARMLAND) && state.getValue(BlockStateProperties.MOISTURE) != 7;
    }

    @Override
    public void finishBlockWork(BlockPos processed) {

        var targetPosition = findTarget(processed);
        if (targetPosition == null) return;
        var targetState = level.getBlockState(targetPosition);

        var inventoryStack = inventory.getItem(0);
        var fertilizerInInventory = !inventoryStack.isEmpty() && inventoryStack.is(TagContent.CONVENTIONAL_FERTILIZER);
        var mineralSlurried = fluidStorage.getFluid().equals(FluidContent.STILL_MINERAL_SLURRY.get());
        var fertilizerStrength = fertilizerInInventory ? 2 : 1;
        fertilizerStrength *= mineralSlurried ? 2 : 1;
        var fertilized = false;

        if (targetState.getBlock() instanceof CropBlock cropBlock) {
            var newAge = cropBlock.getAge(targetState) + fertilizerStrength;
            newAge = Math.min(newAge, cropBlock.getMaxAge());
            level.setBlock(targetPosition, cropBlock.getStateForAge(newAge), Block.UPDATE_CLIENTS);
            fertilized = true;
        } else if (targetState.getBlock() instanceof BonemealableBlock fertilizable) {
            fertilizable.performBonemeal((ServerLevel) level, level.getRandom(), targetPosition, targetState);
            if (fertilizerInInventory) {
                fertilizable.performBonemeal((ServerLevel) level, level.getRandom(), targetPosition, targetState);
                fertilized = true;
            }
        }

        for (var depth = processed.getY() - targetPosition.getY(); depth <= SCAN_DEPTH; depth++) {
            var farmlandPosition = processed.below(depth);
            var farmlandState = level.getBlockState(farmlandPosition);
            if (isDryFarmland(farmlandState)) {
                level.setBlockAndUpdate(farmlandPosition, farmlandState.setValue(BlockStateProperties.MOISTURE, 7));
                break;
            }
        }

        if (fertilized) {
            if (fertilizerInInventory) {
                inventoryStack.shrink(1);
            }
            super.finishBlockWork(processed);
            if (level instanceof ServerLevel sl)
                ParticleContent.sendParticles(sl, ParticleTypes.HAPPY_VILLAGER, targetPosition.getX() + 0.5, targetPosition.getY() + 0.5, targetPosition.getZ() + 0.5, fertilizerStrength * 3 + 2, 0.5, 0.5, 0.5, 0);
            level.playSound(null, targetPosition, SoundEvents.BONE_MEAL_USE, SoundSource.BLOCKS, 1f, 1f);
        }
    }

    @Override
    public BlockState getMachineHead() {
        return BlockContent.BLOCK_FERTILIZER_HEAD.get().defaultBlockState().setValue(PaintableBlock.COLOR, getBlockState().getValue(PaintableBlock.COLOR));
    }

    @Override
    public List<Vec3i> getAddonSlots() {
        return List.of(
                new Vec3i(0, -1, 0)
        );
    }

    @Override
    protected void doProgress(boolean moving) {
        super.doProgress(moving);
        if (moving) return;
        var targetPosition = findTarget(getCurrentTarget());
        if (targetPosition == null) return;

        try (var transaction = Transaction.openRoot()) {
            fluidStorage.extract(FluidResource.of(fluidStorage.getContent()), (int) getWaterUsagePerTick(), transaction);
            transaction.commit();
        }
        if (level instanceof ServerLevel sl) {
            ParticleContent.sendParticles(sl, ParticleTypes.FALLING_WATER, targetPosition.getX() + 0.5, targetPosition.getY() + 0.5, targetPosition.getZ() + 0.5, 2, 0.6, 0.6, 0.6, 0);
        }
    }

    @Override
    public float getMoveTime() {
        return OritechConfig.fertilizerConfig.moveDuration.get() * this.getSpeedMultiplier();
    }

    @Override
    public float getWorkTime() {
        return OritechConfig.fertilizerConfig.workDuration.get() * this.getSpeedMultiplier();
    }

    @Override
    public int getMoveEnergyUsage() {
        return OritechConfig.fertilizerConfig.moveEnergyUsage.get();
    }

    @Override
    public int getOperationEnergyUsage() {
        return OritechConfig.fertilizerConfig.workEnergyUsage.get();
    }

    @Override
    public MenuType<?> getScreenHandlerType() {
        return ModScreens.FERTILIZER_SCREEN.get();
    }

    @Override
    public ResourceHandler<FluidResource> getFluidLookup(Direction direction) {
        return fluidStorage;
    }
}
