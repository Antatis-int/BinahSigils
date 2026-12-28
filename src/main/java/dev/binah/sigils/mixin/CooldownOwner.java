package dev.binah.sigils.mixin;
import dev.binah.sigils.BondCooldown;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ServerItemCooldowns;
import org.spongepowered.asm.mixin.*;
@Mixin(value=ServerItemCooldowns.class,remap=false)
abstract class CooldownOwner implements BondCooldown.Owner {
    @Shadow(aliases="f_43065_") @Final private ServerPlayer player;
    public ServerPlayer binah$owner(){return player;}
}
