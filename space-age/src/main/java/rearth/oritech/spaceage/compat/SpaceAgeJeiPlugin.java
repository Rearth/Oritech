package rearth.oritech.spaceage.compat;

import rearth.oritech.spaceage.simulation.service.PhysicalCrafting;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.AbstractRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeHolderType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.client.event.RecipesReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.client.SpaceAgeClientRecipes;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.recipe.AlienTransformationRecipe;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe;
import rearth.oritech.spaceage.recipe.VacuumRecipe;

import java.util.Collection;
import java.util.List;

/**
 * Discovered by JEI only; common initialization never references this class.
 */
@JeiPlugin
public final class SpaceAgeJeiPlugin implements IModPlugin {

    public static final IRecipeHolderType<VacuumRecipe> TYPE = IRecipeHolderType.create(OritechSpaceAge.id("vacuum_crafting"));
    public static final IRecipeHolderType<RocketPayloadRecipe> PAYLOAD_TYPE = IRecipeHolderType.create(OritechSpaceAge.id("rocket_payload"));
    public static final IRecipeHolderType<AlienTransformationRecipe> TRANSFORMATION_TYPE =
            IRecipeHolderType.create(OritechSpaceAge.id("alien_transformation"));
    private IJeiRuntime runtime;
    private List<RecipeHolder<VacuumRecipe>> shown = List.of();
    private List<RecipeHolder<RocketPayloadRecipe>> shownPayloads = List.of();
    private List<RecipeHolder<AlienTransformationRecipe>> shownTransformations = List.of();

    public SpaceAgeJeiPlugin() {

        NeoForge.EVENT_BUS.addListener((RecipesReceivedEvent event) -> {
            if (runtime == null) return;
            shown = replace(TYPE, shown, SpaceAgeClientRecipes.vacuum());
            shownPayloads = replace(PAYLOAD_TYPE, shownPayloads, SpaceAgeClientRecipes.payloads());
            shownTransformations = replace(TRANSFORMATION_TYPE, shownTransformations, SpaceAgeClientRecipes.transformations());
        });
    }

    private <T extends Recipe<?>> List<RecipeHolder<T>> replace(IRecipeHolderType<T> type, List<RecipeHolder<T>> old,
                                                                Collection<RecipeHolder<T>> received) {

        var manager = runtime.getRecipeManager();
        var recipes = List.copyOf(received);
        manager.hideRecipes(type, old);
        manager.addRecipes(type, recipes);
        manager.unhideRecipes(type, recipes);
        return recipes;
    }

    @Override
    public Identifier getPluginUid() {

        return OritechSpaceAge.id("jei");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {

        var gui = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(new Category(gui), new PayloadCategory(gui), new TransformationCategory(gui));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {

        shown = List.copyOf(SpaceAgeClientRecipes.vacuum());
        registration.addRecipes(TYPE, shown);
        shownPayloads = List.copyOf(SpaceAgeClientRecipes.payloads());
        registration.addRecipes(PAYLOAD_TYPE, shownPayloads);
        shownTransformations = List.copyOf(SpaceAgeClientRecipes.transformations());
        registration.addRecipes(TRANSFORMATION_TYPE, shownTransformations);
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {

        registration.addCraftingStation(TYPE, SpaceAgeBlocks.VACUUM_CRAFTER.get());
        registration.addCraftingStation(TYPE, SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get());
        registration.addCraftingStation(PAYLOAD_TYPE, SpaceAgeBlocks.ROCKET_ASSEMBLER.get());
        registration.addCraftingStation(PAYLOAD_TYPE, SpaceAgeBlocks.LAUNCH_RAMP.get());
        registration.addCraftingStation(TRANSFORMATION_TYPE, SpaceAgeItems.ALIEN_DEITY_SPAWN_EGG.get());
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {

        this.runtime = runtime;
    }

    @Override
    public void onRuntimeUnavailable() {

        runtime = null;
        shown = List.of();
        shownPayloads = List.of();
        shownTransformations = List.of();
    }

    private static final class TransformationCategory extends AbstractRecipeCategory<RecipeHolder<AlienTransformationRecipe>> {

        TransformationCategory(IGuiHelper gui) {

            super(TRANSFORMATION_TYPE, Component.translatable("jei.oritech_space_age.alien_transformation"),
                    gui.createDrawableItemLike(SpaceAgeItems.ALIEN_DEITY_SPAWN_EGG), 170, 92);
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<AlienTransformationRecipe> holder, IFocusGroup focuses) {

            var recipe = holder.value();
            builder.addInputSlot(40, 4).addItemStacks(recipe.input().display()).setStandardSlotBackground();

            // Crops have no block item besides their seeds. Show the harvest, but find the recipe from both.
            var output = builder.addOutputSlot(112, 4).setOutputSlotBackground();
            var corn = ItemContent.CORN.stream().filter(items -> items.block().get() == recipe.result()).findFirst();
            if (corn.isPresent()) {
                output.add(corn.get().ear());
                builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).add(corn.get().seeds());
            } else output.add(recipe.result());
        }

        @Override
        public void createRecipeExtras(IRecipeExtrasBuilder builder, RecipeHolder<AlienTransformationRecipe> holder, IFocusGroup focuses) {

            var recipe = holder.value();
            builder.addAnimatedRecipeArrow(recipe.duration()).setPosition(73, 4);

            var crop = ItemContent.CORN.stream().anyMatch(items -> items.block().get() == recipe.result());
            builder.addText(Component.translatable(crop ? "jei.oritech_space_age.transformation_crop"
                    : "jei.oritech_space_age.transformation_instructions"), 170, 40).setPosition(0, 28);

            var details = Component.translatable("jei.oritech_space_age.transformation_time", recipe.duration() / 20f);
            if (recipe.chance() < 1)
                details.append(Component.translatable("jei.oritech_space_age.transformation_chance", Math.round(recipe.chance() * 100)));
            if (recipe.minimumFriendliness() > 0)
                details.append(Component.translatable("jei.oritech_space_age.transformation_trust", recipe.minimumFriendliness()));
            builder.addText(details, 170, 20).setPosition(0, 70);
        }
    }

    private static final class PayloadCategory extends AbstractRecipeCategory<RecipeHolder<RocketPayloadRecipe>> {

        PayloadCategory(IGuiHelper gui) {

            super(PAYLOAD_TYPE, Component.translatable("jei.oritech_space_age.rocket_payload"),
                    gui.createDrawableItemLike(SpaceAgeBlocks.ROCKET_ASSEMBLER), 180, 145);
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<RocketPayloadRecipe> holder, IFocusGroup focuses) {

            var ingredients = holder.value().ingredients();
            for (int index = 0; index < ingredients.size(); index++)
                builder.addInputSlot(10 + index % 6 * 28, 20 + index / 6 * 22)
                        .addItemStacks(ingredients.get(index).display()).setStandardSlotBackground();
        }

        @Override
        public void createRecipeExtras(IRecipeExtrasBuilder builder, RecipeHolder<RocketPayloadRecipe> holder, IFocusGroup focuses) {

            var recipe = holder.value();
            var detailsY = 24 + ((recipe.ingredients().size() + 5) / 6) * 22;
            builder.addText(Component.translatable("jei.oritech_space_age.payload_result",
                    Component.translatable("jei.oritech_space_age.payload_effect." + recipe.effect().getSerializedName()),
                    recipe.durationTicks() / 20), 180, 12).setPosition(0, 0);
            builder.addText(Component.translatable("jei.oritech_space_age.payload_altitude", (int) recipe.maxAltitude()),
                    180, 30).setPosition(0, detailsY);
            builder.addText(Component.translatable("jei.oritech_space_age.payload_instructions"),
                    180, 48).setPosition(0, detailsY + 32);
        }
    }

    private static final class Category extends AbstractRecipeCategory<RecipeHolder<VacuumRecipe>> {

        Category(IGuiHelper gui) {

            super(TYPE, Component.translatable("screen.oritech_space_age.vacuum.category"), gui.createDrawableItemLike(SpaceAgeBlocks.VACUUM_CRAFTER), 170, 82);
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<VacuumRecipe> holder, IFocusGroup focuses) {

            var recipe = holder.value();
            builder.addInputSlot(14, 20).addItemStacks(recipe.first().display()).setStandardSlotBackground();
            builder.addInputSlot(42, 20).addItemStacks(recipe.second().display()).setStandardSlotBackground();
            builder.addOutputSlot(132, 20).add(recipe.result()).setOutputSlotBackground();
        }

        @Override
        public void createRecipeExtras(IRecipeExtrasBuilder builder, RecipeHolder<VacuumRecipe> holder, IFocusGroup focuses) {

            var recipe = holder.value();
            builder.addAnimatedRecipeArrow(recipe.ticks()).setPosition(83, 20);
            builder.addText(Component.translatable("screen.oritech_space_age.vacuum.zero_g"), 170, 12).setPosition(0, 0);
            builder.addText(Component.translatable("screen.oritech_space_age.vacuum.basic_time",
                    recipe.ticks() / 20f, recipe.rfPerTick()), 170, 12).setPosition(0, 49);
            builder.addText(Component.translatable("screen.oritech_space_age.vacuum.industrial_time",
                    PhysicalCrafting.industrialTicks(recipe.ticks()) / 20f, PhysicalCrafting.INDUSTRIAL_RF), 170, 12).setPosition(0, 65);
        }
    }
}
