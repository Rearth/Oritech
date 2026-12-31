package rearth.oritech.api.screen.widgets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import rearth.oritech.api.screen.Insets;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.UIComponent;

import java.util.function.Consumer;

/**
 * UIComponent-based clickable button with nine-patch styling.
 * Replaces the vanilla AbstractButton-based OriindustrialButton.
 */
public class ButtonWidget extends UIComponent {

    public static final int DEFAULT_TEXT_COLOR = 0xFF404040;
    public static final int DISABLED_COLOR = 0xFF787878;

    private final Consumer<ButtonWidget> onPress;
    private Component label;
    private OritechSurface normalSurface = OritechSurface.PANEL;
    private OritechSurface hoverSurface = OritechSurface.PANEL_HOVER;
    private final OritechSurface pressedSurface = OritechSurface.PANEL_PRESSED;
    private OritechSurface disabledSurface = OritechSurface.PANEL_DARK_HOVER;
    private Insets surfacePadding = Insets.NONE;
    private int textColor = DEFAULT_TEXT_COLOR;
    private int disabledTextColor = DISABLED_COLOR;
    private Integer pressedTextColor;
    private boolean textShadow;
    private boolean active = true;
    private boolean hovered;
    private boolean pressed;
    private Holder<SoundEvent> clickSound = SoundEvents.UI_BUTTON_CLICK;

    public ButtonWidget(int x, int y, int width, int height, Component label, Consumer<ButtonWidget> onPress) {
        super(x, y, width, height);
        this.label = label;
        this.onPress = onPress;
    }

    public static ButtonWidget panel(int x, int y, int width, int height, Component label, Consumer<ButtonWidget> onPress) {
        return new ButtonWidget(x, y, width, height, label, onPress);
    }

    public static ButtonWidget darkPanel(int x, int y, int width, int height, Component label, Consumer<ButtonWidget> onPress) {
        var button = new ButtonWidget(x, y, width, height, label, onPress);
        button.normalSurface = OritechSurface.PANEL_DARK;
        button.hoverSurface = OritechSurface.PANEL_DARK_HOVER;
        button.disabledSurface = OritechSurface.PANEL_DARK;
        return button;
    }

    public static ButtonWidget orangePanel(int x, int y, int width, int height, Component label, Consumer<ButtonWidget> onPress) {
        var button = new ButtonWidget(x, y, width, height, label, onPress);
        button.normalSurface = OritechSurface.PANEL_ORANGE;
        button.hoverSurface = OritechSurface.PANEL_ORANGE_HOVER;
        return button;
    }

    public ButtonWidget withDisabledSurface(OritechSurface surface) {
        this.disabledSurface = surface;
        return this;
    }

    public ButtonWidget withTextColor(int textColor) {
        this.textColor = textColor;
        return this;
    }

    public ButtonWidget withDisabledTextColor(int textColor) {
        this.disabledTextColor = textColor;
        return this;
    }

    public ButtonWidget withPressedTextColor(int textColor) {
        this.pressedTextColor = textColor;
        return this;
    }

    public ButtonWidget withTextShadow(boolean textShadow) {
        this.textShadow = textShadow;
        return this;
    }

    public ButtonWidget withSurfacePadding(Insets padding) {
        this.surfacePadding = padding;
        return this;
    }

    public ButtonWidget withClickSound(Holder<SoundEvent> clickSound) {
        this.clickSound = clickSound;
        return this;
    }

    public void setLabel(Component label) {
        this.label = label;
    }

    public Component getLabel() {
        return label;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isActive() {
        return active;
    }

    @Override
    public boolean handleClick(double mouseX, double mouseY, int button) {
        if (!active || button != 0) return false;
        pressed = true;
        playClickSound(clickSound);
        onPress.accept(this);
        return true;
    }

    @Override
    public boolean handleMouseRelease(double mouseX, double mouseY, int button) {
        if (button == 0 && pressed) {
            pressed = false;
            return true;
        }
        return false;
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        hovered = isMouseOver(mouseX, mouseY);
        if (pressed && !hovered) pressed = false;

        OritechSurface activeSurface;
        if (!active) activeSurface = disabledSurface;
        else if (pressed) activeSurface = pressedSurface;
        else if (hovered) activeSurface = hoverSurface;
        else activeSurface = normalSurface;

        activeSurface.render(graphics,
                x - surfacePadding.left(),
                y - surfacePadding.top(),
                width + surfacePadding.horizontal(),
                height + surfacePadding.vertical());

        var font = Minecraft.getInstance().font;
        int textY = y + (height - 8) / 2 + ((hovered && active) ? 1 : 0);
        int textX = x + (width - font.width(label)) / 2;
        var color = !active ? disabledTextColor
                : pressed && pressedTextColor != null ? pressedTextColor : textColor;
        graphics.text(font, label, textX, textY, color, textShadow);
    }
}
