package dev.binah.sigils.mixin;

import dev.binah.sigils.BondCooldown;
import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=ItemCooldowns.class,remap=false)
abstract class CooldownClock implements BondCooldown.Clock {
    @Shadow(aliases="f_41515_") @Final private Map<Item,?> cooldowns;
    @Shadow(aliases="f_41516_") private int tickCount;
    public Map<Item,?> binah$entries(){return cooldowns;}
    public int binah$time(){return tickCount;}
    @ModifyVariable(method={"addCooldown","m_41524_"},at=@At("HEAD"),argsOnly=true,ordinal=0)
    private int binah$duration(int amount,Item item,int ticks){return BondCooldown.duration((ItemCooldowns)(Object)this,item,amount);}
    @Inject(method={"addCooldown","m_41524_"},at=@At("RETURN"))
    private void binah$added(Item item,int ticks,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        BondCooldown.added((ItemCooldowns)(Object)this,item);
    }}

