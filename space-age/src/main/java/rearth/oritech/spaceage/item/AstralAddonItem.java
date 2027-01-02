package rearth.oritech.spaceage.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;

import java.util.function.Consumer;

/**
 * Shows the addon's bonuses like Oritech's own addon items.
 */
public final class AstralAddonItem extends BlockItem {

    private final AstralAddonBlock addon;

    public AstralAddonItem(AstralAddonBlock addon, Properties properties) {

        super(addon, properties);
        this.addon = addon;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {

        super.appendHoverText(stack, context, display, lines, flag);
        addon.addToTooltip(context, lines, flag, stack);
    }
}
