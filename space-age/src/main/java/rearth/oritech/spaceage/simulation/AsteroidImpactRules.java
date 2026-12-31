package rearth.oritech.spaceage.simulation;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Shared, deliberately small balancing model for planner collision and landing predictions.
 */
public final class AsteroidImpactRules {

    private AsteroidImpactRules() {
    }

    public static int landingUncertaintyBlocks(double distanceFromSurface) {

        return Mth.clamp(32 + (int) Math.ceil(Math.max(0, distanceFromSurface) / 1_000),
                32, 100_000);
    }

    /**
     * Landing for an asteroid released without a target, on the side of Earth it actually hits.
     */
    public static SpaceSimulation.FlightPlanAction landingAt(double offsetX, double offsetY) {

        var x = (int) Math.round(Math.atan2(offsetY, offsetX) / (Math.PI * 2) * SpaceBalance.SURFACE_BLOCKS_PER_CIRCLE);
        return SpaceSimulation.FlightPlanAction.create(SpaceSimulation.ActionType.NAVIGATE_TO)
                .withTarget(SpaceObjects.EARTH_ID).withOrbit(SpaceSimulation.OrbitBand.SURFACE).withLanding(x, 0, 0, 0);
    }

    public static boolean canConnectAsteroid(double relativeSpeed) {

        return relativeSpeed <= SpaceBalance.MAX_ASTEROID_CONNECTION_SPEED;
    }

    /**
     * What happens when a craft arrives at this speed, including the damage and what is left to recover.
     */
    public static ImpactPrediction predictArrival(double rocketMass, SpaceSimulation.SpaceObjectData target,
                                                  double relativeSpeed, SpaceSimulation.SpaceObjectData attached,
                                                  SpaceSimulation.FlightPlanAction action) {

        return predictArrival(rocketMass, target, relativeSpeed, attached, action, 0);
    }

    public static ImpactPrediction predictArrival(double rocketMass, SpaceSimulation.SpaceObjectData target,
                                                  double relativeSpeed, SpaceSimulation.SpaceObjectData attached,
                                                  SpaceSimulation.FlightPlanAction action, double explosiveEnergy) {

        // Payloads only go off when the arrival is too fast.
        var asteroidMass = attached == null ? 0 : attached.mass() * SpaceBalance.KILOGRAMS_PER_ASTEROID_MASS;
        var combinedMass = Math.max(1, rocketMass + asteroidMass);
        var kinetic = combinedMass * relativeSpeed * relativeSpeed * 0.5;
        var safeSpeed = attached == null ? SpaceBalance.MAX_ASTEROID_CONNECTION_SPEED : SpaceBalance.SAFE_ASTEROID_SPEED;
        var explosive = relativeSpeed > safeSpeed ? Math.max(0, explosiveEnergy) : 0;
        var energy = kinetic + explosive;

        var landingX = action.landingX() + action.landingOffsetX();
        var landingZ = action.landingZ() + action.landingOffsetZ();

        // Resource bodies never run out, but hard impacts break pieces off.
        if (target.type() == SpaceObjects.ObjectType.RESOURCE_BODY) {
            var fragments = relativeSpeed > safeSpeed ? createResourceFragments(target, energy) : List.<AsteroidFragment>of();
            return new ImpactPrediction(fragments.isEmpty() ? ArrivalOutcome.SAFE_APPROACH : ArrivalOutcome.ASTEROID_FRAGMENTATION,
                    relativeSpeed, kinetic, 0, fragments.isEmpty() ? FragmentationMode.NONE : FragmentationMode.CHIPPING,
                    fragments, 0, List.of(), landingX, landingZ, explosive, false);
        }

        if (target.type() == SpaceObjects.ObjectType.ASTEROID) {
            var targetMass = Math.max(1, target.mass() * SpaceBalance.KILOGRAMS_PER_ASTEROID_MASS);
            var energyPerKilogram = energy / targetMass;

            // Excavating a small piece does not require energizing the entire deposit.
            var minimumChipEnergy = Math.min(SpaceBalance.MIN_CHIPPED_MASS_KILOGRAMS, targetMass * 0.04)
                    * SpaceBalance.ASTEROID_CHIP_ENERGY_PER_KILOGRAM;

            if (!target.strange() && relativeSpeed > safeSpeed && energy >= minimumChipEnergy) {
                var mode = energyPerKilogram >= SpaceBalance.ASTEROID_BREAKUP_ENERGY_PER_KILOGRAM
                        ? FragmentationMode.CATASTROPHIC : FragmentationMode.CHIPPING;
                var fragments = createFragments(target, energyPerKilogram, mode);
                var fragmentedMass = fragments.stream().mapToDouble(AsteroidFragment::mass).sum();
                var remainingMass = mode == FragmentationMode.CATASTROPHIC ? 0
                        : (float) Math.max(0, target.mass() - fragmentedMass);
                return new ImpactPrediction(ArrivalOutcome.ASTEROID_FRAGMENTATION, relativeSpeed, kinetic, 0,
                        mode, fragments, remainingMass, List.of(), landingX, landingZ, explosive, false);
            }

            return new ImpactPrediction(canConnectAsteroid(relativeSpeed)
                    ? ArrivalOutcome.SAFE_APPROACH : ArrivalOutcome.ROCKET_DESTRUCTION,
                    relativeSpeed, kinetic, 0, FragmentationMode.NONE, List.of(), target.mass(),
                    List.of(), landingX, landingZ, explosive, false);
        }

        // Everything else is a landing. Asteroids falling onto a planet always hit hard.
        ArrivalOutcome outcome = relativeSpeed <= safeSpeed ? ArrivalOutcome.SAFE_APPROACH
                : energy >= SpaceBalance.HEAVY_IMPACT_ENERGY || attached != null
                ? ArrivalOutcome.HEAVY_IMPACT : ArrivalOutcome.ROCKET_DESTRUCTION;
        var craterRadius = outcome == ArrivalOutcome.HEAVY_IMPACT
                ? Mth.clamp((int) Math.round(3 * Math.cbrt(energy / SpaceBalance.HEAVY_IMPACT_ENERGY)), 3, 48) : 0;

        // Fast impacts destroy most of the carried asteroid.
        var recovery = relativeSpeed <= safeSpeed ? 1 : Mth.clamp(0.85 - relativeSpeed / 500, 0.15, 0.8);
        var recovered = attached == null ? List.<SpaceObjects.AsteroidMaterial>of()
                : attached.strange() ? attached.materials() : scaleMaterials(attached.materials(), recovery);

        return new ImpactPrediction(outcome, relativeSpeed, kinetic, craterRadius, FragmentationMode.NONE,
                List.of(), 0, recovered, landingX, landingZ, explosive, attached != null && attached.strange());
    }

    public static List<SpaceObjects.AsteroidMaterial> scaleMaterials(
            List<SpaceObjects.AsteroidMaterial> materials, double fraction) {

        return materials.stream().map(material -> new SpaceObjects.AsteroidMaterial(
                        material.block(), Math.max(0, (int) Math.floor(material.amount() * fraction))))
                .filter(material -> material.amount() > 0).toList();
    }

    private static List<AsteroidFragment> createFragments(SpaceSimulation.SpaceObjectData target,
                                                          double energyPerKilogram, FragmentationMode mode) {

        // Harder hits create more fragments.
        var fragmentedFraction = mode == FragmentationMode.CATASTROPHIC ? 1 : chippedFraction(energyPerKilogram);
        var count = mode == FragmentationMode.CHIPPING
                ? Mth.clamp(2 + (int) (fragmentedFraction / 0.075), 2, 4)
                : Mth.clamp(4 + (int) (energyPerKilogram / 250_000), 4, 8);

        var weights = chunkWeights(count);
        var totalWeight = Arrays.stream(weights).sum();
        var fractions = Arrays.stream(weights).map(weight -> fragmentedFraction * weight / totalWeight).toArray();

        var materials = distributeMaterials(target.materials(), fractions);
        var sourceMass = DenseOres.mass(target.materials());
        var fragments = new ArrayList<AsteroidFragment>();
        for (int index = 0; index < count; index++) {
            var mass = sourceMass == 0 ? (float) (target.mass() * fractions[index])
                    : DenseOres.mass(materials.get(index));
            var radius = materials.get(index).isEmpty() ? (float) (target.radius() * Math.cbrt(fractions[index]))
                    : AsteroidShape.size(materials.get(index)).radius();
            fragments.add(new AsteroidFragment(mass, radius, materials.get(index)));
        }

        fragments.sort(Comparator.comparingDouble(AsteroidFragment::mass).reversed());
        return List.copyOf(fragments);
    }

    /**
     * Cheap surface chips first, then slowly deeper excavation until the whole asteroid breaks.
     */
    private static double chippedFraction(double energyPerKilogram) {

        var easy = SpaceBalance.ASTEROID_EASY_CHIP_FRACTION;
        var easyEnergy = easy * SpaceBalance.ASTEROID_CHIP_ENERGY_PER_KILOGRAM;
        if (energyPerKilogram <= easyEnergy) return energyPerKilogram / SpaceBalance.ASTEROID_CHIP_ENERGY_PER_KILOGRAM;
        var depth = Math.log(energyPerKilogram / easyEnergy)
                / Math.log(SpaceBalance.ASTEROID_BREAKUP_ENERGY_PER_KILOGRAM / easyEnergy);
        return Mth.lerp(Math.min(1, depth), easy, SpaceBalance.ASTEROID_MAX_CHIP_FRACTION);
    }

    /**
     * Each chunk is smaller than the one before.
     */
    private static double[] chunkWeights(int count) {

        var weights = new double[count];
        for (int index = 0; index < count; index++)
            weights[index] = Math.pow(SpaceBalance.ASTEROID_FRAGMENT_SIZE_RATIO, index);
        return weights;
    }

    private static List<AsteroidFragment> createResourceFragments(SpaceSimulation.SpaceObjectData target, double energy) {

        var composition = target.materials().stream().mapToDouble(SpaceObjects.AsteroidMaterial::amount).toArray();
        var averageDensity = DenseOres.mass(target.materials()) / Arrays.stream(composition).sum();

        var totalBlocks = (int) Math.clamp(energy / (SpaceBalance.ASTEROID_CHIP_ENERGY_PER_KILOGRAM
                * SpaceBalance.KILOGRAMS_PER_ASTEROID_MASS * averageDensity), 1, SpaceBalance.MAX_RESOURCE_BODY_BLOCKS);

        // One chunk below 100 blocks, then one more for every tenfold increase.
        var count = Math.max(1, (int) Math.log10(totalBlocks));
        var blocks = partition(totalBlocks, chunkWeights(count));

        var fragments = new ArrayList<AsteroidFragment>();
        for (int index = 0; index < count; index++) {
            var resources = partition(blocks[index], composition);
            var materials = new ArrayList<SpaceObjects.AsteroidMaterial>();
            for (int resource = 0; resource < resources.length; resource++) {
                if (resources[resource] > 0) materials.add(new SpaceObjects.AsteroidMaterial(
                        target.materials().get(resource).block(), resources[resource]));
            }

            fragments.add(new AsteroidFragment(DenseOres.mass(materials), AsteroidShape.size(materials).radius(), materials));
        }

        fragments.sort(Comparator.comparingDouble(AsteroidFragment::mass).reversed());
        return List.copyOf(fragments);
    }

    /**
     * Splits a whole amount by weight. Leftovers go to the entries which were rounded down the most.
     */
    public static int[] partition(int amount, double[] weights) {

        var totalWeight = Arrays.stream(weights).sum();
        var amounts = new int[weights.length];
        var remainders = new double[weights.length];
        var assigned = 0;

        for (int index = 0; index < weights.length; index++) {
            var exact = amount * weights[index] / totalWeight;
            amounts[index] = (int) Math.floor(exact);
            remainders[index] = exact - amounts[index];
            assigned += amounts[index];
        }

        while (assigned < amount) {
            var largest = 0;
            for (int index = 1; index < remainders.length; index++) {
                if (remainders[index] > remainders[largest]) largest = index;
            }
            amounts[largest]++;
            remainders[largest] = -1;
            assigned++;
        }

        return amounts;
    }

    /**
     * Splits the materials between the fragments. Anything not included stays with the asteroid.
     */
    private static List<List<SpaceObjects.AsteroidMaterial>> distributeMaterials(
            List<SpaceObjects.AsteroidMaterial> source, double[] fractions) {

        var result = new ArrayList<List<SpaceObjects.AsteroidMaterial>>();
        for (int index = 0; index < fractions.length; index++) result.add(new ArrayList<>());
        var fragmentedFraction = Arrays.stream(fractions).sum();

        for (var material : source) {
            var fragmentedAmount = (int) Math.round(material.amount() * fragmentedFraction);
            var amounts = partition(fragmentedAmount, fractions);
            for (int index = 0; index < amounts.length; index++) {
                if (amounts[index] > 0) result.get(index).add(
                        new SpaceObjects.AsteroidMaterial(material.block(), amounts[index]));
            }
        }

        return result.stream().map(List::copyOf).toList();
    }

    public enum ArrivalOutcome {

        SAFE_APPROACH,
        ROCKET_DESTRUCTION,
        ASTEROID_FRAGMENTATION,
        HEAVY_IMPACT
    }

    public enum FragmentationMode {

        NONE,
        CHIPPING,
        CATASTROPHIC
    }

    public record AsteroidFragment(float mass, float radius,
                                   List<SpaceObjects.AsteroidMaterial> materials) {

        public AsteroidFragment {

            materials = List.copyOf(materials);
        }
    }

    public record ImpactPrediction(ArrivalOutcome outcome, double relativeSpeedMetersPerSecond,
                                   double kineticEnergyJoules, int craterRadiusBlocks,
                                   FragmentationMode fragmentationMode, List<AsteroidFragment> fragments,
                                   float remainingTargetMass,
                                   List<SpaceObjects.AsteroidMaterial> recoverableMaterials,
                                   int landingX, int landingZ, double explosiveEnergyJoules, boolean strange) {

        public ImpactPrediction(ArrivalOutcome outcome, double speed, double kinetic, int crater,
                                FragmentationMode mode, List<AsteroidFragment> fragments, float remaining,
                                List<SpaceObjects.AsteroidMaterial> materials, int x, int z) {

            this(outcome, speed, kinetic, crater, mode, fragments, remaining, materials, x, z, 0, false);
        }

        public double totalEnergyJoules() {

            return kineticEnergyJoules + explosiveEnergyJoules;
        }

        public int fragmentCount() {

            return fragments.size();
        }
    }
}
