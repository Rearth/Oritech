package rearth.oritech.spaceage.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.widgets.ButtonWidget;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.ScrollWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.client.ui.OritechWidgetScreen;
import rearth.oritech.spaceage.block.NetworkMenu;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;

public class NetworkScreen extends OritechWidgetScreen<NetworkMenu> {

    private static final String[] GEAR = {
            ".....##.....",
            "..#..##..#..",
            ".##########.",
            "..########..",
            "..##....##..",
            "####....####",
            "####....####",
            "..##....##..",
            "..########..",
            ".##########.",
            "..#..##..#..",
            ".....##....."
    };
    private boolean confirming;

    protected NetworkScreen(NetworkMenu menu, Inventory inventory, Component title) {

        super(menu, inventory, title, 292, 176);
    }

    public static NetworkScreen create(NetworkMenu menu, Inventory inventory, Component title) {

        return menu.conflict() ? new NetworkConflictScreen(menu, inventory, title) : new NetworkScreen(menu, inventory, title);
    }

    protected static Component text(String key, Object... args) {

        return Component.translatable("screen.oritech_space_age.network." + key, args);
    }

    public static ButtonWidget gear(int left, int top, Runnable open) {

        var button = new ButtonWidget(left, top, 18, 18, Component.empty(), ignored -> open.run()) {
            @Override
            protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

                super.renderContent(graphics, mouseX, mouseY, delta);
                for (int row = 0; row < GEAR.length; row++) {
                    for (int col = 0; col < GEAR[row].length(); col++) {
                        if (GEAR[row].charAt(col) == '#')
                            graphics.fill(x + 3 + col, y + 3 + row, x + 4 + col, y + 4 + row, LabelWidget.DARK_TEXT);
                    }
                }
            }
        };
        button.withTooltip(text("title"));
        return button;
    }

    protected void click(int button) {

        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    protected void header(Component heading) {

        addComponent(new SurfaceWidget(0, 0, imageWidth, imageHeight, OritechSurface.PANEL));
        addComponent(new LabelWidget(12, 12, 268, heading).withDarkColor());
        addComponent(new LabelWidget(12, 29, 268, text("id")).withDarkColor());
        addComponent(new LabelWidget(12, 40, 268, Component.literal(menu.network.toString())).withDarkColor());
    }

    @Override
    protected void buildComponents() {

        header(text(confirming ? "confirm" : "title"));
        if (confirming) {
            var last = menu.members.size() == 1;
            addComponent(new LabelWidget(12, 59, 268, 38, text("warning")).withDarkColor().withWrap(true));
            addComponent(new LabelWidget(12, 101, 268, 39, text(last ? "last" : "remaining"))
                    .withColor(last ? 0xFF992B17 : LabelWidget.DARK_TEXT).withWrap(true));
            addComponent(SpaceAgeButtons.panel(174, 144, 106, 20, Component.translatable("gui.cancel"), ignored -> {
                confirming = false;
                rebuildComponents();
            }));
            addComponent(SpaceAgeButtons.orangePanel(12, 144, 158, 20, text(last ? "delete" : "leave"), ignored -> click(NetworkMenu.LEAVE)));
            return;
        }
        addComponent(new LabelWidget(12, 56, 268, text("members", menu.members.size())).withDarkColor());
        addComponent(new SurfaceWidget(12, 68, 268, 68, OritechSurface.PANEL_INSET));
        var list = new ScrollWidget(16, 72, 260, 60).withVerticalScroll(true);
        var y = 0;
        for (var name : menu.members) {
            var label = name.equals(minecraft.player.getGameProfile().name()) ? text("you", name) : Component.literal(name);
            list.addChild(new LabelWidget(3, y + 3, 244, label).withBrightColor());
            y += 14;
        }
        addComponent(list);
        addComponent(SpaceAgeButtons.panel(12, 144, 106, 20, Component.translatable("gui.back"), ignored -> click(NetworkMenu.BACK)));
        addComponent(SpaceAgeButtons.panel(122, 144, 158, 20, text("leave"), ignored -> {
            confirming = true;
            rebuildComponents();
        }));
    }

    @Override
    public boolean shouldCreateTitle() {

        return false;
    }

    @Override
    public BlockState getTitleState() {

        return SpaceAgeBlocks.MISSION_CONTROL.get().defaultBlockState();
    }
}
