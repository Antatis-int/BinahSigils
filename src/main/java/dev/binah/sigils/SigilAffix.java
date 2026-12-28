package dev.binah.sigils;

import com.mojang.serialization.Codec;
import dev.shadowsoffire.apotheosis.Apotheosis;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixRegistry;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/** The sigils have their own category, independent of melee item and tool checks. */
public final class SigilAffix extends Affix {
    private static LootCategory sigil;
    private static final ResourceLocation UNCOMMON=ResourceLocation.fromNamespaceAndPath("apotheosis","uncommon");
    private static final Set<ResourceLocation> SUPPORTED=Set.of(UNCOMMON,
            ResourceLocation.fromNamespaceAndPath("apotheosis","rare"),
            ResourceLocation.fromNamespaceAndPath("apotheosis","epic"),
            ResourceLocation.fromNamespaceAndPath("apotheosis","mythic"));
    private static final LootRarity.LootRule ONE_ABILITY=new LootRarity.LootRule(AffixType.ABILITY,1F);
    private static final Codec<SigilAffix> CODEC=Codec.intRange(1,10).fieldOf("ability")
            .xmap(SigilAffix::new, a -> a.number).codec();
    private final int number;
    private SigilAffix(int number) { super(AffixType.ABILITY); this.number=number; }

    static Function<ItemStack,Arts> install(IEventBus bus) {
        if (!Apotheosis.enableAdventure) return stack -> Arts.EMPTY;
        Arts.gemsEnabled=true;
        bus.addListener(SigilAffix::common);
        return SigilAffix::read;
    }
    private static void common(FMLCommonSetupEvent e) {
        e.enqueueWork(() -> {
            sigil=LootCategory.register(LootCategory.VALUES.get(0),Sigils.LOOT_CATEGORY,
                    s -> Sigils.kind(s)!=null,
                    new EquipmentSlot[]{EquipmentSlot.MAINHAND});
            // Keep the original codec and affix IDs for existing items and datapacks.
            AffixRegistry.INSTANCE.registerCodec(Sigils.id("mythic_art"),CODEC);
            AffixRegistry.INSTANCE.registerCodec(Sigils.id("sigil_stat"),StatAffix.CODEC);
            SigilGems.registerReload();
        });
    }
    public static boolean supports(LootRarity rarity) {
        ResourceLocation id=rarity==null?null:RarityRegistry.INSTANCE.getKey(rarity);
        return id!=null && SUPPORTED.contains(id);
    }
    static boolean categoryMatches(LootCategory category) { return sigil!=null && category==sigil; }

    /** Preview and actual rolls use the same replacement. Uncommon has no ability
     * slot in 7.4.8. Convert only its first guaranteed stat, never the socket roll. */
    public static LootRarity.LootRule effectiveRule(ItemStack stack,LootRarity rarity,LootRarity.LootRule rule) {
        // Lock and Chain have stats only. Never recurse through the uncommon substitution.
        if (Sigils.bond(stack)) return rule.type()==AffixType.ABILITY
                ? new LootRarity.LootRule(AffixType.STAT,rule.chance()) : rule;
        if (rule.type()!=AffixType.STAT || rule.chance()<1
                || !UNCOMMON.equals(RarityRegistry.INSTANCE.getKey(rarity))) return rule;
        LootRarity.LootRule first=null;
        for (var entry:rarity.getRules()) {
            if (entry.type()==AffixType.ABILITY && entry.chance()>=1) return rule;
            if (first==null && entry.type()==AffixType.STAT && entry.chance()>=1) first=entry;
        }
        return first==rule ? ONE_ABILITY : rule;
    }
    @Override public Codec<? extends Affix> getCodec() { return CODEC; }
    @Override public boolean canApplyTo(ItemStack stack,LootCategory category,LootRarity rarity) {
        return category==sigil && Sigils.kind(stack)==(number<=5?Sigils.Kind.FAIRY:Sigils.Kind.PILLAR)
                && supports(rarity);
    }
    private static Arts read(ItemStack stack) {
        var category=LootCategory.forItem(stack);
        if (!categoryMatches(category)) return Arts.EMPTY;
        var gems=SigilGems.read(stack);
        var data=stack.getTagElement(AffixHelper.AFFIX_DATA);
        String key=data==null?"":data.getString(AffixHelper.RARITY);
        var rarity=key.isBlank() || ResourceLocation.tryParse(key)==null
                ? RarityRegistry.INSTANCE.emptyHolder() : RarityRegistry.byLegacyId(key);
        boolean rolled=rarity.isBound() && supports(rarity.get());
        if (!rolled && gems==Arts.Gems.NONE) return Arts.EMPTY;
        double[] values=new double[11];
        double[] bonuses=new double[Stat.values().length];
        Arrays.fill(values,-1);
        boolean found=false;
        if (rolled) for (var inst:AffixHelper.getAffixes(stack).values()) {
            if (!inst.isValid() || !Float.isFinite(inst.level())) continue;
            var affix=inst.affix().get();
            if (affix instanceof SigilAffix art && art.canApplyTo(stack,category,rarity.get())) {
                values[art.number]=inst.level();
                found=true;
            } else if (affix instanceof StatAffix stat && stat.canApplyTo(stack,category,rarity.get())) {
                bonuses[stat.stat.ordinal()]=stat.stat.value(rarity.get().ordinal(),inst.level());
                found=true;
            }
        }
        return found || gems!=Arts.Gems.NONE ? new Arts(values,bonuses,gems) : Arts.EMPTY;
    }
    @Override public MutableComponent getDescription(ItemStack stack,LootRarity rarity,float level) {
        double s=Math.min(1,Math.max(0,level));
        Object[] args=switch(number) {
            case 1 -> new Object[]{fmt(Arts.read(stack).damage(2+2*s))};
            case 2 -> new Object[]{fmt((float)(25+75*s))+"%"};
            case 3 -> new Object[]{Math.round(2+2*s)};
            case 4 -> new Object[]{fmt((float)FairyActions.echoRadius(s))};
            case 5 -> new Object[]{fmt((float)(2+4*s))};
            case 7 -> new Object[]{Math.round(1+3*s),fmt(Math.round(10+30*s)/20f),fmt(Arts.read(stack).damage(4))};
            case 8 -> {
                Arts arts=Arts.read(stack);
                int waves=arts.has(9)?PillarEffects.surgeWaves(arts.s(9)):0;
                double base=PillarEffects.surgeRadius(waves,arts);
                yield new Object[]{fmt(PillarEffects.gloomDuration(s)/20f),fmt((float)PillarEffects.gloomRadius(base,s))};
            }
            case 9 -> new Object[]{PillarEffects.surgeWaves(s),fmt(Arts.read(stack).damage(8,Stat.C06))};
            case 10 -> new Object[]{fmt(Math.round(1200-800*s)/20f)};
            default -> new Object[0];
        };
        String key="affix."+getId();
        return Component.translatable(key).withStyle(ChatFormatting.GOLD).append("  ")
                .append(Component.translatable(key+".desc",args).withStyle(ChatFormatting.GRAY));
    }
    @Override public Component getAugmentingText(ItemStack stack,LootRarity rarity,float level) {
        if (number==1) {
            Arts arts=Arts.read(stack);
            return getDescription(stack,rarity,level).append(Component.literal(" ["+fmt(arts.damage(2))+"–"
                    +fmt(arts.damage(4))+"]").withStyle(ChatFormatting.DARK_GRAY));
        }
        return getDescription(stack,rarity,level).append(" ")
                .append(Component.translatable("affix."+getId()+".range").withStyle(ChatFormatting.DARK_GRAY));
    }
}
