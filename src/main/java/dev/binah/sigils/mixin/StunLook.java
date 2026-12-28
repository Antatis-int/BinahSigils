package dev.binah.sigils.mixin;

import dev.binah.sigils.PlayerStun;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=Entity.class,remap=false)
abstract class StunLook {
    // Let the mouse handler consume its accumulated deltas so the view cannot jump on recovery.
    @Inject(method={"turn","m_19884_"},at=@At("HEAD"),cancellable=true)
    private void binah$look(double dx,double dy,CallbackInfo ci) {
        if ((Object)this instanceof LocalPlayer p && PlayerStun.active(p)) ci.cancel();
    }
}
