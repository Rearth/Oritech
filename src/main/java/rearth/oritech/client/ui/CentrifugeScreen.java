package rearth.oritech.client.ui;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.ToggleWidget;
import rearth.oritech.block.entity.processing.CentrifugeBlockEntity;

import java.util.List;

public class CentrifugeScreen extends UpgradableOritechScreen<CentrifugeScreenHandler> {

    private final boolean hasFluidAddon;
    private boolean fluidRecipesOnly;

    public CentrifugeScreen(CentrifugeScreenHandler handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
        var centrifuge = (CentrifugeBlockEntity) handler.blockEntity;
        hasFluidAddon = centrifuge.hasFluidAddon;
        fluidRecipesOnly = centrifuge.fluidRecipesOnly;
    }

    @Override
    protected int getExtensionPanelWidth() {
        return super.getExtensionPanelWidth() + (hasFluidAddon ? 6 : 0);
    }

    @Override
    protected void addExtensionContent(List<UIComponent> content) {
        super.addExtensionContent(content);

        if (!hasFluidAddon) return;

        var label = Component.translatable("title.oritech.centrifuge.fluid_recipes_only");
        content.add(ToggleWidget.of(0, 0, label, fluidRecipesOnly, (button, enabled) -> {
            fluidRecipesOnly = enabled;
            ClientPacketDistributor.sendToServer(new CentrifugeBlockEntity.FluidRecipesOnlyPacket(menu.blockPos, enabled));
        }).withLabelGap(2)
                .withTextColor(LabelWidget.BRIGHT_TEXT)
                .withTooltip(Component.translatable("tooltip.oritech.centrifuge.fluid_recipes_only")));
    }
}
