package dev.binah.sigils.mixin;
import dev.binah.sigils.BondControl;
import net.minecraft.world.entity.PathfinderMob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="io.redspace.ironsspellbooks.entity.mobs.goals.WizardAttackGoal",remap=false)
abstract class IronDelay {
    @Shadow @Final protected PathfinderMob mob;
    @Shadow protected int spellAttackDelay;
    @Inject(method="resetSpellAttackTimer",at=@At("RETURN"),require=0)
    private void binah$delay(CallbackInfo ci){if(BondControl.locked(mob))spellAttackDelay+=60;}
}
