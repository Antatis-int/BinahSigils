package dev.binah.sigils.mixin;

import dev.binah.sigils.SigilGems;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketedGems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper",remap=false)
abstract class SigilSocketCache {
    // A malformed rarity must never reach the legacy parser, even for vanilla attribute queries.
    @Inject(method="getGemsImpl",at=@At("HEAD"),cancellable=true)
    private static void binah$malformed(ItemStack stack,CallbackInfoReturnable<SocketedGems> result) {
        if (SigilGems.malformed(stack)) result.setReturnValue(SocketedGems.EMPTY);
    }

    @Inject(method="hashSockets",at=@At("RETURN"),cancellable=true)
    private static void binah$refresh(ItemStack stack,CallbackInfoReturnable<Integer> result) {
        int revision=SigilGems.revision(stack);
        if (revision!=0) result.setReturnValue(result.getReturnValueI()+revision);
    }
}
