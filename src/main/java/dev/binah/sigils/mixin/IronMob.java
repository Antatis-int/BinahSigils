package dev.binah.sigils.mixin;
import dev.binah.sigils.BondSpells;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="io.redspace.ironsspellbooks.entity.mobs.abstract_spell_casting_mob.AbstractSpellCastingMob",remap=false)
abstract class IronMob {
    @Inject(method="initiateCastSpell",at=@At(value="INVOKE",target="Lio/redspace/ironsspellbooks/api/magic/MagicData;initiateCast(Lio/redspace/ironsspellbooks/api/spells/AbstractSpell;IILio/redspace/ironsspellbooks/api/spells/CastSource;Ljava/lang/String;)V",shift=At.Shift.AFTER),cancellable=true,require=0)
    private void binah$attempt(@Coerce Object spell,int level,CallbackInfo ci){if(BondSpells.blockMob((LivingEntity)(Object)this,spell))ci.cancel();}
}
