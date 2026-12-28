package dev.binah.sigils;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Entity-bound casts and world-space impacts use distinct vanilla sound packets. */
final class SigilSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, Sigils.ID);
    static final RegistryObject<SoundEvent> LOCK=sound("lock"), LOCK_READY=sound("lock_ready"), CHAIN=sound("chain");
    static final RegistryObject<SoundEvent> FAIRY = sound("fairy_fire");
    static final RegistryObject<SoundEvent> CHARGE = sound("pillar_charge");
    static final RegistryObject<SoundEvent> FIRE = sound("pillar_fire");
    static final RegistryObject<SoundEvent> SHOCKWAVE = sound("pillar_shockwave");
    private static final RegistryObject<SoundEvent> IMPACT = SOUNDS.register("pillar_impact",
            () -> SoundEvent.createFixedRangeEvent(Sigils.id("pillar_impact"), 26));

    private SigilSounds() {}

    private static RegistryObject<SoundEvent> sound(String path) {
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(Sigils.id(path)));
    }

    static void register(IEventBus bus) {
        SOUNDS.register(bus);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, SigilSounds::flush);
        MinecraftForge.EVENT_BUS.addListener(SigilSounds::clear);
    }

    static void cast(ServerPlayer caster, RegistryObject<SoundEvent> sound, float gain) {
        // The entity id identifies the caster even when players overlap or the client has moved.
        caster.serverLevel().playSound(null, caster, sound.get(), SoundSource.PLAYERS, gain, 1f);
    }

    static void play(ServerLevel level, Vec3 at, RegistryObject<SoundEvent> sound, float gain) {
        level.playSound(null, at.x, at.y, at.z, sound.get(), SoundSource.PLAYERS, gain, 1f);
    }

    // Multiple targets can hit the same wall or get caught by the same pillar in one tick.
    // Keep the strongest local crash, without merging distant impacts or different casters.
    private record Impact(ServerLevel level, LivingEntity owner, Vec3 at, float gain) {}
    private static final List<Impact> impacts = new ArrayList<>();

    static void impact(ServerLevel level, LivingEntity owner, Vec3 at, float gain) {
        for (int i = 0; i < impacts.size(); i++) {
            Impact hit = impacts.get(i);
            if (hit.level == level && hit.owner == owner && hit.at.distanceToSqr(at) <= 9) {
                if (gain > hit.gain) impacts.set(i, new Impact(level, owner, at, gain));
                return;
            }
        }
        impacts.add(new Impact(level, owner, at, gain));
    }

    private static void flush(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || impacts.isEmpty()) return;
        List<Impact> ready = List.copyOf(impacts);
        impacts.clear();
        for (Impact hit : ready) play(hit.level, hit.at, IMPACT, hit.gain);
    }

    private static void clear(ServerStoppedEvent event) {
        impacts.clear();
    }
}
