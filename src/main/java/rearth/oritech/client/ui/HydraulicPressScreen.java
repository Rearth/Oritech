package rearth.oritech.client.ui;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import rearth.oritech.api.screen.Insets;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.ButtonWidget;

import java.util.List;

public class HydraulicPressScreen extends UpgradableOritechScreen<HydraulicPressScreenHandler> {

    private ButtonWidget modeButton;

    public HydraulicPressScreen(HydraulicPressScreenHandler handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
    }

    @Override
    protected void addExtensionContent(List<UIComponent> content) {
        super.addExtensionContent(content);
        modeButton = ButtonWidget.panel(0, 0, 60, 14, modeLabel(),
                button -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, 0))
                .withSurfacePadding(Insets.of(2, 0, 2, 0));
        modeButton.withPadding(Insets.of(3, 0, 0, 0));
        modeButton.withTooltip(Component.translatable("tooltip.oritech.hydraulic_press.mode"));
        content.add(modeButton);
    }

    @Override
    protected void tickExtra() {
        super.tickExtra();
        modeButton.setLabel(modeLabel());
    }

    private Component modeLabel() {
        var key = switch (menu.getMode()) {
            case ANY -> "any";
            case TWO_BY_TWO -> "2x2";
            case THREE_BY_THREE -> "3x3";
            case RECIPE_ONLY -> "recipe_only";
        };
        return Component.translatable("title.oritech.hydraulic_press.mode." + key);
    }
}
