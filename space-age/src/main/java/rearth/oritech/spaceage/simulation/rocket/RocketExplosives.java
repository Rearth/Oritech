package rearth.oritech.spaceage.simulation.rocket;

import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment.BlockData;

import java.util.Collection;

/**
 * Payload values are captured at launch, so compiled legs survive reloads consistently.
 */
public final class RocketExplosives {

    private RocketExplosives() {
    }

    public static double installed(Collection<BlockData> blocks) {

        return blocks.stream().mapToDouble(block -> RocketLayout.explosive(block.state())).sum();
    }

    public static double remaining(ActiveRocketData rocket) {

        return rocket.getStaticSegments().entrySet().stream().mapToDouble(e ->
                e.getValue().payloadEnergyJoules() + rocket.getDynamicSegments().get(e.getKey()).availableFuelBurnTimeTicks
                        * SpaceBalance.FUEL_ENERGY_PER_BURN_TICK).sum();
    }

    public static float worldStrength(double totalEnergy) {

        return (float) Math.clamp(4 * Math.cbrt(Math.max(0, totalEnergy) / SpaceBalance.WORLD_EXPLOSION_ENERGY), 0, 32);
    }
}
