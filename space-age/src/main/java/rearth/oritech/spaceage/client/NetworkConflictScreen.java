package rearth.oritech.spaceage.client;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.spaceage.block.NetworkMenu;

public final class NetworkConflictScreen extends NetworkScreen {

    public NetworkConflictScreen(NetworkMenu menu, Inventory inventory, Component title) {

        super(menu, inventory, title);
    }

    @Override
    protected void buildComponents() {

        header(text("conflict"));
        addComponent(new LabelWidget(12, 55, 268, text("machine")).withDarkColor());
        addComponent(new LabelWidget(12, 66, 268, Component.literal(menu.machineNetwork.toString())).withDarkColor());
        addComponent(new LabelWidget(12, 82, 268, 30, text("override_help")).withDarkColor().withWrap(true));
        addComponent(new LabelWidget(12, 115, 268, 26, title).withColor(0xFF992B17).withWrap(true));
        addComponent(SpaceAgeButtons.panel(12, 144, 106, 20, Component.translatable("gui.cancel"), ignored -> onClose()));
        addComponent(SpaceAgeButtons.orangePanel(122, 144, 158, 20, text("override"), ignored -> click(NetworkMenu.OVERRIDE)));
    }
}
