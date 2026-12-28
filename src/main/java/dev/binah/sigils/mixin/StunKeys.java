package dev.binah.sigils.mixin;

import dev.binah.sigils.StunClient;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=KeyMapping.class,remap=false)
abstract class StunKeys {
    @Shadow(aliases={"f_90818_"}) private int clickCount;

    // Forge's toggle mappings read the raw state directly, but write it through this setter.
    @ModifyVariable(method={"setDown","m_7249_"},at=@At("HEAD"),argsOnly=true)
    private boolean binah$press(boolean down) {
        return down && !StunClient.blocked((KeyMapping)(Object)this);
    }
    @Inject(method={"isDown","m_90857_"},at=@At("RETURN"),cancellable=true)
    private void binah$held(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && StunClient.blocked((KeyMapping)(Object)this)) result.setReturnValue(false);
    }
    @Inject(method={"consumeClick","m_90859_"},at=@At("HEAD"),cancellable=true)
    private void binah$click(CallbackInfoReturnable<Boolean> result) {
        if (clickCount>0 && StunClient.blocked((KeyMapping)(Object)this)) {
            clickCount=0;
            result.setReturnValue(false);
        }
    }
}
