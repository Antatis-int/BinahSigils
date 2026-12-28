package dev.binah.sigils;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Client-side mirrors of server-owned bond state. These values are never sent back as authority. */
final class BondClient {
    private BondClient() {}
    @SubscribeEvent public static void pose(net.minecraftforge.client.event.RenderLivingEvent.Post<?,?> event){
        SkyChains.capture(event.getEntity(),event.getRenderer().getModel());
    }
    private record Control(int flags,long seen) {}
    private static final Map<Integer,Control> CONTROLS=new HashMap<>();
    private static long lockLeft,lockRight,chainLeft,chainRight,pillarLeft,pillarRight;
    private static int lastJump=-100,aimState=-1;
    private static long aimTime;
    private static String seconds(long ticks){return ticks<=0?"◆":String.format(java.util.Locale.ROOT,"%.1fs",Math.ceil(ticks*.5)/10);}
    @SubscribeEvent public static void hud(net.minecraftforge.client.event.RenderGuiEvent.Post event){
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null||mc.options.hideGui||p.isSpectator() )return;
        boolean pillar=p.getMainHandItem().is(Sigils.PILLAR.get());
        if(!pillar&&!Sigils.bond(p.getMainHandItem()))return;
        boolean lock=p.getMainHandItem().is(Sigils.LOCK.get());long now=p.level().getGameTime();
        int x=event.getWindow().getGuiScaledWidth()/2,y=event.getWindow().getGuiScaledHeight()/2+19;
        var g=event.getGuiGraphics();long l=(pillar?pillarLeft:lock?lockLeft:chainLeft)-now,r=(pillar?pillarRight:lock?lockRight:chainRight)-now;
        boolean cast=p.isUsingItem()&&p.getUseItem().is(p.getMainHandItem().getItem());
        if(cast){
            int width=(int)(80*Math.min(1,p.getTicksUsingItem()/(double)Math.max(1,BondRenderer.duration(p))));
            g.fill(x-41,y-1,x+41,y+3,0xd00e0b09);g.fill(x-40,y,x-40+width,y+2,!pillar&&aimState==0&&now-aimTime<10?0xffef7055:0xffffca58);
            if(!pillar&&!lock&&BondRenderer.duration(p)==Balance.sealCharge.get() && Balance.markAt()<Balance.sealCharge.get()){
                int marker=x-40+Math.round(80f*Balance.markAt()/Balance.sealCharge.get());
                g.fill(marker,y-1,marker+1,y+3,0xffffedbc);
            }
        }
        if(l>0||r>0)g.drawCenteredString(mc.font,"L "+seconds(l)+"   R "+seconds(r),x,y+6,0xfff3cc83);
    }
    private static java.lang.reflect.Field iron;
    private static Object clientData(){try{
        if(iron==null){iron=Class.forName("io.redspace.ironsspellbooks.player.ClientMagicData").getDeclaredField("playerMagicData");iron.setAccessible(true);}
        return iron.get(null);
    }catch(ReflectiveOperationException e){return null;}}
    static LivingEntity spellOwner(Object data){return data==clientData()?Minecraft.getInstance().player:null;}
    private static Object levelToken;

    static void receive(BondFrame f) {
        var mc=Minecraft.getInstance();
        if(mc.level==null)return;
        if(levelToken!=mc.level){clear();levelToken=mc.level;}
        long now=mc.level.getGameTime();
        switch(f.type()) {
            case BondFrame.TIMER -> {
                
                lockLeft=now+Math.max(0,f.age());
                lockRight=now+Math.max(0,f.duration());
                chainLeft=now+Math.max(0,(long)f.center().x);
                pillarLeft=now+Math.max(0,(long)f.center().z);
                pillarRight=now+Math.max(0,f.value());
                chainRight=now+Math.max(0,(long)f.center().y);
            }
            case BondFrame.CONTROL -> {
                if(f.value()==0)CONTROLS.remove(f.target());
                else CONTROLS.put(f.target(),new Control(f.value(),now));
            }
            case BondFrame.CHARGE -> {
                int raw=f.value();
                if(mc.level.getEntity(f.target()) instanceof LivingEntity v && v.isUsingItem() && v.getUseItem().is(net.minecraft.world.item.Item.byId(raw/4))
                        && (v.getUsedItemHand()==net.minecraft.world.InteractionHand.OFF_HAND)==((raw&2)!=0) && f.duration()==v.getUseItem().getUseDuration()){
                    int drift=v.getTicksUsingItem()-f.age();
                    if(Math.abs(drift)>1 || drift==0)((BondControl.Progress)v).binah$restore(f.duration()-f.age(),(raw&1)!=0);
                }
            }
            case BondFrame.SPELL -> { if(clientData() instanceof BondSpells.Clock c)c.binah$sync(f.age(),f.value()!=0); }
            case BondFrame.AIM,BondFrame.PREVIEW -> {
                if(mc.player!=null&&f.caster()==mc.player.getId()){aimState=f.value();aimTime=now;}
                if(f.reason()!=BondFrame.LIVE && mc.player!=null && f.caster()==mc.player.getId() && mc.player.isUsingItem()
                        && mc.player.getUseItem().is(f.type()==BondFrame.AIM?Sigils.LOCK.get():Sigils.CHAIN.get()))mc.player.stopUsingItem();
            }
            default -> {}
        }
        if(f.type()<BondFrame.CONTROL||f.type()==BondFrame.TETHER||f.type()==BondFrame.CLOSE)BondRenderer.receive(f);
    }
    private static void clear() {
        CONTROLS.clear();lockLeft=lockRight=chainLeft=chainRight=pillarLeft=pillarRight=0;lastJump=-100;
        BondRenderer.clear();PrisonView.clear();
    }
    static boolean flag(LivingEntity entity,int bit) {
        if(Minecraft.getInstance().level!=levelToken)return false;
        Control c=CONTROLS.get(entity.getId());
        if(c==null)return false;
        if(Minecraft.getInstance().level.getGameTime()-c.seen>200) {CONTROLS.remove(entity.getId());return false;}
        return (c.flags&bit)!=0;
    }
    static boolean cooling(ItemStack stack,boolean right) {
        var kind=Sigils.kind(stack);if(kind==null)return false;
        var mc=Minecraft.getInstance();if(mc.level==null)return false;
        long now=mc.level.getGameTime();
        return switch(kind) {
            case LOCK -> right?now<lockRight:now<lockLeft;
            case PILLAR -> right?now<pillarRight:now<pillarLeft;
            case CHAIN -> right?now<chainRight:now<chainLeft;
            default -> false;
        };
    }
    static boolean moving(LocalPlayer player) {
        return player!=null && flag(player,1) && (Minecraft.getInstance().options.keyUp.isDown()
                || Minecraft.getInstance().options.keyDown.isDown()
                || Minecraft.getInstance().options.keyLeft.isDown()
                || Minecraft.getInstance().options.keyRight.isDown()
                );
    }
    @SubscribeEvent
    public static void input(MovementInputUpdateEvent event) {
        var entity=event.getEntity();
        if(!BondControl.rooted(entity))return;
        if(entity instanceof LocalPlayer p && event.getInput().jumping && (p.tickCount<lastJump || p.tickCount-lastJump>=10)){
            lastJump=p.tickCount;Net.input(11,p.getInventory().selected);
        }
        event.getInput().forwardImpulse=0;
        event.getInput().leftImpulse=0;
        event.getInput().jumping=false;
    }
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(mc.level==null) {
            if(levelToken!=null){clear();levelToken=null;}
            return;
        }
        if(levelToken!=mc.level){clear();levelToken=mc.level;}
        long now=mc.level.getGameTime();
        CONTROLS.entrySet().removeIf(e->mc.level.getEntity(e.getKey())==null || now-e.getValue().seen>200);
    }
}
