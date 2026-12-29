package rearth.oritech.init.recipes;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.Oritech;

import java.util.Collection;
import java.util.function.Function;
import java.util.function.Supplier;

import static java.util.Objects.requireNonNull;

public class RecipeContent {

    public static final DeferredRegister<RecipeType<?>> RECIPE_TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, Oritech.MOD_ID);
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Oritech.MOD_ID);

    public static final Supplier<RecipeType<OritechRecipe>> PULVERIZER = CreateRecipeType("pulverizer");
    public static final Supplier<RecipeType<OritechRecipe>> FRAGMENT_FORGE = CreateRecipeType("fragment_forge");
    public static final Supplier<RecipeType<OritechRecipe>> ASSEMBLER = CreateRecipeType("assembler");
    public static final Supplier<RecipeType<OritechRecipe>> ARBORETUM = CreateRecipeType("arboretum", OritechRecipe::CreateArboretumSerializer);
    public static final Supplier<RecipeType<OritechRecipe>> REFINERY = CreateRecipeType("refinery");
    public static final Supplier<RecipeType<OritechRecipe>> FOUNDRY = CreateRecipeType("foundry");
    public static final Supplier<RecipeType<OritechRecipe>> CENTRIFUGE = CreateRecipeType("centrifuge");
    public static final Supplier<RecipeType<OritechRecipe>> CENTRIFUGE_FLUID = CreateRecipeType("centrifuge_fluid");
    public static final Supplier<RecipeType<OritechRecipe>> SQUEEZING = CreateRecipeType("squeezing", OritechRecipe::CreateSqueezingSerializer);
    public static final Supplier<RecipeType<OritechRecipe>> ATOMIC_FORGE = CreateRecipeType("atomic_forge");
    public static final Supplier<RecipeType<OritechRecipe>> BIO_GENERATOR = CreateRecipeType("bio_generator");
    public static final Supplier<RecipeType<OritechRecipe>> FUEL_GENERATOR = CreateRecipeType("fuel_generator");
    public static final Supplier<RecipeType<OritechRecipe>> LAVA_GENERATOR = CreateRecipeType("lava_generator");
    public static final Supplier<RecipeType<OritechRecipe>> STEAM_ENGINE = CreateRecipeType("steam_engine");
    public static final Supplier<RecipeType<OritechRecipe>> BEDROCK_EXTRACTOR = CreateRecipeType("bedrock_extractor");
    public static final Supplier<RecipeType<OritechRecipe>> PARTICLE_COLLISION = CreateRecipeType("particle_collision");
    public static final Supplier<RecipeType<OritechRecipe>> INDUSTRIAL_CHILLER = CreateRecipeType("industrial_chiller");
    public static final Supplier<RecipeType<OritechRecipe>> REACTOR = CreateRecipeType("reactor");
    public static final Supplier<RecipeType<OritechRecipe>> LASER = CreateRecipeType("laser");
    public static final Supplier<RecipeType<OritechRecipe>> HYDRAULIC_PRESS_ADAPTER = CreateRecipeType("hydraulic_press_adapter");
    public static final Supplier<RecipeType<OritechRecipe>> FURNACE_ADAPTER = CreateRecipeType("furnace_adapter");

    // Client levels don't expose full recipes. Machine screens and JEI share the latest server snapshot.
    private static volatile RecipeMap clientRecipes = RecipeMap.EMPTY;

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        for (var entry : RECIPE_TYPES.getEntries()) {
            var type = entry.get();

            // These machines adapt other recipes at runtime.
            if (type == HYDRAULIC_PRESS_ADAPTER.get() || type == FURNACE_ADAPTER.get()) continue;

            event.sendRecipes(type);
        }
    }

    public static void setClientRecipes(RecipeMap recipes) {
        clientRecipes = recipes;
    }

    public static Collection<RecipeHolder<OritechRecipe>> getClientRecipes(RecipeType<OritechRecipe> type) {
        return clientRecipes.byType(type);
    }

    private static Supplier<RecipeType<OritechRecipe>> CreateRecipeType(String path) {
        return CreateRecipeType(path, OritechRecipe::CreateSerializerForType);
    }

    private static Supplier<RecipeType<OritechRecipe>> CreateRecipeType(String path, Function<RecipeType<OritechRecipe>, RecipeSerializer<OritechRecipe>> serializer) {
        DeferredHolder<RecipeType<?>, RecipeType<OritechRecipe>> type = RECIPE_TYPES.register(path, () -> recipeType(path));
        RECIPE_SERIALIZERS.register(path, () -> serializer.apply(type.get()));
        return type;
    }

    @SuppressWarnings("unchecked")
    public static RecipeSerializer<OritechRecipe> GetSerializerByType(RecipeType<OritechRecipe> type) {
        var id = requireNonNull(BuiltInRegistries.RECIPE_TYPE.getKey(type));
        var serializer = BuiltInRegistries.RECIPE_SERIALIZER.get(id)
                .orElseThrow(() -> new IllegalStateException("No recipe serializer registered for " + id));
        return (RecipeSerializer<OritechRecipe>) serializer.value();
    }

    private static <T extends Recipe<?>> RecipeType<T> recipeType(String path) {
        return new RecipeType<>() {
            @Override
            public String toString() {
                return Oritech.id(path).toString();
            }
        };
    }

}
