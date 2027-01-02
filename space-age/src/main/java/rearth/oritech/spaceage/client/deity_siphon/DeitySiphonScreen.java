package rearth.oritech.spaceage.client.deity_siphon;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.widgets.ButtonWidget;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.ProgressBarWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.client.ui.UpgradableOritechScreen;
import rearth.oritech.client.ui.UpgradableOritechScreenHandler;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;
import rearth.oritech.spaceage.entity.AlienDeityRestraint;
import rearth.oritech.spaceage.network.DeitySiphonNetworking;
import rearth.oritech.spaceage.simulation.SpaceBalance;

import java.util.List;
import java.util.Locale;

/**
 * Shows the target's chain tension and switches between draining and releasing souls.
 */
public final class DeitySiphonScreen extends UpgradableOritechScreen<UpgradableOritechScreenHandler> {

    private final DeitySiphonBlockEntity siphon;
    private ProgressBarWidget tension;
    private LabelWidget armLabel;
    private LabelWidget rateLabel;
    private ButtonWidget modeButton;

    public DeitySiphonScreen(UpgradableOritechScreenHandler handler, Inventory inventory, Component title) {

        super(handler, inventory, title);
        siphon = (DeitySiphonBlockEntity) handler.blockEntity;
    }

    private static Component text(String key, Object... arguments) {

        return Component.translatable("screen.oritech_space_age.siphon." + key, arguments);
    }

    @Override
    protected void addExtraComponents() {

        super.addExtraComponents();

        tension = new ProgressBarWidget(31, 7, 110, 15, text("tension"), () -> siphon.tension, this::tensionColor)
                .withTextColor(LabelWidget.DARK_TEXT);
        tension.setTooltip(List.of(text("tension.tooltip")));
        addComponent(tension);

        addComponent(new SurfaceWidget(31, 26, 110, 30).withSurface(OritechSurface.PANEL_INSET));
        armLabel = new LabelWidget(34, 30, 104, 10, Component.empty()).withAlignment(LabelWidget.Alignment.CENTER);
        armLabel.setTooltip(List.of(text("arms.tooltip")));
        rateLabel = new LabelWidget(34, 43, 104, 10, Component.empty()).withAlignment(LabelWidget.Alignment.CENTER);
        addComponent(armLabel);
        addComponent(rateLabel);

        modeButton = ButtonWidget.darkPanel(31, 60, 110, 18, Component.empty(),
                button -> ClientPacketDistributor.sendToServer(DeitySiphonNetworking.ToggleMode.INSTANCE)).withTextColor(LabelWidget.BRIGHT_TEXT);
        addComponent(modeButton);
        updateLabels();
    }

    @Override
    protected void tickExtra() {

        super.tickExtra();
        updateLabels();
    }

    private void updateLabels() {

        var mode = siphon.releasingSouls ? "souls" : "drain";
        modeButton.setLabel(text(mode));
        modeButton.setTooltip(List.of(text(mode + ".tooltip")));
        tension.setVisible(!siphon.releasingSouls);
        armLabel.setVisible(!siphon.releasingSouls);
        rateLabel.setY(siphon.releasingSouls ? 36 : 43);

        if (siphon.releasingSouls) {
            rateLabel.setText(text("soul_rate", format(20 * siphon.workRate() / SpaceBalance.SIPHON_SOUL_TICKS)));
        } else if (siphon.deityId == -1) {
            armLabel.setText(text("no_deity"));
            rateLabel.setText(text("matter_rate", format(0)));
        } else {
            var label = siphon.arms < AlienDeityRestraint.REQUIRED_GRIPS ? "unsafe" : "arms";
            armLabel.setText(text(label, siphon.arms, siphon.requiredArms));
            rateLabel.setText(text("matter_rate", format(SpaceBalance.SIPHON_MATTER_PER_TICK * siphon.workRate())));
        }
    }

    private int tensionColor() {

        if (siphon.arms < siphon.requiredArms) return ProgressBarWidget.PRESET_RED;
        return siphon.tension > .5f ? ProgressBarWidget.PRESET_ORANGE : ProgressBarWidget.PRESET_GREEN;
    }

    private static String format(float value) {

        return String.format(Locale.ROOT, "%.1f", value);
    }
}
