package dev.binah.sigils;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

/** Values are captured at cast time. A zero-strength affix is still present. */
final class Arts {
    record Gems(Map<Stat,Double> amounts, boolean duplicate, boolean unsafe) {
        static final Gems NONE=new Gems(Map.of(),false,false);
        double value(Stat stat) { return amounts.getOrDefault(stat,0d); }
    }
    static final Arts EMPTY = new Arts();
    static boolean gemsEnabled;
    private static Function<ItemStack,Arts> reader = stack -> EMPTY;
    private final double[] strengths = new double[11];
    private final double[] bonuses;
    private final double[] affixes;
    final Gems gems;

    private Arts() { Arrays.fill(strengths,-1); affixes=bonuses=new double[Stat.values().length]; gems=Gems.NONE; }
    Arts(double[] values,double[] bonuses) {
        this(values,bonuses,Gems.NONE);
    }
    Arts(double[] values,double[] affixes,Gems gems) {
        this.gems=gems;
        this.affixes=affixes;
        bonuses=gems.amounts.isEmpty()?affixes:affixes.clone();
        gems.amounts.forEach((stat,value) -> {
            int index=stat.ordinal();
            bonuses[index]=Math.min(stat.cap(),Math.round((affixes[index]+value)*10000)/10000d);
        });
        Arrays.fill(strengths,-1);
        for (int n=1;n<strengths.length;n++)
            if (Double.isFinite(values[n]) && values[n]>=0) strengths[n]=Math.min(1,values[n]);
    }
    double stat(Stat stat) { return bonuses[stat.ordinal()]; }
    double affix(Stat stat) { return affixes[stat.ordinal()]; }
    double overflow(Stat stat) { return Math.max(0,Math.round((affix(stat)+gems.value(stat)-stat(stat))*10000)/10000d); }
    double grabRadius() { return Balance.grabRadius.get()*(1+stat(Stat.C03)); }
    float damage(double base) { return (float)(base*(1+stat(Stat.A01))); }
    float damage(double base,Stat specific) { return (float)(base*(1+stat(Stat.A01)+stat(specific))); }
    // Round once in hundredths of a percent, including exact half ticks.
    private int ticks(int base,double bonus) {
        return (int)((base*(10000L+Math.round(10000*bonus))+5000)/10000);
    }
    int cooldown(int base) { return Math.max(1,ticks(base,-stat(Stat.A02))); }
    int charge() { return Math.max(1,ticks(Balance.pillarCharge.get(),-stat(Stat.C01))); }
    int lockCharge(){return Math.max(1,ticks(Balance.prisonCharge.get(),-stat(Stat.D04)));}
    int lockDuration(boolean player){return ticks(player?Balance.lockPlayerTicks.get():Balance.lockMobTicks.get(),stat(Stat.D05));}
    int snareDuration(boolean player){return ticks(Balance.snareDuration.get(),stat(Stat.E02));}
    double leftRange(Sigils.Kind kind){return (kind==Sigils.Kind.LOCK?Balance.lockRange.get():Balance.snareRange.get())*(1+stat(kind==Sigils.Kind.LOCK?Stat.D01:Stat.E01));}
    int bindPercent(){return (int)Math.min(100,Math.round(Balance.bindSlow.get()*(1+stat(Stat.D02))));}
    float absorption(){return (float)(Balance.absorption.get()*(1+stat(Stat.D06)));}
    double fractureRadius(){return Balance.fractureRadius.get()*(1+stat(Stat.D07));}
    double fieldRadius(){return Balance.prisonRadius.get()*(1+stat(Stat.D08));}
    int fieldDuration(){return ticks(Balance.prisonDuration.get(),stat(Stat.D09));}
    int fieldPeriod(){return Math.max(7,(int)Math.round(Balance.rainInterval.get()/(1+stat(Stat.D11))));}
    double sealRadius(){return Balance.sealRadius.get()*(1+stat(Stat.E04));}
    int chainBudget(){return Balance.chainBudget.get()+(int)stat(Stat.E05);}
    int sealCount(){return chainBudget()-2;}
    int period() { return ticks(Balance.halfLifeTicks.get(),stat(Stat.A04)); }
    int stun() { return ticks(Balance.mobStun.get(),stat(Stat.C09)); }
    int bounces() { return Balance.bounceCount.get()+(int)stat(Stat.B06); }
    int seekers() { return Balance.seekerCount.get()+(int)stat(Stat.C10); }
    double slashRadius() { return Balance.slashRadius.get()*(1+stat(Stat.B02)); }
    double range() { return Balance.slashRange.get()*(1+stat(Stat.B03)); }
    double hop() { return Balance.bounceRange.get()*(1+stat(Stat.B05)); }
    double shoveRange() { return Balance.shoveRange.get()*(1+stat(Stat.C07)); }
    boolean has(int n) { return strengths[n]>=0; }
    double s(int n) { return Math.max(0,strengths[n]); }
    static Arts read(ItemStack stack) {
        return stack.isEmpty() || !(stack.getItem() instanceof Sigils.Sigil)
                || stack.getTagElement("affix_data")==null ? EMPTY : reader.apply(stack);
    }
    static void register(IEventBus bus) {
        if (ModList.get().isLoaded("apotheosis")) reader=SigilAffix.install(bus);
    }
}
