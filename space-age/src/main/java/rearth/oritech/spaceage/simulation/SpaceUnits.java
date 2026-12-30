package rearth.oritech.spaceage.simulation;

import java.util.Locale;

/**
 * Scales physical values to units with at most three readable digits before the decimal point.
 */
public final class SpaceUnits {

    private static final String[] MASS = {"t", "kt", "Mt", "Gt"};
    private static final String[] ENERGY = {"kJ", "MJ", "GJ", "TJ", "PJ", "EJ"};
    private static final String[] FORCE = {"kN", "MN", "GN", "TN"};

    private SpaceUnits() {
    }

    public static String mass(double kilograms) {

        // Small craft parts stay in kilograms.
        return kilograms < 1_000 ? digits(kilograms) + " kg" : scaled(kilograms / 1_000, MASS);
    }

    public static String energy(double joules) {

        return scaled(joules / 1_000, ENERGY);
    }

    public static String force(double newtons) {

        return newtons < 1_000 ? digits(newtons) + " N" : scaled(newtons / 1_000, FORCE);
    }

    private static String scaled(double value, String[] units) {

        var unit = 0;
        // Compare the rounded value, so 999.9 becomes 1.00 of the next unit.
        while (unit < units.length - 1 && Math.round(value) >= 1_000) {
            value /= 1_000;
            unit++;
        }
        return digits(value) + " " + units[unit];
    }

    private static String digits(double value) {

        return String.format(Locale.ROOT, value >= 99.95 || value == 0 ? "%,.0f" : value >= 9.995 ? "%.1f" : "%.2f", value);
    }
}
