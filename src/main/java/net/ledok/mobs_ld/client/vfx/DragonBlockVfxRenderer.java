package net.ledok.mobs_ld.client.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/**
 * High-craft RPG-Series ({@code ZsoltMolnarrr/Rogues} &amp; {@code Spell Engine}) + Elden Ring Placidusax-inspired
 * crisp 256x256 pixel-art spell VFX renderer for The Molten World-Breaker ({@code mobs_ld:molten_world_breaker}).
 *
 * <ul>
 *   <li><b>Exact Live {@code fx_mouth} Tracking:</b> Placidusax Ruin Lasers shoot strictly from the Pass-1 full-scale
 *       {@code fx_mouth} world bone straight down to a blazing moving impact flash along the corridor!</li>
 *   <li><b>Classic Fiery Fly-Bys &amp; Flame Breaths (Zero Cardboard Fire Pillars!):</b> {@code DRAGON_SKY_NAPALM} and
 *       cone {@code DRAGON_BREATH_STREAM} render low glowing ground scorch lanes + surging {@code dragon_flame_wave}
 *       sheets paired with roaring native fire/lava particle torrents from his real jaws.</li>
 *   <li><b>Pure Volcanic Fire vs Rare Placidusax Lightning:</b> Stomps, calderas, and rifts render pure volcanic fire
 *       &amp; RPG runes; red-gold lightning bolts &amp; spears appear strictly on dedicated Placidusax storm spells.</li>
 * </ul>
 */
final class DragonBlockVfxRenderer {
    private static final float TAU = (float) (Math.PI * 2.0);
    private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);
    private static final int FULL_BRIGHT = LightTexture.FULL_BRIGHT;

    private static final ResourceLocation TEX_RUNE_CIRCLE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_rune_circle.png");
    private static final ResourceLocation TEX_SOAK_CIRCLE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_soak_circle.png");
    private static final ResourceLocation TEX_SHOCKWAVE_RING =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_shockwave_ring.png");
    private static final ResourceLocation TEX_FISSURE_LANE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_fissure_lane.png");
    private static final ResourceLocation TEX_SLASH_ARC =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_slash_arc.png");
    private static final ResourceLocation TEX_FLAME_WAVE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_flame_wave.png");
    private static final ResourceLocation TEX_BEAM_CORE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_beam_core.png");
    private static final ResourceLocation TEX_LIGHTNING_BOLT =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_lightning_bolt.png");
    private static final ResourceLocation TEX_SPEAR_PILLAR =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_spear_pillar.png");
    private static final ResourceLocation TEX_FIRE_PLUME =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_fire_plume.png");
    private static final ResourceLocation TEX_SLAG_GLOB =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_slag_glob.png");
    private static final ResourceLocation TEX_BELLY_NOVA =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_belly_nova.png");
    private static final ResourceLocation TEX_CINDER_BARRAGE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_cinder_barrage.png");
    private static final ResourceLocation TEX_MAGMA_LANCE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_magma_lance.png");
    private static final ResourceLocation TEX_STORM_SIGIL =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_storm_sigil.png");
    private static final ResourceLocation TEX_HEART_CATACLYSM =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_heart_cataclysm.png");
    private static final ResourceLocation TEX_SEISMIC_RIPPLE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_seismic_ripple.png");
    private static final ResourceLocation TEX_CROSS_FISSURE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_cross_fissure.png");
    private static final ResourceLocation TEX_OBSIDIAN_BLADE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_obsidian_blade.png");
    private static final ResourceLocation TEX_TAIL_CYCLONE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_tail_cyclone.png");

    private DragonBlockVfxRenderer() {
    }

    static void renderGroundGrid(SpellVfxInstance e, ClientLevel world, Matrix4f m, VertexConsumer out,
                                 boolean inWindup, float wp, float ap, float cm) {
    }

    static void renderBlocks(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf,
                             int light, SpellVfxInstance e, float age, float partialTick,
                             boolean inWindup, float wp, float ap, float cm) {
        if (e.kind == SpellVfxKind.DRAGON_BACK_SPIKES) {
            renderEruptingBackSpikesBlocks(brd, pose, buf, light, e, age, inWindup, wp, ap, cm);
        } else if (e.kind == SpellVfxKind.DRAGON_VOLCANIC_METEOR && e.count == 1 && e.radius < 8.0F) {
            renderFallingVolcanicMeteorBlocks(brd, pose, buf, e, age, inWindup, wp, ap, cm);
        }
    }

    /**
     * 3D sculpted dorsal obsidian-and-magma spikes erupting straight out of the dragon's back scales where players run:
     * trembles slightly out of his hide during windup, violently thrusts 3.2–3.8 blocks upward on impact, and retracts cleanly!
     */
    private static void renderEruptingBackSpikesBlocks(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf,
                                                       int light, SpellVfxInstance e, float age,
                                                       boolean inWindup, float wp, float ap, float cm) {
        float reach = Mth.clamp(e.radius * 0.62F, 0.75F, 2.20F);
        float maxHeight = Mth.clamp(e.height > 0.5F ? e.height : 3.2F, 2.2F, 4.4F);
        float rise;
        float jitter = 0.0F;
        if (inWindup) {
            // Trembling dark obsidian horn tips cracking through the dragon's scales right before eruption!
            rise = (0.14F + 0.16F * easeInQuad(wp)) * cm;
            jitter = Mth.sin(age * 44.0F) * (0.04F + 0.06F * wp);
        } else if (ap < 0.16F) {
            // Violent thrust straight upward out of his back!
            rise = Mth.lerp(easeOutQuad(ap / 0.16F), 0.28F, 1.0F) * cm;
        } else if (ap < 0.62F) {
            // Sharp full-height jagged obsidian dorsal thorns held aloft!
            rise = (1.0F - 0.04F * Mth.sin((ap - 0.16F) * 18.0F)) * cm;
        } else {
            // Smooth retraction back down into his scales!
            rise = (1.0F - easeInQuad(clamp01((ap - 0.62F) / 0.38F))) * cm;
        }
        if (rise <= 0.03F) {
            return;
        }
        if (e.radius >= 5.0F) {
            // Wide body-anchored spike field (back_shake_inferno): inner + outer ring of 12 massive dorsal obsidian spikes!
            int outerN = 8;
            for (int i = 0; i < outerN; i++) {
                float ang = i * (TAU / outerN) + (e.id % 5) * 0.25F;
                float r = e.radius * 0.78F;
                float sx = Mth.cos(ang) * r + jitter;
                float sz = Mth.sin(ang) * r - jitter;
                float yawDeg = (float) Math.toDegrees(Math.atan2(sx, sz));
                drawTaperedDragonSpike(brd, pose, buf, light, sx, -0.08F, sz,
                        0.68F, maxHeight * (i % 2 == 0 ? 1.05F : 0.88F) * rise, 14.0F, 0.0F, yawDeg);
            }
            for (int i = 0; i < 4; i++) {
                float ang = i * (TAU * 0.25F) + 0.40F;
                float r = e.radius * 0.36F;
                float sx = Mth.cos(ang) * r - jitter;
                float sz = Mth.sin(ang) * r + jitter;
                float yawDeg = (float) Math.toDegrees(Math.atan2(sx, sz));
                drawTaperedDragonSpike(brd, pose, buf, light, sx, -0.08F, sz,
                        0.62F, maxHeight * 0.92F * rise, 10.0F, 0.0F, yawDeg);
            }
            return;
        }
        // Central massive dorsal spire + 4 outward-canted perimeter horn spikes!
        drawTaperedDragonSpike(brd, pose, buf, light, jitter, 0.0F, jitter * 0.6F,
                0.56F, maxHeight * rise, 0.0F, 0.0F, 18.0F + (e.id % 5) * 14.0F);
        for (int i = 0; i < 4; i++) {
            float ang = i * (TAU * 0.25F) + 0.38F + (e.id % 7) * 0.22F;
            float sx = Mth.cos(ang) * reach + jitter;
            float sz = Mth.sin(ang) * reach - jitter * 0.7F;
            float hFrac = (i % 2 == 0) ? 0.78F : 0.68F;
            float yawDeg = (float) Math.toDegrees(Math.atan2(sx, sz));
            drawTaperedDragonSpike(brd, pose, buf, light, sx, -0.08F, sz,
                    0.42F, maxHeight * hFrac * rise, 16.0F, 0.0F, yawDeg);
        }
    }

    private static void drawTaperedDragonSpike(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf, int light,
                                               float x, float baseY, float z, float baseWidth, float height,
                                               float pitchDeg, float rollDeg, float yawDeg) {
        if (height <= 0.10F) return;
        pose.pushPose();
        pose.translate(x, baseY, z);
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
        pose.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        pose.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        // 3 tapered voxel tiers: glowing magma-cracked root -> dark polished blackstone shaft -> razor obsidian tip!
        drawBlockVoxel(brd, Blocks.MAGMA_BLOCK.defaultBlockState(), pose, buf, FULL_BRIGHT,
                0.0F, height * 0.15F, 0.0F, baseWidth * 1.05F, height * 0.30F, baseWidth * 1.05F, 0.0F, 0.0F, 0.0F);
        drawBlockVoxel(brd, Blocks.POLISHED_BLACKSTONE.defaultBlockState(), pose, buf, light,
                0.0F, height * 0.48F, 0.0F, baseWidth * 0.72F, height * 0.42F, baseWidth * 0.72F, 0.0F, 22.0F, 0.0F);
        drawBlockVoxel(brd, Blocks.OBSIDIAN.defaultBlockState(), pose, buf, light,
                0.0F, height * 0.82F, 0.0F, baseWidth * 0.36F, height * 0.38F, baseWidth * 0.36F, 0.0F, 45.0F, 0.0F);
        pose.popPose();
    }

    /** Tumbling 3D blazing obsidian-magma volcanic meteor plunging out of the sky onto its target rune! */
    private static void renderFallingVolcanicMeteorBlocks(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf,
                                                          SpellVfxInstance e, float age,
                                                          boolean inWindup, float wp, float ap, float cm) {
        if (inWindup) {
            float dropH = Math.max(15.0F, Math.min(28.0F, e.height > 2.0F ? e.height : 18.0F));
            float y = Mth.lerp(easeInQuad(wp), dropH, 0.55F);
            float sc = (0.65F + 0.45F * easeOutQuad(wp)) * cm;
            float spin = age * 210.0F + e.id * 37.0F;
            drawBlockVoxel(brd, Blocks.MAGMA_BLOCK.defaultBlockState(), pose, buf, FULL_BRIGHT,
                    0.0F, y, 0.0F, 0.92F * sc, 0.92F * sc, 0.92F * sc, spin, spin * 0.75F, 0.0F);
            drawBlockVoxel(brd, Blocks.OBSIDIAN.defaultBlockState(), pose, buf, FULL_BRIGHT,
                    0.0F, y, 0.0F, 1.12F * sc, 0.62F * sc, 0.76F * sc, -spin * 0.8F, spin * 0.5F, 25.0F);
            return;
        }
        // Impact shatter fragments bouncing cleanly outward!
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.30F) / 0.50F))) * cm;
        if (shrink <= 0.06F) return;
        for (int i = 0; i < 6; i++) {
            float ang = i * (TAU / 6.0F) + (e.id % 5) * 0.4F;
            float dist = Mth.lerp(easeOutQuad(ap), 0.35F, Math.max(1.6F, e.radius * 0.88F));
            float fx = Mth.cos(ang) * dist;
            float fz = Mth.sin(ang) * dist;
            float fy = Math.max(0.16F, 0.25F + 3.0F * (0.65F + 0.35F * (i % 2)) * ap * (1.0F - ap));
            BlockState st = (i % 2 == 0) ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.OBSIDIAN.defaultBlockState();
            float sz = 0.34F * shrink;
            drawBlockVoxel(brd, st, pose, buf, FULL_BRIGHT,
                    fx, fy, fz, sz, sz, sz, age * 260.0F + i * 50.0F, age * 190.0F + i * 33.0F, 0.0F);
        }
    }

    private static void drawBlockVoxel(BlockRenderDispatcher brd, BlockState state, PoseStack pose, MultiBufferSource buf,
                                       int light, float x, float y, float z, float sx, float sy, float sz,
                                       float rx, float ry, float rz) {
        pose.pushPose();
        pose.translate(x, y, z);
        if (ry != 0.0F) pose.mulPose(Axis.YP.rotationDegrees(ry));
        if (rx != 0.0F) pose.mulPose(Axis.XP.rotationDegrees(rx));
        if (rz != 0.0F) pose.mulPose(Axis.ZP.rotationDegrees(rz));
        pose.scale(sx, sy, sz);
        pose.translate(-0.5F, -0.5F, -0.5F);
        brd.renderSingleBlock(state, pose, buf, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    static void renderRpgDecals(List<SpellVfxInstance> active, ClientLevel world, PoseStack pose,
                                MultiBufferSource consumers, Vec3 cam, float partialTick) {
        for (SpellVfxInstance e : active) {
            if (!e.kind.isDragonBlocky()) {
                continue;
            }
            double dx = e.x - cam.x;
            double dz = e.z - cam.z;
            double maxDist = Math.max(120.0, Math.max(e.radius, e.length) + 60.0);
            if (dx * dx + dz * dz > maxDist * maxDist) {
                continue;
            }
            float age = e.ageSeconds(partialTick);
            if (!e.isCancelled() && (age > e.duration || (e.windupOnly && age >= e.windup))) {
                continue;
            }
            float cm = e.cancelAlpha(partialTick);
            if (cm <= 0.01F) {
                continue;
            }
            boolean inWindup = e.windupOnly || (e.windup > 0.0F && age < e.windup);
            float wp = e.windup > 0.0F ? clamp01(age / e.windup) : 1.0F;
            float activeDur = Math.max(0.05F, e.duration - e.windup);
            float ap = inWindup ? 0.0F : clamp01((age - e.windup) / activeDur);
            if (!inWindup && ap > 0.92F) {
                continue;
            }
            float groundAlpha = inWindup
                    ? (0.38F + 0.58F * easeInQuad(wp)) * cm
                    : (1.0F - clamp01(ap / 0.85F)) * 0.95F * cm;
            if (groundAlpha <= 0.02F) {
                continue;
            }
            float fill = inWindup ? (0.30F + 0.70F * easeOutQuad(wp)) : 1.0F;
            int rCol = 255;
            int gCol = inWindup ? 202 : 244;
            int bCol = inWindup ? 132 : 192;
            int aCol = Mth.clamp((int) (groundAlpha * 255.0F), 1, 255);

            // Focused Placidusax Ruin Laser ONLY: growing jaw charge flare during windup + dual-layer volumetric beam
            // locked 1:1 to live 6.2x fx_mouth (paired with custom anim_ruin_beams!).
            if (e.kind == SpellVfxKind.DRAGON_BREATH_STREAM && e.width > 0.25F) {
                renderMouthRuinBeamWorld(world, pose, consumers, cam, e, age, inWindup, wp, ap, cm);
            }
            if (e.kind == SpellVfxKind.DRAGON_MAGMA_POUR) {
                renderMagmaPourStreamWorld(world, pose, consumers, cam, e, age, inWindup, wp, ap, cm);
            }

            pose.pushPose();
            pose.translate(e.x - cam.x, e.y - cam.y + 0.06, e.z - cam.z);
            pose.mulPose(Axis.YP.rotationDegrees(-e.yaw));

            if (inWindup) {
                renderDodgeRollTelegraph(pose, consumers, e, wp, cm);
            }

            switch (e.kind) {
                case DRAGON_CALDERA_ERUPT -> renderCalderaFireRpg(pose, consumers, e, age, inWindup, wp, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_VOLCANIC_METEOR -> renderPlacidusaxStrikeRpg(pose, consumers, e, age, inWindup, wp, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_TECTONIC_RIFT -> renderTectonicRiftFireRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_SKY_NAPALM -> renderSkyNapalmFireCarpetRpg(pose, consumers, e, age, inWindup, ap, cm, rCol, gCol, bCol, aCol);
                case DRAGON_BREATH_STREAM -> renderBreathFloorRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_MAGMA_CRUNCH -> renderMagmaCrunchRpg(pose, consumers, e, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_TAIL_SWEEP -> renderTailSweepRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_CLAW_SLASH, DRAGON_WING_CRUSH, DRAGON_WING_TEMPEST ->
                        renderSlashOrGaleRpg(pose, consumers, e, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_BELLY_NOVA ->
                        renderBellyNovaRpg(pose, consumers, e, age, inWindup, wp, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_CINDER_BARRAGE ->
                        renderCinderBarrageRpg(pose, consumers, e, age, inWindup, wp, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_STORM_SIGIL ->
                        renderStormSigilRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_HEART_NOVA ->
                        renderHeartCataclysmRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_SEISMIC_RIPPLE ->
                        renderSeismicRippleRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_CROSS_FISSURE ->
                        renderCrossFissureRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_OBSIDIAN_BLADE ->
                        renderObsidianBladeRpg(pose, consumers, e, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_TAIL_CYCLONE ->
                        renderTailCycloneRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_BACK_SPIKES ->
                        renderBackSpikesRpg(pose, consumers, e, age, inWindup, wp, ap, fill, cm, rCol, gCol, bCol, aCol);
                case DRAGON_MAGMA_POUR ->
                        renderMagmaPoolRpg(pose, consumers, e, age, inWindup, ap, fill, cm, rCol, gCol, bCol, aCol);
                default -> {
                }
            }
            pose.popPose();
        }
    }

    // =========================================================================
    // Individual RPG-Series Spell Renderers
    // =========================================================================

    /**
     * World-integrated volcanic earth cracks, rising 3D magma plumes, AND falling underbelly molten slag droplets
     * ({@code count == 9} -> {@code underbelly_slag_drip} drops glowing {@code dragon_slag_glob} teardrops from his belly!).
     */
    private static void renderCalderaFireRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                             float age, boolean inWindup, float wp, float ap, float fill, float cm,
                                             int rCol, int gCol, int bCol, int aCol) {
        boolean isRing = e.width > 0.4F && e.width < e.radius;
        if (isRing) {
            float outerR = inWindup ? e.radius : Mth.lerp(ap, e.radius * 0.90F, e.radius * 1.08F);
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, outerR, age * 28.0F, rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.65F) {
                float fade = (1.0F - ap / 0.65F) * cm;
                int pa = Mth.clamp((int) (fade * 230.0F), 1, 255);
                pose.pushPose();
                pose.translate(0.0F, 0.75F + 1.1F * ap, 0.0F);
                drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING,
                        Mth.lerp(easeOutQuad(ap / 0.65F), e.width, e.radius * 1.05F), -age * 52.0F,
                        255, 224, 148, pa);
                pose.popPose();
            }
            return;
        }
        boolean isCyanAnchorSoak = e.count == 8;
        if (isCyanAnchorSoak) {
            drawGroundCircle(pose, consumers, TEX_SOAK_CIRCLE, e.radius, age * 22.0F, 130, 245, 255, aCol);
            if (inWindup) {
                drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (1.0F - 0.65F * wp),
                        -age * 44.0F, 255, 224, 118, Mth.clamp((int) (aCol * 0.90F), 1, 255));
            } else {
                drawGroundCircle(pose, consumers, TEX_SOAK_CIRCLE, e.radius * (1.0F + 0.25F * ap),
                        age * 60.0F, 220, 255, 255, aCol);
            }
            return;
        }
        boolean isBellySlagDrip = e.count == 9;
        drawGroundCircle(pose, consumers, TEX_RUNE_CIRCLE, e.radius, age * 14.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 30.0F,
                    255, 214, 130, Mth.clamp((int) (aCol * 0.78F), 1, 255));
            if (isBellySlagDrip) {
                // 5 glowing molten teardrops dripping visibly from his underbelly (Y + 7.6 -> Y + 0.0) into the pool!
                int dropAlpha = Mth.clamp((int) ((0.65F + 0.35F * wp) * cm * 255.0F), 1, 255);
                for (int i = 0; i < 5; i++) {
                    float phase = (wp * 2.15F + i * 0.21F) % 1.0F;
                    float dropY = 7.6F * (1.0F - phase * phase);
                    float ang = i * 1.2566F + age * 0.4F;
                    float rad = (i == 0 ? 0.0F : e.radius * (0.28F + (i % 2) * 0.24F));
                    float dx = -Mth.sin(ang) * rad;
                    float dz = Mth.cos(ang) * rad;
                    float dropH = 1.65F + 0.55F * phase;
                    drawCrossedVertical(pose, consumers, TEX_SLAG_GLOB, dx, dropY, dz,
                            0.55F, dropH, 255, 218, 125, dropAlpha);
                }
            }
        } else {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.94F + 0.34F * ap), age * 46.0F,
                    255, 246, 198, aCol);
            if (ap < 0.65F) {
                float pNorm = ap / 0.65F;
                float fade = (1.0F - pNorm) * cm;
                int pa = Mth.clamp((int) (fade * 235.0F), 1, 255);
                // 3D rising volcanic plume erupting out of the scorched earth cracks so every impact reads at eye level!
                float plumeH = Math.min(5.6F, Math.max(2.6F, e.radius * 0.78F)) * (0.42F + 0.78F * easeOutQuad(pNorm));
                float plumeW = Math.min(3.4F, Math.max(1.3F, e.radius * 0.44F)) * (0.85F + 0.25F * pNorm);
                drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME, 0.0F, 0.05F, 0.0F,
                        plumeW, plumeH, 255, 224, 145, pa);
                pose.pushPose();
                pose.translate(0.0F, 0.45F + 1.6F * easeOutQuad(pNorm), 0.0F);
                drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.45F + 0.65F * ap),
                        -age * 64.0F, 255, 215, 130, Mth.clamp((int) (pa * 0.85F), 1, 255));
                pose.popPose();
            }
        }
    }

    /** Rare Placidusax Volcanic Lightning Spear & Crimson-Gold Storm Bolts! */
    private static void renderPlacidusaxStrikeRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                                  float age, boolean inWindup, float wp, float ap, float fill, float cm,
                                                  int rCol, int gCol, int bCol, int aCol) {
        boolean isColossalSpear = e.count >= 3 || e.radius >= 8.0F;
        boolean isStormLightning = e.count == 2; // Storm Pillar Barrage sets count=2; regular magma meteors stay pure fire!
        drawGroundCircle(pose, consumers, TEX_RUNE_CIRCLE, e.radius, age * 24.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 42.0F,
                    255, 218, 135, Mth.clamp((int) (aCol * 0.90F), 1, 255));
            if (isColossalSpear) {
                float dropH = Math.max(20.0F, e.height);
                float spearY = dropH * (1.0F - wp * wp);
                int sa = Mth.clamp((int) ((0.55F + 0.45F * wp) * cm * 255.0F), 1, 255);
                drawCrossedVertical(pose, consumers, TEX_SPEAR_PILLAR, 0.0F, spearY, 0.0F,
                        3.4F, 17.5F, 255, 236, 176, sa);
            }
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.78F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 255.0F), 1, 255);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.94F + 0.38F * ap), age * 55.0F,
                255, 246, 195, pa);
        if (isColossalSpear) {
            drawCrossedVertical(pose, consumers, TEX_SPEAR_PILLAR, 0.0F, 0.0F, 0.0F,
                    3.8F * (1.0F + 0.14F * ap), 19.0F, 255, 242, 188, pa);
            for (int i = 0; i < 4; i++) {
                float a = TAU * i / 4.0F + age * 0.5F;
                float r = e.radius * (0.40F + 0.45F * ap);
                drawCrossedVertical(pose, consumers, TEX_LIGHTNING_BOLT,
                        -Mth.sin(a) * r, 0.0F, Mth.cos(a) * r, 2.0F, 14.0F, 255, 215, 148, pa);
            }
        } else if (isStormLightning) {
            drawCrossedVertical(pose, consumers, TEX_LIGHTNING_BOLT, 0.0F, 0.0F, 0.0F,
                    2.2F, 20.0F, 255, 238, 178, pa);
        } else {
            // Pure molten fire meteor impact: 3D volcanic fire plume + rising molten shockwave ring!
            float plumeH = Math.min(6.0F, Math.max(3.0F, e.radius * 0.85F)) * (0.45F + 0.72F * easeOutQuad(clamp01(ap / 0.78F)));
            drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME, 0.0F, 0.05F, 0.0F,
                    Math.max(1.5F, e.radius * 0.45F), plumeH, 255, 226, 145, pa);
            pose.pushPose();
            pose.translate(0.0F, 0.5F + 1.6F * ap, 0.0F);
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.60F + 0.55F * ap),
                    -age * 68.0F, 255, 210, 120, pa);
            pose.popPose();
        }
    }

    /** Pure volcanic fissure rays (ZERO vertical lightning spam!). */
    private static void renderTectonicRiftFireRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                                  float age, boolean inWindup, float ap, float fill, float cm,
                                                  int rCol, int gCol, int bCol, int aCol) {
        int rays = e.count > 1 ? e.count : 1;
        float halfW = Math.max(1.45F, e.width * 0.55F);
        float len = e.length * fill;
        for (int i = 0; i < rays; i++) {
            pose.pushPose();
            if (rays > 1) {
                pose.mulPose(Axis.YP.rotationDegrees((360.0F / rays) * i));
            }
            drawGroundLane(pose, consumers, TEX_FISSURE_LANE, halfW, len, rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.68F) {
                float fade = (1.0F - ap / 0.68F) * cm;
                int pa = Mth.clamp((int) (fade * 230.0F), 1, 255);
                pose.pushPose();
                pose.translate(0.0F, 0.45F + 0.85F * ap, 0.0F);
                drawGroundLane(pose, consumers, TEX_FISSURE_LANE, halfW * 0.78F,
                        e.length * clamp01(ap * 2.2F), 255, 238, 175, pa);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    /**
     * Classic Fiery Fly-By Carpet (ZERO vertical cardboard fire pillars!):
     * crisp glowing scorch lane on the earth + sweeping horizontal blazing {@code dragon_flame_wave} front!
     */
    private static void renderSkyNapalmFireCarpetRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                                     float age, boolean inWindup, float ap, float cm,
                                                     int rCol, int gCol, int bCol, int aCol) {
        float halfW = Math.max(2.4F, e.width * 0.52F);
        drawGroundLane(pose, consumers, TEX_FISSURE_LANE, halfW, e.length, rCol, gCol, bCol, aCol);
        if (!inWindup && ap < 0.90F) {
            float fade = (1.0F - clamp01(ap / 0.90F)) * cm;
            int pa = Mth.clamp((int) (fade * 235.0F), 1, 255);
            float front = e.length * clamp01(ap * 1.12F);
            // Surging low horizontal wave of dragonfire racing cleanly along the scorched runway!
            pose.pushPose();
            pose.translate(0.0F, 0.24F, Math.max(0.0F, front - 14.0F));
            drawGroundLane(pose, consumers, TEX_FLAME_WAVE, halfW * 0.95F, Math.min(18.0F, front + 4.0F),
                    255, 236, 165, pa);
            pose.popPose();
        }
    }

    private static void renderBreathFloorRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                             float age, boolean inWindup, float ap, float fill, float cm,
                                             int rCol, int gCol, int bCol, int aCol) {
        if (e.width > 0.25F) {
            // Placidusax Ruin Laser corridor + blazing moving ground burn point!
            drawGroundLane(pose, consumers, TEX_FISSURE_LANE, Math.max(1.5F, e.width * 0.55F), e.length * fill,
                    rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.85F) {
                float fade = (1.0F - ap / 0.85F) * cm;
                int pa = Mth.clamp((int) (fade * 245.0F), 1, 255);
                float tip = e.length * clamp01(0.18F + ap * 1.35F);
                pose.pushPose();
                pose.translate(0.0F, 0.14F, tip);
                drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, Math.max(2.6F, e.width * 0.72F),
                        age * 90.0F, 255, 248, 198, pa);
                pose.popPose();
            }
        } else {
            // Classic sweeping Dragonfire Breath Wave cone surging outward across the ground!
            drawGroundSlash(pose, consumers, inWindup ? TEX_SLASH_ARC : TEX_FLAME_WAVE,
                    e.radius * fill, e.angle, e.reverse, rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.75F) {
                float fade = (1.0F - ap / 0.75F) * cm;
                int pa = Mth.clamp((int) (fade * 220.0F), 1, 255);
                pose.pushPose();
                pose.translate(0.0F, 0.55F, 0.0F);
                drawGroundSlash(pose, consumers, TEX_FLAME_WAVE,
                        e.radius * clamp01(0.35F + ap * 1.25F), e.angle * 0.92F, !e.reverse, 255, 232, 148, pa);
                pose.popPose();
            }
        }
    }

    private static void renderMagmaCrunchRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                             boolean inWindup, float ap, float fill, float cm,
                                             int rCol, int gCol, int bCol, int aCol) {
        if (e.width > 0.25F) {
            drawGroundLane(pose, consumers, TEX_FISSURE_LANE, e.width * 0.52F, e.length * fill, rCol, gCol, bCol, aCol);
        } else {
            drawGroundSlash(pose, consumers, TEX_SLASH_ARC, e.radius * fill, e.angle, e.reverse, rCol, gCol, bCol, aCol);
        }
        if (!inWindup && ap < 0.65F) {
            float fade = (1.0F - ap / 0.65F) * cm;
            int pa = Mth.clamp((int) (fade * 245.0F), 1, 255);
            drawElevated3DSlash(pose, consumers, Math.max(e.radius, e.length) * 0.85F, Math.max(60.0F, e.angle),
                    2.6F, 24.0F, false, 255, 244, 184, pa);
            drawElevated3DSlash(pose, consumers, Math.max(e.radius, e.length) * 0.85F, Math.max(60.0F, e.angle),
                    2.6F, -24.0F, true, 255, 165, 68, pa);
        }
    }

    private static void renderTailSweepRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                           float age, boolean inWindup, float ap, float fill, float cm,
                                           int rCol, int gCol, int bCol, int aCol) {
        if (e.width > 0.5F && e.width < e.radius) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius,
                    (e.reverse ? -1.0F : 1.0F) * age * 46.0F, rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.68F) {
                float fade = (1.0F - ap / 0.68F) * cm;
                int pa = Mth.clamp((int) (fade * 235.0F), 1, 255);
                pose.pushPose();
                pose.translate(0.0F, 1.5F, 0.0F);
                drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING,
                        Mth.lerp(easeOutQuad(ap / 0.68F), e.width, e.radius * 1.05F),
                        (e.reverse ? -1.0F : 1.0F) * age * 92.0F, 255, 240, 175, pa);
                pose.popPose();
            }
            return;
        }
        drawGroundSlash(pose, consumers, TEX_SLASH_ARC, e.radius * fill, e.angle, e.reverse, rCol, gCol, bCol, aCol);
        if (!inWindup && ap < 0.65F) {
            float fade = (1.0F - ap / 0.65F) * cm;
            int pa = Mth.clamp((int) (fade * 248.0F), 1, 255);
            drawElevated3DSlash(pose, consumers, e.radius * (0.90F + 0.14F * ap), e.angle,
                    2.0F, e.reverse ? -8.0F : 8.0F, e.reverse, 255, 244, 184, pa);
        }
    }

    private static void renderSlashOrGaleRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                             boolean inWindup, float ap, float fill, float cm,
                                             int rCol, int gCol, int bCol, int aCol) {
        if (e.width > 0.25F && e.angle >= 350.0F) {
            drawGroundLane(pose, consumers, TEX_FISSURE_LANE, e.width * 0.52F, e.length * fill, rCol, gCol, bCol, aCol);
            return;
        }
        drawGroundSlash(pose, consumers, TEX_SLASH_ARC, e.radius * fill, e.angle, e.reverse, rCol, gCol, bCol, aCol);
        if (!inWindup && ap < 0.68F) {
            float fade = (1.0F - ap / 0.68F) * cm;
            int pa = Mth.clamp((int) (fade * 250.0F), 1, 255);
            float tilt = e.kind == SpellVfxKind.DRAGON_CLAW_SLASH ? (e.reverse ? -18.0F : 18.0F) : 6.0F;
            drawElevated3DSlash(pose, consumers, e.radius * (0.86F + 0.18F * ap), e.angle,
                    2.2F, tilt, e.reverse, 255, 248, 194, pa);
            drawElevated3DSlash(pose, consumers, e.radius * (0.74F + 0.20F * ap), e.angle,
                    3.6F, -tilt * 0.5F, !e.reverse, 255, 152, 58, Mth.clamp((int) (pa * 0.72F), 1, 255));
        }
    }

    /**
     * Anti-Belly-Camping {@code underbelly_meltdown}: glowing {@code dragon_belly_nova.png} radial rib-vent caldera
     * beneath his belly + falling molten slag droplets during windup -> explosive outward shockwave + ring of 3D fire plumes!
     */
    private static void renderBellyNovaRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                           float age, boolean inWindup, float wp, float ap, float fill, float cm,
                                           int rCol, int gCol, int bCol, int aCol) {
        drawGroundCircle(pose, consumers, TEX_BELLY_NOVA, e.radius, age * 18.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 34.0F,
                    255, 206, 118, Mth.clamp((int) (aCol * 0.85F), 1, 255));
            // Only draw falling underbelly slag teardrops for the colossal dragon's actual belly nova (radius >= 8),
            // never on small ground circles where overhead drips look like attacks spawning out of thin air!
            if (e.radius >= 8.0F) {
                int da = Mth.clamp((int) ((0.55F + 0.45F * wp) * cm * 255.0F), 1, 255);
                for (int i = 0; i < 6; i++) {
                    float phase = (wp * 1.9F + i * 0.17F) % 1.0F;
                    float dropY = 7.4F * (1.0F - phase * phase);
                    float a = TAU * i / 6.0F + age * 0.35F;
                    float r = e.radius * 0.52F;
                    drawCrossedVertical(pose, consumers, TEX_SLAG_GLOB,
                            -Mth.sin(a) * r, dropY, Mth.cos(a) * r, 0.58F, 1.75F, 255, 214, 118, da);
                }
            }
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.74F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 250.0F), 1, 255);
        float pNorm = clamp01(ap / 0.74F);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.85F + 0.40F * pNorm),
                age * 58.0F, 255, 242, 185, pa);
        pose.pushPose();
        pose.translate(0.0F, 0.65F + 2.2F * easeOutQuad(pNorm), 0.0F);
        drawGroundCircle(pose, consumers, TEX_BELLY_NOVA, e.radius * (0.55F + 0.58F * pNorm),
                -age * 42.0F, 255, 198, 108, Mth.clamp((int) (pa * 0.82F), 1, 255));
        pose.popPose();
        float plumeH = 4.6F * (0.45F + 0.75F * easeOutQuad(pNorm));
        for (int i = 0; i < 6; i++) {
            float a = TAU * i / 6.0F;
            float r = e.radius * (0.35F + 0.50F * pNorm);
            drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME,
                    -Mth.sin(a) * r, 0.05F, Mth.cos(a) * r, 1.65F, plumeH, 255, 222, 138, pa);
        }
    }

    /**
     * Anti-Archer {@code archer_cinder_barrage}: crisp RPG {@code dragon_cinder_barrage.png} crosshair rune on the
     * ground beneath every distant fighter + a plunging 3D obsidian-magma {@code dragon_magma_lance.png} spear!
     */
    private static void renderCinderBarrageRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                               float age, boolean inWindup, float wp, float ap, float fill, float cm,
                                               int rCol, int gCol, int bCol, int aCol) {
        drawGroundCircle(pose, consumers, TEX_CINDER_BARRAGE, e.radius, age * 36.0F, rCol, gCol, bCol, aCol);
        float dropH = Math.max(18.0F, e.height);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 52.0F,
                    255, 212, 128, Mth.clamp((int) (aCol * 0.88F), 1, 255));
            float lanceY = dropH * (1.0F - wp * wp);
            int la = Mth.clamp((int) ((0.45F + 0.55F * wp) * cm * 255.0F), 1, 255);
            drawCrossedVertical(pose, consumers, TEX_MAGMA_LANCE, 0.0F, lanceY, 0.0F,
                    1.35F, 6.2F, 255, 236, 175, la);
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.72F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 252.0F), 1, 255);
        float pNorm = clamp01(ap / 0.72F);
        // Impaled obsidian-magma lance vibrating in the scorched crosshair + fiery burst plume!
        drawCrossedVertical(pose, consumers, TEX_MAGMA_LANCE, 0.0F, -0.35F, 0.0F,
                1.40F, 5.4F, 255, 240, 185, pa);
        drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME, 0.0F, 0.05F, 0.0F,
                Math.max(1.5F, e.radius * 0.52F), 3.6F * (0.5F + 0.65F * easeOutQuad(pNorm)),
                255, 216, 132, Mth.clamp((int) (pa * 0.90F), 1, 255));
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.90F + 0.36F * pNorm),
                age * 70.0F, 255, 244, 188, pa);
    }

    /**
     * Multi-Player Raid Storm {@code sky_lightning_hunt}: rotating crimson-gold {@code dragon_storm_sigil.png}
     * octagram rune locking onto each fighter -> jagged red-gold {@code dragon_lightning_bolt.png} sky strike!
     */
    private static void renderStormSigilRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                            float age, boolean inWindup, float ap, float fill, float cm,
                                            int rCol, int gCol, int bCol, int aCol) {
        drawGroundCircle(pose, consumers, TEX_STORM_SIGIL, e.radius, age * 42.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 60.0F,
                    255, 198, 126, Mth.clamp((int) (aCol * 0.92F), 1, 255));
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.74F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 255.0F), 1, 255);
        float pNorm = clamp01(ap / 0.74F);
        drawCrossedVertical(pose, consumers, TEX_LIGHTNING_BOLT, 0.0F, 0.0F, 0.0F,
                2.3F * (1.0F - 0.25F * pNorm), 24.0F, 255, 232, 168, pa);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.95F + 0.42F * pNorm),
                age * 76.0F, 255, 238, 182, pa);
    }

    /**
     * Phase 5 Finale Signature {@code world_heart_cataclysm}: monumental {@code dragon_heart_cataclysm.png} golden
     * apocalyptic mandala + soaring golden shockwave halo + radial ring of 3D volcanic flame plumes!
     */
    private static void renderHeartCataclysmRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                                float age, boolean inWindup, float ap, float fill, float cm,
                                                int rCol, int gCol, int bCol, int aCol) {
        boolean isRing = e.width > 0.4F && e.width < e.radius;
        drawGroundCircle(pose, consumers, TEX_HEART_CATACLYSM, e.radius, age * 22.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 38.0F,
                    255, 230, 148, Mth.clamp((int) (aCol * 0.90F), 1, 255));
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.80F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 255.0F), 1, 255);
        float pNorm = clamp01(ap / 0.80F);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.92F + 0.36F * pNorm),
                age * 64.0F, 255, 248, 200, pa);
        pose.pushPose();
        pose.translate(0.0F, 0.8F + 3.0F * easeOutQuad(pNorm), 0.0F);
        drawGroundCircle(pose, consumers, TEX_HEART_CATACLYSM,
                isRing ? Mth.lerp(easeOutQuad(pNorm), e.width, e.radius * 1.06F) : e.radius * (0.50F + 0.65F * pNorm),
                -age * 48.0F, 255, 224, 138, Mth.clamp((int) (pa * 0.88F), 1, 255));
        pose.popPose();
        int plumes = isRing ? 8 : (e.radius >= 8.0F ? 6 : 1);
        float plumeH = Math.min(6.4F, Math.max(3.4F, e.radius * 0.55F)) * (0.45F + 0.72F * easeOutQuad(pNorm));
        for (int i = 0; i < plumes; i++) {
            float a = TAU * i / plumes + age * 0.3F;
            float r = plumes == 1 ? 0.0F : (isRing ? Mth.lerp(0.55F, e.width, e.radius) : e.radius * 0.58F);
            drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME,
                    -Mth.sin(a) * r, 0.05F, Mth.cos(a) * r, 1.9F, plumeH, 255, 232, 152, pa);
        }
    }

    /**
     * {@code magma_ring_ripple}: Concentric fractured basalt-gold magma ripple wave ({@code dragon_seismic_ripple.png})
     * with a rising 3D volcanic ripple ring on detonation so in-out-in ring dodges read unmistakably!
     */
    private static void renderSeismicRippleRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                               float age, boolean inWindup, float ap, float fill, float cm,
                                               int rCol, int gCol, int bCol, int aCol) {
        boolean isRing = e.width > 0.4F && e.width < e.radius;
        drawGroundCircle(pose, consumers, isRing ? TEX_SEISMIC_RIPPLE : TEX_RUNE_CIRCLE,
                e.radius, age * 18.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 36.0F,
                    255, 214, 126, Mth.clamp((int) (aCol * 0.88F), 1, 255));
            return;
        }
        float fade = (1.0F - clamp01(ap / 0.72F)) * cm;
        if (fade <= 0.02F) return;
        int pa = Mth.clamp((int) (fade * 248.0F), 1, 255);
        float pNorm = clamp01(ap / 0.72F);
        pose.pushPose();
        pose.translate(0.0F, 0.45F + 1.9F * easeOutQuad(pNorm), 0.0F);
        drawGroundCircle(pose, consumers, TEX_SEISMIC_RIPPLE,
                isRing ? Mth.lerp(easeOutQuad(pNorm), e.width, e.radius * 1.06F) : e.radius * (0.55F + 0.55F * pNorm),
                -age * 46.0F, 255, 230, 148, pa);
        pose.popPose();
        int plumes = isRing ? 8 : 5;
        float midR = isRing ? Mth.lerp(0.55F, e.width, e.radius) : e.radius * 0.50F;
        for (int i = 0; i < plumes; i++) {
            float a = TAU * i / plumes;
            drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME,
                    -Mth.sin(a) * midR, 0.05F, Mth.cos(a) * midR, 1.6F, 4.2F * (0.45F + 0.70F * easeOutQuad(pNorm)),
                    255, 216, 128, pa);
        }
    }

    /**
     * {@code inferno_cross_fissure}: Alternating cardinal '+' and diagonal 'X' obsidian-gold chevron fissure corridors
     * ({@code dragon_cross_fissure.png}) erupting in a sharp marching row of volcanic plumes on impact!
     */
    private static void renderCrossFissureRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                              float age, boolean inWindup, float ap, float fill, float cm,
                                              int rCol, int gCol, int bCol, int aCol) {
        int rays = e.count > 1 ? e.count : 4;
        float halfW = Math.max(1.5F, e.width * 0.54F);
        float len = e.length * fill;
        for (int i = 0; i < rays; i++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees((360.0F / rays) * i));
            drawGroundLane(pose, consumers, TEX_CROSS_FISSURE, halfW, len, rCol, gCol, bCol, aCol);
            if (!inWindup && ap < 0.70F) {
                float pNorm = ap / 0.70F;
                float fade = (1.0F - pNorm) * cm;
                int pa = Mth.clamp((int) (fade * 242.0F), 1, 255);
                pose.pushPose();
                pose.translate(0.0F, 0.55F + 1.1F * easeOutQuad(pNorm), 0.0F);
                drawGroundLane(pose, consumers, TEX_CROSS_FISSURE, halfW * 0.80F, e.length, 255, 238, 174, pa);
                pose.popPose();
                float plumeH = 4.4F * (0.45F + 0.70F * easeOutQuad(pNorm));
                for (int k = 1; k <= 3; k++) {
                    float d = e.length * (k / 3.4F);
                    drawCrossedVertical(pose, consumers, TEX_FIRE_PLUME, 0.0F, 0.05F, d, 1.45F, plumeH, 255, 220, 136, pa);
                }
            }
            pose.popPose();
        }
    }

    /**
     * {@code obsidian_shard_fan}: Razor-sharp feathered wing-scythe lane ({@code dragon_obsidian_blade.png}) +
     * blazing 3D flying obsidian blade slicing smoothly from boss -> tip on detonation!
     */
    private static void renderObsidianBladeRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                               boolean inWindup, float ap, float fill, float cm,
                                               int rCol, int gCol, int bCol, int aCol) {
        float halfW = Math.max(1.3F, e.width * 0.54F);
        drawGroundLane(pose, consumers, TEX_OBSIDIAN_BLADE, halfW, e.length * fill, rCol, gCol, bCol, aCol);
        if (!inWindup && ap < 0.74F) {
            float pNorm = ap / 0.74F;
            float fade = (1.0F - pNorm) * cm;
            int pa = Mth.clamp((int) (fade * 252.0F), 1, 255);
            float travelZ = e.length * clamp01(pNorm * 1.25F);
            pose.pushPose();
            pose.translate(0.0F, 1.55F, Math.max(0.0F, travelZ - 6.5F));
            drawGroundLane(pose, consumers, TEX_OBSIDIAN_BLADE, halfW * 1.15F, 7.5F, 255, 244, 186, pa);
            pose.popPose();
        }
    }

    /**
     * {@code volcanic_whirlwind_tail}: 360-degree serrated elementium tail-spin cyclone ring ({@code dragon_tail_cyclone.png})
     * with crisp golden inner safe-pocket rim + spinning 3D elevated metallic-fire blade sweep!
     */
    private static void renderTailCycloneRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                             float age, boolean inWindup, float ap, float fill, float cm,
                                             int rCol, int gCol, int bCol, int aCol) {
        drawGroundCircle(pose, consumers, TEX_TAIL_CYCLONE, e.radius * fill, -age * 72.0F, rCol, gCol, bCol, aCol);
        if (!inWindup && ap < 0.72F) {
            float pNorm = ap / 0.72F;
            float fade = (1.0F - pNorm) * cm;
            int pa = Mth.clamp((int) (fade * 252.0F), 1, 255);
            pose.pushPose();
            pose.translate(0.0F, 1.75F, 0.0F);
            drawGroundCircle(pose, consumers, TEX_TAIL_CYCLONE, e.radius * (0.94F + 0.14F * pNorm),
                    -age * 280.0F, 255, 244, 184, pa);
            pose.popPose();
            pose.pushPose();
            pose.translate(0.0F, 2.85F, 0.0F);
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.86F + 0.18F * pNorm),
                    -age * 210.0F, 255, 168, 62, Mth.clamp((int) (pa * 0.80F), 1, 255));
            pose.popPose();
        }
    }

    /**
     * Renders a razor-clear, smoothly advancing Placidusax Ruin Laser locked 1:1 from the TRUE Pass-1 {@code 6.2x}
     * {@code fx_mouth} world bone down onto the moving ground impact point, plus a growing blazing charge orb right
     * inside his jaws during windup so the beam seamlessly erupts from the synced {@code ruin_beams} animation!
     */
    private static void renderMouthRuinBeamWorld(ClientLevel world, PoseStack pose, MultiBufferSource consumers,
                                                 Vec3 cam, SpellVfxInstance e, float age,
                                                 boolean inWindup, float wp, float ap, float cm) {
        Vec3 mouth = resolveMouthWorld(world, e);
        if (mouth == null) return;
        Vec3 p0 = mouth.subtract(cam);

        if (inWindup) {
            // Single clean focused jaw flare inside fx_mouth (zero swirling clutter!).
            float orbR = 0.70F + 1.15F * easeInQuad(wp);
            int qa = Mth.clamp((int) ((0.40F + 0.60F * wp) * cm * 255.0F), 1, 255);
            pose.pushPose();
            pose.translate((float) p0.x, (float) p0.y, (float) p0.z);
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, orbR, age * 95.0F, 255, 240, 178, qa);
            pose.popPose();
            return;
        }
        if (ap > 0.85F) return;

        float fade = (1.0F - clamp01(ap / 0.85F)) * cm;
        if (fade <= 0.02F) return;
        float yawRad = e.yaw * DEG_TO_RAD;
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);

        // Beam advances crisply from near the snout out to full lane length so its path reads unmistakably!
        double tipDist = e.length * clamp01(0.18F + ap * 1.35F);
        Vec3 end = new Vec3(e.x + fx * tipDist, e.y + 0.45, e.z + fz * tipDist);
        Vec3 p1 = end.subtract(cam);
        Vec3 dir = p1.subtract(p0);
        double len = dir.length();
        if (len < 1.0) return;

        // Muzzle flare anchored directly inside fx_mouth so beam origin fuses cleanly with his jaws!
        float muzzleR = 1.65F * (1.0F - 0.35F * ap);
        int ma = Mth.clamp((int) (fade * 245.0F), 1, 255);
        pose.pushPose();
        pose.translate((float) p0.x, (float) p0.y, (float) p0.z);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, muzzleR, age * 190.0F, 255, 248, 205, ma);
        pose.mulPose(Axis.XP.rotationDegrees(90.0F));
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, muzzleR * 0.90F, -age * 220.0F, 255, 195, 105, ma);
        pose.popPose();

        float halfW = Math.max(0.95F, e.width * 0.28F);
        float outerW = halfW * 1.55F;
        Vec3 fwd = dir.scale(1.0 / len);
        Vec3 upRef = Math.abs(fwd.y) > 0.92 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 side1 = fwd.cross(upRef).normalize();
        Vec3 side2 = fwd.cross(side1).normalize();
        Vec3 inner1 = side1.scale(halfW);
        Vec3 inner2 = side2.scale(halfW);
        Vec3 outer1 = side1.scale(outerW);
        Vec3 outer2 = side2.scale(outerW);

        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(TEX_BEAM_CORE));
        Matrix4f m = pose.last().pose();
        int a = Mth.clamp((int) (fade * 252.0F), 1, 255);
        int aOut = Mth.clamp((int) (fade * 175.0F), 1, 255);
        float vScroll = -age * 5.4F;
        float vEnd = vScroll + (float) (len / 7.0);
        // Blazing white-gold inner beam core
        emitDoubleQuad(vc, m,
                p0.subtract(inner1), p0.add(inner1), p1.add(inner1), p1.subtract(inner1),
                0.0F, vScroll, 1.0F, vEnd, 255, 250, 212, a);
        emitDoubleQuad(vc, m,
                p0.subtract(inner2), p0.add(inner2), p1.add(inner2), p1.subtract(inner2),
                0.0F, vScroll, 1.0F, vEnd, 255, 238, 172, a);
        // Wide fiery crimson-gold outer sheath
        emitDoubleQuad(vc, m,
                p0.subtract(outer1), p0.add(outer1), p1.add(outer1), p1.subtract(outer1),
                0.0F, vScroll * 0.72F, 1.0F, vScroll * 0.72F + (float) (len / 9.0), 255, 128, 48, aOut);
        emitDoubleQuad(vc, m,
                p0.subtract(outer2), p0.add(outer2), p1.add(outer2), p1.subtract(outer2),
                0.0F, vScroll * 0.72F, 1.0F, vScroll * 0.72F + (float) (len / 9.0), 255, 112, 42, aOut);
    }

    /** Points along the poured stream: out of the mouth, then falling onto the circle like a heavy liquid. */
    private static Vec3 pourPoint(Vec3 mouth, Vec3 target, double t) {
        Vec3 bend = new Vec3(Mth.lerp(0.45, mouth.x, target.x), mouth.y + 0.4, Mth.lerp(0.45, mouth.z, target.z));
        double u = 1.0 - t;
        return mouth.scale(u * u).add(bend.scale(2.0 * u * t)).add(target.scale(t * t));
    }

    /**
     * The Leg Pour's stream, in world space from his live {@code fx_mouth}: in the last part of the countdown a thin
     * strand of magma reaches down to the circle (the warning that it is this circle next), then at the impact a
     * thick glowing stream that thins out as it ends.
     */
    private static void renderMagmaPourStreamWorld(ClientLevel world, PoseStack pose, MultiBufferSource consumers,
                                                   Vec3 cam, SpellVfxInstance e, float age,
                                                   boolean inWindup, float wp, float ap, float cm) {
        Vec3 mouth = resolveMouthWorld(world, e);
        if (mouth == null) return;
        float reach;
        float halfW;
        float fade;
        if (inWindup) {
            if (wp < 0.55F) return;
            float s = clamp01((wp - 0.55F) / 0.45F);
            reach = clamp01(s * 1.25F);
            halfW = 0.10F + 0.22F * s;
            fade = (0.45F + 0.45F * s) * cm;
        } else {
            if (ap > 0.80F) return;
            reach = 1.0F;
            halfW = 0.95F * (1.0F - 0.55F * clamp01(ap / 0.80F));
            fade = (1.0F - clamp01((ap - 0.35F) / 0.45F)) * cm;
        }
        if (fade <= 0.02F || reach <= 0.02F) return;
        Vec3 target = new Vec3(e.x, e.y + 0.25, e.z);
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(TEX_BEAM_CORE));
        Matrix4f m = pose.last().pose();
        int a = Mth.clamp((int) (fade * 250.0F), 1, 255);
        int aOut = Mth.clamp((int) (fade * 170.0F), 1, 255);
        int steps = 12;
        float vScroll = -age * 4.2F;
        Vec3 prev = pourPoint(mouth, target, 0.0).subtract(cam);
        for (int i = 1; i <= steps; i++) {
            double t = reach * i / (double) steps;
            Vec3 next = pourPoint(mouth, target, t).subtract(cam);
            Vec3 seg = next.subtract(prev);
            if (seg.lengthSqr() < 1.0E-4) continue;
            // A ribbon turned to the camera, so the stream has body from every side.
            Vec3 mid = prev.add(next).scale(0.5);
            Vec3 side = seg.cross(mid).normalize();
            Vec3 inner = side.scale(halfW);
            Vec3 outer = side.scale(halfW * 1.7F);
            float v0 = vScroll + (float) (i - 1) / steps * 2.0F;
            float v1 = vScroll + (float) i / steps * 2.0F;
            emitDoubleQuad(vc, m, prev.subtract(outer), prev.add(outer), next.add(outer), next.subtract(outer),
                    0.0F, v0, 1.0F, v1, 255, 96, 24, aOut);
            emitDoubleQuad(vc, m, prev.subtract(inner), prev.add(inner), next.add(inner), next.subtract(inner),
                    0.0F, v0, 1.0F, v1, 255, 236, 150, a);
            prev = next;
        }
    }

    /** The circle under the leg: dark crust with a filling countdown, then a bright molten pool with a splash ring. */
    private static void renderMagmaPoolRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                           float age, boolean inWindup, float ap, float fill, float cm,
                                           int rCol, int gCol, int bCol, int aCol) {
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_BELLY_NOVA, e.radius, age * 10.0F, rCol, gCol, bCol,
                    Mth.clamp((int) (aCol * 0.55F), 1, 255));
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 40.0F,
                    255, 150, 60, Mth.clamp((int) (aCol * 0.85F), 1, 255));
            return;
        }
        if (ap >= 0.85F) return;
        float fade = (1.0F - clamp01(ap / 0.85F)) * cm;
        int pa = Mth.clamp((int) (fade * 245.0F), 1, 255);
        drawGroundCircle(pose, consumers, TEX_BELLY_NOVA, e.radius * (0.75F + 0.25F * easeOutQuad(clamp01(ap * 3.0F))),
                age * 22.0F, 255, 214, 120, pa);
        pose.pushPose();
        pose.translate(0.0F, 0.35F, 0.0F);
        drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.55F + 0.6F * easeOutQuad(clamp01(ap / 0.6F))),
                age * 70.0F, 255, 244, 180, Mth.clamp((int) (pa * 0.8F), 1, 255));
        pose.popPose();
    }

    private static void renderBackSpikesRpg(PoseStack pose, MultiBufferSource consumers, SpellVfxInstance e,
                                            float age, boolean inWindup, float wp, float ap, float fill, float cm,
                                            int rCol, int gCol, int bCol, int aCol) {
        drawGroundCircle(pose, consumers, TEX_BELLY_NOVA, e.radius, age * 18.0F, rCol, gCol, bCol, aCol);
        if (inWindup) {
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * fill, -age * 46.0F,
                    255, 198, 96, Mth.clamp((int) (aCol * 0.90F), 1, 255));
        } else if (ap < 0.65F) {
            float fade = (1.0F - ap / 0.65F) * cm;
            int pa = Mth.clamp((int) (fade * 240.0F), 1, 255);
            drawGroundCircle(pose, consumers, TEX_SHOCKWAVE_RING, e.radius * (0.95F + 0.35F * ap), age * 58.0F,
                    255, 224, 130, pa);
        }
    }

    private static Vec3 resolveMouthWorld(ClientLevel world, SpellVfxInstance e) {
        if (e.sourceEntityId >= 0) {
            Entity src = world.getEntity(e.sourceEntityId);
            if (src instanceof LdMob mob && mob.isAlive()) {
                Vec3 live = mob.markerPosition("fx_mouth");
                if (live != null) {
                    return live;
                }
                return mob.getEyePosition();
            }
        }
        return null;
    }

    // =========================================================================
    // Combat-Roll Grade Crisp Full-Footprint Ground Telegraph Outlines
    // =========================================================================

    /**
     * Draws an unmistakable, pixel-accurate full-hitbox perimeter outline + synchronized impact progress fill during
     * {@code inWindup} for EVERY dragon attack shape (cones, corridors, multi-ray fissures, circles &amp; hollow rings)
     * so players with dodge-roll mods (e.g. Combat Roll) always see the EXACT danger edge and exact roll timing!
     */
    private static void renderDodgeRollTelegraph(PoseStack pose, MultiBufferSource consumers,
                                                 SpellVfxInstance e, float wp, float cm) {
        boolean isFriendlyCyan = (e.kind == SpellVfxKind.DRAGON_CALDERA_ERUPT && e.count == 8);
        switch (e.kind) {
            case DRAGON_BREATH_STREAM, DRAGON_MAGMA_CRUNCH -> {
                if (e.width > 0.25F) {
                    drawLaneTelegraphOutline(pose, consumers, Math.max(1.2F, e.width * 0.5F), e.length, wp, cm);
                } else {
                    drawConeTelegraphOutline(pose, consumers, e.radius, e.angle, wp, cm);
                }
            }
            case DRAGON_CLAW_SLASH, DRAGON_WING_CRUSH, DRAGON_WING_TEMPEST -> {
                if (e.width > 0.25F && e.angle >= 350.0F) {
                    drawLaneTelegraphOutline(pose, consumers, e.width * 0.5F, e.length, wp, cm);
                } else {
                    drawConeTelegraphOutline(pose, consumers, e.radius, e.angle, wp, cm);
                }
            }
            case DRAGON_TAIL_SWEEP -> {
                if (e.width > 0.5F && e.width < e.radius) {
                    drawRingTelegraphOutline(pose, consumers, e.width, e.radius, wp, cm, false);
                } else {
                    drawConeTelegraphOutline(pose, consumers, e.radius, e.angle, wp, cm);
                }
            }
            case DRAGON_TECTONIC_RIFT, DRAGON_CROSS_FISSURE -> {
                int rays = e.kind == SpellVfxKind.DRAGON_CROSS_FISSURE
                        ? (e.count > 1 ? e.count : 4)
                        : (e.count > 1 ? e.count : 1);
                float halfW = Math.max(1.2F, e.width * 0.5F);
                for (int i = 0; i < rays; i++) {
                    pose.pushPose();
                    if (rays > 1) {
                        pose.mulPose(Axis.YP.rotationDegrees((360.0F / rays) * i));
                    }
                    drawLaneTelegraphOutline(pose, consumers, halfW, e.length, wp, cm);
                    pose.popPose();
                }
            }
            case DRAGON_OBSIDIAN_BLADE, DRAGON_SKY_NAPALM -> {
                float halfW = Math.max(1.1F, e.width * 0.5F);
                drawLaneTelegraphOutline(pose, consumers, halfW, e.length, wp, cm);
            }
            case DRAGON_CALDERA_ERUPT, DRAGON_VOLCANIC_METEOR, DRAGON_BELLY_NOVA, DRAGON_CINDER_BARRAGE,
                 DRAGON_STORM_SIGIL, DRAGON_HEART_NOVA, DRAGON_SEISMIC_RIPPLE, DRAGON_TAIL_CYCLONE,
                 DRAGON_BACK_SPIKES, DRAGON_MAGMA_POUR -> {
                float innerR = (e.width > 0.4F && e.width < e.radius) ? e.width : 0.0F;
                drawRingTelegraphOutline(pose, consumers, innerR, e.radius, wp, cm, isFriendlyCyan);
            }
            default -> {
            }
        }
    }

    /** Exact full-radius cone perimeter + side edges + smooth radial countdown sweep for dodge-rolling! */
    private static void drawConeTelegraphOutline(PoseStack pose, MultiBufferSource consumers,
                                                 float radius, float angleDeg, float wp, float cm) {
        if (radius <= 0.3F || angleDeg <= 1.0F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.debugQuads());
        Matrix4f m = pose.last().pose();
        float halfRad = Math.min(179.0F, angleDeg * 0.5F) * DEG_TO_RAD;
        int segs = Mth.clamp((int) Math.ceil(angleDeg / 8.0F), 8, 36);
        float borderW = Mth.clamp(radius * 0.035F, 0.24F, 0.52F);
        boolean flash = wp > 0.84F;
        int fillA = Mth.clamp((int) ((0.18F + 0.14F * wp) * cm * 255.0F), 1, 255);
        int progA = Mth.clamp((int) ((0.30F + 0.24F * wp) * cm * 255.0F), 1, 255);
        int rimA = Mth.clamp((int) ((0.76F + 0.24F * wp) * cm * 255.0F), 1, 255);
        int rimR = 255;
        int rimG = flash ? 245 : 155;
        int rimB = flash ? 185 : 42;
        float progR = radius * clamp01(wp);
        float yFill = 0.03F;
        float yRim = 0.05F;

        for (int i = 0; i < segs; i++) {
            float a0 = Mth.lerp(i / (float) segs, -halfRad, halfRad);
            float a1 = Mth.lerp((i + 1) / (float) segs, -halfRad, halfRad);
            float s0 = Mth.sin(a0), c0 = Mth.cos(a0);
            float s1 = Mth.sin(a1), c1 = Mth.cos(a1);
            // Full 100% cone danger tint
            emitFlatQuad(vc, m,
                    0.0F, yFill, 0.0F,
                    0.0F, yFill, 0.0F,
                    s1 * radius, yFill, c1 * radius,
                    s0 * radius, yFill, c0 * radius,
                    255, 58, 18, fillA);
            // Expanding countdown fill reaching exact outer rim at impact!
            if (progR > 0.2F) {
                emitFlatQuad(vc, m,
                        0.0F, yFill + 0.01F, 0.0F,
                        0.0F, yFill + 0.01F, 0.0F,
                        s1 * progR, yFill + 0.01F, c1 * progR,
                        s0 * progR, yFill + 0.01F, c0 * progR,
                        255, 138, 32, progA);
            }
            // Crisp outer arc border at exact 100% hit radius!
            float rIn = Math.max(0.0F, radius - borderW);
            emitFlatQuad(vc, m,
                    s0 * rIn, yRim, c0 * rIn,
                    s1 * rIn, yRim, c1 * rIn,
                    s1 * radius, yRim, c1 * radius,
                    s0 * radius, yRim, c0 * radius,
                    rimR, rimG, rimB, rimA);
        }
        // Both exact left & right straight cone edge rails!
        for (float sign : new float[]{-1.0F, 1.0F}) {
            float a = sign * halfRad;
            float fx = Mth.sin(a), fz = Mth.cos(a);
            float nx = -fz * sign * borderW, nz = fx * sign * borderW;
            emitFlatQuad(vc, m,
                    0.0F, yRim, 0.0F,
                    nx, yRim, nz,
                    fx * radius + nx, yRim, fz * radius + nz,
                    fx * radius, yRim, fz * radius,
                    rimR, rimG, rimB, rimA);
        }
    }

    /** Exact full-length & full-width rectangle border + forward countdown wave! */
    private static void drawLaneTelegraphOutline(PoseStack pose, MultiBufferSource consumers,
                                                 float halfW, float length, float wp, float cm) {
        if (halfW <= 0.15F || length <= 0.3F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.debugQuads());
        Matrix4f m = pose.last().pose();
        float b = Mth.clamp(halfW * 0.14F, 0.20F, 0.44F);
        boolean flash = wp > 0.84F;
        int fillA = Mth.clamp((int) ((0.18F + 0.14F * wp) * cm * 255.0F), 1, 255);
        int progA = Mth.clamp((int) ((0.30F + 0.24F * wp) * cm * 255.0F), 1, 255);
        int rimA = Mth.clamp((int) ((0.78F + 0.22F * wp) * cm * 255.0F), 1, 255);
        int rimG = flash ? 245 : 155;
        int rimB = flash ? 185 : 42;
        float yFill = 0.03F;
        float yRim = 0.05F;
        // Full 100% corridor fill
        emitFlatQuad(vc, m, -halfW, yFill, 0.0F, halfW, yFill, 0.0F, halfW, yFill, length, -halfW, yFill, length,
                255, 58, 18, fillA);
        // Advancing countdown bar reaching exact far edge at impact!
        float progL = length * clamp01(wp);
        if (progL > 0.2F) {
            emitFlatQuad(vc, m, -halfW, yFill + 0.01F, 0.0F, halfW, yFill + 0.01F, 0.0F,
                    halfW, yFill + 0.01F, progL, -halfW, yFill + 0.01F, progL, 255, 142, 32, progA);
        }
        // 4 crisp perimeter rails (left, right, near, far)
        emitFlatQuad(vc, m, -halfW, yRim, 0.0F, -halfW + b, yRim, 0.0F, -halfW + b, yRim, length, -halfW, yRim, length,
                255, rimG, rimB, rimA);
        emitFlatQuad(vc, m, halfW - b, yRim, 0.0F, halfW, yRim, 0.0F, halfW, yRim, length, halfW - b, yRim, length,
                255, rimG, rimB, rimA);
        emitFlatQuad(vc, m, -halfW, yRim, 0.0F, halfW, yRim, 0.0F, halfW, yRim, b, -halfW, yRim, b,
                255, rimG, rimB, rimA);
        emitFlatQuad(vc, m, -halfW, yRim, Math.max(0.0F, length - b), halfW, yRim, Math.max(0.0F, length - b),
                halfW, yRim, length, -halfW, yRim, length, 255, rimG, rimB, rimA);
    }

    /** Exact circle or hollow-ring perimeter outline(s) + advancing countdown ring for dodge-rolling! */
    private static void drawRingTelegraphOutline(PoseStack pose, MultiBufferSource consumers,
                                                 float innerR, float outerR, float wp, float cm,
                                                 boolean isFriendlyCyan) {
        if (outerR <= 0.3F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.debugQuads());
        Matrix4f m = pose.last().pose();
        int segs = Mth.clamp((int) Math.ceil(outerR * 3.0F), 24, 56);
        float borderW = Mth.clamp(outerR * 0.04F, 0.20F, 0.48F);
        boolean flash = wp > 0.84F;
        int fillA = Mth.clamp((int) ((0.16F + 0.14F * wp) * cm * 255.0F), 1, 255);
        int progA = Mth.clamp((int) ((0.28F + 0.24F * wp) * cm * 255.0F), 1, 255);
        int rimA = Mth.clamp((int) ((0.76F + 0.24F * wp) * cm * 255.0F), 1, 255);
        int fR = isFriendlyCyan ? 32 : 255;
        int fG = isFriendlyCyan ? 215 : 58;
        int fB = isFriendlyCyan ? 255 : 18;
        int rR = isFriendlyCyan ? 110 : 255;
        int rG = isFriendlyCyan ? 250 : (flash ? 245 : 162);
        int rB = isFriendlyCyan ? 255 : (flash ? 185 : 44);
        float progR = Mth.lerp(clamp01(wp), innerR, outerR);
        float yFill = 0.03F;
        float yRim = 0.05F;

        for (int i = 0; i < segs; i++) {
            float a0 = TAU * i / segs;
            float a1 = TAU * (i + 1) / segs;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            // Full exact danger band (leaves hollow-ring safe center 100% clear!)
            emitFlatQuad(vc, m,
                    c0 * innerR, yFill, s0 * innerR,
                    c1 * innerR, yFill, s1 * innerR,
                    c1 * outerR, yFill, s1 * outerR,
                    c0 * outerR, yFill, s0 * outerR,
                    fR, fG, fB, fillA);
            // Expanding progress ring reaching exact outer rim at impact!
            if (progR > innerR + 0.08F) {
                float bandIn = Math.max(innerR, progR - borderW * 1.4F);
                emitFlatQuad(vc, m,
                        c0 * bandIn, yFill + 0.01F, s0 * bandIn,
                        c1 * bandIn, yFill + 0.01F, s1 * bandIn,
                        c1 * progR, yFill + 0.01F, s1 * progR,
                        c0 * progR, yFill + 0.01F, s0 * progR,
                        isFriendlyCyan ? 185 : 255, isFriendlyCyan ? 255 : 170, isFriendlyCyan ? 255 : 52, progA);
            }
            // Crisp outer perimeter ring at exact 100% outer radius!
            float outIn = Math.max(innerR, outerR - borderW);
            emitFlatQuad(vc, m,
                    c0 * outIn, yRim, s0 * outIn,
                    c1 * outIn, yRim, s1 * outIn,
                    c1 * outerR, yRim, s1 * outerR,
                    c0 * outerR, yRim, s0 * outerR,
                    rR, rG, rB, rimA);
            // Crisp inner safe-pocket perimeter ring for hollow rings!
            if (innerR > 0.35F) {
                float inOut = Math.min(outerR, innerR + borderW);
                emitFlatQuad(vc, m,
                        c0 * innerR, yRim, s0 * innerR,
                        c1 * innerR, yRim, s1 * innerR,
                        c1 * inOut, yRim, s1 * inOut,
                        c0 * inOut, yRim, s0 * inOut,
                        255, 226, 92, rimA);
            }
        }
    }

    private static void emitFlatQuad(VertexConsumer vc, Matrix4f m,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float x2, float y2, float z2,
                                     float x3, float y3, float z3,
                                     int r, int g, int b, int a) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, a);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, a);
    }

    // =========================================================================
    // Clean RPG-Series Textured Emissive Geometry Primitives
    // =========================================================================

    private static void drawGroundCircle(PoseStack pose, MultiBufferSource consumers, ResourceLocation tex,
                                         float radius, float spinDeg, int r, int g, int b, int a) {
        if (radius <= 0.1F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(spinDeg));
        Matrix4f m = pose.last().pose();
        emitQuadUv(vc, m,
                -radius, 0.0F, -radius, 0.0F, 0.0F,
                radius, 0.0F, -radius, 1.0F, 0.0F,
                radius, 0.0F, radius, 1.0F, 1.0F,
                -radius, 0.0F, radius, 0.0F, 1.0F, r, g, b, a);
        pose.popPose();
    }

    private static void drawGroundLane(PoseStack pose, MultiBufferSource consumers, ResourceLocation tex,
                                       float halfWidth, float length, int r, int g, int b, int a) {
        if (length <= 0.2F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        Matrix4f m = pose.last().pose();
        emitQuadUv(vc, m,
                -halfWidth, 0.0F, length, 0.0F, 0.0F,
                halfWidth, 0.0F, length, 1.0F, 0.0F,
                halfWidth, 0.0F, 0.0F, 1.0F, 1.0F,
                -halfWidth, 0.0F, 0.0F, 0.0F, 1.0F, r, g, b, a);
    }

    private static void drawGroundSlash(PoseStack pose, MultiBufferSource consumers, ResourceLocation tex,
                                        float radius, float angleDeg, boolean mirror, int r, int g, int b, int a) {
        if (radius <= 0.2F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        Matrix4f m = pose.last().pose();
        float halfW = radius * Mth.clamp((float) Math.sin(Math.toRadians(Math.min(170.0, angleDeg) * 0.5)) * 1.15F, 0.45F, 1.12F);
        float u0 = mirror ? 1.0F : 0.0F;
        float u1 = mirror ? 0.0F : 1.0F;
        emitQuadUv(vc, m,
                -halfW, 0.08F, radius, u0, 0.0F,
                halfW, 0.08F, radius, u1, 0.0F,
                halfW, 0.08F, 0.0F, u1, 1.0F,
                -halfW, 0.08F, 0.0F, u0, 1.0F, r, g, b, a);
    }

    private static void drawElevated3DSlash(PoseStack pose, MultiBufferSource consumers, float radius, float angleDeg,
                                            float yLift, float rollDeg, boolean mirror, int r, int g, int b, int a) {
        if (radius <= 0.2F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(TEX_SLASH_ARC));
        pose.pushPose();
        pose.translate(0.0F, yLift, 0.0F);
        pose.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        Matrix4f m = pose.last().pose();
        float halfW = radius * Mth.clamp((float) Math.sin(Math.toRadians(Math.min(170.0, angleDeg) * 0.5)) * 1.15F, 0.45F, 1.12F);
        float u0 = mirror ? 1.0F : 0.0F;
        float u1 = mirror ? 0.0F : 1.0F;
        emitQuadUv(vc, m,
                -halfW, 0.0F, radius, u0, 0.0F,
                halfW, 0.0F, radius, u1, 0.0F,
                halfW, 0.0F, 0.0F, u1, 1.0F,
                -halfW, 0.0F, 0.0F, u0, 1.0F, r, g, b, a);
        emitQuadUv(vc, m,
                -halfW, 0.0F, 0.0F, u0, 1.0F,
                halfW, 0.0F, 0.0F, u1, 1.0F,
                halfW, 0.0F, radius, u1, 0.0F,
                -halfW, 0.0F, radius, u0, 0.0F, r, g, b, a);
        pose.popPose();
    }

    private static void drawCrossedVertical(PoseStack pose, MultiBufferSource consumers, ResourceLocation tex,
                                            float x, float yBase, float z, float halfW, float height,
                                            int r, int g, int b, int a) {
        if (height <= 0.1F || halfW <= 0.05F) return;
        VertexConsumer vc = consumers.getBuffer(RenderType.entityTranslucentEmissive(tex));
        pose.pushPose();
        pose.translate(x, yBase, z);
        for (int p = 0; p < 2; p++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(45.0F + p * 90.0F));
            Matrix4f m = pose.last().pose();
            emitQuadUv(vc, m,
                    -halfW, height, 0.0F, 0.0F, 0.0F,
                    halfW, height, 0.0F, 1.0F, 0.0F,
                    halfW, 0.0F, 0.0F, 1.0F, 1.0F,
                    -halfW, 0.0F, 0.0F, 0.0F, 1.0F, r, g, b, a);
            emitQuadUv(vc, m,
                    halfW, height, 0.0F, 1.0F, 0.0F,
                    -halfW, height, 0.0F, 0.0F, 0.0F,
                    -halfW, 0.0F, 0.0F, 0.0F, 1.0F,
                    halfW, 0.0F, 0.0F, 1.0F, 1.0F, r, g, b, a);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void emitDoubleQuad(VertexConsumer vc, Matrix4f m,
                                       Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                                       float u0, float v0, float u1, float v1,
                                       int r, int g, int bl, int al) {
        emitQuadUv(vc, m,
                (float) a.x, (float) a.y, (float) a.z, u0, v0,
                (float) b.x, (float) b.y, (float) b.z, u1, v0,
                (float) c.x, (float) c.y, (float) c.z, u1, v1,
                (float) d.x, (float) d.y, (float) d.z, u0, v1, r, g, bl, al);
        emitQuadUv(vc, m,
                (float) d.x, (float) d.y, (float) d.z, u0, v1,
                (float) c.x, (float) c.y, (float) c.z, u1, v1,
                (float) b.x, (float) b.y, (float) b.z, u1, v0,
                (float) a.x, (float) a.y, (float) a.z, u0, v0, r, g, bl, al);
    }

    private static void emitQuadUv(VertexConsumer vc, Matrix4f m,
                                   float x0, float y0, float z0, float u0, float v0,
                                   float x1, float y1, float z1, float u1, float v1,
                                   float x2, float y2, float z2, float u2, float v2,
                                   float x3, float y3, float z3, float u3, float v3,
                                   int r, int g, int b, int a) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, a).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, a).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, a).setUv(u2, v2)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, a).setUv(u3, v3)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
    }

    private static float clamp01(float v) {
        return Mth.clamp(v, 0.0F, 1.0F);
    }

    private static float easeInQuad(float t) {
        return t * t;
    }

    private static float easeOutQuad(float t) {
        return 1.0F - (1.0F - t) * (1.0F - t);
    }
}
