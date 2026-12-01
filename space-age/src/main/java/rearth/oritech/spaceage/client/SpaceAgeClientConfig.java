package rearth.oritech.spaceage.client;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class SpaceAgeClientConfig {

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ROCKET_CAMERA_SHAKE;

    static {
        var builder = new ModConfigSpec.Builder();
        ROCKET_CAMERA_SHAKE = builder.comment("Shake the camera near rocket launches, landings, and impacts.")
                .define("rocketCameraShake", true);
        SPEC = builder.build();
    }

    private SpaceAgeClientConfig() {
    }
}
