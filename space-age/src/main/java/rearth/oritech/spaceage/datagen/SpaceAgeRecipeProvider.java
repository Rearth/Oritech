package rearth.oritech.spaceage.datagen;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.TagContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.recipe.AlienTransformationRecipe;
import rearth.oritech.spaceage.recipe.BlockIngredient;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe.Effect;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe.Requirement;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceBalance;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class SpaceAgeRecipeProvider extends RecipeProvider {

    public SpaceAgeRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {

        super(registries, output);
    }

    private void cornSeedRecipe(SpaceAgeItems.CornItems corn, Item ingredient) {

        var baseSeed = corn == SpaceAgeItems.CORN_TALL ? Items.WHEAT_SEEDS : SpaceAgeItems.CORN_TALL.seeds().get();
        shapeless(RecipeCategory.MISC, corn.seeds()).requires(baseSeed).requires(ingredient)
                .unlockedBy("has_base_seed", has(baseSeed)).save(output);
    }

    @Override
    protected void buildRecipes() {

        transform("budding_amethyst", Blocks.AMETHYST_BLOCK, Blocks.BUDDING_AMETHYST);
        transform("crying_obsidian", Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN);
        transform("end_stone", Blocks.STONE, Blocks.END_STONE);
        transform("crystal_glass", Blocks.GLASS, SpaceAgeBlocks.CRYSTAL_GLASS.get());
        transform("diamond_ore", Blocks.COAL_BLOCK, Blocks.DIAMOND_ORE);
        for (var corn : SpaceAgeItems.CORN) {
            if (corn != SpaceAgeItems.CORN_ASTRAL)
                transform(corn.block().getId().getPath(), corn.block().get(), SpaceAgeBlocks.CORN_ASTRAL.get());
        }

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.STABLE_FARMLAND, 4)
                .pattern("dbd").pattern("cfc").pattern("dbd")
                .define('d', Blocks.DIRT).define('b', ItemContent.BIOMASS)
                .define('c', Items.COPPER_INGOT).define('f', Items.BONE_MEAL)
                .unlockedBy("has_biomass", has(ItemContent.BIOMASS)).save(output);

        cornSeedRecipe(SpaceAgeItems.CORN_TALL, Items.WHEAT_SEEDS);
        cornSeedRecipe(SpaceAgeItems.CORN_RED, Items.BEETROOT_SEEDS);
        cornSeedRecipe(SpaceAgeItems.CORN_GOLDEN, Items.GOLD_NUGGET);
        cornSeedRecipe(SpaceAgeItems.CORN_ASTRAL, Items.AMETHYST_SHARD);

        // Same layout as the Oritech placer and destroyer, built around a placer.
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROBOT_ARM)
                .pattern("psp").pattern("mcm").pattern("bbb")
                .define('p', ItemContent.PROCESSING_UNIT).define('s', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .define('m', ItemContent.MOTOR).define('c', BlockContent.PLACER).define('b', TagContent.PLATING_BLOCKS)
                .unlockedBy("has_placer", has(BlockContent.PLACER)).save(output);
        // Redstone keeps this apart from the mission card, which otherwise shares the layout.
        shaped(RecipeCategory.MISC, SpaceAgeItems.ACTION_CARD)
                .pattern("pp").pattern("rc").define('p', Items.PAPER).define('r', Items.REDSTONE)
                .define('c', ItemContent.PROCESSING_UNIT).unlockedBy("has_robot_arm", has(SpaceAgeBlocks.ROBOT_ARM)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeItems.DRONE_VEHICLE)
                .pattern("mpm").pattern("sfs")
                .define('m', ItemContent.MOTOR).define('p', ItemContent.PROCESSING_UNIT)
                .define('s', ItemContent.STEEL_INGOT).define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_motor", has(ItemContent.MOTOR)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.VACUUM_CRAFTER)
                .pattern("sps").pattern("aca").pattern("sbs")
                .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .define('a', ItemContent.ENERGITE_INGOT).define('c', BlockContent.ASSEMBLER).define('b', ItemContent.ADVANCED_BATTERY)
                .unlockedBy("has_energite", has(ItemContent.ENERGITE_INGOT)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR)
                .pattern("dcd").pattern("bvb").pattern("dcd")
                .define('d', BlockContent.DURATIUM).define('c', SpaceAgeBlocks.CARGO)
                .define('b', ItemContent.ADVANCED_BATTERY).define('v', SpaceAgeBlocks.VACUUM_CRAFTER)
                .unlockedBy("has_vacuum_crafter", has(SpaceAgeBlocks.VACUUM_CRAFTER)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ELITE_BOOSTER_ROCKET)
                .pattern("sms").pattern("ptp").pattern("sts")
                .define('s', ItemContent.STEEL_INGOT).define('m', ItemContent.MOTOR)
                .define('p', BlockContent.ENERGY_PIPE).define('t', SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)
                .unlockedBy("has_basic_booster_rocket", has(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.BEAM_APERTURE)
                .pattern("IGI").pattern("GCG").pattern("IGI")
                .define('I', Items.IRON_INGOT)
                .define('G', Items.GLASS)
                .define('C', Items.COMPARATOR)
                .unlockedBy("has_glass", has(Items.GLASS)).save(output);
        shaped(RecipeCategory.BUILDING_BLOCKS, SpaceAgeBlocks.CRYSTAL_GLASS, 4)
                .pattern("GAG").pattern("ADA").pattern("GAG")
                .define('G', BlockContent.INDUSTRIAL_GLASS)
                .define('A', Items.AMETHYST_SHARD)
                .define('D', Items.DIAMOND)
                .unlockedBy("has_industrial_glass", has(BlockContent.INDUSTRIAL_GLASS)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.CARGO)
                .pattern("sis").pattern("s s").pattern("sis").define('s', ItemContent.STEEL_INGOT).define('i', Items.IRON_INGOT)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT)).save(output);
        blockRecipe("duratium", BlockContent.STEEL.get(), Blocks.DIAMOND_BLOCK, BlockContent.DURATIUM.get(), 1500);
        blockRecipe("energite", Blocks.REDSTONE_BLOCK, Blocks.END_STONE, BlockContent.ENERGITE.get(), 3000);
        payloadRecipe("rain", Effect.RAIN, Blocks.PACKED_ICE, Blocks.CALCITE, 0);
        payloadRecipe("thunder", Effect.THUNDER, Blocks.PACKED_ICE, Blocks.COPPER_BLOCK, 10);
        payloadRecipe("clear", Effect.CLEAR, Blocks.SPONGE, Blocks.MAGMA_BLOCK, 0);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.NAVIGATION_COMPUTER)
                .pattern("sss").pattern("pcp").pattern("sss")
                .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.PROCESSING_UNIT)
                .define('c', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .unlockedBy("has_processor", has(ItemContent.PROCESSING_UNIT)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.PARACHUTE)
                .pattern("www").pattern("t t").pattern("sis")
                .define('w', Items.WHITE_WOOL).define('t', Items.STRING)
                .define('s', ItemContent.STEEL_INGOT).define('i', Items.IRON_INGOT)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROCKET_COUPLING)
                .pattern("sis").pattern("pmp").pattern("sis")
                .define('s', ItemContent.STEEL_INGOT).define('i', Items.IRON_INGOT)
                .define('p', Items.PISTON).define('m', ItemContent.MOTOR)
                .unlockedBy("has_motor", has(ItemContent.MOTOR)).save(output);
        for (var block : List.of(SpaceAgeBlocks.MISSION_CONTROL, SpaceAgeBlocks.SPACE_SCANNER, SpaceAgeBlocks.ANTENNA)) {
            shaped(RecipeCategory.MISC, block)
                    .pattern("sss").pattern("pcp").pattern("sfs")
                    .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.PROCESSING_UNIT)
                    .define('c', block == SpaceAgeBlocks.ANTENNA ? Items.COPPER_INGOT : Items.ENDER_PEARL)
                    .define('f', BlockContent.MACHINE_FRAME)
                    .unlockedBy("has_processor", has(ItemContent.PROCESSING_UNIT)).save(output);
        }
        shaped(RecipeCategory.BUILDING_BLOCKS, SpaceAgeBlocks.HOLO_SCREEN, 8)
                .pattern("ggg").pattern("rar").pattern("sss")
                .define('g', Items.TINTED_GLASS).define('r', Items.REDSTONE).define('a', Items.AMETHYST_SHARD)
                .define('s', ItemContent.STEEL_INGOT).unlockedBy("has_amethyst", has(Items.AMETHYST_SHARD)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.HOLO_CONTROLLER)
                .pattern("aga").pattern("pcp").pattern("sfs")
                .define('a', Items.AMETHYST_SHARD).define('g', Items.GLASS).define('p', ItemContent.PROCESSING_UNIT)
                .define('c', Items.COMPARATOR).define('s', ItemContent.STEEL_INGOT).define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_mission_control", has(SpaceAgeBlocks.MISSION_CONTROL)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.LAUNCH_RAMP)
                .pattern("sms").pattern("rpr").pattern("sfs")
                .define('s', ItemContent.STEEL_INGOT).define('m', BlockContent.ACCELERATOR_MOTOR)
                .define('r', BlockContent.ACCELERATOR_RING).define('p', SpaceAgeBlocks.ROCKET_PAD)
                .define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_accelerator", has(BlockContent.ACCELERATOR_RING)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeItems.MISSION_CARD)
                .pattern("pp").pattern("sc").define('p', Items.PAPER).define('s', ItemContent.STEEL_INGOT)
                .define('c', ItemContent.PROCESSING_UNIT).unlockedBy("has_processor", has(ItemContent.PROCESSING_UNIT)).save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROCKET_ASSEMBLER)
                .pattern("sas")
                .pattern("mcm")
                .pattern("sfs")
                .define('s', ItemContent.STEEL_INGOT)
                .define('a', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .define('m', ItemContent.MOTOR)
                .define('c', BlockContent.ASSEMBLER)
                .define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_assembler", has(BlockContent.ASSEMBLER))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROCKET_PAD, 4)
                .pattern("sss")
                .pattern("ipi")
                .define('s', ItemContent.STEEL_INGOT)
                .define('i', Items.IRON_BLOCK)
                .define('p', BlockContent.IRON_PLATING)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)
                .pattern("sms")
                .pattern("pep")
                .pattern(" s ")
                .define('s', ItemContent.STEEL_INGOT)
                .define('m', ItemContent.MOTOR)
                .define('p', BlockContent.ENERGY_PIPE)
                .define('e', ItemContent.ADVANCED_BATTERY)
                .unlockedBy("has_motor", has(ItemContent.MOTOR))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ASTEROID_ANCHOR)
                .pattern("sis")
                .pattern("ama")
                .pattern("sis")
                .define('s', ItemContent.STEEL_INGOT)
                .define('i', Items.IRON_BLOCK)
                .define('a', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .define('m', ItemContent.MOTOR)
                .unlockedBy("has_advanced_computing_engine", has(ItemContent.ADVANCED_COMPUTING_ENGINE))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ION_BOOSTER_ROCKET)
                .pattern("ded")
                .pattern("ete")
                .pattern("ded")
                .define('d', ItemContent.DURATIUM_INGOT)
                .define('e', ItemContent.ENERGITE_INGOT)
                .define('t', SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)
                .unlockedBy("has_basic_booster_rocket", has(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET))
                .save(output);
    }

    private void transform(String name, Block input, Block result) {

        output.accept(ResourceKey.create(Registries.RECIPE, OritechSpaceAge.id("alien_transformation/" + name)),
                new AlienTransformationRecipe(BlockIngredient.of(input), result, 100, 0, 1), null);
    }

    private void payloadRecipe(String name, Effect effect, Block first, Block second, int priority) {

        output.accept(ResourceKey.create(Registries.RECIPE, OritechSpaceAge.id("rocket_payload/" + name)),
                new RocketPayloadRecipe(List.of(new Requirement(BlockIngredient.of(first), 1), new Requirement(BlockIngredient.of(second), 1)),
                        effect, SpaceBalance.DAY / 2, SpaceBalance.ATMOSPHERE_HEIGHT / 2, priority), null);
    }

    private void blockRecipe(String name, Block first, Block second, Block result, int ticks) {

        output.accept(ResourceKey.create(Registries.RECIPE,
                OritechSpaceAge.id("vacuum/" + name)), new VacuumRecipe(
                BlockIngredient.of(first), BlockIngredient.of(second), result.defaultBlockState(), ticks, 4000), null);
    }

    public static class Runner extends RecipeProvider.Runner {

        public Runner(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {

            super(output, registries);
        }

        @Override
        protected RecipeProvider createRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {

            return new SpaceAgeRecipeProvider(registries, output);
        }

        @Override
        public String getName() {

            return "Oritech: Space Age Recipes";
        }
    }
}
