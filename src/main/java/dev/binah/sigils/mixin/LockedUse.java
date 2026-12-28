package dev.binah.sigils.mixin;

import dev.binah.sigils.BondCooldown;
import net.minecraft.core.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Keep the original item identity even if the last item in the stack was consumed. */
@Mixin(value=ItemStack.class,remap=false)
abstract class LockedUse {
    @Shadow(aliases="f_41589_") @Final private Item item;
    @Inject(method={"use","m_41682_"},at=@At("RETURN"))
    private void binah$instant(Level level,Player p,InteractionHand hand,CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci){
        if(!level.isClientSide && ci.getReturnValue().getResult().consumesAction() && !p.isUsingItem())BondCooldown.used(p,item);
    }
    @Inject(method={"useOn","m_41661_","onItemUseFirst"},at=@At("RETURN"))
    private void binah$block(UseOnContext context,CallbackInfoReturnable<InteractionResult> ci){
        Player p=context.getPlayer();
        if(p!=null && ci.getReturnValue().consumesAction() && !p.isUsingItem())BondCooldown.used(p,item);
    }
    @Inject(method={"interactLivingEntity","m_41647_"},at=@At("RETURN"))
    private void binah$entity(Player p,LivingEntity target,InteractionHand hand,CallbackInfoReturnable<InteractionResult> ci){
        if(ci.getReturnValue().consumesAction() && !p.isUsingItem())BondCooldown.used(p,item);
    }
    @Inject(method={"finishUsingItem","m_41671_"},at=@At("RETURN"))
    private void binah$finish(Level level,LivingEntity v,CallbackInfoReturnable<ItemStack> ci){BondCooldown.used(v,item);}
    @Inject(method={"releaseUsing","m_41674_"},at=@At("RETURN"))
    private void binah$release(Level level,LivingEntity v,int left,CallbackInfo ci){BondCooldown.used(v,item);}
    @Inject(method={"mineBlock","m_41686_"},at=@At("RETURN"))
    private void binah$mine(Level level,BlockState state,BlockPos pos,Player p,CallbackInfo ci){BondCooldown.used(p,item);}
}
