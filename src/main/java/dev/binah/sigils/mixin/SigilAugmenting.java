package dev.binah.sigils.mixin;

import dev.binah.sigils.Sigils;
import dev.binah.sigils.StatAffix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu",remap=false)
abstract class SigilAugmenting {
    @Inject(method="computeItemAffixes",at=@At("RETURN"),cancellable=true)
    private static void binah$effectiveCaps(ItemStack stack,CallbackInfoReturnable<List<AffixInstance>> result) {
        if (Sigils.kind(stack)==null) return;
        result.setReturnValue(result.getReturnValue().stream().map(StatAffix::forMenu).toList());
    }
}
