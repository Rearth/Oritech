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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import rearth.oritech.datagen.builders.AssemblerRecipeBuilder;
import rearth.oritech.datagen.builders.AtomicForgeRecipeBuilder;
import rearth.oritech.datagen.builders.CentrifugeFluidRecipeBuilder;
import rearth.oritech.datagen.builders.CentrifugeRecipeBuilder;
import rearth.oritech.datagen.builders.FoundryRecipeBuilder;
import rearth.oritech.datagen.builders.FragmentForgeRecipeBuilder;
import rearth.oritech.datagen.builders.ParticleCollisionRecipeBuilder;
import rearth.oritech.datagen.builders.PulverizerRecipeBuilder;
import rearth.oritech.datagen.builders.RefineryRecipeBuilder;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.TagContent;
import rearth.oritech.init.ToolsContent;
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
        addCrystalEquipment();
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
        new CentrifugeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.LUNAR_REGOLITH)
                .result(ItemContent.RAW_SILICON, 2).result(ItemContent.IRON_DUST).export(output, "lunar_minerals", OritechSpaceAge.MOD_ID);
        new FoundryRecipeBuilder(registries)
                .input(SpaceAgeBlocks.LUNAR_REGOLITH).input(ItemContent.COAL_DUST)
                .result(ItemContent.SILICON, 3).export(output, "lunar_silicon", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.LUNAR_REGOLITH).input(SpaceAgeBlocks.LUNAR_REGOLITH).input(ItemContent.STEEL_INGOT).input(ItemContent.STEEL_INGOT)
                .result(BlockContent.IRON_PLATING, 12).export(output, "lunar_plating", OritechSpaceAge.MOD_ID);
        new CentrifugeFluidRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).fluidInput(Fluids.WATER, 0.25f)
                .fluidOutput(FluidContent.STILL_SILICON_WASH.get(), 0.5f).export(output, "lunar_wash", OritechSpaceAge.MOD_ID);
        new RefineryRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).fluidInput(FluidContent.STILL_SULFURIC_ACID.get(), 0.25f)
                .result(ItemContent.SILICON, 4).export(output, "lunar_silicon", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).input(Items.CLAY_BALL).input(Items.CLAY_BALL).input(Items.REDSTONE)
                .result(ItemContent.CLAY_CATALYST_BEADS, 64).export(output, "lunar_beads", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).input(ItemContent.ELECTRUM_INGOT).input(ItemContent.PLASTIC_SHEET).input(Items.REDSTONE)
                .result(ItemContent.PROCESSING_UNIT, 2).export(output, "lunar_processor", OritechSpaceAge.MOD_ID);
        new FoundryRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).input(Blocks.GLASS)
                .result(BlockContent.INDUSTRIAL_GLASS, 3).export(output, "lunar_glass", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeItems.MOON_DUST).input(Items.QUARTZ).input(ItemContent.ENDERIC_COMPOUND)
                .result(ItemContent.ENDERIC_LENS, 2).export(output, "lunar_lens", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(ItemContent.CORN_GOLDEN.ear()).input(SpaceAgeItems.MOON_DUST).input(Items.BONE_MEAL).input(Blocks.DIRT)
                .result(BlockContent.STABLE_FARMLAND, 16).export(output, "lunar_soil", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(ItemContent.HUSK_FIBRE).input(SpaceAgeItems.MOON_DUST).input(ItemContent.STEEL_INGOT).input(ItemContent.PLASTIC_SHEET)
                .result(BlockContent.CARBON_PLATING, 12).export(output, "lunar_carbon", OritechSpaceAge.MOD_ID);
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
        new AtomicForgeRecipeBuilder(registries).input(SpaceAgeItems.MOON_DUST).input(SpaceAgeBlocks.VOID_REGOLITH)
                .input(ItemContent.ENDERIC_COMPOUND).result(ItemContent.FLUXITE, 4).time(40)
                .export(output, "lunar_transmutation", OritechSpaceAge.MOD_ID);

        new FragmentForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH)
                .result(ItemContent.ENDERIC_COMPOUND, 8).export(output, "void_enderic", OritechSpaceAge.MOD_ID);
        new CentrifugeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH)
                .result(Items.ENDER_PEARL, 2).result(Blocks.OBSIDIAN, 2).export(output, "void_separation", OritechSpaceAge.MOD_ID);
        new RefineryRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH).fluidInput(FluidContent.STILL_BIOFUEL.get(), 1f)
                .fluidOutput(FluidContent.STILL_SHEOL_FIRE.get(), 0.5f).export(output, "void_fire", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH).input(Items.AMETHYST_SHARD).input(ItemContent.ENDERIC_COMPOUND)
                .result(ItemContent.FLUXITE, 4).export(output, "void_fluxite", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH).input(Items.DIAMOND).input(ItemContent.FLUXITE)
                .result(ItemContent.ENDERIC_LENS, 2).export(output, "void_lens", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.VOID_REGOLITH).input(Blocks.SCULK).input(Items.AMETHYST_SHARD)
                .result(Items.ECHO_SHARD, 2).export(output, "echo_shards", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(ItemContent.CORN_ASTRAL.ear()).input(SpaceAgeBlocks.VOID_REGOLITH).input(ItemContent.ENDERIC_COMPOUND)
                .result(ItemContent.FLUXITE, 6).export(output, "astral_fluxite", OritechSpaceAge.MOD_ID);
    }

    private void addSpaceAgriculture() {

        var ear = ItemContent.CORN_ASTRAL.ear();
        new AssemblerRecipeBuilder(registries).input(ear).input(ear).input(ear).input(ear)
                .result(SpaceAgeBlocks.ASTRAL_FIBRE).export(output, "astral_fibre", OritechSpaceAge.MOD_ID);

        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.ELECTRUM_INGOT).input(ItemContent.FLUX_GATE).input(ItemContent.ENERGITE_INGOT)
                .result(BlockContent.SUPERCONDUCTOR, 8).export(output, "astral_superconductor", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.DURATIUM_INGOT).input(ItemContent.DURATIUM_INGOT).input(ItemContent.ADVANCED_BATTERY)
                .result(ItemContent.ION_THRUSTER, 4).export(output, "astral_thruster", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.PROCESSING_UNIT).input(ItemContent.SILICON_WAFER)
                .result(ItemContent.ADVANCED_COMPUTING_ENGINE, 2).export(output, "astral_computing", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.REINFORCED_CARBON_SHEET).input(ItemContent.REINFORCED_CARBON_SHEET).input(ItemContent.STEEL_INGOT)
                .result(BlockContent.CARBON_PLATING, 16).export(output, "astral_plating", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(SpaceAgeBlocks.ASTRAL_FIBRE).input(ItemContent.ADVANCED_BATTERY).input(ItemContent.FLUX_GATE)
                .result(ItemContent.ION_THRUSTER, 4).export(output, "crystal_thruster", OritechSpaceAge.MOD_ID);
        shapeless(RecipeCategory.MISC, SpaceAgeBlocks.PARACHUTE)
                .requires(ItemContent.HUSK_FIBRE).requires(Items.STRING).requires(ItemContent.STEEL_INGOT)
                .unlockedBy("has_husk", has(ItemContent.HUSK_FIBRE)).save(output, "oritech_space_age:husk_parachute");
    }

    private void addCrystalProcessing() {

        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(ItemContent.ADAMANT_INGOT).input(ItemContent.ENDERIC_COMPOUND).input(ItemContent.ENDERIC_COMPOUND)
                .result(ItemContent.ENDERIC_LENS, 3).export(output, "crystal_lenses", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(Items.COPPER_INGOT).input(Items.REDSTONE).input(Items.COMPARATOR)
                .result(SpaceAgeBlocks.BEAM_APERTURE, 4).export(output, "crystal_aperture", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(ItemContent.PROCESSING_UNIT).input(Items.REDSTONE).input(ItemContent.ELECTRUM_INGOT)
                .result(SpaceAgeBlocks.HOLO_SCREEN, 16).export(output, "crystal_screen", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.CRYSTAL_GLASS).input(Blocks.GLOWSTONE).input(ItemContent.STEEL_INGOT).input(ItemContent.STEEL_INGOT)
                .result(SpaceAgeBlocks.GALLERY_LIGHT, 8).export(output, "crystal_light", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(ItemContent.ADVANCED_BATTERY).input(Blocks.AMETHYST_BLOCK)
                .result(ItemContent.OVERCHARGED_CRYSTAL).export(output, "stellar_charge", OritechSpaceAge.MOD_ID);
        new AssemblerRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(ItemContent.BASIC_BATTERY).input(ItemContent.DURATIUM_INGOT).input(ItemContent.DURATIUM_INGOT)
                .result(ItemContent.ADVANCED_BATTERY, 3).export(output, "stellar_battery", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(ItemContent.FLUX_GATE).input(ItemContent.ELECTRUM_INGOT)
                .result(BlockContent.SUPERCONDUCTOR, 8).export(output, "stellar_superconductor", OritechSpaceAge.MOD_ID);
        new ParticleCollisionRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(Items.NETHERITE_INGOT)
                .result(Items.NETHER_STAR, 2).time(15000).export(output, "stellar_star", OritechSpaceAge.MOD_ID);
        new AtomicForgeRecipeBuilder(registries)
                .input(SpaceAgeBlocks.STELLAR_GEMS).input(SpaceAgeItems.MOON_DUST).input(BlockContent.SILICON)
                .result(ItemContent.SILICON_WAFER, 48).export(output, "stellar_wafer", OritechSpaceAge.MOD_ID);
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.SPACE_SCANNER, 2)
                .pattern("sgs").pattern("pep").pattern("sfs")
                .define('s', ItemContent.STEEL_INGOT).define('p', ItemContent.PROCESSING_UNIT)
                .define('e', Items.ENDER_PEARL).define('f', BlockContent.MACHINE_FRAME).define('g', SpaceAgeBlocks.CRYSTAL_GLASS)
                .unlockedBy("has_crystal", has(SpaceAgeBlocks.CRYSTAL_GLASS)).save(output, "oritech_space_age:crystal_scanner");
    }

    private void addCrystalEquipment() {

        var glass = SpaceAgeBlocks.CRYSTAL_GLASS;
        shaped(RecipeCategory.MISC, BlockContent.ENDERIC_LASER)
                .pattern("fgf").pattern("mem").pattern("ppp")
                .define('f', TagContent.CARBON_FIBRE).define('g', glass).define('m', ItemContent.MOTOR)
                .define('e', TagContent.ELECTRUM_INGOTS).define('p', TagContent.PLATING_BLOCKS)
                .unlockedBy("has_crystal", has(glass)).save(output, "oritech_space_age:crystal_laser");
        shaped(RecipeCategory.MISC, BlockContent.ACCELERATOR_RING)
                .pattern(" s ").pattern("sts").pattern("cg ")
                .define('s', TagContent.STEEL_INGOTS).define('t', Items.REDSTONE_TORCH)
                .define('c', BlockContent.SUPERCONDUCTOR).define('g', glass)
                .unlockedBy("has_crystal", has(glass)).save(output, "oritech_space_age:crystal_ring");
        shaped(RecipeCategory.COMBAT, ToolsContent.EXO_HELMET)
                .pattern("ppp").pattern("pgp").define('p', TagContent.PLATING_BLOCKS).define('g', glass)
                .unlockedBy("has_crystal", has(glass)).save(output, "oritech_space_age:crystal_helmet");
        shaped(RecipeCategory.MISC, SpaceAgeBlocks.HOLO_CONTROLLER)
                .pattern(" g ").pattern("pcp").pattern("sfs")
                .define('g', glass).define('p', ItemContent.PROCESSING_UNIT).define('c', Items.COMPARATOR)
                .define('s', ItemContent.STEEL_INGOT).define('f', BlockContent.MACHINE_FRAME)
                .unlockedBy("has_crystal", has(glass)).save(output, "oritech_space_age:crystal_controller");
        shaped(RecipeCategory.MISC, BlockContent.ARCANE_CATALYST)
                .pattern("gfg").pattern("oio").pattern("aea")
                .define('g', glass).define('f', ItemContent.FLUXITE).define('o', Blocks.OBSIDIAN)
                .define('i', Ingredient.of(ItemContent.UNHOLY_INTELLIGENCE, ItemContent.SUPER_AI_CHIP))
                .define('a', ItemContent.ADAMANT_INGOT).define('e', Blocks.ENCHANTING_TABLE)
                .unlockedBy("has_crystal", has(glass)).save(output, "oritech_space_age:crystal_catalyst");
    }

    private void addVacuumRecipes() {

        blockRecipe("duratium", BlockContent.PLATINUM.get(), BlockContent.ADAMANT.get(), BlockContent.DURATIUM.get(), 1500);
        blockRecipe("energite", BlockContent.NICKEL.get(), BlockContent.FLUXITE.get(), BlockContent.ENERGITE.get(), 1000);
        blockRecipe("crystal_glass", Blocks.GLASS, Blocks.AMETHYST_BLOCK, SpaceAgeBlocks.CRYSTAL_GLASS.get(), 500);
        blockRecipe("stellar_gems", SpaceAgeBlocks.CRYSTAL_GLASS.get(), SpaceAgeBlocks.VOID_REGOLITH.get(), SpaceAgeBlocks.STELLAR_GEMS.get(), 2000);
        blockRecipe("stellar_core", SpaceAgeBlocks.STELLAR_GEMS.get(), SpaceAgeBlocks.ASTRAL_FIBRE.get(), SpaceAgeBlocks.STELLAR_CORE.get(), 3000);

        blockRecipe("silicon", SpaceAgeBlocks.MOON_DUST_BLOCK.get(), Blocks.QUARTZ_BLOCK, BlockContent.SILICON.get(), 1200);
        blockRecipe("industrial_glass", SpaceAgeBlocks.MOON_DUST_BLOCK.get(), Blocks.GLASS, BlockContent.INDUSTRIAL_GLASS.get(), 500);
        blockRecipe("copper_plating", SpaceAgeBlocks.MOON_DUST_BLOCK.get(), Blocks.COPPER_BLOCK, BlockContent.COPPER_REINFORCED_PLATING.get(), 500);
        blockRecipe("farmland", SpaceAgeBlocks.MOON_DUST_BLOCK.get(), Blocks.DIRT, BlockContent.STABLE_FARMLAND.get(), 400);
        blockRecipe("crying_obsidian", SpaceAgeBlocks.VOID_REGOLITH.get(), Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, 600);
        blockRecipe("end_stone", SpaceAgeBlocks.VOID_REGOLITH.get(), Blocks.AMETHYST_BLOCK, Blocks.END_STONE, 600);
        blockRecipe("reinforced_deepslate", SpaceAgeBlocks.VOID_REGOLITH.get(), Blocks.SCULK, Blocks.REINFORCED_DEEPSLATE, 1200);
        blockRecipe("electrum", Blocks.GOLD_BLOCK, Blocks.REDSTONE_BLOCK, BlockContent.ELECTRUM.get(), 900);
        blockRecipe("steel", Blocks.IRON_BLOCK, Blocks.COAL_BLOCK, BlockContent.STEEL.get(), 900);
        blockRecipe("biosteel", SpaceAgeBlocks.ASTRAL_FIBRE.get(), BlockContent.STEEL.get(), BlockContent.BIOSTEEL.get(), 1200);
        blockRecipe("astral_gems", SpaceAgeBlocks.ASTRAL_FIBRE.get(), SpaceAgeBlocks.CRYSTAL_GLASS.get(), SpaceAgeBlocks.STELLAR_GEMS.get(), 3000);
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

        astralAddon(BlockContent.MACHINE_SPEED_ADDON, ItemContent.ADVANCED_COMPUTING_ENGINE, SpaceAgeBlocks.ASTRAL_SPEED_ADDON);
        astralAddon(BlockContent.MACHINE_EFFICIENCY_ADDON, ItemContent.FLUX_GATE, SpaceAgeBlocks.ASTRAL_EFFICIENCY_ADDON);
        astralAddon(BlockContent.AUXILIARY_PROCESSING_CHAMBER_ADDON, ItemContent.PROMETHEUM_INGOT, SpaceAgeBlocks.ASTRAL_PROCESSING_ADDON);
        astralAddon(BlockContent.MACHINE_CAPACITOR_ADDON, ItemContent.OVERCHARGED_CRYSTAL, SpaceAgeBlocks.ASTRAL_ENERGY_ADDON);

        astralUpgrade(Items.NETHERITE_HELMET, SpaceAgeItems.ASTRAL_HELMET);
        astralUpgrade(Items.NETHERITE_CHESTPLATE, SpaceAgeItems.ASTRAL_CHESTPLATE);
        astralUpgrade(Items.NETHERITE_LEGGINGS, SpaceAgeItems.ASTRAL_LEGGINGS);
        astralUpgrade(Items.NETHERITE_BOOTS, SpaceAgeItems.ASTRAL_BOOTS);
    }

    private void astralAddon(ItemLike base, ItemLike core, DeferredBlock<AstralAddonBlock> result) {

        new AtomicForgeRecipeBuilder(registries).input(base).input(SpaceAgeBlocks.ASTRAL_FIBRE).input(core)
                .result(result).time(120).export(output, result.getId().getPath(), OritechSpaceAge.MOD_ID);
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
