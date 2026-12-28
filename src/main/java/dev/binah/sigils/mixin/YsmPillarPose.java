package dev.binah.sigils.mixin;

import dev.binah.sigils.BinahModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The model's bow-use animation contains its own second, baked-in column. */
@Pseudo
@Mixin(targets = {"com.elfmcys.yesstevemodel.o0oOOoOooOoOOO0oOoOOoo00",
        "com.elfmcys.yesstevemodel.oo00OoO0Oo0OO0oOoOoOoOo0"}, remap = false)
abstract class YsmPillarPose {
    @Inject(method = "Oo0Oo0o00O00Oo0OOoOOoooo(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)Ljava/lang/String;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void binah$skipOldColumn(LivingEntity entity, InteractionHand hand, CallbackInfoReturnable<String> result) {
        if (hand == InteractionHand.MAIN_HAND && BinahModel.ownsCharge(entity)) result.setReturnValue("");
    }
}
