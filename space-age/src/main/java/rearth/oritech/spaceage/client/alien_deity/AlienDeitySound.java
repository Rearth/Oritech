package rearth.oritech.spaceage.client.alien_deity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.entity.AlienDeityEntity.Mood;
import rearth.oritech.spaceage.init.SpaceAgeSounds;

/**
 * Follows the deity while it stays in one mood, and fades out as soon as the activity ends or is interrupted.
 */
public final class AlienDeitySound extends AbstractTickableSoundInstance {

    private static final float FADE = .15f; // volume per tick

    private final AlienDeityEntity deity;
    private final Mood mood;

    private AlienDeitySound(AlienDeityEntity deity, Mood mood, Holder<SoundEvent> event, boolean looping) {

        super(event.value(), deity.getSoundSource(), SoundInstance.createUnseededRandom());
        this.deity = deity;
        this.mood = mood;
        this.looping = looping;
        follow();
    }

    public static void moodChanged(AlienDeityEntity deity) {

        var sound = switch (deity.mood()) {
            case CONSUMING -> new AlienDeitySound(deity, Mood.CONSUMING, SpaceAgeSounds.DEITY_CONSUME, false);
            case FIRING -> new AlienDeitySound(deity, Mood.FIRING, SpaceAgeSounds.DEITY_BEAM, true);
            default -> null;
        };
        if (sound != null) Minecraft.getInstance().getSoundManager().queueTickingSound(sound);
    }

    @Override
    public boolean canPlaySound() {

        return !deity.isSilent();
    }

    @Override
    public void tick() {

        if (deity.isRemoved() || deity.mood() != mood) volume -= FADE;
        if (volume <= 0) {
            stop();
            return;
        }
        follow();
    }

    private void follow() {

        var eye = deity.eye(1);
        x = eye.x;
        y = eye.y;
        z = eye.z;
    }
}
