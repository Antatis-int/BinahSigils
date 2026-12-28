package dev.binah.sigils.mixin;

import dev.binah.sigils.BinahModel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Binah animation also tests the slot's use action directly while swinging. */
@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.Oooo00oO0OoOooo00o00O00o", remap = false)
abstract class YsmPillarSlot {
    @Inject(method = "Oo0Oo0o00O00Oo0OOoOOoooo(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;",
            require = 0, at = @At("HEAD"), cancellable = true)
    private static void binah$hideSlot(LivingEntity entity, EquipmentSlot slot, CallbackInfoReturnable<ItemStack> result) {
        if (slot == EquipmentSlot.MAINHAND && BinahModel.ownsCharge(entity)) result.setReturnValue(ItemStack.EMPTY);
    }
}
