package rearth.oritech.block.entity.pipes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.block.blocks.pipes.PipeFacade;
import rearth.oritech.init.BlockEntitiesContent;

public class PipeFacadeBlockEntity extends BlockEntity {
    private static final String KEY = "oritech:pipe_facade";
    private @Nullable PipeFacade facade;

    public PipeFacadeBlockEntity(BlockPos pos, BlockState state) {
        this(BlockEntitiesContent.PIPE_FACADE, pos, state);
    }

    protected PipeFacadeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public @Nullable PipeFacade getFacade() {
        return facade;
    }

    public @Nullable BlockState getFacadeMaterial() {
        return facade == null ? null : facade.material();
    }

    public void setFacade(@Nullable PipeFacade facade) {
        this.facade = facade;
        if (level != null) {
            level.blockEntityChanged(worldPosition);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (facade == null) return;

        var data = new CompoundTag();
        data.put("Material", NbtUtils.writeBlockState(facade.material()));
        data.put("Item", facade.consumedItem().saveOptional(registries));
        tag.put(KEY, data);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!(getBlockState().getBlock() instanceof FramedPipe)) return;

        var previous = getFacadeMaterial();
        var data = tag.getCompound(KEY);
        facade = null;
        if (data.contains("Material", Tag.TAG_COMPOUND)) {
            var material = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), data.getCompound("Material"));
            if (PipeFacade.rules.canRender(material))
                facade = new PipeFacade(material, ItemStack.parseOptional(registries, data.getCompound("Item")));
        }
        if (level != null && level.isClientSide && previous != getFacadeMaterial())
            onFacadeUpdated();
    }

    protected void onFacadeUpdated() {
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_KNOWN_SHAPE);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        // Send only the appearance. An empty compound explicitly clears a previous cover.
        if (getBlockState().getBlock() instanceof FramedPipe) {
            var data = new CompoundTag();
            if (facade != null) data.put("Material", NbtUtils.writeBlockState(facade.material()));
            tag.put(KEY, data);
        }
        return tag;
    }

    @Override
    public @Nullable ClientboundBlockEntityDataPacket getUpdatePacket() {
        return getBlockState().getBlock() instanceof FramedPipe ? ClientboundBlockEntityDataPacket.create(this) : null;
    }
}
