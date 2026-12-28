package dev.binah.sigils.mixin;

import dev.binah.sigils.PillarLight;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=LevelRenderer.class,remap=false)
abstract class PillarLighting {
    @Inject(method={"getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I","m_109537_"},at=@At("RETURN"),cancellable=true,require=0)
    private static void binah$light(BlockAndTintGetter world,BlockState state,BlockPos pos,CallbackInfoReturnable<Integer> cir){
        if(!PillarLight.active())return;
        int old=cir.getReturnValueI(),lit=PillarLight.apply(pos,old);
        if(lit>old)cir.setReturnValue(lit);
    }
}
