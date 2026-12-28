package dev.binah.sigils;

import java.lang.reflect.Method;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.client.event.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.*;

final class SigilClient {
    private static boolean leftHeld,rightHeld,jumpHeld,fairySent;
    private static int previous=-1, slotAtTickStart=-1;
    // Offhander can OR its own off-hand binding into keyUse.isDown(), even if no
    // main-hand key was pressed. Its optional public accessor exposes the original state.
    private static final Method RAW_USE = findRawUse();
    private static Method findRawUse() {
        try { return KeyMapping.class.getMethod("offhanderIsDown"); }
        catch (ReflectiveOperationException | LinkageError ignored) { return null; }
    }
    private static boolean offhandOnly(KeyMapping use) {
        if(RAW_USE==null || !use.isDown()) return false;
        try { return Boolean.FALSE.equals(RAW_USE.invoke(use)); }
        catch (ReflectiveOperationException | LinkageError ignored) { return false; }
    }
    static void register(IEventBus bus) {
        bus.addListener(SigilClient::renderers);
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT,Amber.SPEC);
        bus.addListener(Amber::reload);
        MinecraftForge.EVENT_BUS.register(SigilClient.class);
        MinecraftForge.EVENT_BUS.register(StunClient.class);
        MinecraftForge.EVENT_BUS.addListener(ChargeSound::update);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, LocalCastSound::onCast);
        MinecraftForge.EVENT_BUS.register(BondClient.class);
        Visuals.register();
    }
    private static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Sigils.PILLAR_ENTITY.get(),PillarRenderer::new);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void stats(net.minecraftforge.event.entity.player.ItemTooltipEvent event) {
        var stack=event.getItemStack();
        var lines=event.getToolTip();
        if (!(stack.getItem() instanceof Sigils.Sigil)) {
            if (Arts.gemsEnabled) GemTips.loose(stack,lines);
            return;
        }
        Arts a=Arts.read(stack);
        if (a==Arts.EMPTY) return;
        boolean detail=net.minecraft.client.gui.screens.Screen.hasShiftDown();
        if (a.gems!=Arts.Gems.NONE) GemTips.summary(stack,a,lines,detail);
        var header=net.minecraft.network.chat.Component.translatable("item.modifiers.mainhand")
                .withStyle(net.minecraft.ChatFormatting.GRAY);
        int insert=-1;
        for (Stat stat:Stat.values()) {
            double value=a.stat(stat);
            if (value<=0) continue;
            if (insert<0) {
                for (int i=0;i<lines.size();i++)
                    if (lines.get(i).getString().trim().equals(header.getString())) { insert=i+1; break; }
                if (insert<0) {
                    lines.add(net.minecraft.network.chat.Component.empty());
                    lines.add(header);
                    insert=lines.size();
                }
            }
            lines.add(insert++,stat.text(value));
            if (detail && a.gems.value(stat)>0) lines.add(insert++,GemTips.detail(a,stat));
        }
    }
    private static boolean marked(LocalPlayer p){return p!=null && p.hasEffect(Sigils.FAIRY_EFFECT.get());}
    private static void send(LocalPlayer p,int action){
        int selected=p.getInventory().selected;
        // Vanilla's carried-slot sync runs before number-key handling. When a player
        // switches and clicks in one tick, the slot packet must precede our input.
        if ((action==0 || action==Net.FAIRY_LEFT || action==Net.FAIRY_RIGHT) && selected!=slotAtTickStart) {
            p.connection.send(new ServerboundSetCarriedItemPacket(selected));
            slotAtTickStart=selected;
        }
        Net.input(action,selected);
    }
    // Poll the held binding even when vanilla only fires an event on the first click
    // (left in the air). A tap between client ticks must still reach the server.
    private static void fairy(LocalPlayer p,boolean right) {
        if(fairySent || !p.isAlive() || p.isSpectator() || p.isUsingItem() || p.isHandsBusy()) return;
        send(p,right?Net.FAIRY_RIGHT:Net.FAIRY_LEFT);
        fairySent=true;
    }
    private static boolean sharedSneakShortcut(Minecraft mc) {
        // Offhander can emit OFF_HAND directly, before the player pose updates.
        // Compare the live bindings so a separately bound shortcut stays usable.
        KeyMapping sneak=mc.options.keyShift;
        if (sneak.isUnbound()) return false;
        for (KeyMapping key:mc.options.keyMappings) {
            if ("offhander.offhand".equals(key.getName()))
                return key.getKey().equals(sneak.getKey()) && key.getKeyModifier()==sneak.getKeyModifier()
                        && key.isDown();
        }
        return false;
    }
    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void press(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc=Minecraft.getInstance(); LocalPlayer p=mc.player;
        if(p==null || mc.gameMode==null || p.isSpectator()
                || !(p.getMainHandItem().getItem() instanceof Sigils.Sigil) || e.isPickBlock())return;
        if(e.getHand()!=InteractionHand.MAIN_HAND) {
            if (e.isUseItem() && sharedSneakShortcut(mc)) {
                e.setCanceled(true);
                e.setSwingHand(false);
            }
            return;
        }
        if(e.isUseItem() && offhandOnly(mc.options.keyUse)) {
            e.setCanceled(true);
            e.setSwingHand(false);
            return;
        }
        e.setCanceled(true); e.setSwingHand(false);
        if(p.getMainHandItem().is(Sigils.FAIRY.get())) {
            if(e.isUseItem()) rightHeld=true;
            fairy(p,e.isUseItem());
            return;
        }
        if (e.isAttack()) {
            if(!leftHeld) send(p,0);
            leftHeld=true;
        } else if(e.isUseItem() && !rightHeld) {
            rightHeld=true;
            if(!BondClient.cooling(p.getMainHandItem(),true))mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        Minecraft mc=Minecraft.getInstance(); LocalPlayer p=mc.player;
        if(e.phase==TickEvent.Phase.START) {
            slotAtTickStart=p==null ? -1 : p.getInventory().selected;
            return;
        }
        if(p==null || mc.gameMode==null || mc.isPaused() || mc.screen!=null || PlayerStun.active(p)){
            leftHeld=rightHeld=jumpHeld=fairySent=false; previous=-1;return;
        }
        if (!mc.options.keyAttack.isDown()) leftHeld=false;
        if (rightHeld && !mc.options.keyUse.isDown()) rightHeld=false;
        if (rightHeld && offhandOnly(mc.options.keyUse)) {
            rightHeld=false;
            // Offhander also cancels MultiPlayerGameMode.releaseUsingItem while
            // its shortcut remains down. End only our own main-hand charge.
            if (p.isUsingItem() && p.getUsedItemHand()==InteractionHand.MAIN_HAND && p.getUseItem().getItem() instanceof Sigils.Sigil) {
                p.connection.send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,BlockPos.ZERO,Direction.DOWN));
                p.releaseUsingItem();
            }
        }
        if(p.getMainHandItem().is(Sigils.FAIRY.get())) {
            if(mc.options.keyAttack.isDown()) fairy(p,false);
            else if(rightHeld) fairy(p,true);
        }
        if(p.getMainHandItem().is(Sigils.LOCK.get()) && mc.options.keyAttack.isDown() && !p.isUsingItem()
                && !BondClient.cooling(p.getMainHandItem(),false) && p.tickCount%2==0)send(p,0);
        fairySent=false;
        // Vanilla consumes attack clicks without emitting an interaction event while charging.
        if(p.isUsingItem() && p.getUseItem().is(Sigils.PILLAR.get()) && mc.options.keyAttack.isDown() && !leftHeld){
            send(p,0); leftHeld=true;
        }
        if (!marked(p)) {previous=-1; jumpHeld=false; return;}
        boolean jump=mc.options.keyJump.isDown();
        if(jump && !jumpHeld && !p.onGround() && !BondControl.rooted(p))send(p,3);
        jumpHeld=jump;
        boolean moving=p.input.forwardImpulse!=0 || p.input.leftImpulse!=0 || (jump && (p.isInWater() || p.getAbilities().flying));
        moving|=BondClient.moving(p);
        boolean mining=mc.gameMode!=null && mc.gameMode.isDestroying() && !(p.getMainHandItem().getItem() instanceof Sigils.Sigil);
        int value=4|(moving?1:0)|(mining?2:0);
        if(value!=previous || (value!=4 && p.tickCount%4==0))send(p,value);
        previous=value;
    }
    @SubscribeEvent public static void emptyAttack(PlayerInteractEvent.LeftClickEmpty e) {
        if(e.getEntity() instanceof LocalPlayer p && marked(p))send(p,1);
    }
    @SubscribeEvent public static void emptyUse(PlayerInteractEvent.RightClickEmpty e) {
        if(e.getEntity() instanceof LocalPlayer p && marked(p) && e.getHand()==InteractionHand.MAIN_HAND)send(p,2);
    }
    @SubscribeEvent public static void menuClick(ScreenEvent.MouseButtonPressed.Post e) {
        LocalPlayer p=Minecraft.getInstance().player;
        if(e.getScreen() instanceof AbstractContainerScreen<?> && marked(p))send(p,8);
    }
}

