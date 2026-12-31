package rearth.oritech.spaceage.client.rocket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import rearth.oritech.spaceage.client.rocket.RocketSounds.Loop;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;

import java.util.UUID;

/**
 * One loop attached to a flying rocket. Bigger engine clusters are louder and deeper.
 */
final class RocketSoundInstance extends AbstractTickableSoundInstance {

    private final UUID rocketId;
    private final Loop loop;

    RocketSoundInstance(ActiveRocketData rocket, Loop loop, long time) {

        super(loop.sound.value(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.rocketId = rocket.getRocketId();
        this.loop = loop;
        looping = true;
        volume = 0;
        follow(rocket, time);
        pitch = targetPitch(loop.power(rocket, time));
    }

    @Override
    public boolean canStartSilent() {

        return true;
    }

    @Override
    public void tick() {

        var level = Minecraft.getInstance().level;
        var rocket = level == null ? null : RocketClientController.getRocket(rocketId);
        var power = 0f;
        if (rocket != null) {
            var time = level.getGameTime();
            follow(rocket, time);
            if (inRange()) power = loop.power(rocket, time);
        }

        // Fade in and out over a few ticks. Keep the pitch while fading out.
        volume = Mth.lerp(.25f, volume, targetVolume(power));
        if (power > 0) pitch = Mth.lerp(.1f, pitch, targetPitch(power));
        else if (volume < .01f) stop();
    }

    private void follow(ActiveRocketData rocket, long time) {

        var position = RocketSimulationController.getRocketPosition(rocket.getFlight(), time);
        x = position.x;
        y = position.y;
        z = position.z;
    }

    private boolean inRange() {

        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        return camera.distanceToSqr(x, y, z) <= loop.range() * loop.range();
    }

    private float targetVolume(float power) {

        if (power <= 0) return 0;
        return loop == Loop.REENTRY ? power : Math.min(1, .5f + .1f * power);
    }

    private float targetPitch(float power) {

        return loop == Loop.REENTRY ? 1 : 1.1f - Math.min(.35f, .04f * power);
    }
}
