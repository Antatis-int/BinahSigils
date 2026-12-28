package dev.binah.sigils.mixin;

import dev.binah.sigils.Sigils;
import dev.binah.sigils.SigilAffix;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootController;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import java.util.Set;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.mutable.MutableInt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.loot.LootRarity$LootRule", remap=false)
abstract class SigilLootRule {
    // Apply the uncommon substitution through the native ability roll so that
    // rarity, strength, item naming and the remaining rules stay with Apotheosis.
    @Inject(method="execute", at=@At("HEAD"), cancellable=true)
    private void binah$skipUnavailableStats(ItemStack stack, LootRarity rarity,
            Set<DynamicHolder<? extends Affix>> selected, MutableInt sockets, RandomSource random, CallbackInfo ci) {
        var original=(LootRarity.LootRule)(Object)this;
        if (original.type()!=AffixType.STAT && original.type()!=AffixType.ABILITY) return;
        if (Sigils.kind(stack)==null) return;
        if (!Sigils.LOOT_CATEGORY.equals(LootCategory.forItem(stack).getName())) return;
        var rule=SigilAffix.effectiveRule(stack,rarity,original);
        if (rule!=original) {
            rule.execute(stack,rarity,selected,sockets,random);
            ci.cancel();
        } else if (original.type()==AffixType.STAT && LootController.getAvailableAffixes(stack,rarity,selected,AffixType.STAT).isEmpty()) {
            ci.cancel();
        }
    }
}
