package dev.binah.sigils.mixin;

import dev.binah.sigils.SigilGems;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prevent a forced CanSocket result from bypassing the sigil category or overwriting a retired gem. */
@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.socket.SocketingRecipe",remap=false)
abstract class SigilSocketGuard {
    @Inject(method={"matches","m_5818_"},at=@At("HEAD"),cancellable=true)
    private void binah$protectUnknownGems(Container inputs,Level level,CallbackInfoReturnable<Boolean> result) {
        var base=inputs.getItem(1);
        if (SigilGems.unsafe(base) || SigilGems.rejects(base,inputs.getItem(2))) result.setReturnValue(false);
    }
}
