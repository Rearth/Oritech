package rearth.oritech.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.widgets.*;
import rearth.oritech.block.entity.processing.ArboretumBlockEntity;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.util.TooltipHelper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import static rearth.oritech.client.ui.ArboretumScreenHandler.*;

public class ArboretumScreen extends OritechMachineScreen<ArboretumScreenHandler> {

    private static final int HEIGHT = INVENTORY_TOP + 100;
    private static final int MACHINE_WIDTH = 148;
    // Leave the opening cursor in the gap so it doesn't immediately trigger a card tooltip.
    private static final int CARD_X = WIDTH / 2 + 5;
    private static final int CARD_WIDTH = WIDTH - CARD_X;
    private static final int CARD_HEIGHT = 34;
    private static final int CARD_GAP = 4;
    private static final int CARD_STEP = CARD_HEIGHT + CARD_GAP;
    private static final int PANEL_HEIGHT = 3 * CARD_STEP - CARD_GAP;
    private static final int DIVIDER = 0xFF96989B;
    private static final int DETAIL_TEXT = 0xFF5E6064;

    private final ArboretumBlockEntity machine;
    private ItemWidget preview;
    private ScrollWidget cards;

    // Snapshot of the inputs used to build the mutation panel.
    private ItemStack lastPlant = ItemStack.EMPTY;
    private String lastSelection;
    private Collection<RecipeHolder<OritechRecipe>> lastRecipes;

    public ArboretumScreen(ArboretumScreenHandler handler, Inventory inventory, Component title) {
        super(handler, inventory, title, WIDTH, HEIGHT);
        machine = (ArboretumBlockEntity) handler.blockEntity;
        backgroundTexture = null;
    }

    @Override
    protected void addTitle() {
        addTitle(WIDTH, true);
    }

    @Override
    public int getTitleY() {
        return Math.max(super.getTitleY(), 2 - panelTop());
    }

    private int panelTop() {
        return Math.min(height - HEIGHT - 1, (height - HEIGHT + 27) / 2);
    }

    @Override
    protected void rebuildComponents() {
        // Keep the selected row in view when the server confirms a lock.
        var scroll = cards != null && ItemStack.isSameItemSameComponents(lastPlant, machine.inventory.getItem(0))
                ? cards.getScrollY() : 0;
        cards = null;
        super.rebuildComponents();

        // Leave room above the panels for the floating title at large GUI scales.
        topPos = panelTop();
        if (cards != null) cards.setScrollPosition(0, scroll);
    }

    @Override
    protected int getInventoryPanelX() {
        return INVENTORY_X;
    }

    @Override
    protected void addExtraComponents() {
        lastPlant = machine.inventory.getItem(0).copy();
        lastRecipes = machine.mutations();
        lastSelection = machine.selectedMutation;

        addMachinePanel();
        addInventoryPanel();
        addOutputPreview();
        addMutations();
    }

    private void addMachinePanel() {
        addComponent(new SurfaceWidget(0, 0, MACHINE_WIDTH, PANEL_HEIGHT, OritechSurface.PANEL).withZIndex(-5));
        var automatic = lastSelection.isEmpty();
        var heading = Component.translatable(automatic ? "title.oritech.mutations" : "title.oritech.mutation_locked");
        addComponent(new LabelWidget(32, 9, 108, heading).withDarkColor().withAlignment(LabelWidget.Alignment.CENTER));
        addComponent(BoxWidget.filled(32, 21, 108, 1, DIVIDER));
        addComponent(BoxWidget.filled(32, 78, 108, 1, DIVIDER));

        var auto = ButtonWidget.panel(32, 84, 108, 18, Component.translatable("button.oritech.mutation_auto"), button -> select(""));
        auto.withDisabledSurface(OritechSurface.PANEL_PRESSED).withDisabledTextColor(LabelWidget.BRIGHT_TEXT)
                .withPressedTextColor(LabelWidget.BRIGHT_TEXT).withTextShadow(automatic);
        auto.setActive(!automatic);
        auto.withTooltip(Component.translatable("tooltip.oritech.mutation_auto"));
        addComponent(auto);
    }

    private void addInventoryPanel() {
        addComponent(new SurfaceWidget(INVENTORY_X, INVENTORY_TOP, INVENTORY_WIDTH, HEIGHT - INVENTORY_TOP, OritechSurface.PANEL)
                .withZIndex(-5));
        addComponent(new LabelWidget(INVENTORY_X + 8, INVENTORY_TOP + 6, 160, Component.translatable("container.inventory"))
                .withDarkColor());
        for (var slot : menu.slots.subList(menu.inventory.size(), menu.slots.size()))
            addComponent(new ItemSlotWidget(slot.x, slot.y));
    }

    private void addOutputPreview() {
        // The lock survives an empty plant slot. Only show its ghost while the output is empty.
        preview = null;
        if (lastSelection.isEmpty()) return;

        var output = menu.slots.get(4);
        for (var holder : lastRecipes) {
            if (!holder.id().identifier().toString().equals(lastSelection)) continue;
            var result = holder.value().itemResults().getFirst().create();
            preview = new ItemWidget(output.x, output.y, result).withGhost(true);
            preview.setVisible(!output.hasItem());
            addComponent(preview);
            break;
        }
    }

    private void addConnector(int centerY) {
        addComponent(new SurfaceWidget(MACHINE_WIDTH - 4, centerY - 5, CARD_X - MACHINE_WIDTH + 8, 10,
                OritechSurface.PANEL_DARK).withZIndex(-6));
    }

    private void addMutations() {
        // Filter by plant alone so players can see which extras to supply.
        var options = lastRecipes.stream()
                .filter(holder -> holder.value().itemInputs().getFirst().test(lastPlant))
                .sorted(Comparator.comparingInt(holder -> holder.value().time())).toList();

        if (options.isEmpty()) {
            addConnector(PANEL_HEIGHT / 2);
            addComponent(new SurfaceWidget(CARD_X, 22, CARD_WIDTH, 66, OritechSurface.PANEL));
            addComponent(new LabelWidget(CARD_X + 9, 31, CARD_WIDTH - 18, Component.translatable("title.oritech.mutation_options"))
                    .withAlignment(LabelWidget.Alignment.CENTER).withDarkColor());
            addComponent(BoxWidget.filled(CARD_X + 9, 44, CARD_WIDTH - 18, 1, DIVIDER));

            var hint = Component.translatable(lastPlant.isEmpty() ? "title.oritech.insert_plant" : "title.oritech.no_mutations");
            addComponent(new LabelWidget(CARD_X + 12, 53, CARD_WIDTH - 24, 28, hint)
                    .withColor(DETAIL_TEXT).withWrap(true).withAlignment(LabelWidget.Alignment.CENTER));
            return;
        }

        // Center short lists. The fourth and subsequent datapack entries scroll into view.
        var contentHeight = options.size() * CARD_STEP - CARD_GAP;
        var top = Math.max(0, (PANEL_HEIGHT - contentHeight) / 2);
        for (int i = 0; i < Math.min(3, options.size()); i++)
            addConnector(top + i * CARD_STEP + CARD_HEIGHT / 2);

        // ScrollWidget reserves four pixels around its viewport for the scrollbar.
        cards = new ScrollWidget(CARD_X - 4, -4, CARD_WIDTH + 8, PANEL_HEIGHT + 8).withScrollSpeed(CARD_STEP);
        cards.withSurface(OritechSurface.NONE);
        for (int i = 0; i < options.size(); i++)
            cards.addChild(new MutationButton(top + i * CARD_STEP, options.get(i)));

        cards.setContentDimensions(CARD_WIDTH, contentHeight);
        addComponent(cards);
    }

    @Override
    protected void tickExtra() {
        if (preview != null) preview.setVisible(!menu.slots.get(4).hasItem());

        // A datapack reload replaces the recipe collection even when the plant stays the same.
        if (!ItemStack.isSameItemSameComponents(lastPlant, machine.inventory.getItem(0))
                || !machine.selectedMutation.equals(lastSelection) || machine.mutations() != lastRecipes)
            rebuildComponents();
    }

    private void select(String id) {
        ClientPacketDistributor.sendToServer(new ArboretumBlockEntity.SelectMutationPacket(menu.blockPos, id));
    }

    private class MutationButton extends ButtonWidget {
        private final ItemStack result;
        private final List<List<ItemStack>> extras;
        private final Component energy;

        MutationButton(int rowY, RecipeHolder<OritechRecipe> holder) {
            super(0, rowY, CARD_WIDTH, CARD_HEIGHT, Component.empty(), button -> select(holder.id().identifier().toString()));

            var recipe = holder.value();
            result = recipe.itemResults().getFirst().create();
            var cost = (long) recipe.time() * machine.getEnergyPerTick();
            energy = Component.translatable("tooltip.oritech.mutation_energy", TooltipHelper.getEnergyText(cost));

            // Skip the plant. Keep all alternatives for each extra so tag ingredients can cycle.
            extras = recipe.itemInputs().stream().skip(1)
                    .map(ingredient -> ingredient.items().map(item -> item.value().getDefaultInstance()).toList()).toList();

            withDisabledSurface(OritechSurface.PANEL_PRESSED);
            setActive(!holder.id().identifier().toString().equals(lastSelection));
        }

        @Override
        public boolean hasTooltip() {
            return true;
        }

        private ItemStack icon(List<ItemStack> choices) {
            return choices.get((int) ((menu.playerInventory.player.level().getGameTime() / 30) % choices.size()));
        }

        @Override
        public List<Component> getTooltip() {
            var tooltip = new ArrayList<Component>();
            tooltip.add(result.getHoverName());

            for (var choices : extras)
                if (!choices.isEmpty()) tooltip.add(icon(choices).getHoverName());

            tooltip.add(Component.translatable(isActive() ? "tooltip.oritech.mutation_select" : "title.oritech.mutation_locked"));
            return tooltip;
        }

        @Override
        protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.renderContent(graphics, mouseX, mouseY, delta);

            // The result is separated from the ingredient row and the right-aligned RF price.
            graphics.fill(x + 27, y + 5, x + 28, y + height - 5, 0x48000000);
            graphics.item(result, x + 6, y + 9);
            graphics.itemDecorations(font, result, x + 6, y + 9);

            // Scale long translated names to fit beside the result icon.
            var selected = !isActive();
            var name = result.getHoverName();
            var scale = Math.min(1f, (width - 40f) / font.width(name));
            graphics.pose().pushMatrix();
            graphics.pose().translate(x + 34, y + 5);
            graphics.pose().scale(scale, scale);
            graphics.text(font, name, 0, 0, selected ? LabelWidget.BRIGHT_TEXT : LabelWidget.DARK_TEXT, selected);
            graphics.pose().popMatrix();

            for (int i = 0; i < extras.size(); i++) {
                var choices = extras.get(i);
                if (choices.isEmpty()) continue;
                graphics.item(icon(choices), x + 33 + i * 18, y + 15);
            }

            int priceColor = selected ? LabelWidget.BRIGHT_TEXT : DETAIL_TEXT;
            graphics.text(font, energy, x + width - 8 - font.width(energy), y + 19, priceColor, selected);
        }
    }
}
