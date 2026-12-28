package dev.binah.sigils;

import com.mojang.serialization.Codec;
import dev.binah.sigils.mixin.SigilGemSlots;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketedGems;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemClass;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemItem;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.bonus.GemBonus;
import dev.shadowsoffire.placebo.reload.RegistryCallback;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Only explicit sigil bonuses and the mapped casting stats apply to sigils. */
public final class SigilGems {
    private static final List<String> TIERS=List.of("apotheosis:common","apotheosis:uncommon",
            "apotheosis:rare","apotheosis:epic","apotheosis:mythic","apotheosis:ancient");
    private static final int[] A={3,5,8,11,15,18}, B={6,8,10,12,14,16}, C={4,7,10,15,20,25},
            D={2,4,6,8,10,12}, E={1,2,3,4,5,6};
    record Rule(Stat fairy,Stat pillar,Stat lock,Stat chain,int[] growth) {
        Stat stat(Sigils.Kind kind){return switch(kind){case FAIRY->fairy; case PILLAR->pillar; case LOCK->lock; case CHAIN->chain;};}
        boolean common(){return fairy==pillar && fairy==lock && fairy==chain;}
    }
    private static final Map<String,Rule> RULES=Map.ofEntries(
            Map.entry("apotheosis:core/ballast",new Rule(Stat.A01,Stat.A01,Stat.A01,Stat.A01,A)),
            Map.entry("apotheosis:core/brawlers",new Rule(Stat.A02,Stat.C01,Stat.D04,Stat.A02,B)),
            Map.entry("apotheosis:core/breach",new Rule(Stat.B03,Stat.C03,Stat.D01,Stat.E01,C)),
            Map.entry("apotheosis:core/combatant",new Rule(Stat.A04,Stat.A04,Stat.A04,Stat.A04,C)),
            Map.entry("apotheosis:core/splendor",new Rule(Stat.A03,Stat.A03,Stat.A03,Stat.A03,D)),
            Map.entry("apotheosis:core/tyrannical",new Rule(Stat.B02,Stat.C08,Stat.D02,Stat.E03,A)),
            Map.entry("apotheosis:overworld/earth",new Rule(Stat.B01,Stat.C06,Stat.D03,Stat.E07,C)),
            Map.entry("apotheosis:the_end/endersurge",new Rule(Stat.B04,Stat.C04,Stat.D07,Stat.E06,C)),
            Map.entry("apotheosis:the_end/mageslayer",new Rule(Stat.B05,Stat.C09,Stat.D05,Stat.E02,A)),
            Map.entry("irons_spellbooks:intelligent",new Rule(Stat.A05,Stat.A05,Stat.A05,Stat.A05,E)),
            Map.entry("irons_spellbooks:cooldown",new Rule(Stat.A02,Stat.A02,Stat.A02,Stat.A02,D)));

    private static volatile int generation;
    static void registerReload() {
        // IDs are known here, not in the Gem constructor. Install the same runtime
        // entries after a server reload and after a client registry sync. Leave
        // serialized bonuses, other loot categories and explicit datapack entries intact.
        GemRegistry.INSTANCE.addCallback(RegistryCallback.reloadOnly(registry -> {
            var cat=LootCategory.byId(Sigils.LOOT_CATEGORY);
            RULES.forEach((id,rule) -> {
                Gem gem=registry.getValue(ResourceLocation.parse(id));
                if (gem!=null) ((SigilGemSlots)gem).binah$getBonusMap()
                        .putIfAbsent(cat,new CastingBonus(cat,gem,rule));
            });
            generation++;
        }));
    }

    private static int tier(LootRarity rarity) {
        var id=RarityRegistry.INSTANCE.getKey(rarity);
        return id==null ? -1 : TIERS.indexOf(id.toString());
    }

    // Apotheosis uses the same object for admission, socket tooltips and all
    // combat hooks. The neutral defaults avoid applying a second weapon bonus.
    private static final class CastingBonus extends GemBonus {
        private final Gem gem;
        private final Rule rule;
        CastingBonus(LootCategory cat,Gem gem,Rule rule) {
            super(Sigils.id("casting"),new GemClass(Sigils.LOOT_CATEGORY,Set.of(cat)));
            this.gem=gem;
            this.rule=rule;
        }
        @Override public boolean supports(LootRarity rarity) {
            return tier(rarity)>=0 && gem.clamp(rarity)==rarity
                    && gem.getBonuses().stream().anyMatch(b -> b.supports(rarity));
        }
        @Override public int getNumberOfUUIDs() { return 0; }
        @Override public GemBonus validate() { return this; }
        @Override public Codec<? extends GemBonus> getCodec() { return Codec.unit(this); }
        @Override public Component getSocketBonusTooltip(ItemStack stack,LootRarity rarity) {
            int percent=rule.growth[tier(rarity)];
            if (rule.common())
                return Component.translatable("gem.binah_sigils.both",label(rule.fairy),percent);
            return Component.translatable("gem.binah_sigils.context",percent);
        }
    }
    private static Component label(Stat stat) {
        return Component.translatable("gem.binah_sigils."+stat.id());
    }
    public static Component socketLabel(ItemStack stack,GemInstance gem) {
        if (!(stack.getItem() instanceof Sigils.Sigil) || !gem.isValid()) return null;
        var offer=offer(gem);
        if (offer==null) return null;
        var kind=Sigils.kind(stack);
        return Component.translatable("gem.binah_sigils."+kind.key(),
                label(offer.stat(kind)),offer.percent);
    }
    // Invalidate Apotheosis' compacted list if a missing gem definition comes back on /reload.
    public static int revision(ItemStack stack) {
        return stack.getItem() instanceof Sigils.Sigil ? generation : 0;
    }

    record Offer(String id,Rule rule,int percent) {
        Stat stat(Sigils.Kind kind) { return rule.stat(kind); }
    }
    private static Offer offer(GemInstance gem) {
        var cat=LootCategory.byId(Sigils.LOOT_CATEGORY);
        var rarity=gem.rarity().get();
        if (!(gem.gem().get().getBonus(cat,rarity).orElse(null) instanceof CastingBonus bonus)) return null;
        Rule rule=bonus.rule;
        return new Offer(gem.gem().getId().toString(),rule,rule.growth[tier(rarity)]);
    }
    static Offer preview(ItemStack stack) {
        if (!(stack.getItem() instanceof GemItem)) return null;
        if (stack.getTag()==null || malformedRarity(stack.getTag())) return null;
        var gem=GemInstance.unsocketed(stack.copy());
        return gem.isValidUnsocketed() ? offer(gem) : null;
    }
    private static boolean malformedRarity(CompoundTag itemTag) {
        var rarity=itemTag.getCompound(SocketHelper.AFFIX_DATA).getString("rarity");
        return !rarity.isEmpty() && ResourceLocation.tryParse(rarity)==null;
    }

    /** Count real records before Apotheosis compacts the list and pads it with empty stacks. */
    private static int stored(ItemStack stack) {
        var data=stack.getTagElement(SocketHelper.AFFIX_DATA);
        if (data==null || !data.contains(SocketHelper.GEMS)) return 0;
        if (!(data.get(SocketHelper.GEMS) instanceof ListTag list)) return -1;
        int count=0;
        for (Tag entry:list) {
            if (!(entry instanceof CompoundTag tag)) return -1;
            if (tag.isEmpty() || ("minecraft:air".equals(tag.getString("id")) && tag.getInt("Count")==0)) continue;
            if (!tag.contains("id",Tag.TAG_STRING) || tag.getInt("Count")<=0 || malformedRarity(tag.getCompound("tag"))) return -1;
            count++;
        }
        return count;
    }
    public static boolean malformed(ItemStack stack) {
        return Arts.gemsEnabled && stack.getItem() instanceof Sigils.Sigil && stored(stack)<0;
    }
    public static boolean unsafe(ItemStack stack) {
        if (!Arts.gemsEnabled || !(stack.getItem() instanceof Sigils.Sigil)) return false;
        int count=stored(stack);
        return count<0 || count>0 && SocketHelper.getGems(stack).streamValidGems().count()!=count;
    }
    /** Withdrawal only. Never expose retired gems to attribute or combat queries.
     * Apotheosis used to save the entire input stack count even for a single socket. */
    public static SocketedGems recoverable(ItemStack stack) {
        if (!Arts.gemsEnabled || !(stack.getItem() instanceof Sigils.Sigil)) return null;
        int count=stored(stack);
        if (count<=0 || count>SocketHelper.getSockets(stack)) return null;
        var all=new ArrayList<GemInstance>();
        for (Tag entry:stack.getTagElement(SocketHelper.AFFIX_DATA).getList(SocketHelper.GEMS,Tag.TAG_COMPOUND)) {
            CompoundTag tag=(CompoundTag)entry;
            if (tag.isEmpty() || ("minecraft:air".equals(tag.getString("id")) && tag.getInt("Count")==0)) continue;
            ItemStack item=ItemStack.of(tag.copy());
            if (item.isEmpty() || !(item.getItem() instanceof GemItem)) return null;
            item.setCount(1);
            GemInstance instance=GemInstance.unsocketed(item);
            if (!instance.isValidUnsocketed()) return null;
            all.add(instance);
        }
        return all.size()==count ? new SocketedGems(all) : null;
    }
    public static boolean rejects(ItemStack stack,ItemStack gem) {
        if (!Arts.gemsEnabled || !(stack.getItem() instanceof Sigils.Sigil)) return false;
        if (!(gem.getItem() instanceof GemItem) || gem.getTag()==null || malformedRarity(gem.getTag())) return true;
        GemInstance input=GemInstance.unsocketed(gem.copy());
        return !input.isValidUnsocketed() || !input.canApplyTo(stack);
    }
    static Arts.Gems read(ItemStack stack) {
        int count=stored(stack);
        if (count==0) return Arts.Gems.NONE;
        if (count<0) return new Arts.Gems(Map.of(),false,true);
        var valid=SocketHelper.getGems(stack).streamValidGems().toList();
        boolean unsafe=count!=valid.size();
        Map<String,Offer> best=new HashMap<>();
        boolean duplicate=false;
        for (var gem:valid) {
            Offer next=offer(gem);
            if (next==null) continue;
            Offer old=best.get(next.id);
            if (old!=null) duplicate=true;
            if (old==null || old.percent<next.percent) best.put(next.id,next);
        }
        if (!unsafe && best.isEmpty()) return Arts.Gems.NONE;
        var kind=Sigils.kind(stack);
        var amounts=new EnumMap<Stat,Double>(Stat.class);
        for (Offer gem:best.values()) {
            Stat stat=gem.stat(kind);
            if (stat.applies(kind)) amounts.merge(stat,gem.percent/100d,Double::sum);
        }
        return new Arts.Gems(Map.copyOf(amounts),duplicate,unsafe);
    }
}
