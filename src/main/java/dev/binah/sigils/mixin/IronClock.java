package dev.binah.sigils.mixin;
import dev.binah.sigils.BondSpells;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="io.redspace.ironsspellbooks.api.magic.MagicData",remap=false)
abstract class IronClock implements BondSpells.Clock {
    @Shadow private ServerPlayer serverPlayer;
    @Shadow private int castDurationRemaining,castDuration;
    @Unique private LivingEntity binah$caster;
    @Unique private boolean binah$half;
    public void binah$owner(LivingEntity v){binah$caster=v;}
    public void binah$sync(int left,boolean half){if(castDurationRemaining>0&&left<=castDuration){castDurationRemaining=left;binah$half=half;}}
    @Inject(method={"initiateCast","resetCastingState"},at=@At("HEAD"),require=0)
    private void binah$reset(CallbackInfo ci){binah$half=false;}
    @Inject(method="handleCastDuration",at=@At("HEAD"),cancellable=true,require=0)
    private void binah$clock(CallbackInfo ci){
        if(!BondSpells.slow(this,serverPlayer!=null?serverPlayer:binah$caster))return;
        binah$half=!binah$half;
        BondSpells.sync(serverPlayer,castDurationRemaining-(binah$half?0:1),castDuration,binah$half);
        if(binah$half)ci.cancel();
    }
}
