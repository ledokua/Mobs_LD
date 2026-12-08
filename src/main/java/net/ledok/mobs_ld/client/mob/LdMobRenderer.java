package net.ledok.mobs_ld.client.mob;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.client.renderer.BladeTrailRenderer;
import net.ledok.mobs_ld.client.renderer.SummonerWardRenderer;
import net.ledok.mobs_ld.mob.ColossusClimbableBody;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.MobClientHooks;
import net.ledok.mobs_ld.mob.MobDeclaration;
import net.ledok.mobs_ld.mob.WorldBreakerEncounter;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.util.Color;
import software.bernie.geckolib.util.RenderUtil;

/** Renders any data-driven mob from its GeckoLib assets; one instance per entity type. */
public class LdMobRenderer extends GeoEntityRenderer<LdMob> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation CLIMB_CHEVRON_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_climb_chevron.png");
    private static final ResourceLocation TARGET_RUNE_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_rune_circle.png");
    private static final ResourceLocation HEART_TARGET_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_heart_cataclysm.png");

    private final MobDeclaration declaration;
    private final LdMobModel ldModel;
    private boolean warnedMissingModel;
    /**
     * Exact Pass-1 (pre-scale) entity root matrix &amp; interpolated world origin captured BEFORE {@code AutoGlowingGeoLayer}
     * runs {@code reRender} (which otherwise overwrites GeckoLib's {@code entityRenderTranslations} with the already-scaled
     * matrix, shrinking {@code bone.getWorldPosition()} down from 6.2x to 1.0x!).
     */
    private final Matrix4f pass1EntityRoot = new Matrix4f();
    private double pass1OriginX;
    private double pass1OriginY;
    private double pass1OriginZ;

    public LdMobRenderer(EntityRendererProvider.Context context, MobDeclaration declaration) {
        this(context, declaration, new LdMobModel(declaration.id()));
    }

    private LdMobRenderer(EntityRendererProvider.Context context, MobDeclaration declaration, LdMobModel model) {
        super(context, model);
        this.declaration = declaration;
        this.ldModel = model;
        this.shadowRadius = declaration.render().shadowRadius().orElse(declaration.width() * 0.5F);
        if (declaration.render().scale() != 1.0F) {
            withScale(declaration.render().scale());
        }
        // Renderers are rebuilt on every resource reload, so checking for the optional glowmask here stays current.
        ResourceLocation glowmask = declaration.id().withPath("textures/entity/" + declaration.id().getPath() + "_glowmask.png");
        if (context.getResourceManager().getResource(glowmask).isPresent()) {
            addRenderLayer(new AutoGlowingGeoLayer<>(this));
        }
    }

    @Override
    public void preRender(PoseStack poseStack, LdMob animatable, BakedGeoModel model,
                          @Nullable MultiBufferSource bufferSource, @Nullable VertexConsumer buffer,
                          boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        if (!isReRender) {
            this.pass1EntityRoot.set(poseStack.last().pose());
            this.pass1OriginX = Mth.lerp(partialTick, animatable.xo, animatable.getX());
            this.pass1OriginY = Mth.lerp(partialTick, animatable.yo, animatable.getY());
            this.pass1OriginZ = Mth.lerp(partialTick, animatable.zo, animatable.getZ());
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public void renderRecursively(PoseStack poseStack, LdMob animatable, GeoBone bone,
                                  @Nullable RenderType renderType, MultiBufferSource bufferSource,
                                  @Nullable VertexConsumer buffer, boolean isReRender, float partialTick,
                                  int packedLight, int packedOverlay, int colour) {
        if (!isReRender && bone.isTrackingMatrices()) {
            // Compute exact 6.2x world-space pivot position BEFORE AutoGlowingGeoLayer re-render can strip scale!
            poseStack.pushPose();
            RenderUtil.translateMatrixToBone(poseStack, bone);
            RenderUtil.translateToPivotPoint(poseStack, bone);
            RenderUtil.rotateMatrixAroundBone(poseStack, bone);
            RenderUtil.scaleMatrixForBone(poseStack, bone);
            Matrix4f rel = RenderUtil.invertAndMultiplyMatrices(
                    new Matrix4f(poseStack.last().pose()), this.pass1EntityRoot);
            animatable.setMarkerPosition(bone.getName(), new Vec3(
                    this.pass1OriginX + rel.m30(),
                    this.pass1OriginY + rel.m31(),
                    this.pass1OriginZ + rel.m32()));
            poseStack.popPose();
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public void render(LdMob mob, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers, int light) {
        // GeckoLib throws on a missing model file; a mob whose art has not landed yet should just be invisible.
        if (!GeckoLibCache.getBakedModels().containsKey(ldModel.modelResource())) {
            if (!warnedMissingModel) {
                warnedMissingModel = true;
                LOGGER.warn("No model at {} for {}; rendering nothing", ldModel.modelResource(), mob.getType());
            }
            return;
        }
        super.render(mob, yaw, partialTick, poseStack, buffers, light);
        // Particle keyframes fired while this frame was animated; spawn them now, at exact Pass-1 bone positions.
        mob.runClientEffects();
        BladeTrailRenderer.sample(mob, partialTick);
        SummonerWardRenderer.render(mob, partialTick, poseStack, buffers);
        if (mob.isSpineDowned()) {
            renderClimbChevrons(mob, partialTick, poseStack, buffers);
        }
        if (declaration.render().deathwingEncounter() && !mob.isDeadOrDying()) {
            renderStageTargetIndicators(mob, partialTick, poseStack, buffers);
        }
        if (declaration.render().deathwingEncounter() && mob.isDeadOrDying()) {
            renderCustomDeathBeams(mob, partialTick, poseStack, buffers);
        }
    }

    /**
     * Renders unmistakable live "WHERE &amp; WHEN TO HIT" target halos &amp; upright tail climb/descent arrows:
     * <ul>
     *   <li><b>Upright Back Open ({@code BACK_UPRIGHT_VENTS}):</b> 2 subtle golden arrows up the standing tail.</li>
     *   <li><b>Safe Tail Descent ({@code BACK_TAIL_DESCENT}):</b> 2 bright cyan-gold arrows pointing DOWN his tail!</li>
     *   <li><b>Phase Condition Unlocked ({@code isStageVulnerableSynced()}):</b> Pulsing golden weakpoint target rings
     *       on his exposed Molten World-Heart (Phase 5), Staggered Spine, or Vulnerable Jaw &amp; Legs (Phases 2–3)!</li>
     * </ul>
     */
    private static void renderStageTargetIndicators(LdMob mob, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        float bodyYaw = Mth.rotLerp(partialTick, mob.yBodyRotO, mob.yBodyRot);
        float time = (mob.tickCount + partialTick) * 0.16F;
        float pulse = 0.58F + 0.42F * Mth.sin(time * 2.6F);
        int backState = mob.uprightBackState();

        // 1) Standing Tail Climb-Up OR Safe Tail-Descent directional arrows (hugging the real curved idle tail!)
        if (!mob.isSpineDowned() && !mob.isSkyRideActive() && backState != WorldBreakerEncounter.BACK_CLOSED) {
            boolean descend = backState == WorldBreakerEncounter.BACK_TAIL_DESCENT;
            float arrowYaw = descend ? 156.0F : -24.0F;
            int r = descend ? 86 : 255;
            int g = descend ? 240 : 215;
            int b = descend ? 255 : 110;
            int a = Mth.clamp((int) ((descend ? 235.0F : 205.0F) * pulse), 45, 255);
            VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(CLIMB_CHEVRON_TEX));
            double[][] tailSpots = descend
                    ? new double[][]{{-15.5, 10.2, -1.6}, {-26.0, 5.2, -7.2}}
                    : new double[][]{{-32.5, 2.2, -11.5}, {-21.0, 7.6, -4.4}};
            for (double[] spot : tailSpots) {
                Vec3 rel = new MobDeclaration.HitboxPart("t_arr", spot[0], spot[1], spot[2], 1.0F, 1.0F, 1.0F)
                        .worldPos(Vec3.ZERO, bodyYaw);
                pose.pushPose();
                pose.translate(rel.x, rel.y, rel.z);
                pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw - arrowYaw));
                Matrix4f m = pose.last().pose();
                float hw = 1.25F;
                float hl = 1.45F;
                // Double-sided so both top riders looking down AND ground players looking up see the tail arrows!
                vc.addVertex(m, -hw, 0.0F, hl).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                vc.addVertex(m, hw, 0.0F, hl).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                vc.addVertex(m, hw, 0.0F, -hl).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                vc.addVertex(m, -hw, 0.0F, -hl).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                vc.addVertex(m, -hw, 0.0F, -hl).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
                vc.addVertex(m, hw, 0.0F, -hl).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
                vc.addVertex(m, hw, 0.0F, hl).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
                vc.addVertex(m, -hw, 0.0F, hl).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
                pose.popPose();
            }
        }
        // ZERO floating flat target halos on heart/spine — the sculpted 3D armor_heart_core & bleeding dorsal wounds
        // pulse natively on the dragon's real Blockbench skeleton!
    }

    private static void drawTargetHalo(PoseStack pose, MultiBufferSource buffers, ResourceLocation tex,
                                       float bodyYaw, double fwd, double up, double right,
                                       float radius, float rotDeg, int r, int g, int b, int a) {
        Vec3 rel = new MobDeclaration.HitboxPart("halo", fwd, up, right, 1.0F, 1.0F, 1.0F)
                .worldPos(Vec3.ZERO, bodyYaw);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        pose.pushPose();
        pose.translate(rel.x, rel.y, rel.z);
        pose.mulPose(Axis.YP.rotationDegrees(rotDeg));
        Matrix4f m = pose.last().pose();
        // Double-sided so elevated halos (e.g. exposed World-Heart at Y+5.4) remain bright from below & above!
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

    /**
     * Custom volumetric golden-crimson World-Heart death light-beams erupting outward from The Molten World-Breaker's
     * ruptured chest during his 10-second cataclysmic death &amp; ash evaporation sequence!
     */
    private static void renderCustomDeathBeams(LdMob mob, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        float total = Math.max(20.0F, (float) mob.declaration().deathTicks());
        float frac = Mth.clamp((mob.deathTime + partialTick) / total, 0.0F, 1.0F);
        if (frac < 0.14F || frac > 0.96F) {
            return;
        }
        float env = frac < 0.56F
                ? Mth.clamp((frac - 0.14F) / 0.42F, 0.0F, 1.0F)
                : Mth.clamp(1.0F - (frac - 0.56F) / 0.40F, 0.0F, 1.0F);
        float intensity = env * env;
        int beamCount = 12;
        float time = (mob.deathTime + partialTick) * 0.075F;
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        pose.pushPose();
        // Centered on his ruptured chest / World-Heart core
        pose.translate(0.0F, 5.2F * (1.0F - 0.45F * Mth.clamp(frac / 0.42F, 0.0F, 1.0F)), 0.0F);
        for (int i = 0; i < beamCount; i++) {
            pose.pushPose();
            float a1 = i * 31.0F + time * (18.0F + (i % 3) * 8.0F);
            float a2 = i * 53.0F - time * (14.0F + (i % 2) * 7.0F);
            float a3 = i * 71.0F + time * 11.0F;
            pose.mulPose(Axis.XP.rotationDegrees(a1));
            pose.mulPose(Axis.YP.rotationDegrees(a2));
            pose.mulPose(Axis.ZP.rotationDegrees(a3));
            float len = (10.0F + (i % 4) * 3.8F) * (0.45F + 0.85F * intensity);
            float w = (1.15F + (i % 3) * 0.45F) * (0.65F + 0.55F * intensity);
            int coreA = Mth.clamp((int) (215.0F * intensity), 8, 235);
            int rCore = 255;
            int gCore = (i % 3 == 0) ? 236 : 168;
            int bCore = (i % 3 == 0) ? 140 : 52;
            Matrix4f m = pose.last().pose();
            // 3-blade glowing volumetric cone from origin -> tip
            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);
            vc.addVertex(m, -w, len, -w * 0.5F).setColor(255, 72, 18, 0);
            vc.addVertex(m, w, len, -w * 0.5F).setColor(255, 72, 18, 0);
            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);

            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);
            vc.addVertex(m, w, len, -w * 0.5F).setColor(255, 72, 18, 0);
            vc.addVertex(m, 0.0F, len, w).setColor(255, 72, 18, 0);
            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);

            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);
            vc.addVertex(m, 0.0F, len, w).setColor(255, 72, 18, 0);
            vc.addVertex(m, -w, len, -w * 0.5F).setColor(255, 72, 18, 0);
            vc.addVertex(m, 0.0F, 0.0F, 0.0F).setColor(rCore, gCore, bCore, coreA);
            pose.popPose();
        }
        pose.popPose();
    }

    /**
     * Renders crisp RPG-Series glowing golden climb chevrons along the collapsed boss's lowered tail and wing ramps
     * so raid players immediately recognize every walkable climb path up onto his spine!
     */
    private static void renderClimbChevrons(LdMob mob, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(CLIMB_CHEVRON_TEX));
        float time = (mob.tickCount + partialTick) * 0.14F;
        float bodyYaw = Mth.rotLerp(partialTick, mob.yBodyRotO, mob.yBodyRot);
        int idx = 0;
        for (ColossusClimbableBody.ClimbGuide g : ColossusClimbableBody.WORLD_BREAKER_SPINE.climbGuides()) {
            float pulse = 0.62F + 0.38F * Mth.sin(time * 2.2F - idx * 0.9F);
            int a = Mth.clamp((int) (225.0F * pulse), 40, 255);
            Vec3 rel = g.worldPos(Vec3.ZERO, bodyYaw);
            pose.pushPose();
            pose.translate(rel.x, rel.y, rel.z);
            pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw - g.localArrowYaw()));
            Matrix4f m = pose.last().pose();
            float hw = 1.20F;
            float hl = 1.40F;
            // v=0 at +hl (points UP the ramp), v=1 at -hl
            vc.addVertex(m, -hw, 0.0F, hl).setColor(255, 220, 120, a).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, hw, 0.0F, hl).setColor(255, 220, 120, a).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, hw, 0.0F, -hl).setColor(255, 220, 120, a).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(m, -hw, 0.0F, -hl).setColor(255, 220, 120, a).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            pose.popPose();
            idx++;
        }
        // Render 3 unmistakable glowing vertical animated "Climb Ladder" entry gates at Tail, Right Wing & Left Wing!
        // Uses 3 vertically rising UV-[0..1] arrow cards per gate so textures stay razor-sharp (zero edge clamping!).
        float risePhase = ((mob.tickCount + partialTick) * 0.045F) % 1.0F;
        for (ColossusClimbableBody.ClimbCorridor c : ColossusClimbableBody.WORLD_BREAKER_SPINE.climbCorridors()) {
            Vec3 entry = c.entryWorldPos(Vec3.ZERO, bodyYaw);
            pose.pushPose();
            pose.translate(entry.x, entry.y, entry.z);
            for (int rung = 0; rung < 3; rung++) {
                float pFrac = (risePhase + rung / 3.0F) % 1.0F;
                float yBot = 0.25F + pFrac * 3.60F;
                float yTop = yBot + 1.45F;
                float env = Mth.sin(pFrac * Mth.PI);
                int gateAlpha = Mth.clamp((int) (235.0F * env), 20, 255);
                float hw = 1.35F;
                for (int p = 0; p < 2; p++) {
                    pose.pushPose();
                    pose.mulPose(Axis.YP.rotationDegrees(45.0F + p * 90.0F));
                    Matrix4f m = pose.last().pose();
                    vc.addVertex(m, -hw, yTop, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(0.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, hw, yTop, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(1.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, hw, yBot, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(1.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, -hw, yBot, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(0.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, hw, yTop, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(1.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, -hw, yTop, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(0.0F, 0.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, -hw, yBot, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(0.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    vc.addVertex(m, hw, yBot, 0.0F).setColor(255, 232, 130, gateAlpha).setUv(1.0F, 1.0F)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
                    pose.popPose();
                }
            }
            pose.popPose();
        }
    }

    @Override
    public int getPackedOverlay(LdMob animatable, float u, float partialTick) {
        // Colossal multipart raid titans never flash bright vanilla red on hit or during ash evaporation!
        if (!declaration.parts().isEmpty()) {
            return OverlayTexture.NO_OVERLAY;
        }
        return super.getPackedOverlay(animatable, u, partialTick);
    }

    @Override
    public RenderType getRenderType(LdMob animatable, ResourceLocation texture,
                                    @Nullable MultiBufferSource bufferSource, float partialTick) {
        if (declaration.render().deathDissolve() && animatable.deathDissolveProgress(partialTick) > 0.0F) {
            return RenderType.entityTranslucent(texture);
        }
        return super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    @Override
    public Color getRenderColor(LdMob animatable, float partialTick, int packedLight) {
        Color base = super.getRenderColor(animatable, partialTick, packedLight);
        if (declaration.render().deathDissolve()) {
            float dissolve = animatable.deathDissolveProgress(partialTick);
            if (dissolve > 0.0F) {
                float alphaFrac = Mth.clamp(1.0F - dissolve * dissolve, 0.0F, 1.0F);
                // Desaturate & char into cooling volcanic ash as the corpse turns to dust.
                float rMul = Mth.lerp(dissolve, 1.0F, 0.42F);
                float gMul = Mth.lerp(dissolve, 1.0F, 0.34F);
                float bMul = Mth.lerp(dissolve, 1.0F, 0.32F);
                int a = Mth.clamp((int) (base.getAlpha() * alphaFrac), 0, 255);
                int r = Mth.clamp((int) (base.getRed() * rMul), 0, 255);
                int g = Mth.clamp((int) (base.getGreen() * gMul), 0, 255);
                int b = Mth.clamp((int) (base.getBlue() * bMul), 0, 255);
                return Color.ofARGB(a, r, g, b);
            }
        }
        return base;
    }

    @Override
    protected float getDeathMaxRotation(LdMob mob) {
        // A mob with a death clip falls the way it was animated, not with the vanilla sideways flop.
        return MobClientHooks.get().animation(mob, "death") != null ? 0.0F : super.getDeathMaxRotation(mob);
    }
}
