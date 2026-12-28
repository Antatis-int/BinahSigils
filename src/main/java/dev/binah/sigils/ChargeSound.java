package dev.binah.sigils;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;

/** The sound follows the same effective clock as the visible charge. */
final class ChargeSound extends AbstractTickableSoundInstance {
    private static final Map<Player,ChargeSound> ACTIVE=new IdentityHashMap<>();
    private final Player player;
    private final boolean lock;
    private ChargeSound(Player p,boolean lock){
        super(lock?SigilSounds.LOCK_READY.get():SigilSounds.CHARGE.get(),SoundSource.PLAYERS,SoundInstance.createUnseededRandom());
        player=p;this.lock=lock;relative=p==Minecraft.getInstance().player;
        volume=lock?.23f:.48f;if(relative)attenuation=Attenuation.NONE;tick();
    }
    @Override public void tick(){
        pitch=BondControl.locked(player)?.5f:1;
        if(relative){x=y=0;z=-1;}else{x=player.getX();y=player.getEyeY();z=player.getZ();}
    }
    private static boolean ready(Player p){return p.isAlive() && !p.isRemoved() && p.isUsingItem() && p.getUseItem().is(Sigils.LOCK.get()) && p.getUseItemRemainingTicks()>0;}
    static void update(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();var manager=mc.getSoundManager();
        ACTIVE.entrySet().removeIf(e->{var p=e.getKey();if(p.level()==mc.level && (e.getValue().lock?ready(p):HandSigil.charging(p)))return false;
            manager.stop(e.getValue());return true;});
        if(mc.level==null||mc.isPaused())return;
        for(var p:mc.level.players())if(!ACTIVE.containsKey(p)&&(ready(p)||HandSigil.charging(p))){var sound=new ChargeSound(p,ready(p));ACTIVE.put(p,sound);manager.play(sound);}
    }
}

