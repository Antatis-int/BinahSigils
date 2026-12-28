package dev.binah.sigils;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Keep inventory screens, dropping items and system/UI controls available. */
public final class StunClient {
    private StunClient() {}
    public static boolean blocked(KeyMapping key) {
        var mc=Minecraft.getInstance();
        if (mc==null || mc.screen!=null || !PlayerStun.active(mc.player)) return false;
        var o=mc.options;
        return key!=o.keyInventory && key!=o.keyDrop && key!=o.keyChat && key!=o.keyCommand
                && key!=o.keyPlayerList && key!=o.keyScreenshot && key!=o.keyFullscreen
                && key!=o.keySocialInteractions;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase!=TickEvent.Phase.START) return;
        var mc=Minecraft.getInstance();
        if (!PlayerStun.active(mc.player)) return;
        if (mc.options.keySprint.isDown() || mc.options.keyShift.isDown()) KeyMapping.resetToggleKeys();
        PlayerStun.halt(mc.player);
        if (mc.gameMode!=null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void movement(MovementInputUpdateEvent e) {
        if (!PlayerStun.active(e.getEntity())) return;
        var input=e.getInput();
        input.forwardImpulse=input.leftImpulse=0;
        input.up=input.down=input.left=input.right=input.jumping=input.shiftKeyDown=false;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interact(InputEvent.InteractionKeyMappingTriggered e) {
        if (!PlayerStun.active(Minecraft.getInstance().player)) return;
        e.setSwingHand(false);
        e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent e) {
        var mc=Minecraft.getInstance();
        if (mc.screen==null && PlayerStun.active(mc.player)) e.setCanceled(true);
    }
}
