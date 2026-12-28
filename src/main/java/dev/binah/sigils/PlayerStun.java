package dev.binah.sigils;

import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** The synchronized vanilla effect is the only lock. Removing it immediately restores controls. */
public final class PlayerStun {
    private PlayerStun() {}

    public static boolean active(LivingEntity entity) {
        return entity instanceof Player p && p.isAlive() && !p.isRemoved() && !p.isSpectator()
                && Sigils.STUN_EFFECT.isPresent() && p.hasEffect(Sigils.STUN_EFFECT.get());
    }

    static void onImpact(LivingEntity victim,LivingEntity source) {
        victim.addEffect(new MobEffectInstance(Sigils.STUN_EFFECT.get(),Balance.playerStun.get(),0,false,false,true),source);
        if (victim instanceof ServerPlayer p && active(p)) {
            halt(p);
            if (p.containerMenu!=p.inventoryMenu) p.closeContainer();
            p.connection.send(new ClientboundSetCarriedItemPacket(p.getInventory().selected));
            p.hurtMarked=true;
        }
    }
    static void halt(Player player) {
        // stopUsingItem cancels a bow/charge. releaseUsingItem would fire it.
        if (player.isUsingItem()) player.stopUsingItem();
        player.setSprinting(false);
        player.setShiftKeyDown(false);
        player.setJumping(false);
        if (player.isFallFlying()) player.stopFallFlying();
        if (player instanceof ServerPlayer sp) {
            sp.setPlayerInput(0,0,false,false);
            FairyActions.interruptSpell(sp);
        }
        if (!player.isPassenger()) {
            var motion=player.getDeltaMovement();
            // Do not pin an airborne player in place or reset accumulated fall distance.
            player.setDeltaMovement(0,Math.min(0,motion.y),0);
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(TickEvent.PlayerTickEvent e) {
        if (e.phase==TickEvent.Phase.START && active(e.player)) halt(e.player);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent e) {
        if (active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent e) {
        if (e.isCancelable() && active(e.getEntity())) {
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void using(LivingEntityUseItemEvent.Start e) {
        if (active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void destroy(BlockEvent.BreakEvent e) {
        if (active(e.getPlayer())) e.setCanceled(true);
    }
}
