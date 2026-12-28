package dev.binah.sigils.mixin;

import dev.binah.sigils.LocalCastSound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 1.20.1 subtitles interpret even listener-relative coordinates as world positions. */
@Mixin(value = SubtitleOverlay.class, remap = false)
abstract class CastSubtitle {
    @ModifyVariable(method = {"onPlaySound", "m_6985_"}, at = @At("HEAD"), argsOnly = true, require = 0)
    private SoundInstance binah$localCaption(SoundInstance sound) {
        if (!(sound instanceof LocalCastSound)) return sound;
        var player = Minecraft.getInstance().player;
        if (player == null) return sound;
        var front = player.getEyePosition().add(player.getLookAngle().scale(16));
        // Only the caption receives this location. No second sound is played.
        return new SimpleSoundInstance(sound.getLocation(), sound.getSource(), 1, 1,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                front.x, front.y, front.z, false);
    }
}
