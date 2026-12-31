package rearth.oritech.spaceage.client.rocket;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.SpaceAgeConfig;
import rearth.oritech.spaceage.block.basic.AssemblyBlock;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock.Type;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlock;
import rearth.oritech.spaceage.client.SpaceAgeClientRecipes;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeCreativeTabs;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceUnits;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.service.PhysicalCrafting;
import rearth.oritech.util.TooltipHelper;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RocketPartTooltips {

    private RocketPartTooltips() {
    }

    public static void append(Block block, List<Component> lines) {

        if (!SpaceAgeCreativeTabs.isRocketPart(block) && block != SpaceAgeBlocks.ANTENNA.get()
                && block != SpaceAgeBlocks.SPACE_SCANNER.get() && block != SpaceAgeBlocks.BEAM_APERTURE.get()) return;

        append(block, lines, Minecraft.getInstance().hasControlDown());
    }

    static void append(Block block, List<Component> lines, boolean expanded) {

        if (!expanded) {
            lines.add(Component.translatable("tooltip.oritech.item_extra_info").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            return;
        }

        describe(block, lines);
        if (block instanceof RocketEngineBlock engine && (engine.getType() == Type.ELITE || engine.getType() == Type.EXOTIC))
            lines.add(text("corner"));
        if (block instanceof VacuumCrafterBlock.Industrial) lines.add(text("center"));
    }

    /**
     * Everything a mounted block weighs and adds to its craft.
     *
     * @param level the world to read storage sizes from at {@code pos}, if there is one.
     */
    public static List<Component> mounted(BlockState state, @Nullable Level level, BlockPos pos) {

        var block = state.getBlock();
        var lines = new ArrayList<Component>();
        lines.add(block.getName().withStyle(ChatFormatting.BOLD));

        var cells = block instanceof AssemblyBlock assembly ? assembly.cellCount() : 1;
        lines.add(stat("mass", SpaceUnits.mass(RocketLayout.mass(state) * cells * SpaceBalance.KILOGRAMS_PER_WEIGHT_UNIT)));

        var described = lines.size();
        describe(block, lines);

        var holder = block.builtInRegistryHolder();
        var solar = holder.getData(SpaceAgeDataMaps.SPACE_SOLAR_GENERATORS);
        if (solar != null && solar > 0) lines.add(stat("solar", number(solar) + " RF/t"));

        var explosive = RocketLayout.explosive(state);
        if (explosive > 0) lines.add(stat("explosive", SpaceUnits.energy(explosive)));

        var aperture = holder.getData(SpaceAgeDataMaps.BEAM_APERTURE_MATERIALS);
        if (aperture != null && aperture > 0)
            lines.add(stat("aperture", TooltipHelper.getEnergyText((long) (aperture * SpaceBalance.BEAM_RF_PER_GLASS)) + " RF/t"));

        // Capacities only exist on the placed block. Launch ramps preview a design which is not built anywhere.
        if (level != null && level.getBlockState(pos) == state) {
            var energy = level.getCapability(Capabilities.Energy.BLOCK, pos, null);
            if (energy != null && energy.getCapacityAsLong() > 0)
                lines.add(stat("rf_storage", TooltipHelper.getEnergyText(energy.getCapacityAsLong()) + " RF"));

            var fluid = level.getCapability(Capabilities.Fluid.BLOCK, pos, null);
            var volume = 0L;
            for (int slot = 0; fluid != null && slot < fluid.size(); slot++)
                volume += fluid.getCapacityAsLong(slot, FluidResource.EMPTY);
            if (volume > 0) lines.add(stat("fluid_storage", number(volume) + " mB"));
        }

        if (lines.size() == described && !state.is(SpaceAgeBlocks.CUBE_SAT)) lines.add(text("structural"));
        return lines;
    }

    private static void describe(Block block, List<Component> lines) {

        if (block instanceof RocketEngineBlock engine) {
            engine(lines, engine);
        } else if (block == SpaceAgeBlocks.NAVIGATION_COMPUTER.get()) {
            lines.add(text("computer"));
            lines.add(stat("base_steps", String.valueOf(SpaceBalance.BASE_NAVIGATION_STEPS)));
            lines.add(stat("extra_steps", "+1"));
            lines.add(stat("max_steps", String.valueOf(RocketFlightPlanRules.MAX_ACTIONS)));
        } else if (block == SpaceAgeBlocks.ROCKET_COUPLING.get()) {
            lines.add(text("coupling"));
            lines.add(stat("between_segments", text("staging")));
            lines.add(stat("exposed", text("docking")));
        } else if (block == SpaceAgeBlocks.PARACHUTE.get()) {
            lines.add(text("parachute"));
            lines.add(stat("braking", number(SpaceBalance.PARACHUTE_DELTA_V) + " m/s"));
            lines.add(stat("reference_mass", number(SpaceBalance.PARACHUTE_REFERENCE_MASS) + " kg"));
        } else if (block == SpaceAgeBlocks.ASTEROID_ANCHOR.get()) {
            lines.add(text("anchor"));
            lines.add(stat("approach", number(SpaceBalance.MAX_ASTEROID_CONNECTION_SPEED) + " m/s"));
            lines.add(stat("landing", number(SpaceBalance.SAFE_ASTEROID_SPEED) + " m/s"));
        } else if (block == SpaceAgeBlocks.CARGO.get()) {
            lines.add(text("cargo"));
            lines.add(stat("capacity", text("one_pair")));
            lines.add(stat("loading", text("sides")));
        } else if (block instanceof VacuumCrafterBlock crafter) {
            crafter(lines, crafter);
        } else if (block == SpaceAgeBlocks.ANTENNA.get()) {
            lines.add(text("antenna"));
            lines.add(stat("power", SpaceBalance.ANTENNA_RF + " RF/t"));
        } else if (block == SpaceAgeBlocks.SPACE_SCANNER.get()) {
            lines.add(text("scanner"));
            lines.add(stat("range", number(SpaceBalance.SCAN_RANGE / 1000) + " km"));
            lines.add(stat("survey", TooltipHelper.getEnergyText(SpaceBalance.SCAN_RF) + " RF"));
            lines.add(stat("earth", text("per_radius", number(SpaceBalance.EARTH_SCAN_RF_PER_BLOCK))));
        } else if (block == SpaceAgeBlocks.BEAM_APERTURE.get()) {
            lines.add(text("beam"));
            lines.add(text("frame"));
            lines.add(stat("arm_length", text("blocks", SpaceAgeConfig.apertureArmLimit())));
            lines.add(stat("receiver", text("up")));
        }
    }

    private static void engine(List<Component> lines, RocketEngineBlock engine) {

        var type = engine.getType();
        var thrust = SpaceAgeConfig.thrust(switch (type) {
            case BASIC -> SpaceAgeConfig.BASIC_THRUST;
            case ELITE -> SpaceAgeConfig.ELITE_THRUST;
            case EXOTIC -> SpaceAgeConfig.EXOTIC_THRUST;
            case ION -> SpaceAgeConfig.ION_THRUST;
        });

        lines.add(stat("size", size(engine)));
        switch (type) {
            case BASIC, ELITE -> {
                var rate = SpaceBalance.CHEMICAL_FUEL_PER_SECOND * (type == Type.ELITE ? SpaceBalance.ELITE_FUEL_MULTIPLIER : 1);
                lines.add(stat("fuel", text("chemical")));
                lines.add(stat("burn", text("burn_ticks", number(rate))));
            }
            case ION -> {
                lines.add(stat("fuel", text("electricity")));
                lines.add(stat("burn", SpaceBalance.ION_RF + " RF/t"));
            }
            case EXOTIC -> {
                lines.add(stat("fuel", Component.translatable("item.oritech.strange_matter")));
                lines.add(stat("burn", number(SpaceBalance.STRANGE_MATTER_PER_SECOND) + " mB/s"));
            }
        }
        if (type == Type.ION) {
            lines.add(stat("vacuum_thrust", SpaceUnits.force(thrust)));
            lines.add(stat("air_thrust", SpaceUnits.force(thrust * SpaceBalance.ION_ATMOSPHERE)));
        } else {
            lines.add(stat("thrust", SpaceUnits.force(thrust)));
        }
    }

    private static void crafter(List<Component> lines, VacuumCrafterBlock crafter) {

        var industrial = crafter instanceof VacuumCrafterBlock.Industrial;
        lines.add(text("crafter"));
        lines.add(stat("size", size(crafter)));
        lines.add(stat("loading", text(industrial ? "base_sides" : "sides")));
        lines.add(stat("processing", text(industrial ? "parallel" : "sequential")));
        if (industrial) {
            lines.add(stat("speed", "2.5×"));
            lines.add(stat("power", number(PhysicalCrafting.INDUSTRIAL_RF) + " RF/t"));
        } else {
            var rates = SpaceAgeClientRecipes.vacuum().stream().mapToInt(recipe -> recipe.value().rfPerTick()).summaryStatistics();
            if (rates.getCount() == 0) lines.add(stat("power", text("per_recipe")));
            else if (rates.getMin() == rates.getMax()) lines.add(stat("power", number(rates.getMin()) + " RF/t"));
            else lines.add(stat("power", number(rates.getMin()) + "–" + number(rates.getMax()) + " RF/t"));
        }
    }

    private static String size(AssemblyBlock block) {

        var shape = block.placementPreview();
        if (shape.isEmpty()) return "1×1×1";
        var bounds = shape.bounds();
        return (int) bounds.getXsize() + "×" + (int) bounds.getYsize() + "×" + (int) bounds.getZsize();
    }

    private static String number(double value) {

        return NumberFormat.getNumberInstance(Locale.ROOT).format(value);
    }

    private static MutableComponent text(String key, Object... args) {

        return Component.translatable("tooltip.oritech_space_age.part." + key, args).withStyle(ChatFormatting.GRAY);
    }

    private static Component stat(String key, String value) {

        return stat(key, Component.literal(value));
    }

    private static Component stat(String key, MutableComponent value) {

        return text(key, value.withStyle(ChatFormatting.GOLD));
    }
}
