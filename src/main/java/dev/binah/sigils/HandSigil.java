package dev.binah.sigils;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

/** One confirmed hand animation per caster, shared by both camera modes. */
final class HandSigil {
    private static final int CHARGE = -1, CANCEL = -2;
    private static final Map<Player, HandSigil> ACTIVE = new IdentityHashMap<>();
    private final int action, slot;
    private final Player owner;
    private final double born, duration, start;
    private boolean waitingForEquipment;

    private HandSigil(Player player, int action, double now, int duration, HandSigil previous) {
        this.owner=player;this.action = action;
        this.slot = player.getInventory().selected;
        // A newly tracked player can already be partway through a charge.
        this.born = action == CHARGE && player.getUseItem().is(Sigils.PILLAR.get())
                ? now - Math.max(0, Math.min(duration, player.getTicksUsingItem())) : now;
        this.duration = duration;
        boolean continuous = previous != null && (action == previous.action || action < 0 && previous.action < 0);
        this.start = continuous ? previous.amount(now) : 0;
    }

    static boolean charging(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.MAIN_HAND && player.getUseItemRemainingTicks() > 0
                && player.getUseItem().is(Sigils.PILLAR.get()) && player.getMainHandItem().is(Sigils.PILLAR.get());
    }

    static void clear() { ACTIVE.clear(); }

    private boolean matches(Player player) {
        return slot == player.getInventory().selected && player.getMainHandItem().is(
                switch(action){case Net.HAND_SLASH -> Sigils.FAIRY.get();case Net.HAND_LOCK,Net.HAND_CLOSE -> Sigils.LOCK.get();case Net.HAND_CHAIN,Net.HAND_RELEASE -> Sigils.CHAIN.get();default -> Sigils.PILLAR.get();});
    }

    static void trigger(Player player, int action, double now, boolean local) {
        int duration = switch (action) {
            case Net.HAND_SLASH -> 10;
            case Net.HAND_SHOVE,Net.HAND_CHAIN,Net.HAND_RELEASE -> 12;
            case Net.HAND_LOCK -> 7;
            case Net.HAND_CLOSE -> 16;
            case Net.HAND_FIRE -> 4;
            default -> 0;
        };
        if (duration == 0) return;
        HandSigil old = ACTIVE.get(player);
        if (old != null && !old.matches(player)) old = null;
        HandSigil next = new HandSigil(player, action, now, duration, old);
        if (!next.matches(player)) {
            if (local) return;
            // A remote player's equipment packet may trail the cast by a tick.
            next.waitingForEquipment = true;
        }
        ACTIVE.put(player, next);
    }

    static void tick(ClientLevel level, long now) {
        ACTIVE.entrySet().removeIf(e -> {
            Player player = e.getKey();
            HandSigil fx = e.getValue();
            if (player.isRemoved() || !player.isAlive() || player.isSpectator()
                    || level.getEntity(player.getId()) != player) return true;
            if (!fx.matches(player)) return !fx.waitingForEquipment || now - fx.born > 2;
            fx.waitingForEquipment = false;
            return fx.action != CHARGE && now >= fx.born + fx.duration;
        });
        for (Player player : level.players()) {
            HandSigil fx = ACTIVE.get(player);
            if (fx != null && fx.waitingForEquipment) continue;
            // When entering tracking range mid-charge, the use flag can arrive
            // before equipment. Vanilla may then leave getUseItem() empty.
            boolean lateEquipment = player instanceof RemotePlayer && player.isAlive() && !player.isSpectator()
                    && !player.isRemoved() && player.isUsingItem() && player.getUseItem().isEmpty()
                    && player.getUsedItemHand() == InteractionHand.MAIN_HAND && player.getMainHandItem().is(Sigils.PILLAR.get());
            if (charging(player) || lateEquipment) {
                // Release can arrive before the corresponding item-use flag clears.
                if (fx != null && (fx.action == CHARGE || fx.action == Net.HAND_FIRE
                        || fx.action == Net.HAND_SHOVE && now - fx.born <= 1)) continue;
                int duration = Math.max(1, player.getMainHandItem().getUseDuration());
                ACTIVE.put(player, new HandSigil(player, CHARGE, now, duration, fx));
            } else if (fx != null && fx.action == CHARGE) {
                // Shrink the solid column on cancellation. A confirmed shot
                // replaces the preview immediately, even if this ran first.
                ACTIVE.put(player, new HandSigil(player, CANCEL, now, 4, fx));
            }
        }
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t*t*(3 - 2*t);
    }

    private double amount(double now) {
        double age = Math.max(0, now - born);
        if (action == CHARGE) {
            // Begin with a small, solid column. Scale, never alpha, follows the charge.
            double initial = Math.max(.06, start);
            double t = Math.min(1, (charging(owner)?owner.getTicksUsingItem()+now-Math.floor(now):age) / duration);
            return initial + (1 - initial) * (.52*t + .48*smooth(t));
        }
        if (action == CANCEL) return start * (1 - smooth(age / duration));
        if (action == Net.HAND_FIRE) return 0;
        return (start + (1 - start) * smooth(age / 3))
                * (1 - smooth((age - 4) / (duration - 4)));
    }

    static double opacity(Player player, double now) {
        HandSigil fx = ACTIVE.get(player);
        return fx != null && (fx.action == Net.HAND_SLASH || fx.action == Net.HAND_SHOVE || fx.action==Net.HAND_LOCK || fx.action==Net.HAND_CHAIN || fx.action==Net.HAND_CLOSE || fx.action==Net.HAND_RELEASE)
                && fx.matches(player) ? fx.amount(now) : 0;
    }

    // Sixteen 25 ms frames at 20 ticks/s. Frames 4 through 6 share the open
    // pose. The third-person fade can outlast the tips' eight-tick animation.
    static void bond(Visuals.Batch b,Player player,double now,net.minecraft.world.phys.Vec3 at,net.minecraft.world.phys.Vec3 x,net.minecraft.world.phys.Vec3 y,double size,double alpha,double progress){
        HandSigil fx=ACTIVE.get(player);int action=fx==null||!fx.matches(player)?-1:fx.action;
        double age=fx==null?0:Math.max(0,now-fx.born);
        double ringAngle = now * .026;
        if(player.getMainHandItem().is(Sigils.LOCK.get())){
            double dx=32, lift=16;boolean lit=false;
            if(progress>0)dx=progress<.8?32+20*smooth(progress/.8):52*(1-smooth((progress-.8)/.2));
            else if(action==Net.HAND_CLOSE){dx=32*smooth((age-9)/7);lift=16*(1-smooth((age-4)/2)+smooth((age-9)/7));lit=age<9;}
            else if(action==Net.HAND_LOCK){dx=32*(1-smooth(age/2)+smooth((age-2)/5));lit=age>=2&&age<4;}
            b.bond(0,at,x,y,size,ringAngle,alpha,0);
            for(int i=0;i<2;i++){
                var half=at.add(x.scale((2*i-1)*dx*size/1024));
                b.bond(1+i,half.add(y.scale(lift*size/1024)),x,y,size,0,alpha,1);
                b.bond(3+i,half,x,y,size,0,alpha,2);
            }
            b.bond(lit?6:5,at,x,y,size,0,alpha,3);
        }else{
            double angle=6*(smooth(progress/.6)+smooth((progress-.6)/.4));
            if(progress==0&&action==Net.HAND_RELEASE)angle=12*(1-smooth((age-4)/7));
            boolean lit=action==Net.HAND_CHAIN&&age<2 || action==Net.HAND_RELEASE&&age<4;
            b.bond(7,at,x,y,size,ringAngle,alpha,0);
            b.bond(8,at,x,y,size,-ringAngle*1.34,alpha,1);
            b.bond(9,at,x,y,size,Math.toRadians(angle),alpha,2);b.bond(lit?11:10,at,x,y,size,Math.toRadians(angle),alpha,3);
        }
    }
    static int tipFrame(Player player, double now) {
        HandSigil fx = ACTIVE.get(player);
        if (fx == null || fx.action != Net.HAND_SLASH || !fx.matches(player)) return 0;
        double age = now - fx.born;
        return age >= 0 && age < 8 ? (int)(age * 2) : 0;
    }

    static double pillarScale(Player player, double now) {
        HandSigil fx = ACTIVE.get(player);
        return fx != null && (fx.action == CHARGE || fx.action == CANCEL)
                && fx.matches(player) ? fx.amount(now) : 0;
    }

}
