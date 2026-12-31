package rearth.oritech.client.cablesurfer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import rearth.oritech.client.init.ParticleContent;

public class ZiplineFxHandler {

    private static final Map<UUID, ZiplineSoundInstance> ACTIVE_SOUNDS = new HashMap<>();

    public static void tick() {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null) {
            clearActiveSounds();
            return;
        }

        var soundManager = client.getSoundManager();
        var canPlayZiplineSound = client.options.getFinalSoundSourceVolume(SoundSource.PLAYERS) > 0f;

        // Evict stale sounds first so dimension changes, reloads, or muted rides don't leak players or block restarts
        cleanupInactiveSounds(level, soundManager);

        for (var player : level.players()) {
            handlePlayerFX(player, soundManager, canPlayZiplineSound);
        }
    }

    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearActiveSounds();
    }

    private static void clearActiveSounds() {
        ACTIVE_SOUNDS.values().forEach(ZiplineSoundInstance::stopSound);
        ACTIVE_SOUNDS.clear();
    }

    static void cleanupInactiveSounds(Level level, SoundManager soundManager) {
        ACTIVE_SOUNDS.entrySet().removeIf(entry -> {
            var sound = entry.getValue();
            var player = sound.getPlayer();
            if (sound.isStopped() || !soundManager.isActive(sound)) {
                return true;
            }
            if (player.isRemoved() || player.level() != level || !ClientZiplineHandler.isZiplining(player)) {
                sound.stopSound();
                soundManager.stop(sound);
                return true;
            }
            return false;
        });
    }

    static void handlePlayerFX(Player player, SoundManager soundManager, boolean canPlayZiplineSound) {

        if (!ClientZiplineHandler.isZiplining(player)) {
            return;
        }

        var existing = ACTIVE_SOUNDS.get(player.getUUID());
        if (existing != null && existing.getPlayer() != player) {
            existing.stopSound();
            soundManager.stop(existing);
            ACTIVE_SOUNDS.remove(player.getUUID());
            existing = null;
        }

        // Only track sound instances that actually started; avoids leaking entries when volume is 0 or channels are full
        if (existing == null && canPlayZiplineSound) {
            var sound = new ZiplineSoundInstance(player);
            if (soundManager.play(sound) != SoundEngine.PlayResult.NOT_STARTED) {
                ACTIVE_SOUNDS.put(player.getUUID(), sound);

                player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.IRON_TRAPDOOR_OPEN, player.getSoundSource(), 0.5f, 0.5f, false);
                player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.CHAIN_PLACE, player.getSoundSource(), 0.2f, 1f, false);
            }
        }

        spawnParticles(player);
    }

    private static void spawnParticles(Player player) {
        var random = player.level().getRandom();
        var speed = player.getDeltaMovement().length();

        if (speed < 0.1) return;

        // scale with speed
        if (random.nextFloat() < (speed / 2.0f)) {

            double wireY = player.getY() + ClientZiplineHandler.HANG_OFFSET + 0.38;

            var vel = player.getDeltaMovement().scale(1.0);

            ParticleContent.addParticle(player.level(),
                    ParticleTypes.ELECTRIC_SPARK,
                    player.getX(), wireY, player.getZ(),
                    vel.x + (random.nextFloat() - 0.5) * 0.2,
                    vel.y + random.nextFloat() * 0.2,
                    vel.z + (random.nextFloat() - 0.5) * 0.2
            );

            // scrape sound sometimes
            if (random.nextFloat() > 0.85) {
                player.level().playLocalSound(player.getX(), wireY, player.getZ(),
                        SoundEvents.CHAIN_HIT, player.getSoundSource(), 0.3f, 2.0f, false);
            }
        }
    }

}
