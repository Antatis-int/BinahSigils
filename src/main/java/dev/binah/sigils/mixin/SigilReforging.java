package dev.binah.sigils.mixin;

import dev.binah.sigils.Sigils;
import dev.binah.sigils.SigilAffix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootController;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import java.util.Set;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.loot.LootController", remap=false)
abstract class SigilReforging {
    // The 7.4.8 preview throws when it cannot build an affix name. Leave all
    // result slots empty for unsupported materials without consuming the item.
    @Inject(method="createLootItem(Lnet/minecraft/world/item/ItemStack;Ldev/shadowsoffire/apotheosis/adventure/loot/LootCategory;Ldev/shadowsoffire/apotheosis/adventure/loot/LootRarity;Lnet/minecraft/util/RandomSource;)Lnet/minecraft/world/item/ItemStack;",
            at=@At("HEAD"), cancellable=true)
    private static void binah$checkPool(ItemStack stack, LootCategory category, LootRarity rarity,
                                        RandomSource random, CallbackInfoReturnable<ItemStack> result) {
        if (!Sigils.LOOT_CATEGORY.equals(category.getName())) return;
        if (!SigilAffix.supports(rarity)) {
            result.setReturnValue(ItemStack.EMPTY);
            return;
        }
        for (var original : rarity.getRules()) {
            var rule=SigilAffix.effectiveRule(stack,rarity,original);
            if (rule.chance() < 1 || rule.type()==AffixType.SOCKET || rule.type()==AffixType.DURABILITY) continue;
            if (!LootController.getAvailableAffixes(stack,rarity,Set.of(),rule.type()).isEmpty()) return;
        }
        result.setReturnValue(ItemStack.EMPTY);
    }
}
