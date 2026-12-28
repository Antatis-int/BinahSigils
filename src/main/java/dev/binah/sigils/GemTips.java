package dev.binah.sigils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;

/** Client-only. The preview compares the actual output with the base, including tick rounding. */
final class GemTips {
    private static MutableComponent tip(String key,Object... args) {
        return Component.translatable("gem.binah_sigils."+key,args);
    }
    private static Component label(Stat stat) { return tip(stat.id()); }
    private static String number(double value) {
        return BigDecimal.valueOf(Math.round(value*10000),4).stripTrailingZeros().toPlainString();
    }
    static void loose(ItemStack stack,List<Component> lines) {
        var offer=SigilGems.preview(stack);
        if (offer==null) return;
        if (offer.rule().common())
            lines.add(tip("both",label(offer.stat(Sigils.Kind.FAIRY)),offer.percent()).withStyle(ChatFormatting.GOLD));
        else for (var kind:Sigils.Kind.values())
            lines.add(tip(kind.key(),label(offer.stat(kind)),offer.percent()).withStyle(ChatFormatting.GOLD));
    }
    static Component detail(Arts a,Stat stat) {
        var line=tip("detail",stat.bonus(a.affix(stat)),stat.bonus(a.gems.value(stat)),stat.bonus(a.stat(stat)))
                .withStyle(ChatFormatting.GRAY);
        if (a.overflow(stat)>0) line.append(tip("excess",number(100*a.overflow(stat))).withStyle(ChatFormatting.YELLOW));
        return line;
    }
    static void summary(ItemStack stack,Arts a,List<Component> lines,boolean detail) {
        List<Component> head=new ArrayList<>();
        if (a.gems.unsafe()) {
            var recovered=SigilGems.recoverable(stack);
            if (recovered==null) head.add(tip("unsafe").withStyle(ChatFormatting.RED));
            else {
                for (var gem:recovered) {
                    if (!dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance.socketed(stack,gem.gemStack()).isValid())
                        head.add(tip("retired",gem.gemStack().getHoverName()).withStyle(ChatFormatting.YELLOW));
                }
            }
        }
        var player=Minecraft.getInstance().player;
        if (player!=null && player.containerMenu instanceof SmithingMenu menu
                && ItemStack.matches(stack,menu.getSlot(SmithingMenu.RESULT_SLOT).getItem())) {
            ItemStack base=menu.getSlot(SmithingMenu.BASE_SLOT).getItem();
            ItemStack gem=menu.getSlot(SmithingMenu.ADDITIONAL_SLOT).getItem();
            var offer=SigilGems.preview(gem);
            if (base.is(stack.getItem()) && offer!=null) {
                var kind=Sigils.kind(stack);
                compare(head,Arts.read(base),a,offer.stat(kind),kind);
            }
        }
        if (a.gems.duplicate()) head.add(tip("duplicate").withStyle(ChatFormatting.YELLOW));
        if (!detail && !a.gems.amounts().isEmpty()) head.add(tip("shift").withStyle(ChatFormatting.GRAY));
        lines.addAll(Math.min(1,lines.size()),head);
    }
    private static String seconds(int ticks) { return String.format(Locale.ROOT,"%.2f",ticks/20d); }
    private static void time(List<Component> lines,String key,int before,int after) {
        lines.add(tip("time",tip(key),seconds(before),seconds(after)).withStyle(ChatFormatting.AQUA));
        if (before==after) lines.add(tip("round").withStyle(ChatFormatting.YELLOW));
    }
    private static void change(List<Component> lines,String key,double before,double after) {
        lines.add(tip("change",tip(key),number(before),number(after)).withStyle(ChatFormatting.AQUA));
    }
    static void compare(List<Component> lines,Arts from,Arts to,Stat stat,Sigils.Kind kind) {
        double gain=to.stat(stat)-from.stat(stat);
        lines.add(tip("gain",label(stat),stat.bonus(gain)).withStyle(ChatFormatting.GOLD));
        if (to.overflow(stat)>0)
            lines.add(tip("cap",number(100*to.overflow(stat))).withStyle(ChatFormatting.YELLOW));
        if (gain<=0) return;
        if(kind.bond()) {
            boolean lock=kind==Sigils.Kind.LOCK;
            switch(stat) {
                case A02 -> {int base=lock?Balance.lockCooldown.get():Balance.snareCooldown.get(); time(lines,"left",from.cooldown(base),to.cooldown(base));
                    if(lock)time(lines,"right",from.cooldown(Balance.prisonCooldown.get()),to.cooldown(Balance.prisonCooldown.get()));}
                case D04 -> time(lines,"charge",from.lockCharge(),to.lockCharge());
                case D01,E01 -> change(lines,stat.id(),from.leftRange(kind),to.leftRange(kind));
                case D05 -> time(lines,stat.id(),from.lockDuration(false),to.lockDuration(false));
                case E02 -> time(lines,stat.id(),from.snareDuration(false),to.snareDuration(false));
                case D07 -> change(lines,stat.id(),from.fractureRadius(),to.fractureRadius());
                case A04 -> time(lines,stat.id(),from.period(),to.period());
                default -> lines.add(tip("percent",stat.bonus(from.stat(stat)),stat.bonus(to.stat(stat))).withStyle(ChatFormatting.AQUA));
            }
            return;
        }
        boolean pillar=kind==Sigils.Kind.PILLAR;
        switch (stat) {
            case A01,B01,B04,C04,C06 -> {
                if (pillar) {
                    if (stat!=Stat.C04) change(lines,"blast_damage",from.damage(Balance.burstDamage.get(),Stat.C06),to.damage(Balance.burstDamage.get(),Stat.C06));
                    if (stat!=Stat.C06) {
                        change(lines,"contact",from.damage(Balance.contactDamage.get(),Stat.C04),to.damage(Balance.contactDamage.get(),Stat.C04));
                        change(lines,"tick",from.damage(Balance.dragDamage.get(),Stat.C04),to.damage(Balance.dragDamage.get(),Stat.C04));
                    }
                } else {
                    if (stat!=Stat.B04) change(lines,"direct_damage",from.damage(Balance.directDamage.get(),Stat.B01),to.damage(Balance.directDamage.get(),Stat.B01));
                    if (stat!=Stat.B01) change(lines,"ricochet_damage",from.damage(Balance.bounceDamage.get(),Stat.B04),to.damage(Balance.bounceDamage.get(),Stat.B04));
                }
            }
            case A02 -> {
                if (pillar) {
                    time(lines,"left",from.cooldown(Balance.shoveCooldown.get()),to.cooldown(Balance.shoveCooldown.get()));
                    time(lines,"right",from.cooldown(Balance.pillarCooldown.get()),to.cooldown(Balance.pillarCooldown.get()));
                } else time(lines,"cooldown",from.cooldown(Balance.fairyCooldown.get()),to.cooldown(Balance.fairyCooldown.get()));
            }
            case A04 -> time(lines,"fairy_duration",from.period(),to.period());
            case C01 -> time(lines,"charge",from.charge(),to.charge());
            case C09 -> time(lines,"stun_duration",from.stun(),to.stun());
            case B02 -> change(lines,stat.id(),2*from.slashRadius(),2*to.slashRadius());
            case B03 -> change(lines,stat.id(),from.range(),to.range());
            case B05 -> change(lines,stat.id(),from.hop(),to.hop());
            case C03 -> change(lines,stat.id(),from.grabRadius(),to.grabRadius());
            default -> lines.add(tip("percent",stat.bonus(from.stat(stat)),stat.bonus(to.stat(stat))).withStyle(ChatFormatting.AQUA));
        }
    }
}
