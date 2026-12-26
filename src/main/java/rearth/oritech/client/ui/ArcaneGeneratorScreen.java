package rearth.oritech.client.ui;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.block.entity.generators.ArcaneGeneratorEntity;

import java.util.List;

public class ArcaneGeneratorScreen extends UpgradableOritechScreen<UpgradableOritechScreenHandler> {

    private final ArcaneGeneratorEntity generator;
    private LabelWidget catalystCount;
    private LabelWidget output;

    public ArcaneGeneratorScreen(UpgradableOritechScreenHandler handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
        generator = (ArcaneGeneratorEntity) handler.blockEntity;
    }

    @Override
    protected void addExtraComponents() {

        super.addExtraComponents();

        // Keep the cycle and output in the main panel, with addon settings in the standard side panel.
        var stats = new SurfaceWidget(30, 21, 112, 38).withSurface(OritechSurface.PANEL_INSET);
        addComponent(stats);

        catalystCount = new LabelWidget(34, 27, 104, 12, Component.empty())
                .withAlignment(LabelWidget.Alignment.CENTER);
        catalystCount.setTooltip(List.of(
                Component.translatable("tooltip.oritech.arcane_generator.souls"),
                Component.translatable("tooltip.oritech.arcane_generator.channels")));
        addComponent(catalystCount);

        output = new LabelWidget(34, 43, 104, 12, Component.empty())
                .withAlignment(LabelWidget.Alignment.CENTER);
        addComponent(output);

        updateGeneratorStats();
    }

    @Override
    protected void tickExtra() {

        super.tickExtra();
        updateGeneratorStats();
    }

    private void updateGeneratorStats() {

        catalystCount.setText(Component.translatable("title.oritech.arcane_generator.channels", generator.getActiveChannels()));
        if (generator.isProducingSteam) {
            output.setText(Component.translatable("title.oritech.arcane_generator.steam"));
            output.setTooltip(List.of(Component.translatable("tooltip.oritech.steam_production")));
        } else {
            output.setText(Component.translatable("title.oritech.arcane_generator.output", (int) generator.getDisplayedEnergyUsage()));
            output.setTooltip(List.of(Component.translatable("tooltip.oritech.arcane_generator.output")));
        }
    }
}
