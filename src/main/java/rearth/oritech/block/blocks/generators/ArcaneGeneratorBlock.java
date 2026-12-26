package rearth.oritech.block.blocks.generators;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.NotNull;
import rearth.oritech.block.base.block.MultiblockMachine;
import rearth.oritech.block.entity.generators.ArcaneGeneratorEntity;

import java.util.function.Consumer;

public class ArcaneGeneratorBlock extends MultiblockMachine {

    public ArcaneGeneratorBlock(Properties settings) {
        super(settings);
    }

    @Override
    public @NotNull Class<? extends BlockEntity> getBlockEntityType() {
        return ArcaneGeneratorEntity.class;
    }

    @Override
    public void addToTooltip(Item.TooltipContext tooltipContext, Consumer<Component> consumer, TooltipFlag tooltipFlag, DataComponentGetter dataComponentGetter) {

        consumer.accept(Component.translatable("tooltip.oritech.arcane_generator").withStyle(ChatFormatting.GRAY));
        super.addToTooltip(tooltipContext, consumer, tooltipFlag, dataComponentGetter);
    }
}
