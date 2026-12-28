package dev.binah.sigils.mixin;

import dev.binah.sigils.Prisons;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=Entity.class,remap=false)
abstract class PrisonMovement {
    @Inject(method={"collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;","m_20272_"},at=@At("RETURN"),cancellable=true)
    private void binah$edge(Vec3 request,CallbackInfoReturnable<Vec3> ci){
        Vec3 original=ci.getReturnValue(),step=Prisons.collision((Entity)(Object)this,original);
        if(step!=original)ci.setReturnValue(step);
    }
    @org.spongepowered.asm.mixin.Unique private boolean binah$correcting;
    @Inject(method={"setPosRaw(DDD)V","m_20343_"},at=@At("HEAD"),cancellable=true)
    private void binah$position(double x,double y,double z,CallbackInfo ci){
        Entity e=(Entity)(Object)this;
        if(binah$correcting || e.level()==null || e.level().isClientSide)return;
        Vec3 safe=Prisons.crossing(e,x,y,z);
        if(safe==null)return;
        ci.cancel();
        binah$correcting=true;
        try{e.setPosRaw(safe.x,safe.y,safe.z);}finally{binah$correcting=false;}
    }
    @ModifyVariable(method={"move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V","m_6478_"},at=@At("HEAD"),argsOnly=true,ordinal=0)
    private Vec3 binah$phase(Vec3 step){
        Entity e=(Entity)(Object)this;
        return e.noPhysics && !e.level().isClientSide?Prisons.collision(e,step):step;
    }
    @Inject(method={"teleportTo(DDD)V","m_6021_"},at=@At("HEAD"),cancellable=true)
    private void binah$teleport(double x,double y,double z,CallbackInfo ci){
        if(Prisons.teleport((Entity)(Object)this,x,y,z))ci.cancel();
    }
}
