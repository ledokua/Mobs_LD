package net.ledok.mobs_ld.mixin.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.ledok.mobs_ld.client.WorldBreakerAtmosphere;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rolls deep volcanic storm fog &amp; crimson-gold lightning sky flashes across the arena during Phases 2–5 of
 * The Molten World-Breaker ({@link WorldBreakerAtmosphere}).
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    @Shadow
    private static float fogRed;
    @Shadow
    private static float fogGreen;
    @Shadow
    private static float fogBlue;

    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void mobs_ld$applyWorldBreakerFogColor(Camera camera, float partialTick, ClientLevel level,
                                                          int renderDistanceChunks, float darkenWorldAmount,
                                                          CallbackInfo ci) {
        if (camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        float s = WorldBreakerAtmosphere.intensity(partialTick);
        if (s <= 0.005F) {
            return;
        }
        float flash = WorldBreakerAtmosphere.lightningFlash(partialTick);
        // Authentic Farum Azula / Placidusax dusty sepia-ash overcast storm palette (warm charcoal-ochre + pale-gold lightning flashes!)
        float targetR = Mth.lerp(s, 0.42F, 0.30F) + 0.34F * flash;
        float targetG = Mth.lerp(s, 0.39F, 0.27F) + 0.31F * flash;
        float targetB = Mth.lerp(s, 0.33F, 0.22F) + 0.23F * flash;
        fogRed = Mth.lerp(s * 0.90F, fogRed, Math.min(1.0F, targetR));
        fogGreen = Mth.lerp(s * 0.90F, fogGreen, Math.min(1.0F, targetG));
        fogBlue = Mth.lerp(s * 0.90F, fogBlue, Math.min(1.0F, targetB));
        RenderSystem.clearColor(fogRed, fogGreen, fogBlue, 0.0F);
    }

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void mobs_ld$applyWorldBreakerFogDistance(Camera camera, FogRenderer.FogMode fogMode,
                                                             float farPlaneDistance, boolean shouldCreateFog,
                                                             float partialTick, CallbackInfo ci) {
        if (camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        float s = WorldBreakerAtmosphere.intensity(partialTick);
        if (s <= 0.005F) {
            return;
        }
        if (fogMode == FogRenderer.FogMode.FOG_SKY) {
            // Pull sky fog inward so the entire Farum Azula horizon melts seamlessly into the brooding ash-sepia sky!
            RenderSystem.setShaderFogStart(0.0F);
            RenderSystem.setShaderFogEnd(Math.min(farPlaneDistance, Mth.lerp(s, farPlaneDistance, 48.0F)));
            RenderSystem.setShaderFogShape(FogShape.SPHERE);
            return;
        }
        // Progressively thickens across Phases 1 -> 5: atmospheric perimeter haze in Phase 1 tightening to dense storm in Phase 5!
        float stormStart = Mth.lerp(s, 36.0F, 12.0F);
        float stormEnd = Math.min(farPlaneDistance, Mth.lerp(s, 108.0F, 42.0F));
        float curStart = RenderSystem.getShaderFogStart();
        float curEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(Mth.lerp(s, curStart, Math.min(curStart, stormStart)));
        RenderSystem.setShaderFogEnd(Mth.lerp(s, curEnd, Math.min(curEnd, stormEnd)));
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
    }
}
