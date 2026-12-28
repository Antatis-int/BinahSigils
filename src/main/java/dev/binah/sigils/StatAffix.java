package dev.binah.sigils;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

/** A STAT roll whose value belongs to this cast, not the player's generic attributes. */
public final class StatAffix extends Affix {
    static final Codec<StatAffix> CODEC=Codec.STRING.comapFlatMap(StatAffix::decode, a -> a.stat.id())
            .fieldOf("stat").codec();
    final Stat stat;
    private StatAffix(Stat stat) { super(AffixType.STAT); this.stat=stat; }
    private static DataResult<StatAffix> decode(String id) {
        for (Stat s:Stat.values()) if (s.id().equals(id)) return DataResult.success(new StatAffix(s));
        return DataResult.error(()->"Unknown sigil stat "+id);
    }
    @Override public Codec<? extends Affix> getCodec() { return CODEC; }
    @Override public boolean canApplyTo(ItemStack stack,LootCategory category,LootRarity rarity) {
        if (!SigilAffix.categoryMatches(category) || !SigilAffix.supports(rarity)) return false;
        return stat.applies(Sigils.kind(stack));
    }
    @Override public MutableComponent getDescription(ItemStack stack,LootRarity rarity,float level) {
        return Component.empty();
    }
    @Override public Component getAugmentingText(ItemStack stack,LootRarity rarity,float level) {
        int tier=rarity.ordinal();
        double min=stat.value(tier,0),max=stat.value(tier,1);
        var text=stat.text(stat.value(tier,level));
        if (min!=max) text.append(Component.literal(" ["+stat.bonus(min)+" – "+stat.bonus(max)+"]")
                .withStyle(ChatFormatting.DARK_GRAY));
        return text;
    }
    /** Only adjust the menu view. Apotheosis upgrades one selected entry by .25.
     * Skip steps that would round to the same displayed integer, without changing NBT on preview. */
    public static AffixInstance forMenu(AffixInstance inst) {
        if (!inst.isValid() || !(inst.affix().get() instanceof StatAffix affix)) return inst;
        int tier=inst.rarity().get().ordinal();
        Stat s=affix.stat;
        float level=inst.level();
        double current=s.value(tier,level);
        if (current>=s.value(tier,1)) return inst.withNewLevel(1);
        while (level<.75f && s.value(tier,level+.25f)==current) level+=.25f;
        return level==inst.level()?inst:inst.withNewLevel(level);
    }
}
