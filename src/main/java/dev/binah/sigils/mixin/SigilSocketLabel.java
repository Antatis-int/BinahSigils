package dev.binah.sigils.mixin;

import dev.binah.sigils.SigilGems;
import dev.shadowsoffire.apotheosis.adventure.client.SocketTooltipRenderer;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.client.SocketTooltipRenderer",remap=false)
abstract class SigilSocketLabel {
    @Shadow @Final private SocketTooltipRenderer.SocketComponent comp;

    // GemInstance alone does not distinguish the two sigils. The renderer has
    // the actual item, so use the same item-specific text for layout and drawing.
    @Redirect(method={"getWidth","m_142069_","renderText","m_142440_"},require=2,
            at=@At(value="INVOKE",target="Ldev/shadowsoffire/apotheosis/adventure/client/SocketTooltipRenderer;getSocketDesc(Ldev/shadowsoffire/apotheosis/adventure/socket/gem/GemInstance;)Lnet/minecraft/network/chat/Component;"))
    private Component binah$socketLabel(GemInstance gem) {
        Component label=SigilGems.socketLabel(comp.socketed(),gem);
        return label!=null ? label : SocketTooltipRenderer.getSocketDesc(gem);
    }
}
