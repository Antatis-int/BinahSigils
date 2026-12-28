package dev.binah.sigils;

import java.math.BigDecimal;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;

/** Percent endpoints in Uncommon, Rare, Epic, Mythic order. Counts use whole units. */
enum Stat {
    A01("sigil_damage", 10, 20, 15, 35, 30, 50, 50, 100),
    A02("cooldown_reduction", 3, 6, 5, 10, 8, 15, 15, 25),
    A03("backlash_damage", 5, 10, 8, 15, 15, 25, 20, 40),
    A04("fairy_duration", 10, 20, 15, 35, 30, 50, 40, 80),
    A05("extra_layer_chance", 3, 8, 5, 12, 10, 20, 15, 30),
    B01("direct_damage", 10, 25, 20, 40, 35, 60, 50, 100),
    B02("slash_width", 5, 15, 10, 25, 20, 40, 30, 60),
    B03("slash_range", 10, 20, 15, 35, 30, 50, 40, 80),
    B04("ricochet_damage", 15, 30, 25, 50, 40, 80, 60, 120),
    B05("ricochet_range", 10, 25, 20, 40, 35, 65, 50, 100),
    B06("ricochet_count", 1, 1, 1, 2, 2, 3, 3, 5),
    C01("charge_reduction", 5, 10, 10, 20, 15, 30, 25, 50),
    C02("pillar_speed", 10, 20, 15, 35, 30, 50, 40, 80),
    C03("capture_radius", 5, 15, 10, 25, 20, 40, 30, 60),
    C04("capture_damage", 15, 30, 25, 50, 40, 80, 60, 120),
    C05("blast_radius", 5, 10, 10, 15, 15, 25, 20, 35),
    C06("blast_damage", 10, 25, 20, 40, 35, 60, 50, 100),
    C07("shockwave_range", 5, 15, 10, 25, 20, 40, 30, 60),
    C08("shockwave_knockback", 10, 20, 15, 35, 30, 50, 40, 80),
    C09("stun_duration", 10, 20, 15, 35, 30, 50, 40, 80),
    C10("seeker_count", 1, 1, 1, 2, 2, 3, 3, 5),
    D01("clasp_range", 5,12,10,20,15,35,30,50),
    D02("bind_strength", 3,6,5,10,8,15,15,25),
    D03("closure_damage", 10,20,15,35,30,50,50,100),
    D04("closure_haste", 3,6,5,10,8,15,15,25),
    D05("lock_time", 5,10,8,15,12,25,20,40),
    D06("lock_absorption", 10,20,15,35,30,50,50,100),
    D07("shatter_radius", 5,12,10,20,15,35,30,50),
    E01("snare_range", 5,12,10,20,15,35,30,50),
    E02("snare_time", 5,10,8,15,12,25,20,40),
    E03("interrupt_damage", 10,20,15,35,30,50,50,100),
    E04("seal_radius", 5,10,8,15,12,25,20,40),
    E05("secondary_count", 1,1,1,2,2,3,3,5),
    E06("tighten_damage", 10,20,15,35,30,50,50,100),
    E07("finish_damage", 10,20,15,35,30,50,50,100),
    E08("snap_impact", 10,20,15,35,30,50,50,100),
    D08("prison_radius",5,10,8,15,12,25,20,40),
    D09("prison_duration",3,6,5,10,10,20,15,30),
    D10("rain_damage",6,12,10,20,20,40,30,60),
    D11("rain_frequency",3,6,5,10,10,20,15,30);

    private final String path;
    private final int[] bounds;
    Stat(String path,int... bounds) { this.path=path; this.bounds=bounds; }
    String id() { return path; }
    boolean count() { return this==B06 || this==C10 || this==E05; }
    double cap() { return bounds[bounds.length-1]/(count()?1d:100d); }
    boolean applies(Sigils.Kind kind) {
        if (kind==null) return false;
        return switch(this) {
            case A01,A02,A03,A04,A05 -> true;
            case B01,B02,B03,B04,B05,B06 -> kind==Sigils.Kind.FAIRY;
            case C01,C02,C03,C04,C05,C06,C07,C08,C09,C10 -> kind==Sigils.Kind.PILLAR;
            case D01,D02,D03,D04,D05,D06,D07,D08,D09,D10,D11 -> kind==Sigils.Kind.LOCK;
            case E01,E02,E03,E04,E05,E06,E07,E08 -> kind==Sigils.Kind.CHAIN;
        };
    }
    double value(int tier,double strength) {
        if (tier<1 || tier>4 || !Double.isFinite(strength)) return 0;
        int offset=(tier-1)*2;
        double amount=bounds[offset]+(bounds[offset+1]-bounds[offset])*Math.min(1,Math.max(0,strength));
        return count() ? Math.round(amount) : Math.round(amount*100)/10000d;
    }
    String bonus(double amount) {
        return count()?"+"+(int)amount:"+"+BigDecimal.valueOf(Math.round(amount*10000),2).stripTrailingZeros().toPlainString()+"%";
    }
    MutableComponent text(double amount) {
        return Component.literal(bonus(amount)+" ").append(Component.translatable("stat.binah_sigils."+path)).withStyle(ChatFormatting.BLUE);
    }
}
