package rearth.oritech.init;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.food.Foods;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.Oritech;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCoreBlockItem;
import rearth.oritech.item.SchrodingersSafeItem;
import rearth.oritech.item.other.*;
import rearth.oritech.item.tools.LaserTargetDesignator;
import rearth.oritech.item.tools.ResonatorItem;
import rearth.oritech.item.tools.WeedKiller;
import rearth.oritech.item.tools.Wrench;
import rearth.oritech.util.ColorableMachine;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

@SuppressWarnings("NullableProblems")
public class ItemContent {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Oritech.MOD_ID);

    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<DroneVehicleItem> DRONE_VEHICLE =
            ITEMS.registerItem("drone_vehicle", DroneVehicleItem::new, () -> new Item.Properties().stacksTo(1));

    public static final CornItems CORN_TALL = registerCorn(BlockContent.CORN_TALL, 3, 0.3F);
    public static final CornItems CORN_RED = registerCorn(BlockContent.CORN_RED, 2, 0.15F);
    public static final CornItems CORN_GOLDEN = registerCorn(BlockContent.CORN_GOLDEN, 4, 0.9F);
    public static final CornItems CORN_ASTRAL = registerCorn(BlockContent.CORN_ASTRAL, 2, 0.4F);
    public static final List<CornItems> CORN = List.of(CORN_TALL, CORN_RED, CORN_GOLDEN, CORN_ASTRAL);

    public static final DeferredItem<Item> POPCORN = registerFood("popcorn", 1, 0.3F, Consumables.DRIED_KELP);
    public static final DeferredItem<Item> ASTRAL_POPCORN = registerFood("astral_popcorn", 2, 0.4F,
            Consumables.defaultFood().consumeSeconds(0.8F)
                    .onConsume(new ApplyStatusEffectsConsumeEffect(List.of(
                            new MobEffectInstance(MobEffects.SLOW_FALLING, 40 * 20),
                            new MobEffectInstance(MobEffects.JUMP_BOOST, 40 * 20)))).build(), true);
    public static final DeferredItem<Item> GLAZED_POPCORN = registerFood("glazed_popcorn", 3, 0.5F,
            Consumables.defaultFood().consumeSeconds(0.8F)
                    .onConsume(new ApplyStatusEffectsConsumeEffect(new MobEffectInstance(MobEffects.SPEED, 30 * 20))).build(), true);
    public static final DeferredItem<Item> BIO_ENERGY_BAR = registerFood("bio_energy_bar", 7, 0.8F,
            Consumables.defaultFood()
                    .onConsume(new ApplyStatusEffectsConsumeEffect(new MobEffectInstance(MobEffects.HASTE, 30 * 20))).build(), true);
    public static final DeferredItem<Item> CORNBREAD = registerFood("cornbread", 8, 0.6F, Consumables.DEFAULT_FOOD);
    public static final DeferredItem<Item> GRILLED_CORN = registerFood("grilled_corn", 7, 0.9F, Consumables.DEFAULT_FOOD);

    @ItemGroupTarget(Groups.COMPONENTS)
    @Compostable(0.65F)
    public static final DeferredItem<Item> BANANA = ITEMS.registerItem("banana", Item::new, props -> props.food(Foods.APPLE));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> TARGET_DESIGNATOR = ITEMS.registerItem("target_designator", LaserTargetDesignator::new, props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> WEED_KILLER = ITEMS.registerItem("weed_killer", WeedKiller::new, props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> GEODE_RESONATOR = ITEMS.registerItem("geode_resonator", props -> new ResonatorItem(props, TagContent.GEODE_TARGETS, "geode_resonator", 0xB785F5), props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> PLATINUM_RESONATOR = ITEMS.registerItem("platinum_resonator", props -> new ResonatorItem(props, TagContent.PLATINUM_ORE_BLOCKS, "platinum_resonator", 0x83D6F5), props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> NETHERITE_RESONATOR = ITEMS.registerItem("netherite_resonator", props -> new ResonatorItem(props, TagContent.NETHERITE_ORE_BLOCKS, "netherite_resonator", 0xED9F60), props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> OIL_RESONATOR = ITEMS.registerItem("oil_resonator", props -> new ResonatorItem(props, state -> state.getFluidState().is(TagContent.OIL) && state.getFluidState().isSource(), "oil_resonator", 0x38352F), props -> props.stacksTo(1));
    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> RESOURCE_NODE_RESONATOR = ITEMS.registerItem("resource_node_resonator", props -> new ResonatorItem(props, TagContent.RESOURCE_NODES, "resource_node_resonator", 0x8AF2DF), props -> props.stacksTo(1));

    @ItemGroupTarget(Groups.EQUIPMENT)
    public static final DeferredItem<Item> WRENCH = ITEMS.registerItem("wrench", Wrench::new, props -> props.stacksTo(1).component(DataComponents.TOOL, Wrench.createToolComponent()));

    // ribbon pipes share a block and each item places its own kind of part
    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> PIPE_PLACER = ITEMS.registerItem("pipe_placer", props -> new PipeCoreBlockItem(BlockContent.PIPE_CORE.get(), PipeKind.ITEM, props));
    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> FLUID_PIPE_PLACER = ITEMS.registerItem("fluid_pipe_placer", props -> new PipeCoreBlockItem(BlockContent.PIPE_CORE.get(), PipeKind.FLUID, props));
    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> ENERGY_PIPE_PLACER = ITEMS.registerItem("energy_pipe_placer", props -> new PipeCoreBlockItem(BlockContent.PIPE_CORE.get(), PipeKind.ENERGY, props));


    // region metals
    // nickel
    public static final DeferredItem<Item> NICKEL_INGOT = ITEMS.registerSimpleItem("nickel_ingot");
    public static final DeferredItem<Item> RAW_NICKEL = ITEMS.registerSimpleItem("raw_nickel");
    public static final DeferredItem<Item> NICKEL_CLUMP = ITEMS.registerSimpleItem("nickel_clump");
    public static final DeferredItem<Item> SMALL_NICKEL_CLUMP = ITEMS.registerSimpleItem("small_nickel_clump");
    public static final DeferredItem<Item> NICKEL_DUST = ITEMS.registerSimpleItem("nickel_dust");
    public static final DeferredItem<Item> SMALL_NICKEL_DUST = ITEMS.registerSimpleItem("small_nickel_dust");
    public static final DeferredItem<Item> NICKEL_GEM = ITEMS.registerSimpleItem("nickel_gem");
    public static final DeferredItem<Item> NICKEL_NUGGET = ITEMS.registerSimpleItem("nickel_nugget");
    // platinum
    public static final DeferredItem<Item> PLATINUM_INGOT = ITEMS.registerSimpleItem("platinum_ingot");
    public static final DeferredItem<Item> RAW_PLATINUM = ITEMS.registerSimpleItem("raw_platinum");
    public static final DeferredItem<Item> PLATINUM_CLUMP = ITEMS.registerSimpleItem("platinum_clump");
    public static final DeferredItem<Item> SMALL_PLATINUM_CLUMP = ITEMS.registerSimpleItem("small_platinum_clump");
    public static final DeferredItem<Item> PLATINUM_DUST = ITEMS.registerSimpleItem("platinum_dust");
    public static final DeferredItem<Item> SMALL_PLATINUM_DUST = ITEMS.registerSimpleItem("small_platinum_dust");
    public static final DeferredItem<Item> PLATINUM_GEM = ITEMS.registerSimpleItem("platinum_gem");
    public static final DeferredItem<Item> PLATINUM_NUGGET = ITEMS.registerSimpleItem("platinum_nugget");
    // iron
    public static final DeferredItem<Item> IRON_CLUMP = ITEMS.registerSimpleItem("iron_clump");
    public static final DeferredItem<Item> SMALL_IRON_CLUMP = ITEMS.registerSimpleItem("small_iron_clump");
    public static final DeferredItem<Item> IRON_DUST = ITEMS.registerSimpleItem("iron_dust");
    public static final DeferredItem<Item> SMALL_IRON_DUST = ITEMS.registerSimpleItem("small_iron_dust");
    public static final DeferredItem<Item> IRON_GEM = ITEMS.registerSimpleItem("iron_gem");
    // copper
    public static final DeferredItem<Item> COPPER_CLUMP = ITEMS.registerSimpleItem("copper_clump");
    public static final DeferredItem<Item> SMALL_COPPER_CLUMP = ITEMS.registerSimpleItem("small_copper_clump");
    public static final DeferredItem<Item> COPPER_DUST = ITEMS.registerSimpleItem("copper_dust");
    public static final DeferredItem<Item> SMALL_COPPER_DUST = ITEMS.registerSimpleItem("small_copper_dust");
    public static final DeferredItem<Item> COPPER_GEM = ITEMS.registerSimpleItem("copper_gem");
    // gold
    public static final DeferredItem<Item> GOLD_CLUMP = ITEMS.registerSimpleItem("gold_clump");
    public static final DeferredItem<Item> SMALL_GOLD_CLUMP = ITEMS.registerSimpleItem("small_gold_clump");
    public static final DeferredItem<Item> GOLD_DUST = ITEMS.registerSimpleItem("gold_dust");
    public static final DeferredItem<Item> SMALL_GOLD_DUST = ITEMS.registerSimpleItem("small_gold_dust");
    public static final DeferredItem<Item> GOLD_GEM = ITEMS.registerSimpleItem("gold_gem");
    // alloys
    public static final DeferredItem<Item> FLUXITE = ITEMS.registerItem("fluxite", props -> new CustomTooltipItem(props, "tooltip.oritech.fluxite"));
    public static final DeferredItem<Item> ADAMANT_INGOT = ITEMS.registerSimpleItem("adamant_ingot");
    public static final DeferredItem<Item> ADAMANT_DUST = ITEMS.registerSimpleItem("adamant_dust");
    public static final DeferredItem<Item> BIOSTEEL_INGOT = ITEMS.registerSimpleItem("biosteel_ingot");
    public static final DeferredItem<Item> BIOSTEEL_DUST = ITEMS.registerSimpleItem("biosteel_dust");
    public static final DeferredItem<Item> DURATIUM_INGOT = ITEMS.registerSimpleItem("duratium_ingot");
    public static final DeferredItem<Item> DURATIUM_DUST = ITEMS.registerSimpleItem("duratium_dust");
    public static final DeferredItem<Item> ELECTRUM_INGOT = ITEMS.registerSimpleItem("electrum_ingot");
    public static final DeferredItem<Item> ELECTRUM_DUST = ITEMS.registerSimpleItem("electrum_dust");
    public static final DeferredItem<Item> ENERGITE_INGOT = ITEMS.registerSimpleItem("energite_ingot");
    public static final DeferredItem<Item> ENERGITE_DUST = ITEMS.registerSimpleItem("energite_dust");
    public static final DeferredItem<Item> PROMETHEUM_INGOT = ITEMS.registerItem("prometheum_ingot", Item::new, props -> props.rarity(Rarity.EPIC));
    public static final DeferredItem<Item> STEEL_INGOT = ITEMS.registerSimpleItem("steel_ingot");
    public static final DeferredItem<Item> STEEL_DUST = ITEMS.registerSimpleItem("steel_dust");
    //endregion

    // region crafting components
    public static final DeferredItem<Item> COAL_DUST = ITEMS.registerSimpleItem("coal_dust");
    public static final DeferredItem<Item> CARBON_FIBRE_STRANDS = ITEMS.registerSimpleItem("carbon_fibre_strands");
    public static final DeferredItem<Item> ENDERIC_COMPOUND = ITEMS.registerSimpleItem("enderic_compound");
    public static final DeferredItem<Item> MAGNETIC_COIL = ITEMS.registerSimpleItem("magnetic_coil");
    public static final DeferredItem<Item> CLAY_CATALYST_BEADS = ITEMS.registerSimpleItem("clay_catalyst_beads");
    public static final DeferredItem<Item> MOTOR = ITEMS.registerItem("motor", props -> new CustomTooltipItem(props, "tooltip.oritech.motor.ribbon_upgrade"));
    public static final DeferredItem<Item> BASIC_BATTERY = ITEMS.registerSimpleItem("basic_battery");
    public static final DeferredItem<Item> RAW_SILICON = ITEMS.registerSimpleItem("raw_silicon");
    public static final DeferredItem<Item> STARCH = ITEMS.registerSimpleItem("starch");
    public static final DeferredItem<Item> HUSK_FIBRE = ITEMS.registerSimpleItem("husk_fibre");
    public static final DeferredItem<Item> SILICON = ITEMS.registerSimpleItem("silicon");
    public static final DeferredItem<Item> RAW_BIOPOLYMER = ITEMS.registerSimpleItem("raw_biopolymer");
    public static final DeferredItem<Item> POLYMER_RESIN = ITEMS.registerSimpleItem("polymer_resin");
    public static final DeferredItem<Item> PLASTIC_SHEET = ITEMS.registerSimpleItem("plastic_sheet");
    public static final DeferredItem<Item> PROCESSING_UNIT = ITEMS.registerSimpleItem("processing_unit");
    public static final DeferredItem<Item> REINFORCED_CARBON_SHEET = ITEMS.registerSimpleItem("reinforced_carbon_sheet");
    public static final DeferredItem<Item> ADVANCED_COMPUTING_ENGINE = ITEMS.registerSimpleItem("advanced_computing_engine");
    public static final DeferredItem<Item> SILICON_WAFER = ITEMS.registerSimpleItem("silicon_wafer");
    public static final DeferredItem<Item> DUBIOUS_CONTAINER = ITEMS.registerItem("dubious_container", MobCaptureItem::new, props -> props.stacksTo(16));
    public static final DeferredItem<Item> ENDERIC_LENS = ITEMS.registerSimpleItem("enderic_lens");
    public static final DeferredItem<Item> FLUX_GATE = ITEMS.registerSimpleItem("flux_gate");
    public static final DeferredItem<Item> ADVANCED_BATTERY = ITEMS.registerSimpleItem("advanced_battery");
    public static final DeferredItem<Item> SUPER_AI_CHIP = ITEMS.registerItem("super_ai_chip", Item::new, props -> props.stacksTo(4));
    public static final DeferredItem<Item> UNHOLY_INTELLIGENCE = ITEMS.registerItem("unholy_intelligence", props -> new CustomTooltipItem(props.stacksTo(1), "tooltip.oritech.intelligence_item"));
    public static final DeferredItem<Item> HEISENBERG_COMPENSATOR = ITEMS.registerSimpleItem("heisenberg_compensator");
    public static final DeferredItem<Item> OVERCHARGED_CRYSTAL = ITEMS.registerItem("overcharged_crystal", props -> new CustomTooltipItem(props.stacksTo(1), "tooltip.oritech.overchargedcrystal"));
    @Compostable(1.0F)
    public static final DeferredItem<Item> PACKED_WHEAT = ITEMS.registerSimpleItem("packed_wheat");
    public static final DeferredItem<Item> QUARTZ_DUST = ITEMS.registerSimpleItem("quartz_dust");

    // block item for the space age block if present
    public static final DeferredItem<Item> ION_THRUSTER = ITEMS.registerItem("ion_thruster", props -> {
        var engine = BuiltInRegistries.BLOCK.getOptional(Identifier.parse("oritech_space_age:ion_booster_rocket"));
        return engine.isPresent() ? new BlockItem(engine.get(), props) : new Item(props);
    });

    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> SCHRODINGERS_SAFE = ITEMS.registerItem("schrodingers_safe", props -> new SchrodingersSafeItem(props.stacksTo(1)));

    // bio
    @Compostable(0.3F)
    public static final DeferredItem<Item> BIOMASS = ITEMS.registerItem("biomass", Item::new, props -> props.food(Foods.POISONOUS_POTATO));
    public static final DeferredItem<Item> SOLID_BIOFUEL = ITEMS.registerSimpleItem("solid_biofuel");

    // reactor items
    public static final DeferredItem<Item> RAW_URANIUM = ITEMS.registerSimpleItem("raw_uranium");
    public static final DeferredItem<Item> URANIUM_GEM = ITEMS.registerSimpleItem("uranium_gem");
    public static final DeferredItem<Item> SMALL_URANIUM_DUST = ITEMS.registerSimpleItem("small_uranium_dust");
    public static final DeferredItem<Item> URANIUM_DUST = ITEMS.registerSimpleItem("uranium_dust");
    public static final DeferredItem<Item> SMALL_PLUTONIUM_DUST = ITEMS.registerSimpleItem("small_plutonium_dust");
    public static final DeferredItem<Item> PLUTONIUM_DUST = ITEMS.registerSimpleItem("plutonium_dust");
    public static final DeferredItem<Item> SMALL_URANIUM_PELLET = ITEMS.registerItem("small_uranium_pellet", props -> new CustomTooltipItem(props, "tooltip.oritech.small_uranium_pellet"));
    public static final DeferredItem<Item> URANIUM_PELLET = ITEMS.registerItem("uranium_pellet", props -> new CustomTooltipItem(props, "tooltip.oritech.uranium_pellet"));
    public static final DeferredItem<Item> SMALL_PLUTONIUM_PELLET = ITEMS.registerItem("small_plutonium_pellet", props -> new CustomTooltipItem(props, "tooltip.oritech.small_plutonium_pellet"));
    public static final DeferredItem<Item> PLUTONIUM_PELLET = ITEMS.registerItem("plutonium_pellet", props -> new CustomTooltipItem(props, "tooltip.oritech.plutonium_pellet"));

    // colors
    public static final DeferredItem<Item> DIAMOND_PAINT = ITEMS.registerItem("diamond_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.DIAMOND));
    public static final DeferredItem<Item> REDSTONE_PAINT = ITEMS.registerItem("redstone_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.REDSTONE));
    public static final DeferredItem<Item> ORANGE_PAINT = ITEMS.registerItem("orange_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.ORANGE));
    public static final DeferredItem<Item> CAMO_PAINT = ITEMS.registerItem("camo_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.CAMO));
    public static final DeferredItem<Item> FLUXITE_PAINT = ITEMS.registerItem("fluxite_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.FLUXITE));
    public static final DeferredItem<Item> WHITE_PAINT = ITEMS.registerItem("white_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.WHITE));
    public static final DeferredItem<Item> INDUSTRIAL_PAINT = ITEMS.registerItem("industrial_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.INDUSTRIAL));
    public static final DeferredItem<Item> NETHERITE_PAINT = ITEMS.registerItem("netherite_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.NETHERITE));
    public static final DeferredItem<Item> SCULK_PAINT = ITEMS.registerItem("sculk_paint", props -> new ColorCartridgeItem(props, ColorableMachine.ColorVariant.SCULK));

    // tank items (with custom item class)
    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> PORTABLE_TANK_ITEM = ITEMS.registerItem("portable_tank", props -> new SmallFluidTankBlockItem(BlockContent.PORTABLE_TANK.value(), props.useBlockDescriptionPrefix()));

    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> CREATIVE_TANK_ITEM = ITEMS.registerItem("creative_tank", props -> new SmallFluidTankBlockItem(BlockContent.CREATIVE_TANK.value(), props.useBlockDescriptionPrefix()));

    // portable energy storage
    @ItemGroupTarget(Groups.MACHINES)
    public static final DeferredItem<Item> PORTABLE_ENERGY_STORAGE_ITEM = ITEMS.registerItem("portable_energy_storage", props -> new SmallEnergyStorageBlockItem(BlockContent.PORTABLE_ENERGY_STORAGE.value(), props.useBlockDescriptionPrefix()));


    public enum Groups {
        MACHINES, COMPONENTS, EQUIPMENT, DECORATIVE, NONE
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.FIELD})
    public @interface NoModelGeneration {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.FIELD})
    public @interface ItemGroupTarget {
        Groups value();
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.FIELD})
    public @interface Compostable {
        float value();
    }

    private static DeferredItem<Item> registerFood(String name, int nutrition, float saturationModifier, Consumable consumable) {

        return registerFood(name, nutrition, saturationModifier, consumable, false);
    }

    private static DeferredItem<Item> registerFood(String name, int nutrition, float saturationModifier, Consumable consumable,
                                                    boolean showEffectTooltip) {

        var food = new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturationModifier).build();
        return ITEMS.registerItem(name, properties -> showEffectTooltip
                ? new CustomTooltipItem(properties, "tooltip.oritech." + name, false)
                : new Item(properties), properties -> properties.food(food, consumable));
    }

    private static CornItems registerCorn(DeferredBlock<CornCropBlock> block, int nutrition, float saturationModifier) {

        var name = block.getId().getPath();
        var seeds = ITEMS.registerItem(name + "_seeds", properties -> new BlockItem(block.get(), properties));
        var ear = registerFood(name + "_ear", nutrition, saturationModifier, Consumables.DEFAULT_FOOD);
        return new CornItems(block, seeds, ear);
    }

    public record CornItems(DeferredBlock<CornCropBlock> block, DeferredItem<BlockItem> seeds,
                            DeferredItem<Item> ear) {
    }
}
