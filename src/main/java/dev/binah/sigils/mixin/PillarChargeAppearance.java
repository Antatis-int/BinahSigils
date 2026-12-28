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

/** The optional Binah override maps chargeable stacks to bows for YSM's animation queries. */
@Pseudo
@Mixin(targets = "dev.binah.override.BinahChargeItems", remap = false)
abstract class PillarChargeAppearance {
    @Inject(method = "animationStack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void binah$ownCharge(LivingEntity player, ItemStack held, CallbackInfoReturnable<ItemStack> result) {
        if (result.getReturnValue() != held && held != null && held == player.getMainHandItem() && BinahModel.ownsCharge(player))
            result.setReturnValue(held);
    }

    @Inject(method = "readAnimationSlotStack", at = @At("HEAD"), cancellable = true, require = 0)
    private static void binah$skipBowSlot(LivingEntity player, EquipmentSlot slot, CallbackInfoReturnable<ItemStack> result) {
        if (slot == EquipmentSlot.MAINHAND && BinahModel.ownsCharge(player)) result.setReturnValue(ItemStack.EMPTY);
    }
}
