package rearth.oritech.spaceage.recipe;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.init.SpaceAgeRecipes;

public record AlienTransformationRecipe(BlockIngredient input, Block result, int duration, int minimumFriendliness,
                                        float chance) implements Recipe<AlienTransformationRecipe.Input> {

    public static final MapCodec<AlienTransformationRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BlockIngredient.CODEC.fieldOf("input").forGetter(AlienTransformationRecipe::input),
            BuiltInRegistries.BLOCK.byNameCodec().fieldOf("result").forGetter(AlienTransformationRecipe::result),
            Codec.INT.optionalFieldOf("duration", 100).forGetter(AlienTransformationRecipe::duration),
            Codec.INT.optionalFieldOf("minimum_friendliness", 0).forGetter(AlienTransformationRecipe::minimumFriendliness),
            Codec.FLOAT.optionalFieldOf("chance", 1f).forGetter(AlienTransformationRecipe::chance)
    ).apply(i, AlienTransformationRecipe::new));

    public static RecipeSerializer<AlienTransformationRecipe> serializer() {

        return new RecipeSerializer<>(CODEC, ByteBufCodecs.fromCodecWithRegistries(CODEC.codec()));
    }

    @Override
    public boolean matches(Input target, Level level) {

        return target.friendliness >= minimumFriendliness && input.test(target.state);
    }

    @Override
    public ItemStack assemble(Input input) {

        return new ItemStack(result);
    }

    @Override
    public boolean isSpecial() {

        return true;
    }

    @Override
    public boolean showNotification() {

        return false;
    }

    @Override
    public String group() {

        return "";
    }

    @Override
    public PlacementInfo placementInfo() {

        return PlacementInfo.NOT_PLACEABLE;
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {

        return RecipeBookCategories.CRAFTING_MISC;
    }

    @Override
    public RecipeType<AlienTransformationRecipe> getType() {

        return SpaceAgeRecipes.ALIEN_TRANSFORMATION.get();
    }

    @Override
    public RecipeSerializer<AlienTransformationRecipe> getSerializer() {

        return SpaceAgeRecipes.ALIEN_SERIALIZER.get();
    }

    public record Input(BlockState state, int friendliness) implements RecipeInput {

        @Override
        public int size() {

            return 1;
        }

        @Override
        public ItemStack getItem(int index) {

            return new ItemStack(state.getBlock());
        }
    }
}
