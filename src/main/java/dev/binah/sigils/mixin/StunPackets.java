package dev.binah.sigils.mixin;

import dev.binah.sigils.PlayerStun;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Validate on the game thread, including inputs sent before the client received the effect. */
@Mixin(value=ServerGamePacketListenerImpl.class,remap=false)
abstract class StunPackets {
    @Unique private ServerPlayer binah$stunned() {
        var p=((ServerGamePacketListenerImpl)(Object)this).player;
        // On the network thread leave vanilla's ensureRunningOnSameThread dispatch intact.
        return p!=null && p.server.isSameThread() && PlayerStun.active(p) ? p : null;
    }

    @Inject(method={"handleSetCarriedItem","m_7798_"},at=@At("HEAD"),cancellable=true)
    private void binah$slot(ServerboundSetCarriedItemPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) return;
        if (packet.getSlot()!=p.getInventory().selected)
            p.connection.send(new ClientboundSetCarriedItemPacket(p.getInventory().selected));
        ci.cancel();
    }
    @Inject(method={"handlePlayerAction","m_7502_"},at=@At("HEAD"),cancellable=true)
    private void binah$action(ServerboundPlayerActionPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) return;
        switch (packet.getAction()) {
            case DROP_ITEM, DROP_ALL_ITEMS, ABORT_DESTROY_BLOCK -> { return; }
            case START_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> p.connection.ackBlockChangesUpTo(packet.getSequence());
            case SWAP_ITEM_WITH_OFFHAND -> p.inventoryMenu.sendAllDataToRemote();
            case RELEASE_USE_ITEM -> p.stopUsingItem();
        }
        ci.cancel();
    }
    @Inject(method={"handleUseItem","m_5760_"},at=@At("HEAD"),cancellable=true)
    private void binah$use(ServerboundUseItemPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) return;
        p.connection.ackBlockChangesUpTo(packet.getSequence());
        ci.cancel();
    }
    @Inject(method={"handleUseItemOn","m_6371_"},at=@At("HEAD"),cancellable=true)
    private void binah$place(ServerboundUseItemOnPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) return;
        p.connection.ackBlockChangesUpTo(packet.getSequence());
        ci.cancel();
    }
    @Inject(method={"handleInteract","m_6946_","handleAnimate","m_7953_","handlePickItem","m_7965_",
            "handlePlayerInput","m_5918_","handleMoveVehicle","m_5659_","handlePaddleBoat","m_5938_",
            "handlePlayerAbilities","m_6828_","handlePlaceRecipe","m_7191_","handleContainerButtonClick","m_6557_"},
            at=@At("HEAD"),cancellable=true)
    private void binah$deny(CallbackInfo ci) {
        if (binah$stunned()!=null) ci.cancel();
    }
    @Inject(method={"handleMoveVehicle","m_5659_"},at=@At("HEAD"),cancellable=true)
    private void binah$ride(ServerboundMoveVehiclePacket packet,CallbackInfo ci){
        var p=((ServerGamePacketListenerImpl)(Object)this).player;
        if(p==null||!p.server.isSameThread())return;
        var root=p.getRootVehicle();
        if(root!=p&&root.getControllingPassenger()==p&&dev.binah.sigils.Prisons.packet(p,root,packet.getX(),packet.getY(),packet.getZ())){
            p.connection.send(new ClientboundMoveVehiclePacket(root));ci.cancel();
        }
    }
    @Inject(method={"handlePlayerCommand","m_5681_"},at=@At("HEAD"),cancellable=true)
    private void binah$command(ServerboundPlayerCommandPacket packet,CallbackInfo ci) {
        if (binah$stunned()!=null && packet.getAction()!=ServerboundPlayerCommandPacket.Action.STOP_SLEEPING)
            ci.cancel();
    }
    @Inject(method={"handleContainerClick","m_5914_"},at=@At("HEAD"),cancellable=true)
    private void binah$inventory(ServerboundContainerClickPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) return;
        // Keep normal inventory moves (including the selected slot), equipment swaps and throwing.
        if (p.containerMenu!=p.inventoryMenu || packet.getSlotNum()==0) {
            p.containerMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }
    @Inject(method={"handleMovePlayer","m_7185_"},at=@At("RETURN"))
    private void binah$arrived(ServerboundMovePlayerPacket packet,CallbackInfo ci){
        var user=((ServerGamePacketListenerImpl)(Object)this).player;
        if(user!=null&&user.server.isSameThread())dev.binah.sigils.Prisons.arrived(user);
    }
    @Inject(method={"handleMovePlayer","m_7185_"},at=@At("HEAD"),cancellable=true)
    private void binah$move(ServerboundMovePlayerPacket packet,CallbackInfo ci) {
        var p=binah$stunned();
        if (p==null) {
            var user=((ServerGamePacketListenerImpl)(Object)this).player;
            if(user!=null && user.server.isSameThread() && !user.isPassenger() && dev.binah.sigils.Prisons.packet(user,user,
                    packet.getX(user.getX()),packet.getY(user.getY()),packet.getZ(user.getZ()))){
                user.connection.teleport(user.getX(),user.getY(),user.getZ(),user.getYRot(),user.getXRot());ci.cancel();return;
            }
            if(user!=null && user.server.isSameThread() && dev.binah.sigils.BondControl.constrain(user,
                    packet.getX(user.getX()),packet.getY(user.getY()),packet.getZ(user.getZ()))){
                float yaw=packet.getYRot(user.getYRot()),pitch=packet.getXRot(user.getXRot());
                if(!Float.isFinite(yaw)||!Float.isFinite(pitch))return;
                user.connection.teleport(user.getX(),user.getY(),user.getZ(),yaw,Mth.clamp(pitch,-90f,90f));
                ci.cancel();
            }
            return;
        }
        double dx=packet.getX(p.getX())-p.getX(), dz=packet.getZ(p.getZ())-p.getZ();
        boolean moved=!p.isPassenger() && (dx*dx+dz*dz>1e-10 || packet.getY(p.getY())>p.getY()+1e-5);
        boolean turned=Math.abs(Mth.wrapDegrees(packet.getYRot(p.getYRot())-p.getYRot()))>.001
                || Math.abs(packet.getXRot(p.getXRot())-p.getXRot())>.001;
        if (!moved && !turned) return;
        // Leave falling, server teleports and teleport confirmations to vanilla.
        p.connection.teleport(p.getX(),p.getY(),p.getZ(),p.getYRot(),p.getXRot());
        ci.cancel();
    }
}

