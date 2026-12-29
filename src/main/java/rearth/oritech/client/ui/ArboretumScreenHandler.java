package rearth.oritech.client.ui;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.entity.BlockEntity;

public class ArboretumScreenHandler extends OritechScreenHandler {

    public static final int WIDTH = 316;
    public static final int INVENTORY_WIDTH = 176;
    public static final int INVENTORY_X = (WIDTH - INVENTORY_WIDTH) / 2;
    public static final int INVENTORY_TOP = 116;

    public ArboretumScreenHandler(int id, Inventory inventory, FriendlyByteBuf buffer) {
        super(id, inventory, buffer);
    }

    public ArboretumScreenHandler(int id, Inventory inventory, BlockEntity machine) {
        super(id, inventory, machine);
    }

    @Override
    protected void addPlayerInventory(Inventory playerInventory, int startX, int startY) {
        // Keep the usual slot order for shift-clicks and JEI transfers.
        super.addPlayerInventory(playerInventory, INVENTORY_X + 8, INVENTORY_TOP + 19);
    }
}
