package rearth.oritech.block.entity.accelerator;

import com.google.common.math.LongMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.transfer.energy.DynamicEnergyStorage;
import rearth.oritech.api.transfer.energy.EnergyProvider;
import rearth.oritech.block.blocks.accelerator.AcceleratorMotorBlock;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.datamap.DataMapContent;

public class AcceleratorMotorBlockEntity extends BlockEntity implements EnergyProvider {

    private final DynamicEnergyStorage energyStorage = new DynamicEnergyStorage(OritechConfig.acceleratorMotorRFCapacity.get(), OritechConfig.acceleratorMotorRFCapacity.get(), OritechConfig.acceleratorMotorRFCapacity.get(), 0, this::setChanged, false);
    private int boost = 1;

    public AcceleratorMotorBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.ACCELERATOR_MOTOR_BLOCK.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!level.isClientSide()) refreshModerator();
    }

    public void refreshModerator() {

        var below = level.getBlockState(worldPosition.below()).getBlock();
        var moderator = below.builtInRegistryHolder().getData(DataMapContent.ACCELERATOR_MODERATOR);

        boost = moderator == null ? 1 : moderator;
        long capacity = LongMath.saturatedMultiply(OritechConfig.acceleratorMotorRFCapacity.get(), boost);

        energyStorage.setCapacity(capacity);
        energyStorage.setMaxInsert(capacity);
        energyStorage.setMaxExtract(capacity);

        if (energyStorage.energy > capacity) energyStorage.set(capacity);

        var state = getBlockState();
        boolean moderated = boost > 1;
        if (state.getValue(AcceleratorMotorBlock.MODERATED) != moderated) {
            level.setBlock(worldPosition, state.setValue(AcceleratorMotorBlock.MODERATED, moderated), Block.UPDATE_CLIENTS);
        }
    }

    public long accelerate(long speed) {
        long rate = (long) OritechConfig.accelerationRFCost.get() * boost;
        // Check before multiplying so an unaffordable pass cannot overflow the RF cost.
        if (rate > 0 && speed > energyStorage.energy / rate) return speed;
        energyStorage.set(energyStorage.energy - speed * rate);
        return speed + boost;
    }

    @Override
    public EnergyHandler getEnergyLookup(@Nullable Direction direction) {
        return energyStorage;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        energyStorage.serialize(output);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        energyStorage.deserialize(input);
    }
}
