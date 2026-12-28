package dev.binah.sigils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.event.PlayLevelSoundEvent;

/** Listener coordinates keep the entire sample in front of the camera, including its tail. */
public final class LocalCastSound extends SimpleSoundInstance {
    LocalCastSound(SoundEvent sound, SoundSource source, float volume, float pitch) {
        super(sound.getLocation(), source, volume, pitch, SoundInstance.createUnseededRandom(),
                false, 0, Attenuation.NONE, 0, 0, -1, true);
    }

    static void onCast(PlayLevelSoundEvent.AtEntity event) {
        if (!event.getLevel().isClientSide || event.getSound() == null) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || event.getEntity() != mc.player) return;
        var sound = event.getSound().value();
        if (sound != SigilSounds.FAIRY.get() && sound != SigilSounds.FIRE.get()
                && sound != SigilSounds.LOCK_READY.get() && sound != SigilSounds.CHAIN.get()
                && sound != SigilSounds.LOCK.get() && sound != SigilSounds.SHOCKWAVE.get()) return;
        // Only replace the local copy of the server-confirmed cast. Seeker volleys
        // share the Fairy clip but arrive as positional events and never enter here.
        event.setCanceled(true);
        mc.getSoundManager().play(new LocalCastSound(sound, event.getSource(),
                event.getNewVolume(), event.getNewPitch()));
    }
}
