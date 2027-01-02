package rearth.oritech.spaceage.datagen;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.SmithingTransformRecipeBuilder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import rearth.oritech.datagen.builders.AssemblerRecipeBuilder;
import rearth.oritech.datagen.builders.AtomicForgeRecipeBuilder;
import rearth.oritech.datagen.builders.FragmentForgeRecipeBuilder;
import rearth.oritech.datagen.builders.PulverizerRecipeBuilder;
import rearth.oritech.datagen.builders.RefineryRecipeBuilder;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.TagContent;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.item.AstralArmorItem;
import rearth.oritech.spaceage.recipe.AlienTransformationRecipe;
import rearth.oritech.spaceage.recipe.BlockIngredient;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe.Effect;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe.Requirement;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceBalance;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class SpaceAgeRecipeProvider extends RecipeProvider {

    public SpaceAgeRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {

        super(registries, output);
    }

    @Override
    protected void buildRecipes() {

        addAlienTransformations();
        addPayloads();
        addSpaceHardware();
        addDisplayBlocks();
        addLunarProcessing();
        addLunarBuildingBlocks();
        addVoidProcessing();
        addSpaceAgriculture();
        addCrystalProcessing();
        addVacuumRecipes();
        addEndgame();
    }

    private void addAlienTransformations() {

        transform("budding_amethyst", Blocks.AMETHYST_BLOCK, Blocks.BUDDING_AMETHYST);
        transform("crying_obsidian", Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN);
        transform("end_stone", Blocks.STONE, Blocks.END_STONE);
        transform("crystal_glass", Blocks.GLASS, SpaceAgeBlocks.CRYSTAL_GLASS.get());
        transform("diamond_ore", Blocks.COAL_BLOCK, Blocks.DIAMOND_ORE);
        for (var corn : ItemContent.CORN) {
            if (corn != ItemContent.CORN_ASTRAL)
                transform(corn.block().getId().getPath(), corn.block().get(), BlockContent.CORN_ASTRAL.get());
        }
    }

    private void addPayloads() {

        payloadRecipe("rain", Effect.RAIN, Blocks.PACKED_ICE, Blocks.CALCITE, 0);
        payloadRecipe("thunder", Effect.THUNDER, Blocks.PACKED_ICE, Blocks.COPPER_BLOCK, 10);
        payloadRecipe("clear", Effect.CLEAR, Blocks.SPONGE, Blocks.MAGMA_BLOCK, 0);
    }

    private void addSpaceHardware() {

        // Same layout as the Oritech placer and destroyer, built around a placer.
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROBOT_ARM)
                .pattern("psp").pattern("mcm").pattern("bbb")
                .define('p', ItemContent.PROCESSING_UNIT).define('s', ItemContent.ADVANCED_COMPUTING_ENGINE)
                .define('m', ItemContent.MOTOR).define('c', BlockContent.PLACER).define('b', TagContent.PLATING_BLOCKS)
                .unlockedBy("has_placer", has(BlockContent.PLACER)).save(output);
        // The robot arm unlocks the recipe so players discover restraint before risking a drain.
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.DEITY_SIPHON)
                .pattern("aha").pattern("mtm").pattern("dfd")
                .define('a', SpaceAgeBlocks.ASTRAL_FIBRE).define('h', ItemContent.HEISENBERG_COMPENSATOR)
                .define('m', ItemContent.MOTOR).define('t', BlockContent.PORTABLE_TANK)
                .define('d', ItemContent.DURATIUM_INGOT).define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_robot_arm", has(SpaceAgeBlocks.ROBOT_ARM)).save(output);
        // Redstone keeps this apart from the mission card, which otherwise shares the layout.
        shaped(RecipeCategory.MISC, SpaceAgeItems.ACTION_CARD)
                .pattern("pp").pattern("rc").define('p', Items.PAPER).define('r', Items.REDSTONE)
                .define('c', ItemContent.PROCESSING_UNIT).unlockedBy("has_robot_arm", has(SpaceAgeBlocks.ROBOT_ARM)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.VACUUM_CRAFTER)
                .pattern("sps").pattern("aca").pattern("sbs")
                .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.FLUX_GATE)
                .define('a', ItemContent.ADAMANT_INGOT).define('c', BlockContent.ASSEMBLER).define('b', ItemContent.BASIC_BATTERY)
                .unlockedBy("has_flux_gate", has(ItemContent.FLUX_GATE)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR)
                .pattern("dcd").pattern("bvb").pattern("dcd")
                .define('d', BlockContent.DURATIUM).define('c', SpaceAgeBlocks.CARGO)
                .define('b', ItemContent.ADVANCED_BATTERY).define('v', SpaceAgeBlocks.VACUUM_CRAFTER)
                .unlockedBy("has_vacuum_crafter", has(SpaceAgeBlocks.VACUUM_CRAFTER)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ELITE_BOOSTER_ROCKET)
                .pattern("sms").pattern("ptp").pattern("sts")
                .define('s', ItemContent.STEEL_INGOT).define('m', ItemContent.MOTOR)
                .define('p', ItemContent.ENERGITE_INGOT).define('t', SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)
                .unlockedBy("has_basic_booster_rocket", has(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.BEAM_APERTURE)
                .pattern("IGI").pattern("GCG").pattern("IGI")
                .define('I', Items.IRON_INGOT)
                .define('G', Items.GLASS)
                .define('C', Items.COMPARATOR)
                .unlockedBy("has_glass", has(Items.GLASS)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.CARGO)
                .pattern("sis").pattern("s s").pattern("sis").define('s', ItemContent.STEEL_INGOT).define('i', Items.IRON_INGOT)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT)).save(output);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.NAVIGATION_COMPUTER)
                .pattern("sss").pattern("pcp").pattern("sss")
                .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.PROCESSING_UNIT)
                .define('c', ItemContent.FLUX_GATE)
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
                    .define('c', block == SpaceAgeBlocks.ANTENNA ? Items.COPPER_INGOT
                            : block == SpaceAgeBlocks.SPACE_SCANNER ? Items.SPYGLASS : Items.ENDER_PEARL)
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
                .define('a', ItemContent.FLUX_GATE)
                .define('m', ItemContent.MOTOR)
                .define('c', BlockContent.ASSEMBLER)
                .define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_assembler", has(BlockContent.ASSEMBLER))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ROCKET_PAD, 4)
                .pattern("sss")
                .pattern("ipi")
                .define('s', ItemContent.STEEL_INGOT)
                .define('i', Tags.Items.CONCRETES)
                .define('p', TagContent.PLATING_BLOCKS)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET)
                .pattern("sms")
                .pattern("pep")
                .pattern(" s ")
                .define('s', ItemContent.STEEL_INGOT)
                .define('m', ItemContent.MOTOR)
                .define('p', BlockContent.ENERGY_PIPE)
                .define('e', ItemContent.BASIC_BATTERY)
                .unlockedBy("has_motor", has(ItemContent.MOTOR))
                .save(output);

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.ASTEROID_ANCHOR)
                .pattern("sis")
                .pattern("ama")
                .pattern("sis")
                .define('s', ItemContent.STEEL_INGOT)
                .define('i', Items.IRON_BLOCK)
                .define('a', ItemContent.FLUX_GATE)
                .define('m', ItemContent.MOTOR)
                .unlockedBy("has_flux_gate", has(ItemContent.FLUX_GATE))
                .save(output);
    }

    private void addLunarProcessing() {

        new PulverizerRecipeBuilder(registries).input(SpaceAgeBlocks.LUNAR_REGOLITH)
                .result(SpaceAgeItems.MOON_DUST, 4).export(output, "moon_dust", OritechSpaceAge.MOD_ID);
        twoByTwoPacker(RecipeCategory.MISC, SpaceAgeBlocks.MOON_DUST_BLOCK, SpaceAgeItems.MOON_DUST);
        shapeless(RecipeCategory.MISC, SpaceAgeItems.MOON_DUST, 4).requires(SpaceAgeBlocks.MOON_DUST_BLOCK)
                .unlockedBy("has_dust_block", has(SpaceAgeBlocks.MOON_DUST_BLOCK)).save(output);
        new AssemblerRecipeBuilder(registries).input(BlockContent.SILICON).input(SpaceAgeBlocks.MOON_DUST_BLOCK)
                .input(Items.GLASS_PANE).input(Items.GLASS_PANE)
                .result(ItemContent.SILICON_WAFER, 36).time(240).export(output, "wafer", OritechSpaceAge.MOD_ID);
        new FragmentForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.LUNAR_REGOLITH)
                .result(SpaceAgeItems.MOON_DUST, 6).export(output, "lunar_dust", OritechSpaceAge.MOD_ID);
    }

    private void addLunarBuildingBlocks() {

        shaped(RecipeCategory.BUILDING_BLOCKS, SpaceAgeBlocks.LUNAR_TILES, 4)
                .pattern("rr").pattern("rr").define('r', SpaceAgeBlocks.LUNAR_REGOLITH)
                .unlockedBy("has_regolith", has(SpaceAgeBlocks.LUNAR_REGOLITH)).save(output);
        for (var finish : List.of(SpaceAgeBlocks.LUNAR_BRICKS, SpaceAgeBlocks.LUNAR_PANEL, SpaceAgeBlocks.LUNAR_VENT)) {
            stonecutterResultFromBase(RecipeCategory.BUILDING_BLOCKS, finish, SpaceAgeBlocks.LUNAR_TILES);
        }
    }

    private void addVoidProcessing() {

        new RefineryRecipeBuilder(registries).input(SpaceAgeBlocks.VOID_REGOLITH).fluidInput(Fluids.LAVA)
                .fluidOutput(FluidContent.STILL_STRANGE_MATTER.get(), 2f).time(400)
                .export(output, "strange_matter", OritechSpaceAge.MOD_ID);
    }

    private void addSpaceAgriculture() {

        // Replaces Oritech's recipe, which is disabled while Space Age is loaded.
        output.accept(ResourceKey.create(Registries.RECIPE, OritechSpaceAge.id("arboretum/astral_corn")),
                new OritechRecipe(List.of(Ingredient.of(ItemContent.CORN_TALL.seeds()), Ingredient.of(ItemContent.OVERCHARGED_CRYSTAL),
                        Ingredient.of(SpaceAgeBlocks.CRYSTAL_GLASS), Ingredient.of(ItemContent.ENDERIC_COMPOUND)),
                        List.of(new ItemStackTemplate(ItemContent.CORN_ASTRAL.seeds().asItem())), Optional.empty(), List.of(), 67,
                        RecipeContent.ARBORETUM.get()), null);

        var ear = ItemContent.CORN_ASTRAL.ear();
        new AssemblerRecipeBuilder(registries).input(ear).input(ear).input(ear).input(ear)
                .result(SpaceAgeBlocks.ASTRAL_FIBRE).export(output, "astral_fibre", OritechSpaceAge.MOD_ID);

        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.DURATIUM_INGOT).input(ItemContent.DURATIUM_INGOT).input(ItemContent.ADVANCED_BATTERY)
                .result(ItemContent.ION_THRUSTER, 4).export(output, "astral_thruster", OritechSpaceAge.MOD_ID);
    }

    private void addCrystalProcessing() {

        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(ItemContent.ADAMANT_INGOT).input(ItemContent.ENDERIC_COMPOUND).input(ItemContent.ENDERIC_COMPOUND)
                .result(ItemContent.ENDERIC_LENS, 3).export(output, "crystal_lenses", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(ItemContent.ADVANCED_BATTERY).input(Blocks.AMETHYST_BLOCK)
                .result(ItemContent.OVERCHARGED_CRYSTAL, 2).export(output, "stellar_charge", OritechSpaceAge.MOD_ID);
    }

    private void addVacuumRecipes() {

        blockRecipe("duratium", BlockContent.PLATINUM.get(), BlockContent.ADAMANT.get(), BlockContent.DURATIUM.get(), 1500);
        blockRecipe("energite", BlockContent.NICKEL.get(), BlockContent.FLUXITE.get(), BlockContent.ENERGITE.get(), 1000);
        blockRecipe("crystal_glass", SpaceAgeBlocks.MOON_DUST_BLOCK.get(), Blocks.AMETHYST_BLOCK, SpaceAgeBlocks.CRYSTAL_GLASS.get(), 500);
        blockRecipe("stellar_gems", SpaceAgeBlocks.CRYSTAL_GLASS.get(), SpaceAgeBlocks.VOID_REGOLITH.get(), SpaceAgeBlocks.STELLAR_GEMS.get(), 2000);
        blockRecipe("stellar_core", SpaceAgeBlocks.STELLAR_GEMS.get(), SpaceAgeBlocks.ASTRAL_FIBRE.get(), SpaceAgeBlocks.STELLAR_CORE.get(), 3000);

        // Stellar Cores already contain Stellar Gems and Astral Fibre, so addons need both the space and farming branches.
        astralAddon(BlockContent.MACHINE_SPEED_ADDON, SpaceAgeBlocks.ASTRAL_SPEED_ADDON, 3000);
        astralAddon(BlockContent.MACHINE_EFFICIENCY_ADDON, SpaceAgeBlocks.ASTRAL_EFFICIENCY_ADDON, 3000);
        astralAddon(BlockContent.MACHINE_CAPACITOR_ADDON, SpaceAgeBlocks.ASTRAL_ENERGY_ADDON, 3000);
        astralAddon(BlockContent.AUXILIARY_PROCESSING_CHAMBER_ADDON, SpaceAgeBlocks.ASTRAL_PROCESSING_ADDON, 6000);
    }

    private void addEndgame() {

        shaped(RecipeCategory.MISC, SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET)
                .pattern("fsf").pattern("cec").pattern("pip")
                .define('f', SpaceAgeBlocks.ASTRAL_FIBRE).define('p', BlockContent.CARBON_PLATING).define('s', BlockContent.SUPERCONDUCTOR)
                .define('c', ItemContent.ADVANCED_COMPUTING_ENGINE).define('e', SpaceAgeBlocks.ELITE_BOOSTER_ROCKET)
                .define('i', ItemContent.ION_THRUSTER)
                .unlockedBy("has_astral_fibre", has(SpaceAgeBlocks.ASTRAL_FIBRE)).save(output);
        new AtomicForgeRecipeBuilder(registries).input(ItemContent.HEISENBERG_COMPENSATOR)
                .input(ItemContent.OVERCHARGED_CRYSTAL).input(SpaceAgeBlocks.STELLAR_CORE)
                .result(ItemContent.PROMETHEUM_INGOT).time(240).export(output, "prometheum", OritechSpaceAge.MOD_ID);

        // Replaces Oritech's recipe, which is disabled while Space Age is loaded.
        shaped(RecipeCategory.MISC, BlockContent.SYNERGY_MATRIX_ADDON)
                .pattern("geg").pattern("hsh").pattern("ppp")
                .define('g', SpaceAgeBlocks.STELLAR_GEMS).define('e', BlockContent.MACHINE_EFFICIENCY_ADDON)
                .define('h', ItemContent.HEISENBERG_COMPENSATOR).define('s', BlockContent.MACHINE_SPEED_ADDON)
                .define('p', TagContent.PLATING_BLOCKS)
                .unlockedBy("has_stellar_gems", has(SpaceAgeBlocks.STELLAR_GEMS)).save(output, "oritech_space_age:synergy_matrix");

        astralUpgrade(Items.NETHERITE_HELMET, SpaceAgeItems.ASTRAL_HELMET);
        astralUpgrade(Items.NETHERITE_CHESTPLATE, SpaceAgeItems.ASTRAL_CHESTPLATE);
        astralUpgrade(Items.NETHERITE_LEGGINGS, SpaceAgeItems.ASTRAL_LEGGINGS);
        astralUpgrade(Items.NETHERITE_BOOTS, SpaceAgeItems.ASTRAL_BOOTS);
    }

    private void astralAddon(DeferredBlock<Block> base, DeferredBlock<AstralAddonBlock> result, int ticks) {

        blockRecipe(result.getId().getPath(), base.get(), SpaceAgeBlocks.STELLAR_CORE.get(), result.get(), ticks);
    }

    private void astralUpgrade(Item base, DeferredItem<AstralArmorItem> result) {

        // Astral Fibre serves as the template so smithing keeps the player's enchantments.
        SmithingTransformRecipeBuilder.smithing(Ingredient.of(SpaceAgeBlocks.ASTRAL_FIBRE), Ingredient.of(base),
                        Ingredient.of(ItemContent.PROMETHEUM_INGOT), RecipeCategory.COMBAT, result.get())
                .unlocks("has_prometheum", has(ItemContent.PROMETHEUM_INGOT))
                .save(output, ResourceKey.create(Registries.RECIPE, result.getId()));
    }

    private void addDisplayBlocks() {

        shaped(RecipeCategory.DECORATIONS, SpaceAgeBlocks.GALLERY_LIGHT, 4)
                .pattern("sss").pattern("glg").define('s', ItemContent.STEEL_INGOT)
                .define('g', Items.GLASS_PANE).define('l', Items.GLOWSTONE)
                .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT)).save(output);
        for (var globe : List.of(SpaceAgeBlocks.MINI_EARTH, SpaceAgeBlocks.MINI_MARS, SpaceAgeBlocks.MINI_SUN)) {
            var surface = globe == SpaceAgeBlocks.MINI_EARTH ? Items.GRASS_BLOCK
                    : globe == SpaceAgeBlocks.MINI_MARS ? Items.RED_SAND : Items.GLOWSTONE;
            shaped(RecipeCategory.DECORATIONS, globe).pattern(" g ").pattern("gsg").pattern(" p ")
                    .define('g', Items.GLASS).define('s', surface).define('p', ItemContent.STEEL_INGOT)
                    .unlockedBy("has_steel", has(ItemContent.STEEL_INGOT)).save(output);
        }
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
