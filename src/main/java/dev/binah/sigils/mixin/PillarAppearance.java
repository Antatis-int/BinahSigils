package dev.binah.sigils.mixin;

import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Leave BinahProjectileOverride's user settings and all other projectiles alone. */
@Pseudo
@Mixin(targets = "dev.binah.override.Rules", remap = false)
abstract class PillarAppearance {
    @Inject(method = "eligible(Ljava/lang/Class;Ljava/lang/String;ZZLjava/util/List;Z)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void binah$keepPillar(Class<?> type, String id, boolean vanilla, boolean modded,
            List<? extends String> excluded, boolean auto, CallbackInfoReturnable<Boolean> result) {
        if ("binah_sigils:pillar".equals(id)) result.setReturnValue(false);
    }
}
