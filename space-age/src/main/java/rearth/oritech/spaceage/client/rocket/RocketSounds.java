package rearth.oritech.spaceage.client.rocket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.block.basic.RocketEngineBlock.Type;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketFlight;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Starts the engine and reentry loops of visible rockets, and the single sounds between launch and touchdown.
 */
final class RocketSounds {

    private static final int IGNITION_TICKS = 20; // a rocket first seen later than this is already flying

    private static final Map<UUID, Map<Loop, RocketSoundInstance>> PLAYING = new HashMap<>();

    private RocketSounds() {
    }

    static void clear() {

        PLAYING.clear();
    }

    static void removed(UUID rocket) {

        // The loops notice that their rocket is gone and fade out on their own.
        PLAYING.remove(rocket);
    }

    static void tick(ClientLevel level, ActiveRocketData rocket, long time, Vec3 camera) {

        var flight = rocket.getFlight();
        var position = RocketSimulationController.getRocketPosition(flight, time);
        var distance = camera.distanceTo(position);
        if (distance > SpaceAgeSounds.ROCKET_RANGE) return;

        var sounds = Minecraft.getInstance().getSoundManager();
        var playing = PLAYING.computeIfAbsent(rocket.getRocketId(), ignored -> new EnumMap<>(Loop.class));
        for (var loop : Loop.values()) {
            var current = playing.get(loop);
            if (current != null && sounds.isActive(current)) continue;
            if (distance > loop.range() || loop.power(rocket, time) <= 0) continue;

            var sound = new RocketSoundInstance(rocket, loop, time);
            sounds.play(sound);
            playing.put(loop, sound);
            if (current == null && loop.ignites && flight.reentryTick() < 0 && time - flight.launchTick() < IGNITION_TICKS)
                play(level, position, SpaceAgeSounds.ROCKET_IGNITION);
        }

        if (RocketThrusters.parachuteOpen(flight, time) && !RocketThrusters.parachuteOpen(flight, time - 1) && hasParachute(rocket))
            play(level, position, SpaceAgeSounds.ROCKET_PARACHUTE);
    }

    static void touchdown(ClientLevel level, RocketFlight flight) {

        play(level, Vec3.atBottomCenterOf(flight.impactPosition()), SpaceAgeSounds.ROCKET_TOUCHDOWN);
    }

    private static boolean hasParachute(ActiveRocketData rocket) {

        return rocket.getStaticSegments().values().stream().flatMap(segment -> segment.blocks().stream())
                .anyMatch(block -> block.state().is(SpaceAgeBlocks.PARACHUTE));
    }

    private static void play(ClientLevel level, Vec3 position, Holder<SoundEvent> sound) {

        level.playLocalSound(position.x, position.y, position.z, sound.value(), SoundSource.BLOCKS, 1, 1, false);
    }

    enum Loop {
        ENGINE(SpaceAgeSounds.ROCKET_ENGINE, true),
        EXOTIC(SpaceAgeSounds.ROCKET_EXOTIC, true),
        ION(SpaceAgeSounds.ROCKET_ION, false),
        REENTRY(SpaceAgeSounds.ROCKET_REENTRY, false);

        final Holder<SoundEvent> sound;
        final boolean ignites;

        Loop(Holder<SoundEvent> sound, boolean ignites) {

            this.sound = sound;
            this.ignites = ignites;
        }

        private static Loop of(Type engine) {

            return switch (engine) {
                case ION -> ION;
                case EXOTIC -> EXOTIC;
                default -> ENGINE;
            };
        }

        float range() {

            return sound.value().getRange(1);
        }

        /**
         * Combined scale of the firing engines, or the plasma strength for reentry. Zero means silence.
         */
        float power(ActiveRocketData rocket, double time) {

            var flight = rocket.getFlight();
            if (this == REENTRY) return (float) RocketThrusters.reentryHeat(flight, time);

            var power = 0f;
            for (var nozzle : RocketEffects.nozzles(rocket)) {
                if (of(nozzle.type()) == this && RocketThrusters.firing(nozzle, flight, time)) power += nozzle.scale();
            }
            return power;
        }
    }
}
