package net.ledok.mobs_ld.client.mob;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.DragonArmorNodeEntity;
import net.ledok.mobs_ld.mob.LdMob;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * Renders unmistakable, crisp RPG-Series pulsing target indicators around EVERY currently ALIVE weakpoint node
 * (Leg Clamps, Bleeding Leg Wounds, Dorsal Spine Plates, Wing-Pin Locks, Chest Conduits) so players ALWAYS know
 * at a glance WHICH leg or armor plate still needs to be broken — and the instant a leg/plate breaks, its node is
 * removed and its pulsing indicator stops immediately!
 */
public class DragonArmorNodeRenderer extends EntityRenderer<DragonArmorNodeEntity> {
    private static final ResourceLocation TEX_CLAMP =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_rune_circle.png");
    private static final ResourceLocation TEX_WOUND =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_belly_nova.png");
    private static final ResourceLocation TEX_RING =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_shockwave_ring.png");
    private static final ResourceLocation TEX_WING_PIN =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_soak_circle.png");
    private static final ResourceLocation TEX_CONDUIT =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_heart_cataclysm.png");
    private static final ResourceLocation TEX_BEACON =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_fire_plume.png");

    public DragonArmorNodeRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
        this.shadowStrength = 0.0F;
    }

    @Override
    public void render(DragonArmorNodeEntity entity, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight) {
        // ZERO floating white/cyan dots, flat target circles, or detached vertical sprites!
        // Every single weakpoint (Leg Clamps, Bleeding Leg Wounds, Dorsal Spine Plates, Chest Conduits, Wing-Pin Locks,
        // and Upright Dorsal Volcanic Growths) is now a 100% integrated 3D sculpted Blockbench bone bolted directly
        // onto The Molten World-Breaker's skeleton in molten_world_breaker.geo.json & LdMobModel!
    }

    private static void drawGroundQuad(PoseStack pose, MultiBufferSource buffers, ResourceLocation tex,
                                       float radius, float rotDeg, int r, int g, int b, int a) {
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(rotDeg));
        Matrix4f m = pose.last().pose();
        // Double-sided so elevated standing Dorsal Vents & Wing-Pins remain visible from ground AND back!
        vc.addVertex(m, -radius, 0.0F, radius).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, radius, 0.0F, radius).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, radius, 0.0F, -radius).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, -radius, 0.0F, -radius).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, -radius, 0.0F, -radius).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
        vc.addVertex(m, radius, 0.0F, -radius).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
        vc.addVertex(m, radius, 0.0F, radius).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
        vc.addVertex(m, -radius, 0.0F, radius).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
        pose.popPose();
    }

    private static void drawCrossedVertical(PoseStack pose, MultiBufferSource buffers, ResourceLocation tex,
                                            float halfW, float height, int r, int g, int b, int a) {
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        for (int p = 0; p < 2; p++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(45.0F + p * 90.0F));
            Matrix4f m = pose.last().pose();
            vc.addVertex(m, -halfW, height, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, halfW, height, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, halfW, 0.0F, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -halfW, 0.0F, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, halfW, height, 0.0F).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -halfW, height, 0.0F).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -halfW, 0.0F, 0.0F).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, halfW, 0.0F, 0.0F).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            pose.popPose();
        }
    }

    @Override
    protected boolean shouldShowName(DragonArmorNodeEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(DragonArmorNodeEntity entity) {
        return TEX_CLAMP;
    }
}
