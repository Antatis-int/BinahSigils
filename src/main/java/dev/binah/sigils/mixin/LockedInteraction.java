package dev.binah.sigils.mixin;

import dev.binah.sigils.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Entity-owned uses such as feeding animals and filling buckets bypass ItemStack.interactLivingEntity. */
@Mixin(value=Player.class,remap=false)
abstract class LockedInteraction {
    @Unique private ItemStack binah$before;
    @Inject(method={"interactOn","m_36157_"},at=@At("HEAD"))
    private void binah$beforeUse(Entity target,InteractionHand hand,CallbackInfoReturnable<InteractionResult> ci){
        if((Object)this instanceof ServerPlayer p && BondControl.locked(p))binah$before=p.getItemInHand(hand).copy();
    }
    @Inject(method={"interactOn","m_36157_"},at=@At("RETURN"))
    private void binah$afterUse(Entity target,InteractionHand hand,CallbackInfoReturnable<InteractionResult> ci){
        var before=binah$before;binah$before=null;
        if(before!=null && !before.isEmpty() && ci.getReturnValue().consumesAction() && (Object)this instanceof ServerPlayer p
                && !p.isUsingItem() && !ItemStack.matches(before,p.getItemInHand(hand)))BondCooldown.used(p,before.getItem());
    }
}
