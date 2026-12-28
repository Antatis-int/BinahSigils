package dev.binah.sigils.mixin;

import dev.binah.sigils.Prisons;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.RelativeMovement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.Set;

@Mixin(value=ServerPlayer.class,remap=false)
abstract class PrisonPlayer {
    @Inject(method={"teleportTo(DDD)V","m_6021_"},at=@At("HEAD"),cancellable=true)
    private void binah$jump(double x,double y,double z,CallbackInfo ci){
        if(Prisons.teleport((ServerPlayer)(Object)this,x,y,z))ci.cancel();
    }
    @Inject(method={"teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V","m_8999_"},at=@At("HEAD"),cancellable=true)
    private void binah$place(ServerLevel level,double x,double y,double z,float yaw,float pitch,CallbackInfo ci){
        ServerPlayer p=(ServerPlayer)(Object)this;
        if(p.level()==level&&Prisons.teleport(p,x,y,z))ci.cancel();
    }
    @Inject(method={"teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z","m_264318_"},at=@At("HEAD"),cancellable=true)
    private void binah$command(ServerLevel level,double x,double y,double z,Set<RelativeMovement> flags,float yaw,float pitch,CallbackInfoReturnable<Boolean> ci){
        ServerPlayer p=(ServerPlayer)(Object)this;
        if(p.level()==level&&Prisons.teleport(p,x,y,z))ci.setReturnValue(false);
    }
}
