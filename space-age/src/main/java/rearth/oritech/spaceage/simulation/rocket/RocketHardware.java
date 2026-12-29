package rearth.oritech.spaceage.simulation.rocket;

import net.minecraft.world.level.block.Block;
import rearth.oritech.spaceage.SpaceAgeConfig;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.SpaceBalance;

/**
 * Hardware is derived from the saved blocks, never supplied by a client.
 */
public record RocketHardware(int basic, int ion, int scanners, int antennas, int elite, int exotic) {

    public RocketHardware(int chemical, int ion, int scanners, int antennas) {

        this(chemical, ion, scanners, antennas, 0, 0);
    }

    public static RocketHardware of(StaticRocketSegment segment) {

        var basic = 0;
        var ion = 0;
        var elite = 0;
        var exotic = 0;
        for (var block : segment.blocks()) {
            if (block.state().getBlock() instanceof RocketEngineBlock engine && RocketEngineBlock.isOrigin(block.state())) {
                switch (engine.getType()) {
                    case BASIC -> basic++;
                    case ELITE -> elite++;
                    case EXOTIC -> exotic++;
                    case ION -> ion++;
                }
            }
        }
        return new RocketHardware(basic, ion, count(segment, SpaceAgeBlocks.SPACE_SCANNER.get()),
                count(segment, SpaceAgeBlocks.ANTENNA.get()), elite, exotic);
    }

    private static int count(StaticRocketSegment segment, Block block) {

        return (int) segment.blocks().stream().filter(b -> b.state().is(block)).count();
    }

    public int chemical() {

        return basic + elite;
    }

    public double chemicalSeconds(DynamicRocketSegment resources) {

        return chemical() == 0 ? 0 : resources.fuel() / fuelCost(1);
    }

    public double chemicalThrust() {

        return basic * SpaceAgeConfig.thrust(SpaceAgeConfig.BASIC_THRUST)
                + elite * SpaceAgeConfig.thrust(SpaceAgeConfig.ELITE_THRUST);
    }

    public double ionThrust() {

        return ion * SpaceAgeConfig.thrust(SpaceAgeConfig.ION_THRUST);
    }

    public double exoticThrust() {

        return exotic * SpaceAgeConfig.thrust(SpaceAgeConfig.EXOTIC_THRUST);
    }

    public double exoticSeconds(DynamicRocketSegment resources) {

        return exotic == 0 ? 0 : resources.strangeMatter / exoticCost(1);
    }

    public double exoticCost(double seconds) {

        return seconds * exotic * SpaceBalance.STRANGE_MATTER_PER_SECOND;
    }

    public double ionSeconds(DynamicRocketSegment resources) {

        return ion == 0 ? 0 : resources.rf() / rfCost(1);
    }

    public boolean usesStationKeepingFuel() {

        return chemical() > 0 || exotic > 0;
    }

    public double fuelCost(double seconds) {

        return seconds * SpaceBalance.CHEMICAL_FUEL_PER_SECOND * (basic + SpaceBalance.ELITE_FUEL_MULTIPLIER * elite);
    }

    public double rfCost(double seconds) {

        return seconds * SpaceBalance.TICKS_PER_SECOND * SpaceBalance.ION_RF * ion;
    }

    public void burn(DynamicRocketSegment resources, double seconds) {

        resources.consumeStrangeMatter(exoticCost(seconds));
        resources.consumeFuel(fuelCost(seconds));
        resources.spendRF(rfCost(seconds));
    }
}
