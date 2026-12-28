package dev.binah.sigils.mixin;
import dev.binah.sigils.BondCooldown;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(targets="net.minecraft.world.item.ItemCooldowns$CooldownInstance",remap=false)
public interface CooldownInterval extends BondCooldown.Interval {
    @Accessor("f_41533_") int binah$start();
    @Accessor("f_41534_") int binah$end();
}
