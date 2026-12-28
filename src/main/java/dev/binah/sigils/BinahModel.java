package dev.binah.sigils;

import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.capabilities.Capability;

/** Optional YSM 2.6.5 integration for the supplied Binah model. */
public final class BinahModel {
    private static final Predicate<Player> ACTIVE = findModel();

    private BinahModel() {}

    public static boolean ownsCharge(LivingEntity entity) {
        if (!(entity instanceof Player player) || !player.level().isClientSide()
                || !player.getMainHandItem().is(Sigils.PILLAR.get())) return false;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        return (camera.getEntity() != player || camera.isDetached()) && ACTIVE.test(player);
    }

    private static Predicate<Player> findModel() {
        try {
            String ns = "com.elfmcys.yesstevemodel.";
            var capability = Class.forName(ns+"O0OooOo0oOOoOoOoOooO000o").getField("Oo0Oo0o00O00Oo0OOoOOoooo");
            var context = Class.forName(ns+"o0OOO0o0o0OOo000oO00o00O");
            var active = context.getMethod("oOOo0Ooo0oOoo0O0OOOOo0oo");
            var model = context.getMethod("ooooO0o00oO0Oo0OOo0O0O0o");
            return p -> {
                try {
                    if (!(capability.get(null) instanceof Capability<?> cap)) return false;
                    Object state = p.getCapability(cap).orElse(null);
                    if (state == null || !Boolean.TRUE.equals(active.invoke(state))) return false;
                    String id = String.valueOf(model.invoke(state)).replace('\\','/');
                    String name = id.substring(1 + Math.max(id.lastIndexOf('/'),id.lastIndexOf(':')));
                    return name.equalsIgnoreCase("Binah v1.1_2.5.3") || name.equalsIgnoreCase("Binah v1.1_2.5.3.ysm")
                            || name.equalsIgnoreCase("392f603bffe32d8e95f0c931d994f4bb");
                } catch (ReflectiveOperationException | LinkageError missing) { return false; }
            };
        } catch (ReflectiveOperationException | LinkageError missing) { return p -> false; }
    }
}
