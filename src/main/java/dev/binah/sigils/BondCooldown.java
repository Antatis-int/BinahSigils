package dev.binah.sigils;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;


/** Apply the multiplier once, when a new cooldown starts. Refunds and fallback timers bypass it. */
public final class BondCooldown {
    public interface Clock {Map<Item,?> binah$entries();int binah$time();}
    public interface Interval {int binah$start();int binah$end();}
    public interface Owner {ServerPlayer binah$owner();}
    private static boolean adjusting;
    static int remaining(ServerPlayer p,Item item){
        Clock c=(Clock)p.getCooldowns(); Interval interval=(Interval)c.binah$entries().get(item);
        return interval==null?0:Math.max(0,interval.binah$end()-c.binah$time());
    }
    static void reduce(ServerPlayer p,Item item,int ticks){
        int remaining=remaining(p,item);if(remaining>0)replace(p,item,remaining-ticks);
    }
    private static void replace(ServerPlayer p,Item item,int ticks){
        boolean prev=adjusting;adjusting=true;
        try{if(ticks>0)p.getCooldowns().addCooldown(item,ticks);else p.getCooldowns().removeCooldown(item);}
        finally{adjusting=prev;}
    }
    private static final Map<ServerPlayer,Map<Item,Object>> gated=new IdentityHashMap<>();
    private static void remember(ServerPlayer p,Item item){
        var items=gated.computeIfAbsent(p,k->new IdentityHashMap<>());
        Clock clock=(Clock)p.getCooldowns();
        items.entrySet().removeIf(e->clock.binah$entries().get(e.getKey())!=e.getValue());
        items.put(item,clock.binah$entries().get(item));
    }
    static void clear(LivingEntity v){gated.remove(v);}
    static void stop(){gated.clear();}
    static int penalty(int ticks){return ticks<=0?Balance.zeroCooldown.get():(int)Math.min(Integer.MAX_VALUE/2,(long)Balance.cooldownMultiplier.get()*ticks);}
    public static int duration(ItemCooldowns clock,Item item,int ticks){
        if(adjusting||!(clock instanceof Owner owner)||ticks<0)return ticks;
        ServerPlayer p=owner.binah$owner();
        if(p==null||!BondControl.locked(p))return ticks;
        return penalty(ticks);
    }
    public static void added(ItemCooldowns clock,Item item){
        if(!adjusting && clock instanceof Owner owner && owner.binah$owner()!=null && BondControl.locked(owner.binah$owner()))remember(owner.binah$owner(),item);
    }
    static int custom(ServerPlayer p,int effective){return BondControl.locked(p)?penalty(effective):effective;}
    static void enter(LivingEntity v){
        var s=Bonds.state(v);if(s==null||s.activeLock)return;s.activeLock=true;
        BondSpells.lock(v);
    }
    // Called only after a successful action. Do not overwrite a cooldown set by the item itself.
    public static void used(LivingEntity v,Item item){
        if(!(v instanceof ServerPlayer p)||item==null||item==Items.AIR||item instanceof Sigils.Sigil
                ||!BondControl.locked(p)||remaining(p,item)>0)return;
        replace(p,item,Balance.zeroCooldown.get());remember(p,item);
    }
    public static boolean blocked(net.minecraft.world.entity.player.Player player,Item item){
        if(!(player instanceof ServerPlayer p)||item==null||!p.getCooldowns().isOnCooldown(item))return false;
        var items=gated.get(p);
        return BondControl.locked(p)||items!=null&&items.get(item)==((Clock)p.getCooldowns()).binah$entries().get(item);
    }
}

