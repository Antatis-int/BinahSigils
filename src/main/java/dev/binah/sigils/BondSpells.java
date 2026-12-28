package dev.binah.sigils;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.*;

/** Optional adapters. MagicData and the active use stack each own their own half-tick. */
public final class BondSpells {
    private BondSpells(){}
    private static final String IRON="io.redspace.ironsspellbooks.";
    private static Method getPlayerData,getMobData,isCasting,cancelMob,castType,spellId,wandSpell,castUp;
    private static Class<?> mob,wand,charging;
    public interface Clock {void binah$owner(LivingEntity owner);void binah$sync(int left,boolean half);}
    private static Class<?> type(String name)throws ClassNotFoundException{return Class.forName(IRON+name,false,BondSpells.class.getClassLoader());}
    private static void report(Throwable t){System.getLogger("BinahSigils").log(System.Logger.Level.WARNING,"Optional charge adapter",t);}
    static void register(){
        if(ModList.get().isLoaded("goety"))try{
            wand=Class.forName("com.Polarice3.Goety.api.items.magic.IWand");charging=Class.forName("com.Polarice3.Goety.api.magic.IChargingSpell");
            wandSpell=wand.getMethod("getSpell",ItemStack.class);castUp=charging.getMethod("castUp",LivingEntity.class,ItemStack.class);
        }catch(ReflectiveOperationException|LinkageError ex){report(ex);}
        if(!ModList.get().isLoaded("irons_spellbooks"))return;
        try {
            Class<?> data=type("api.magic.MagicData");mob=type("api.entity.IMagicEntity");
            getPlayerData=data.getMethod("getPlayerMagicData",LivingEntity.class);getMobData=mob.getMethod("getMagicData");
            isCasting=data.getMethod("isCasting");cancelMob=mob.getMethod("cancelCast");castType=data.getMethod("getCastType");
            spellId=type("api.spells.AbstractSpell").getMethod("getSpellId");
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,false,type("api.events.SpellPreCastEvent").asSubclass(Event.class),BondSpells::pre);
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,false,type("api.events.SpellCooldownAddedEvent$Pre").asSubclass(Event.class),BondSpells::cooldown);
        }catch(ReflectiveOperationException|LinkageError ex){report(ex);}
    }
    public static boolean windup(LivingEntity v,ItemStack stack){
        if(castUp!=null && wand.isInstance(stack.getItem()))try{
            Object spell=wandSpell.invoke(stack.getItem(),stack);
            if(charging.isInstance(spell))return v.getTicksUsingItem()<(int)castUp.invoke(spell,v,stack);
        }catch(ReflectiveOperationException e){report(e);castUp=null;}
        return true;
    }
    private static Object call(Object o,String name)throws ReflectiveOperationException{return o.getClass().getMethod(name).invoke(o);}
    private static Object data(LivingEntity v)throws ReflectiveOperationException{
        if(getPlayerData==null)return null;
        if(v instanceof ServerPlayer)return getPlayerData.invoke(null,v);
        return mob.isInstance(v)?getMobData.invoke(v):null;
    }
    private static boolean deny(LivingEntity v,String name){
        if(v.level().isClientSide)return false;
        if(BondControl.noWarp(v) && Set.of("teleport","frost_step","blood_step","burning_dash","ascension").contains(name.substring(name.indexOf(':')+1))){FairyActions.struggle(v,"teleport");return true;}
        return BondControl.deny(v,"use");
    }
    private static void pre(Event e){try{
        if(e.isCancelable() && call(e,"getEntity") instanceof ServerPlayer p && deny(p,(String)call(e,"getSpellId")))e.setCanceled(true);
    }catch(ReflectiveOperationException ex){report(ex);}}
    public static boolean blockMob(LivingEntity v,Object spell){try{
        if(spellId==null||!deny(v,(String)spellId.invoke(spell)))return false;
        cancelMob.invoke(v);return true;
    }catch(ReflectiveOperationException ex){report(ex);return false;}}
    private static void cooldown(Event e){try{
        if(!(call(e,"getEntity") instanceof ServerPlayer p)||!BondControl.locked(p)||"SCROLL".equals(String.valueOf(call(e,"getCastSource"))))return;
        int ticks=(int)call(e,"getEffectiveCooldown");
        if(ticks>=0)e.getClass().getMethod("setEffectiveCooldown",int.class).invoke(e,BondCooldown.penalty(ticks));
    }catch(ReflectiveOperationException ex){report(ex);}}
    static void lock(LivingEntity entity){try{
        Object d=data(entity);if(d instanceof Clock c)c.binah$owner(entity);
    }catch(ReflectiveOperationException ex){report(ex);}}
    static void unlock(LivingEntity v){if(getPlayerData==null||v.isRemoved())return;try{if(data(v) instanceof Clock c)c.binah$owner(null);}catch(ReflectiveOperationException ex){report(ex);}}
    public static boolean slow(Object d,LivingEntity v){
        if(castType==null)return false;
        if(v==null && net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient() && net.minecraftforge.fml.util.thread.EffectiveSide.get().isClient())v=BondClient.spellOwner(d);
        try{return v!=null && BondControl.locked(v) && "LONG".equals(String.valueOf(castType.invoke(d)));}catch(ReflectiveOperationException e){report(e);return false;}
    }
    public static void sync(ServerPlayer p,int left,int total,boolean half){if(p!=null && p.tickCount%8==0)Net.to(p,new BondFrame(0,BondFrame.SPELL,0,p.getId(),Bonds.now(p),left,total,p.position(),0,0,half?1:0,0));}
    static boolean interrupt(LivingEntity entity){try{
        Object d=data(entity);if(d==null||!Boolean.TRUE.equals(isCasting.invoke(d)))return false;
        if(entity instanceof ServerPlayer p)FairyActions.interruptSpell(p);else cancelMob.invoke(entity);
        return Boolean.FALSE.equals(isCasting.invoke(d));
    }catch(ReflectiveOperationException e){report(e);return false;}}
}
