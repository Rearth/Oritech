package rearth.oritech.spaceage.block.deity_siphon;

import net.minecraft.world.level.block.entity.BlockEntity;
import rearth.oritech.block.base.block.MultiblockMachine;

public final class DeitySiphonBlock extends MultiblockMachine {

    public DeitySiphonBlock(Properties properties) {

        super(properties);
    }

    @Override
    public Class<? extends BlockEntity> getBlockEntityType() {

        return DeitySiphonBlockEntity.class;
    }
}
