package rearth.oritech.spaceage.init;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;

/**
 * Many events only point to vanilla files in sounds.json, so they can be replaced there without touching code.
 * Fixed ranges are in blocks and must match the attenuation_distance in sounds.json.
 */
public final class SpaceAgeSounds {

    public static final DeferredRegister<SoundEvent> SOUND_EVENTS = DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, OritechSpaceAge.MOD_ID);
    public static final Holder<SoundEvent> PARTICLE_SPACE_LAUNCH = SOUND_EVENTS.register("particle_space_launch", SoundEvent::createVariableRangeEvent);

    // rockets
    public static final float ROCKET_RANGE = 256;
    public static final Holder<SoundEvent> ROCKET_IGNITION = register("rocket_ignition", ROCKET_RANGE);
    public static final Holder<SoundEvent> ROCKET_ENGINE = register("rocket_engine", ROCKET_RANGE);
    public static final Holder<SoundEvent> ROCKET_EXOTIC = register("rocket_exotic", ROCKET_RANGE);
    public static final Holder<SoundEvent> ROCKET_ION = register("rocket_ion", 96);
    public static final Holder<SoundEvent> ROCKET_REENTRY = register("rocket_reentry", ROCKET_RANGE);
    public static final Holder<SoundEvent> ROCKET_PARACHUTE = register("rocket_parachute", 192);
    public static final Holder<SoundEvent> ROCKET_TOUCHDOWN = register("rocket_touchdown", 96);

    // alien deity
    public static final Holder<SoundEvent> DEITY_IDLE = register("alien_deity_idle", 48);
    public static final Holder<SoundEvent> DEITY_CALL = register("alien_deity_call", 128);
    public static final Holder<SoundEvent> DEITY_NOTICE = register("alien_deity_notice", 48);
    public static final Holder<SoundEvent> DEITY_PROD = register("alien_deity_prod", 48);
    public static final Holder<SoundEvent> DEITY_TRANSFORM = register("alien_deity_transform", 48);
    public static final Holder<SoundEvent> DEITY_CONSUME = register("alien_deity_consume", 48);
    public static final Holder<SoundEvent> DEITY_ABSORB = register("alien_deity_absorb", 48);
    public static final Holder<SoundEvent> DEITY_FEED = register("alien_deity_feed", 48);
    public static final Holder<SoundEvent> DEITY_HURT = register("alien_deity_hurt", 64);
    public static final Holder<SoundEvent> DEITY_STUNNED = register("alien_deity_stunned", 64);
    public static final Holder<SoundEvent> DEITY_HELD = register("alien_deity_held", 48);
    public static final Holder<SoundEvent> DEITY_DEATH = register("alien_deity_death", 96);
    public static final Holder<SoundEvent> DEITY_STEP = register("alien_deity_step", 48);
    public static final Holder<SoundEvent> DEITY_SLAM = register("alien_deity_slam", 64);
    public static final Holder<SoundEvent> DEITY_BEAM = register("alien_deity_beam", 64);

    // screens
    public static final Holder<SoundEvent> UI_ROCKET_LAUNCH = SOUND_EVENTS.register("ui_rocket_launch", SoundEvent::createVariableRangeEvent);
    public static final Holder<SoundEvent> UI_SEND_PLAN = SOUND_EVENTS.register("ui_send_plan", SoundEvent::createVariableRangeEvent);

    private SpaceAgeSounds() {
    }

    private static Holder<SoundEvent> register(String name, float range) {

        return SOUND_EVENTS.register(name, id -> SoundEvent.createFixedRangeEvent(id, range));
    }
}
