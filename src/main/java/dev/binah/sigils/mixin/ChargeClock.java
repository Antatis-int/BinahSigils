package dev.binah.sigils.mixin;

import dev.binah.sigils.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gate the use tick itself so vanilla, Forge use events, sounds and release strength share one clock. */
@Mixin(value=LivingEntity.class,remap=false)
abstract class ChargeClock implements BondControl.Progress {
    @Unique private boolean binah$half;
    @Shadow protected int f_20936_;
    public void binah$restore(int remaining,boolean half){f_20936_=remaining;binah$half=half;}
    public boolean binah$half(){return binah$half;}
    @Inject(method={"updateUsingItem","m_142106_"},at=@At("HEAD"),cancellable=true)
    private void binah$clock(ItemStack stack,CallbackInfo ci){
        var v=(LivingEntity)(Object)this;
        if(!v.level().isClientSide && Sigils.bond(stack) && !Bonds.checkCharge(v)){v.stopUsingItem();ci.cancel();return;}
        if(BondControl.locked(v)&&BondControl.charging(stack)&&BondSpells.windup(v,stack)){
            binah$half=!binah$half;
            if(binah$half)ci.cancel();
        }
    }
    @Inject(method={"stopUsingItem","m_5810_"},at=@At("HEAD"))
    private void binah$reset(CallbackInfo ci){
        binah$half=false;
        if((Object)this instanceof ServerPlayer p)Bonds.cancel(p);
    }
    @ModifyVariable(method={"travel","m_7023_"},at=@At("HEAD"),argsOnly=true,ordinal=0)
    private Vec3 binah$intent(Vec3 input){return BondControl.intent((LivingEntity)(Object)this,input);}
    @Inject(method={"jumpFromGround","m_6135_","jumpInLiquid","m_203347_"},at=@At("HEAD"),cancellable=true)
    private void binah$jump(CallbackInfo ci){if(BondControl.jump((LivingEntity)(Object)this))ci.cancel();}
}

