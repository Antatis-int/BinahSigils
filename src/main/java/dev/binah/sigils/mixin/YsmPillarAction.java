package dev.binah.sigils.mixin;

import dev.binah.sigils.BinahModel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** YSM's secondary slot predicate reads the use action independently of the equipment helper. */
@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.O0O0ooOOooOOO00OO0OOOooO", priority = 40, remap = false)
abstract class YsmPillarAction {
    @Redirect(method = "Oo0Oo0o00O00Oo0OOoOOoooo", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;m_6844_(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack binah$skipBowSlot(LivingEntity entity, EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND && BinahModel.ownsCharge(entity)
                ? ItemStack.EMPTY : entity.getItemBySlot(slot);
    }
}
