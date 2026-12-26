package rearth.oritech.client.ui;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.DataSlot;
import rearth.oritech.api.screen.data.DisplayDataSource;
import rearth.oritech.block.entity.processing.HydraulicPressBlockEntity;
import rearth.oritech.block.entity.processing.HydraulicPressBlockEntity.Mode;

public class HydraulicPressScreenHandler extends UpgradableOritechScreenHandler {

    private final DataSlot mode;

    public HydraulicPressScreenHandler(int syncId, Inventory inventory, FriendlyByteBuf buffer) {
        this(syncId, inventory, (HydraulicPressBlockEntity) inventory.player.level().getBlockEntity(buffer.readBlockPos()));
    }

    public HydraulicPressScreenHandler(int syncId, Inventory inventory, HydraulicPressBlockEntity press) {
        super(syncId, inventory, press);
        mode = addDataSlot(new DataSlot() {
            private int syncedMode;

            @Override
            public int get() {
                return worldAccess.isClientSide() ? syncedMode : press.getMode().ordinal();
            }

            @Override
            public void set(int value) {
                syncedMode = value;
            }
        });
    }

    public Mode getMode() {
        return Mode.fromId(mode.get());
    }

    @Override
    public void addFluidDisplay() {
        super.addFluidDisplay();
        var press = (HydraulicPressBlockEntity) blockEntity;
        getDataDisplays().add(DisplayDataSource.CreateFluid(press.getFluidLookup(null), press.getFluidConfiguration(), press));
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (button != 0 || !stillValid(player) || worldAccess.isClientSide()) return false;
        ((HydraulicPressBlockEntity) blockEntity).cycleMode();
        return true;
    }
}
