package dev.binah.sigils;

import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.tags.DamageTypeTags;
import net.minecraftforge.event.entity.*;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.eventbus.api.*;
import static dev.binah.sigils.Bonds.*;

/** A cancelled input, a stopped cast and an actual damage veto are distinct from an attempted hit. */
public final class BondControl {
    private BondControl(){}
    public interface Progress { void binah$restore(int remaining,boolean half); boolean binah$half(); }
    private static final Map<LivingEntity,Long> BLOCKED=new IdentityHashMap<>();
    private static final Map<ServerPlayer,Long> IMPULSE=new IdentityHashMap<>();
    private static final Map<LivingEntity,Long> SYNC=new IdentityHashMap<>();
    static void clear(LivingEntity v){BLOCKED.remove(v);IMPULSE.remove(v);SYNC.remove(v);}
    static void stop(){BLOCKED.clear();IMPULSE.clear();SYNC.clear();}
    static void tick(){
        BLOCKED.entrySet().removeIf(e->e.getValue()<now(e.getKey()));
        IMPULSE.entrySet().removeIf(e->e.getValue()<now(e.getKey()));
        for(var v:List.copyOf(SYNC.keySet())){
            if(!v.isUsingItem()||v.isRemoved()){SYNC.remove(v);continue;}
            if(now(v)>=SYNC.get(v)){syncUse(v,null);SYNC.put(v,now(v)+8);}
        }
    }
    public static boolean locked(LivingEntity v){
        if(!Sigils.LOCKDOWN.isPresent())return false;
        if(v.level().isClientSide)return v.hasEffect(Sigils.LOCKDOWN.get())||BondClient.flag(v,8);
        var s=state(v);return s!=null && s.activeLock?has(v,BondFrame.LOCK):v.hasEffect(Sigils.LOCKDOWN.get());
    }
    public static boolean rooted(LivingEntity v){return v.level().isClientSide?BondClient.flag(v,1):root(v);}
    public static boolean silent(LivingEntity v){return v.level().isClientSide?BondClient.flag(v,4):muted(v);}
    public static boolean noWarp(LivingEntity v){return locked(v)||(v.level().isClientSide?BondClient.flag(v,2):warp(v));}
    public static boolean charging(ItemStack s){
        if(s.isEmpty())return false;
        return switch(s.getUseAnimation()){
            case BLOCK,EAT,DRINK,SPYGLASS,TOOT_HORN,BRUSH -> false;
            case BOW,CROSSBOW,SPEAR -> true;
            default -> s.getUseDuration()>0 && !s.isEdible();
        };
    }
    public static Vec3 intent(LivingEntity v,Vec3 input){
        if(!rooted(v))return input;
        if(!v.level().isClientSide && input.lengthSqr()>1e-6)FairyActions.struggle(v,"move");
        return Vec3.ZERO;
    }
    public static boolean jump(LivingEntity v){
        if(!rooted(v))return false;
        if(!v.level().isClientSide)FairyActions.struggle(v,"jump");return true;
    }
    public static boolean constrain(ServerPlayer p,double x,double y,double z){
        if(!root(p)||p.isPassenger()||!p.isAlive()||PlayerStun.active(p))return false;
        double dx=x-p.getX(),dz=z-p.getZ(),dy=y-p.getY();
        if(dx*dx+dz*dz<.0001 && dy<=.01)return false;
        if(Combat.forced(p)||IMPULSE.getOrDefault(p,-1L)>=now(p)||p.hurtMarked||p.hasImpulse||p.isInWaterOrBubble()||p.isInLava())return false;
        if(!p.onGround() && dy<=0 && dx*dx+dz*dz<.0064)return false;
        FairyActions.struggle(p,dy>.1?"jump":"move");return true;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void force(LivingKnockBackEvent e){
        if(e.getEntity() instanceof ServerPlayer p && root(p) && e.getStrength()>0)IMPULSE.put(p,now(p)+12);
    }
    static void syncUse(LivingEntity v,ServerPlayer viewer){
        if(!v.isUsingItem()||!charging(v.getUseItem()))return;
        var f=new BondFrame(0,BondFrame.CHARGE,0,v.getId(),now(v),v.getTicksUsingItem(),v.getUseItem().getUseDuration(),v.position(),0,0,
                Item.getId(v.getUseItem().getItem())*4+(v.getUsedItemHand()==net.minecraft.world.InteractionHand.OFF_HAND?2:0)+(((Progress)v).binah$half()?1:0),0);
        if(viewer==null)Net.follow(v,f);else Net.to(viewer,f);
    }
    static void changed(LivingEntity v){
        if(v.isUsingItem() && charging(v.getUseItem())){syncUse(v,null);if(locked(v))SYNC.put(v,now(v)+8);else SYNC.remove(v);}
    }
    private static boolean blocked(LivingEntity v){return BLOCKED.getOrDefault(v,-1L)==now(v);}
    private static void consume(Bonds.Mark m,String action){
        BLOCKED.put(m.v,now(m.v));
        if(action!=null)FairyActions.attempt(m.v,action);
        Bonds.cut(m);
    }
    static boolean deny(LivingEntity v,String action){
        if(v.level().isClientSide)return false;
        if(PlayerStun.active(v)||silent(v)||blocked(v))return true;
        var mark=nextCut(v);if(mark==null)return false;
        consume(mark,action);return true;
    }
    static boolean silenceCast(LivingEntity v){
        boolean stopped=false;
        if(v.isUsingItem()&&charging(v.getUseItem())){
            v.stopUsingItem();stopped=!v.isUsingItem();
            if(v instanceof net.minecraft.world.entity.monster.CrossbowAttackMob archer)archer.setChargingCrossbow(false);
        }
        return BondSpells.interrupt(v)||stopped;
    }
    static void interrupt(LivingEntity v){
        if(silent(v)||PlayerStun.active(v)||blocked(v))return;
        var m=nextCut(v);
        if(m!=null && silenceCast(v))consume(m,null);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void begin(LivingEntityUseItemEvent.Start e){
        var v=e.getEntity();if(v.level().isClientSide || e.getDuration()<=0 || !charging(e.getItem()))return;
        if(deny(v,"use")){e.setCanceled(true);return;}
        if(locked(v)||e.getItem().getItem() instanceof Sigils.Sigil)SYNC.put(v,now(v)+1);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void gate(PlayerInteractEvent e){
        var p=e.getEntity();
        if(e.isCancelable() && BondCooldown.blocked(p,e.getItemStack().getItem())){
            e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);e.setCanceled(true);
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void mine(net.minecraftforge.event.level.BlockEvent.BreakEvent e){
        if(BondCooldown.blocked(e.getPlayer(),e.getPlayer().getMainHandItem().getItem()))e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void swing(AttackEntityEvent e){
        if(BondCooldown.blocked(e.getEntity(),e.getEntity().getMainHandItem().getItem()))e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void melee(LivingDamageEvent e){
        var src=e.getSource();
        if(e.getAmount()>0 && src.is(DamageTypes.PLAYER_ATTACK) && src.getDirectEntity() instanceof ServerPlayer p)
            BondCooldown.used(p,p.getMainHandItem().getItem());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void useStart(LivingEntityUseItemEvent.Start e){
        if(e.getEntity() instanceof ServerPlayer p && BondCooldown.blocked(p,e.getItem().getItem()))e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void click(PlayerInteractEvent.RightClickItem e){
        var p=e.getEntity();var stack=p.getItemInHand(e.getHand());
        if(p.level().isClientSide||p.getCooldowns().isOnCooldown(stack.getItem()))return;
        var item=stack.getItem();
        boolean warp=item instanceof EnderpearlItem;
        if((warp&&noWarp(p)) || (warp||item instanceof SnowballItem||item instanceof EggItem||item instanceof ThrowablePotionItem
                || item instanceof CrossbowItem && CrossbowItem.isCharged(stack)) && deny(p,"use")){
            if(warp && noWarp(p))FairyActions.struggle(p,"teleport");
            e.setCanceled(true);e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void attack(AttackEntityEvent e){
        var p=e.getEntity();var victim=e.getTarget();
        if(p.level().isClientSide || !victim.isAttackable() || victim.isInvulnerable() || !victim.isAlive() || victim==p ||
                p.getMainHandItem().getItem() instanceof Sigils.Sigil || victim instanceof LivingEntity v && !Combat.valid(p,v))return;
        if(deny(p,"attack"))e.setCanceled(true);
    }
    // The fallback is after vanilla invulnerability, block and i-frame checks. Old projectiles, fields,
    // thorns, environmental ticks and every Binah damage source are intentionally excluded.
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void hit(LivingHurtEvent e){
        var src=e.getSource();var target=e.getEntity();
        if(e.getAmount()<=0 || !e.isCancelable() || target.level().isClientSide || !(src.getEntity() instanceof LivingEntity v)
                || v==target || !v.isAlive() || src.getDirectEntity()!=v || src.is(DamageTypeTags.IS_PROJECTILE)
                || src.is(DamageTypeTags.IS_EXPLOSION) || src.is(DamageTypes.THORNS) || src.is(Combat.FAIRY_DAMAGE)
                || !(src.is(DamageTypes.MOB_ATTACK)||src.is(DamageTypes.MOB_ATTACK_NO_AGGRO)||src.is(DamageTypes.PLAYER_ATTACK)
                || src.is(DamageTypes.STING)||src.is(DamageTypes.INDIRECT_MAGIC)||src.is(DamageTypes.MAGIC)||src.typeHolder().unwrapKey().map(k->!k.location().getNamespace().equals("minecraft")).orElse(false)))return;
        if(deny(v,"attack")){e.setCanceled(true);return;}
        var s=state(v);if(!(v instanceof Mob)||s==null||!locked(v))return;
        long t=now(v);if(s.melee==t)return;
        if(s.nextMelee>t)e.setCanceled(true);else{s.nextMelee=t+30;s.melee=t;}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void projectile(EntityJoinLevelEvent e){
        if(e.getLevel().isClientSide||e.loadedFromDisk()||!e.isCancelable()||!(e.getEntity() instanceof Projectile shot)
                || shot instanceof PillarEntity||shot instanceof FishingHook||shot.tickCount>0||!(shot.getOwner() instanceof LivingEntity v)
                || shot.distanceToSqr(v)>Math.pow(4+v.getBbWidth()+v.getBbHeight(),2) || !(shot instanceof AbstractArrow || shot instanceof ThrowableProjectile
                ||shot instanceof AbstractHurtingProjectile ||shot instanceof ShulkerBullet || shot instanceof FireworkRocketEntity))return;
        if(deny(v,v.isUsingItem()?"use":"attack")){e.setCanceled(true);return;}
        var s=state(v);if(!(v instanceof Mob)||s==null||!locked(v))return;
        long t=now(v);if(s.shot==t)return;
        if(s.nextRanged>t)e.setCanceled(true);else{s.nextRanged=t+50;s.shot=t;}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void heal(LivingHealEvent e){
        if(!e.getEntity().level().isClientSide && locked(e.getEntity()))e.setAmount(e.getAmount()*(float)(1-Balance.healPenalty.get()/100));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void teleport(EntityTeleportEvent e){
        if(e.getEntity() instanceof LivingEntity v && !v.level().isClientSide && e.isCancelable() && noWarp(v)
                && (e instanceof EntityTeleportEvent.EnderEntity || e instanceof EntityTeleportEvent.EnderPearl || e instanceof EntityTeleportEvent.ChorusFruit)){
            FairyActions.struggle(v,"teleport");e.setCanceled(true);
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void trident(LivingEntityUseItemEvent.Stop e){
        if(e.getItem().getItem() instanceof TridentItem && noWarp(e.getEntity())
                && net.minecraft.world.item.enchantment.EnchantmentHelper.getRiptide(e.getItem())>0){
            if(!e.getEntity().level().isClientSide)FairyActions.struggle(e.getEntity(),"teleport");e.setCanceled(true);
        }
    }
}

