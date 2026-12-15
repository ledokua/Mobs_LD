package net.ledok.mobs_ld.mixin.client;

import net.ledok.mobs_ld.client.RaidHudOverlay;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * While the World-Breaker raid panel is up, the burning overlay sits lower on the screen: a raider who was just
 * singed still sees the flames at the bottom edge, but they no longer cover the ground telegraphs in front of them.
 * Everywhere else the vanilla overlay is untouched.
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
    @ModifyArg(method = "renderFire",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
            index = 1, require = 0)
    private static float mobs_ld$lowerFireDuringRaid(float y) {
        return y - RaidHudOverlay.fireOverlayDrop();
    }
}
