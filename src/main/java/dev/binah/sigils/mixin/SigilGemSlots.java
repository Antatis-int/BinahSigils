package dev.binah.sigils.mixin;

import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.bonus.GemBonus;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.socket.gem.Gem", remap=false)
public interface SigilGemSlots {
    @Accessor("bonusMap") Map<LootCategory,GemBonus> binah$getBonusMap();
}
