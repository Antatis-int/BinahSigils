package dev.binah.sigils.mixin;

import dev.binah.sigils.SigilGems;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketedGems;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.socket.WithdrawalRecipe",remap=false)
abstract class SigilWithdrawal {
    @Inject(method={"matches","m_5818_"},at=@At("HEAD"),cancellable=true)
    private void binah$legacyMatch(Container inputs,Level level,CallbackInfoReturnable<Boolean> result) {
        var base=inputs.getItem(1);
        if (!SigilGems.unsafe(base)) return;
        result.setReturnValue(base.getCount()==1 && inputs.getItem(2).is(Adventure.Items.SIGIL_OF_WITHDRAWAL.get())
                && SigilGems.recoverable(base)!=null);
    }

    // Keep the original onCraft path for stripping UUIDs, returning items, full
    // inventories and clearing the base. Only replace its compacted input list.
    @Redirect(method="onCraft",at=@At(value="INVOKE",target="Ldev/shadowsoffire/apotheosis/adventure/socket/SocketHelper;getGems(Lnet/minecraft/world/item/ItemStack;)Ldev/shadowsoffire/apotheosis/adventure/socket/SocketedGems;"))
    private SocketedGems binah$withdrawAll(ItemStack base) {
        if (SigilGems.unsafe(base)) {
            var all=SigilGems.recoverable(base);
            if (all!=null) return all;
        }
        return SocketHelper.getGems(base);
    }
}
