package rearth.oritech.init.compat.jei;

import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.AbstractRecipeCategory;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import rearth.oritech.Oritech;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.datamap.DataMapContent;

import java.util.Comparator;
import java.util.List;

final class OritechJeiAcceleratorModerator extends AbstractRecipeCategory<OritechJeiAcceleratorModerator.Moderator> {

    record Moderator(Block block, int boost) {}

    static List<Moderator> recipes() {
        var blocks = BuiltInRegistries.BLOCK;
        return blocks.getDataMap(DataMapContent.ACCELERATOR_MODERATOR).entrySet().stream()
                .map(entry -> new Moderator(blocks.getValueOrThrow(entry.getKey()), entry.getValue()))
                .filter(recipe -> recipe.block().asItem() != Items.AIR)
                .sorted(Comparator.comparingInt(Moderator::boost))
                .toList();
    }

    OritechJeiAcceleratorModerator(IGuiHelper guiHelper) {
        super(OritechJeiRecipeTypes.ACCELERATOR_MODERATOR,
                Component.translatable("emi.category.oritech.accelerator_moderator"),
                guiHelper.createDrawableItemLike(BlockContent.ACCELERATOR_MOTOR.get()), 160, 44);
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Moderator recipe, IFocusGroup focuses) {
        builder.addInputSlot(5, 5).add(BlockContent.ACCELERATOR_MOTOR.get()).setStandardSlotBackground();
        builder.addInputSlot(5, 23).add(recipe.block()).setStandardSlotBackground();
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, Moderator recipe, IFocusGroup focuses) {
        builder.addText(Component.translatable("emi.description.oritech.motor_boost", recipe.boost()), 130, 10)
                .setPosition(28, 8);
        builder.addText(Component.translatable("emi.description.oritech.motor_energy", recipe.boost()), 130, 10)
                .setPosition(28, 26);
    }

    @Override
    public Identifier getIdentifier(Moderator recipe) {
        var id = BuiltInRegistries.BLOCK.getKey(recipe.block());
        return Oritech.id("accelerator_moderator/" + id.getNamespace() + "/" + id.getPath());
    }
}
